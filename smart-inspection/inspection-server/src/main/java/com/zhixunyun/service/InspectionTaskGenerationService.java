package com.zhixunyun.service;

import java.time.LocalDateTime;

/**
 * 按巡检计划生成任务及快照，并维护尚未执行任务的逾期状态。
 */
public interface InspectionTaskGenerationService {
    /**
     * 处理计划当前到期的一次生成时间，在同一事务中保存任务快照并推进下次生成时间。
     * 同计划同日期已有任务时跳过创建，仍推进生成时间；单次调用不补齐所有历史周期。
     * @param planId 巡检计划 ID
     * @param now 按业务时区 Asia/Shanghai 表达的当前时间
     * @return true 表示已处理到期生成时间；计划不存在、停用或尚未到期时为 false
     */
    boolean generateOnePlan(Long planId, LocalDateTime now);

    /**
     * 将截止时间已过且仍待执行的任务标为逾期，不变更执行中的任务。
     * @param now 按业务时区 Asia/Shanghai 表达的当前时间
     * @return 本次更新的任务数量
     */
    int markOverdue(LocalDateTime now);
}
