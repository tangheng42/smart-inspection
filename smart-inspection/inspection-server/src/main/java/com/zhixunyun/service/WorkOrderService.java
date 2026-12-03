package com.zhixunyun.service;

import java.util.List;

import com.zhixunyun.dto.WorkOrderAssignRequest;
import com.zhixunyun.dto.WorkOrderQueryDTO;
import com.zhixunyun.dto.WorkOrderResultSubmitRequest;
import com.zhixunyun.dto.WorkOrderVerifyRequest;
import com.zhixunyun.result.PageResult;
import com.zhixunyun.vo.WorkOrderDetailVO;
import com.zhixunyun.vo.WorkOrderOperationVO;
import com.zhixunyun.vo.WorkOrderVO;

/**
 * 维修工单查询和状态流转契约。操作依赖当前登录身份，角色访问权限还由接口层控制。
 * 状态或版本已变化时拒绝操作，调用方应重新查询工单后再决定下一步。
 */
public interface WorkOrderService {
    /**
     * 分页查询工单；维修员的负责人筛选条件会被当前登录身份覆盖。
     */
    PageResult<WorkOrderVO> pageQuery(WorkOrderQueryDTO dto);
    /**
     * 查询工单详情及附件；维修员仅能读取分配给自己的工单。
     */
    WorkOrderDetailVO getById(Long workOrderId);
    /**
     * 查询工单操作轨迹；沿用详情查询的维修员归属限制。
     */
    List<WorkOrderOperationVO> listOperations(Long workOrderId);

    /**
     * 派发待分配或待接单工单；维修员须启用且角色有效，截止时间须在未来。
     * 操作记录与站内通知同事务保存，实时消息在提交后发送。
     */
    void assign(Long workOrderId, WorkOrderAssignRequest request);
    /**
     * 仅被指派的维修员可接收待接单工单，工单、故障和设备状态同步更新。
     */
    void accept(Long workOrderId);
    /**
     * 仅被指派的维修员可提交处理中的工单，方案和结果说明不能为空，附件须为本人上传。
     * 成功后转为待验收，维修结果、附件关系和操作轨迹一同保存。
     */
    void submitResult(Long workOrderId, WorkOrderResultSubmitRequest request);
    /**
     * 验收待验收工单，验收意见不能为空。
     * 通过时关闭故障，设备无其他活动工单才恢复正常；不通过时转为拒绝状态。
     */
    void verify(Long workOrderId, WorkOrderVerifyRequest request);
    /**
     * 仅原维修员可将验收拒绝的工单转回处理中，保留返工操作轨迹。
     */
    void rework(Long workOrderId, String remark);
    /**
     * 仅管理员可重开已取消工单；原因不能为空，成功后回到待分配状态。
     */
    void reopen(Long workOrderId, String reason);
    /**
     * 仅允许取消待分配或待接单工单，取消原因不能为空；已开展维修的工单拒绝取消。
     */
    void cancel(Long workOrderId, String reason);
}
