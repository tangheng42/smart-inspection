package com.zhixunyun.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhixunyun.event.NotificationEvent;
import com.zhixunyun.properties.NotificationRabbitProperties;
import com.zhixunyun.service.NotificationEventPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import jakarta.annotation.PostConstruct;
import java.util.concurrent.TimeUnit;

/**
 * 将通知事件与业务事务共同持久化到发件箱，提交后由定时任务发送并重试。
 * 发送确认与删除记录之间可能中断，消息可能重复投递，消费者需按事件 ID 去重。
 */
@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "zhixunyun.rabbitmq", name = "enabled", havingValue = "true")
public class RabbitNotificationEventPublisher implements NotificationEventPublisher {
    private final RabbitTemplate rabbitTemplate;
    private final NotificationRabbitProperties properties;
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    @PostConstruct
    public void configureConfirms() {
        if (!(rabbitTemplate.getConnectionFactory() instanceof CachingConnectionFactory factory)) {
            throw new IllegalStateException("Notification outbox requires publisher confirms");
        }
        factory.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);
        factory.setPublisherReturns(true);
        rabbitTemplate.setMandatory(true);
    }

    @Override
    @Transactional
    public void publishAfterCommit(NotificationEvent event) {
        try {
            jdbc.update("insert into notification_outbox(event_id, payload) values (?, ?)",
                    event.eventId(), objectMapper.writeValueAsString(event));
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new IllegalStateException("Cannot serialize notification", ex);
        }
    }

    /**
     * 每轮锁定最多 20 条到期事件，跳过其他事务持有的行锁。
     * 消息被确认且未退回后删除记录；失败保留记录并推迟 30 秒重试。
     */
    @Scheduled(fixedDelayString = "${zhixunyun.rabbitmq.retry-delay-ms:5000}")
    @Transactional
    public void retryPending() {
        var rows = jdbc.queryForList("select event_id, payload from notification_outbox "
                + "where next_attempt_at <= CURRENT_TIMESTAMP order by next_attempt_at limit 20 for update skip locked");
        for (var row : rows) {
            String id = (String) row.get("event_id");
            try {
                var event = objectMapper.readValue((String) row.get("payload"), NotificationEvent.class);
                var correlation = new CorrelationData(id);
                rabbitTemplate.convertAndSend(properties.getExchange(), properties.getRoutingKey(), event, correlation);
                var confirm = correlation.getFuture().get(5, TimeUnit.SECONDS);
                if (!confirm.isAck() || correlation.getReturned() != null) {
                    throw new IllegalStateException("Notification was not routed and confirmed");
                }
                jdbc.update("delete from notification_outbox where event_id = ?", id);
            } catch (Exception ex) {
                if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
                jdbc.update("update notification_outbox set attempts = attempts + 1, "
                        + "next_attempt_at = ? where event_id = ?", java.sql.Timestamp.from(java.time.Instant.now().plusSeconds(30)), id);
                log.warn("Notification pending retry, eventId={}", id, ex);
            }
        }
    }
}
