package com.zhixunyun.service;

import com.zhixunyun.event.NotificationEvent;

/**
 * 安排业务通知在事务提交后对外发布；具体通道由配置选择直接推送或消息队列。
 */
public interface NotificationEventPublisher {
    /**
     * 安排通知发布，不保证调用返回时客户端已收到。
     * MQ 实现先持久化发件箱并异步重试；直接推送实现有事务时等待提交，无事务时立即发送。
     */
    void publishAfterCommit(NotificationEvent event);
}
