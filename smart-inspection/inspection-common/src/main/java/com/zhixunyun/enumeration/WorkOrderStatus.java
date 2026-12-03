package com.zhixunyun.enumeration;

/**
 * 维修工单状态。正常流程为待分配、待接单、处理中、待验收、已完成。
 * 验收拒绝后可返工回到处理中；取消仅用于未接单工单，管理员重开后回到待分配。
 */
public enum WorkOrderStatus {
    PENDING_ASSIGNMENT,// 待分配
    PENDING_ACCEPTANCE,// 已指派维修员，等待接单
    PROCESSING,// 处理中
    PENDING_VERIFICATION,// 已提交维修结果，等待验收
    COMPLETED,// 已完成
    REJECTED,// 验收未通过，允许原维修员返工
    CANCELLED// 已取消
}
