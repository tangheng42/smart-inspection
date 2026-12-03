package com.zhixunyun.service;

import com.zhixunyun.context.BaseContext;
import com.zhixunyun.enumeration.ErrorCode;
import com.zhixunyun.exception.BusinessException;
import io.minio.MinioClient;
import io.minio.GetObjectArgs;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 按文件归属及关联业务权限读取私有图片，禁止仅凭对象地址绕过授权。
 */
@Service
@RequiredArgsConstructor
public class FileAccessService {
    private final JdbcTemplate jdbc;
    private final MinioClient minio;
    /**
     * 读取已登记地址对应的文件内容。管理员、上传者或满足关联业务权限的用户可访问。
     * 地址不存在、登录上下文缺失或无权访问时统一拒绝；存储读取失败转换为业务异常。
     */
    public byte[] read(String url) {
        Long userId = BaseContext.getCurrentId();
        String role = BaseContext.getCurrentRole();
        if (userId == null || role == null) throw new BusinessException(ErrorCode.FORBIDDEN);
        var rows = jdbc.queryForList("select id,bucket_name,object_key,uploader_id from file_object where url=?", url);
        if (rows.size() != 1) throw new BusinessException(ErrorCode.FORBIDDEN);
        var file = rows.get(0);
        boolean allowed = "ADMIN".equals(role) || userId.longValue() == ((Number) file.get("uploader_id")).longValue();
        if (!allowed) {
            for (var attachment : jdbc.queryForList("select biz_type,biz_id from biz_attachment where file_id=?", file.get("id"))) {
                String type = (String) attachment.get("biz_type");
                Object id = attachment.get("biz_id");
                Integer count = 0;
                if ("INSPECTION".equals(type) && "INSPECTOR".equals(role)) {
                    count = jdbc.queryForObject("select count(*) from inspection_record where id=? and inspector_id=?", Integer.class, id, userId);
                } else if ("FAULT".equals(type) && "INSPECTOR".equals(role)) {
                    count = jdbc.queryForObject("select count(*) from fault_record where id=? and reporter_id=?", Integer.class, id, userId);
                } else if ("FAULT".equals(type) && "MAINTAINER".equals(role)) {
                    count = jdbc.queryForObject("select count(*) from work_order where fault_record_id=? and maintainer_id=?", Integer.class, id, userId);
                } else if ("REPAIR".equals(type) && "MAINTAINER".equals(role)) {
                    count = jdbc.queryForObject("select count(*) from work_order where id=? and maintainer_id=?", Integer.class, id, userId);
                }
                if (count != null && count > 0) { allowed = true; break; }
            }
        }
        if (!allowed) throw new BusinessException(ErrorCode.FORBIDDEN);
        try (var stream = minio.getObject(GetObjectArgs.builder()
                .bucket((String) file.get("bucket_name")).object((String) file.get("object_key")).build())) {
            return stream.readAllBytes();
        } catch (Exception ex) { throw new BusinessException(ErrorCode.FILE_STORAGE_ERROR); }
    }
}
