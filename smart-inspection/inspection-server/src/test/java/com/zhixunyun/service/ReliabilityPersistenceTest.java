package com.zhixunyun.service;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhixunyun.event.NotificationEvent;
import com.zhixunyun.properties.NotificationRabbitProperties;
import com.zhixunyun.service.impl.RabbitNotificationEventPublisher;
import io.minio.MinioClient;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ReliabilityPersistenceTest {
    JdbcTemplate jdbc;
    DataSourceTransactionManager manager;
    MinioClient minio = mock(MinioClient.class);
    RabbitTemplate rabbit = mock(RabbitTemplate.class);
    RabbitNotificationEventPublisher publisher;
    @BeforeEach void setup() {
        var ds = new JdbcDataSource(); ds.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(ds); manager = new DataSourceTransactionManager(ds);
        jdbc.execute("create table file_upload_cleanup(object_key varchar(255) primary key,bucket_name varchar(128),cleanup_after timestamp)");
        jdbc.execute("create table file_object(id bigint auto_increment primary key,object_key varchar(255),bucket_name varchar(128),url varchar(512),uploader_id bigint)");
        jdbc.execute("create table biz_attachment(file_id bigint,biz_type varchar(32),biz_id bigint)");
        jdbc.execute("create table notification_outbox(event_id varchar(64) primary key,payload text,attempts int default 0,next_attempt_at timestamp default current_timestamp)");
        var props = new NotificationRabbitProperties(); props.setExchange("events"); props.setRoutingKey("notifications");
        publisher = new RabbitNotificationEventPublisher(rabbit,props,jdbc,new ObjectMapper().findAndRegisterModules());
    }
    NotificationEvent event() { return new NotificationEvent("event-1",1L,"TEST","test","content",null,null,null); }
    int count(String table) { return jdbc.queryForObject("select count(*) from " + table,Integer.class); }
    @Test void businessRollbackAlsoRollsBackOutbox() {
        new TransactionTemplate(manager).executeWithoutResult(status -> { publisher.publishAfterCommit(event()); status.setRollbackOnly(); });
        assertThat(count("notification_outbox")).isZero(); verifyNoInteractions(rabbit);
    }
    @Test void failedPublishPersistsUntilConfirmedRetry() {
        publisher.publishAfterCommit(event());
        doThrow(new IllegalStateException("offline")).when(rabbit).convertAndSend(anyString(),anyString(),any(Object.class),any(CorrelationData.class));
        new TransactionTemplate(manager).executeWithoutResult(status -> publisher.retryPending());
        assertThat(count("notification_outbox")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select attempts from notification_outbox",Integer.class)).isEqualTo(1);
        reset(rabbit);
        doAnswer(inv -> { inv.<CorrelationData>getArgument(3).getFuture().complete(new CorrelationData.Confirm(true,null)); return null; })
            .when(rabbit).convertAndSend(anyString(),anyString(),any(Object.class),any(CorrelationData.class));
        jdbc.update("update notification_outbox set next_attempt_at = TIMESTAMP '2000-01-01 00:00:00'");
        new TransactionTemplate(manager).executeWithoutResult(status -> publisher.retryPending());
        assertThat(count("notification_outbox")).isZero();
    }
    @Test void failedUploadRollsBackMetadataButKeepsCleanupIntent() throws Exception {
        var guard = new FileUploadGuard(jdbc,minio,manager);
        assertThatThrownBy(() -> guard.upload("bucket","key", () -> {
            jdbc.update("insert into file_object(object_key,bucket_name) values ('key','bucket')");
            throw new IllegalStateException("db failed");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(count("file_object")).isZero(); assertThat(count("file_upload_cleanup")).isEqualTo(1);
        jdbc.update("update file_upload_cleanup set cleanup_after = TIMESTAMP '2000-01-01 00:00:00'");
        guard.cleanPending(); verify(minio).removeObject(any()); assertThat(count("file_upload_cleanup")).isZero();
    }
    @Test void successfulUploadCommitsMetadataAndRemovesIntent() {
        new FileUploadGuard(jdbc,minio,manager).upload("bucket","key", () -> jdbc.update("insert into file_object(object_key,bucket_name) values ('key','bucket')"));
        assertThat(count("file_object")).isEqualTo(1); assertThat(count("file_upload_cleanup")).isZero();
    }
    @Test void cleanupNeverDeletesPersistedFile() {
        jdbc.update("insert into file_object(object_key,bucket_name) values ('key','bucket')");
        jdbc.update("insert into file_upload_cleanup values ('key','bucket',TIMESTAMP '2000-01-01 00:00:00')");
        new FileUploadGuard(jdbc,minio,manager).cleanPending();
        verifyNoInteractions(minio); assertThat(count("file_upload_cleanup")).isZero();
    }
    @Test void failedCleanupRemainsRetryable() throws Exception {
        jdbc.update("insert into file_upload_cleanup values ('key','bucket',TIMESTAMP '2000-01-01 00:00:00')");
        doThrow(new IllegalStateException("offline")).when(minio).removeObject(any());
        new FileUploadGuard(jdbc,minio,manager).cleanPending(); assertThat(count("file_upload_cleanup")).isEqualTo(1);
    }
    @Test void unrelatedUserCannotReadPrivateFile() {
        jdbc.update("insert into file_object(object_key,bucket_name,url,uploader_id) values ('key','bucket','url',1)");
        com.zhixunyun.context.BaseContext.setCurrentId(2L); com.zhixunyun.context.BaseContext.setCurrentRole("INSPECTOR");
        try { assertThatThrownBy(() -> new FileAccessService(jdbc,minio).read("url")).isInstanceOf(com.zhixunyun.exception.BusinessException.class); verifyNoInteractions(minio); }
        finally { com.zhixunyun.context.BaseContext.remove(); }
    }
}
