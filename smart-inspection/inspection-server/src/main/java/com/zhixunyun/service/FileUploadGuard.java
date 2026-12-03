package com.zhixunyun.service;

import io.minio.MinioClient;
import io.minio.RemoveObjectArgs;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.function.Supplier;

/**
 * 先持久化上传清理记录，再执行上传，防止文件上传后因事务失败或进程退出而失去清理线索。
 * 上传与清理均锁定同一记录，避免后台清理正在进行的上传。
 */
@Slf4j
@Service
public class FileUploadGuard {
    private final JdbcTemplate jdbc;
    private final MinioClient minio;
    private final TransactionTemplate transaction;
    public FileUploadGuard(JdbcTemplate jdbc, MinioClient minio, PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.minio = minio;
        transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    /**
     * 独立提交清理意图，再在新事务中锁定记录并执行上传回调。
     * 回调成功后删除清理意图；失败时保留意图，供一小时后的后台扫描清理。
     * 对象存储不参与数据库回滚，因此通过清理任务补偿残留对象。
     */
    public <T> T upload(String bucket, String key, Supplier<T> action) {
        transaction.executeWithoutResult(status -> jdbc.update(
                "insert into file_upload_cleanup(object_key,bucket_name,cleanup_after) values (?,?,?)",
                key, bucket, java.sql.Timestamp.from(java.time.Instant.now().plusSeconds(3600))));
        return transaction.execute(status -> {
            var keys = jdbc.queryForList("select object_key from file_upload_cleanup where object_key=? for update", String.class, key);
            if (keys.isEmpty()) throw new IllegalStateException("Upload intent expired; retry upload");
            T result = action.get();
            jdbc.update("delete from file_upload_cleanup where object_key=?", key);
            return result;
        });
    }
    /**
     * 每轮最多处理 20 条到期清理记录，跳过其他事务已锁定的记录。
     * 仅删除没有文件元数据的对象；任一清理失败则结束本轮，保留记录等待下轮重试。
     */
    @Scheduled(fixedDelayString = "${zhixunyun.file.cleanup-delay-ms:60000}")
    public void cleanPending() {
        for (int i = 0; i < 20; i++) {
            try {
                Boolean processed = transaction.execute(status -> {
                    var rows = jdbc.queryForList("select object_key,bucket_name from file_upload_cleanup where cleanup_after <= CURRENT_TIMESTAMP order by cleanup_after limit 1 for update skip locked");
                    if (rows.isEmpty()) return false;
                    var row = rows.get(0);
                    String key = (String) row.get("object_key");
                    String bucket = (String) row.get("bucket_name");
                    Integer count = jdbc.queryForObject("select count(*) from file_object where object_key=? and bucket_name=?", Integer.class, key, bucket);
                    if (count != null && count == 0) {
                        try {
                            minio.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(key).build());
                        } catch (Exception ex) { throw new IllegalStateException("Object cleanup failed", ex); }
                    }
                    jdbc.update("delete from file_upload_cleanup where object_key=?", key);
                    return true;
                });
                if (!Boolean.TRUE.equals(processed)) break;
            } catch (Exception ex) {
                log.warn("File cleanup will retry on next scan", ex);
                break;
            }
        }
    }
}
