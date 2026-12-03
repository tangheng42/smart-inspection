package com.zhixunyun.service;

import com.zhixunyun.dto.InspectionTaskPageQueryDTO;
import com.zhixunyun.dto.InspectionTaskSubmitRequest;
import com.zhixunyun.dto.InspectionTaskTodayQueryDTO;
import com.zhixunyun.result.PageResult;
import com.zhixunyun.vo.InspectionTaskDetailVO;
import com.zhixunyun.vo.InspectionTaskPageVO;
import com.zhixunyun.vo.InspectionSubmitDataVO;

/**
 * 提供巡检任务查询、开始、取消及结果提交；任务执行以生成时的设备和项目快照为准。
 */
public interface InspectionTaskService {

    /**
     * 分页查询巡检任务
     */
    PageResult<InspectionTaskPageVO> pageQuery(InspectionTaskPageQueryDTO dto);

    /**
     * 分页查询今日巡检任务
     */
    PageResult<InspectionTaskPageVO> pageToday(InspectionTaskTodayQueryDTO dto);

    /**
     * 查询巡检任务详情
     */
    InspectionTaskDetailVO getById(Long inspectionTaskId);

    /**
     * 仅任务负责人可开始 PENDING 任务；重复开始或并发状态变化时拒绝操作。
     */
    void start(Long inspectionTaskId);

    /** 取消尚未开始的巡检任务。 */
    void cancel(Long inspectionTaskId, String reason);

    /**
     * 由任务负责人提交 IN_PROGRESS 任务的全部设备和巡检项目结果。
     * 设备与项目必须完整匹配快照，异常结果须提供故障信息，附件须属于当前用户。
     * 任务完成、巡检记录、故障和维修工单在同一事务内保存；重复提交报状态冲突。
     * @return 本次提交生成的业务结果
     */
    InspectionSubmitDataVO submit(Long inspectionTaskId, InspectionTaskSubmitRequest request);
}
