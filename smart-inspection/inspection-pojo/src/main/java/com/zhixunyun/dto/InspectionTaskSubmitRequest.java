package com.zhixunyun.dto;

import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;

@Data
public class InspectionTaskSubmitRequest {


    /**
     * 必须覆盖任务快照中的全部设备和项目，不可重复、遗漏或夹带其他任务的设备。
     */
    @NotEmpty(message = "巡检结果不能为空")
    @Valid
    private List<EquipmentInspectionResultDTO> equipmentResults;


}
