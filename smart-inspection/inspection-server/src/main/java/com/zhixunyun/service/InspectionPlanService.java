package com.zhixunyun.service;

import com.zhixunyun.dto.InspectionPlanPageQueryDTO;
import com.zhixunyun.dto.InspectionPlanSaveDTO;
import com.zhixunyun.dto.InspectionPlanStatusDTO;
import com.zhixunyun.result.PageResult;
import com.zhixunyun.vo.InspectionPlanDetailVO;
import com.zhixunyun.vo.InspectionPlanPageVO;
import jakarta.validation.Valid;

/**
 * 维护巡检计划及周期、设备和项目配置；配置变更不修改已生成任务的快照。
 */
public interface InspectionPlanService {
    /**
     * 创建计划及关联配置，核对负责人、设备、项目和周期，并检查设备执行时间冲突。
     * @return 新建巡检计划 ID
     */
    Long create(@Valid InspectionPlanSaveDTO dto);

    /**
     * 分页查询巡检计划
     */
    PageResult<InspectionPlanPageVO> pageQuery(InspectionPlanPageQueryDTO dto);

    /**
     * 查询巡检计划详情
     */
    InspectionPlanDetailVO getById(Long inspectionPlanId);

    /**
     * 替换计划及关联配置；启用计划重新检查时间冲突并计算下次生成时间。
     * 停用计划保持无待生成时间，不修改已有任务快照。
     */
    void update(Long inspectionPlanId, InspectionPlanSaveDTO dto);

    /**
     * 停用时清除下次生成时间；启用时重新校验关联配置和执行时间冲突。
     */
    void changeStatus(Long inspectionPlanId, InspectionPlanStatusDTO dto);

    /**
     * 删除从未生成任务的巡检计划
     */
    void delete(Long inspectionPlanId);
}
