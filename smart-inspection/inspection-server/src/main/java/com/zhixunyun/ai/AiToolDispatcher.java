package com.zhixunyun.ai;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.zhixunyun.dto.*;
import com.zhixunyun.result.PageResult;
import com.zhixunyun.service.*;
import jakarta.validation.Validator;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** 校验工具参数并转换为现有 DTO，业务查询由原有服务执行。 */
public class AiToolDispatcher {
    public record Prepared(AiTool tool, Object arguments, int reservedRecords) { }
    public record Source(String sourceId, String businessType, long businessId) { }
    public record Payload(JsonNode data, Map<String, Object> pagination,
                          List<Source> sources, boolean truncated) { }
    private final ObjectMapper json;
    private final Validator validator;
    private final WorkOrderService orders;
    private final FaultRecordService faults;
    private final InspectionTaskService tasks;
    private final StatisticsService statistics;
    private static final String ORDER = "id workOrderNo faultRecordId equipmentId equipmentCode equipmentName priority status dueAt createdAt areaName faultType faultDescription assignedAt acceptedAt solution resultDescription submittedAt verificationPassed verificationRemark verifiedAt completedAt cancelledAt cancelReason updatedAt";
    private static final String FAULT = "id faultNo equipmentId equipmentCode equipmentName faultType faultLevel status reportedAt workOrderId workOrderNo inspectionTaskId inspectionTaskNo inspectionRecordId areaName description resolvedAt closedAt";
    private static final String TASK = "id taskNo planId planName taskDate deadlineAt status equipmentCount completedEquipmentCount startedAt completedAt cancelReason createdAt";
    private static final String OPERATION = "id workOrderId operationType fromStatus toStatus remark operatedAt";
    private static final String DASHBOARD = "equipmentTotalCount todayPendingInspectionCount todayCompletedInspectionCount abnormalEquipmentCount pendingWorkOrderCount urgentWorkOrderCount workOrderCompletionRate";

    public AiToolDispatcher(ObjectMapper json, Validator validator, WorkOrderService orders,
                            FaultRecordService faults, InspectionTaskService tasks, StatisticsService statistics) {
        this.json = json.copy().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS);
        this.validator = validator; this.orders = orders; this.faults = faults;
        this.tasks = tasks; this.statistics = statistics;
    }
    public Prepared prepare(AiTool tool, JsonNode arguments) {
        if (arguments == null || !arguments.isObject()) throw AiGatewayException.invalid();
        String fields = switch (tool) {
            case list_work_orders -> "workOrderNo equipmentId status priority createdFrom createdTo pageNum pageSize";
            case list_fault_records -> "faultNo equipmentId faultLevel status reportedFrom reportedTo pageNum pageSize";
            case list_inspection_tasks -> "taskNo status taskDateFrom taskDateTo pageNum pageSize";
            case get_work_order_detail, list_work_order_operations -> "workOrderId";
            case get_fault_record_detail -> "faultRecordId";
            case get_inspection_task_detail -> "inspectionTaskId";
            case get_dashboard_overview -> "";
        };
        Set<String> allowed = fields.isEmpty() ? Set.of() : Set.of(fields.split(" "));
        arguments.fields().forEachRemaining(entry -> {
            String key = entry.getKey(); JsonNode value = entry.getValue();
            if (!allowed.contains(key) || value.isNull()) throw AiGatewayException.invalid();
            if (key.endsWith("Id") || key.equals("pageNum") || key.equals("pageSize")) {
                if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < 1) throw AiGatewayException.invalid();
            } else if (!value.isTextual() || value.textValue().isBlank() || value.textValue().length() > 40) {
                throw AiGatewayException.invalid();
            }
        });
        if (arguments.path("pageNum").asLong(1) > 10000 || arguments.path("pageSize").asLong(10) > 20) {
            throw AiGatewayException.invalid();
        }
        return switch (tool) {
            case list_work_orders -> {
                WorkOrderQueryDTO dto = convert(arguments, WorkOrderQueryDTO.class);
                range(dto.getCreatedFrom(), dto.getCreatedTo());
                yield new Prepared(tool, dto, dto.getPageSize());
            }
            case list_fault_records -> {
                FaultRecordQueryDTO dto = convert(arguments, FaultRecordQueryDTO.class);
                range(dto.getReportedFrom(), dto.getReportedTo());
                yield new Prepared(tool, dto, dto.getPageSize());
            }
            case list_inspection_tasks -> {
                InspectionTaskPageQueryDTO dto = convert(arguments, InspectionTaskPageQueryDTO.class);
                range(dto.getTaskDateFrom(), dto.getTaskDateTo());
                yield new Prepared(tool, dto, dto.getPageSize());
            }
            case get_work_order_detail, list_work_order_operations -> new Prepared(tool, id(arguments, "workOrderId"), 0);
            case get_fault_record_detail -> new Prepared(tool, id(arguments, "faultRecordId"), 0);
            case get_inspection_task_detail -> new Prepared(tool, id(arguments, "inspectionTaskId"), 0);
            case get_dashboard_overview -> new Prepared(tool, null, 0);
        };
    }
    public Payload execute(Prepared request) {
        return switch (request.tool()) {
            case list_work_orders -> page(orders.pageQuery((WorkOrderQueryDTO) request.arguments()), ORDER, "workOrder");
            case get_work_order_detail -> detail(orders.getById((Long) request.arguments()), ORDER, "workOrder", (Long) request.arguments());
            case list_work_order_operations -> operations((Long) request.arguments());
            case list_fault_records -> page(faults.pageQuery((FaultRecordQueryDTO) request.arguments()), FAULT, "faultRecord");
            case get_fault_record_detail -> detail(faults.getById((Long) request.arguments()), FAULT, "faultRecord", (Long) request.arguments());
            case list_inspection_tasks -> page(tasks.pageQuery((InspectionTaskPageQueryDTO) request.arguments()), TASK, "inspectionTask");
            case get_inspection_task_detail -> taskDetail((Long) request.arguments());
            case get_dashboard_overview -> new Payload(project(json.valueToTree(statistics.getDashboard()), DASHBOARD), Map.of(), List.of(), false);
        };
    }
    /** 读取后重新检查返回资源的访问权限，包括列表中的各条记录。 */
    public void recheckResources(Payload payload) {
        for (Source source : payload.sources()) {
            switch (source.businessType()) {
                case "workOrder" -> orders.getById(source.businessId());
                case "faultRecord" -> faults.getById(source.businessId());
                case "inspectionTask" -> tasks.getById(source.businessId());
                default -> throw new IllegalStateException("Unknown source type");
            }
        }
    }
    private Payload page(PageResult<?> page, String fields, String type) {
        ArrayNode records = json.createArrayNode();
        List<Source> sources = new ArrayList<>();
        for (Object row : page.getRecords().stream().limit(20).toList()) {
            JsonNode node = json.valueToTree(row);
            records.add(project(node, fields));
            sources.add(source(type, node.path("id").longValue()));
        }
        long offset = (long) (page.getPageNum() - 1) * page.getPageSize();
        boolean hasMore = offset + records.size() < page.getTotal();
        return new Payload(records, Map.of("pageNum", page.getPageNum(), "pageSize", page.getPageSize(),
                "total", page.getTotal(), "hasMore", hasMore), sources,
                hasMore || page.getRecords().size() > records.size());
    }
    private Payload detail(Object data, String fields, String type, long id) {
        return new Payload(project(json.valueToTree(data), fields), Map.of(), List.of(source(type, id)), false);
    }
    private Payload operations(long id) {
        var all = orders.listOperations(id);
        ArrayNode rows = json.createArrayNode();
        all.stream().limit(50).forEach(item -> rows.add(project(json.valueToTree(item), OPERATION)));
        return new Payload(rows, Map.of("total", all.size(), "returned", rows.size()),
                List.of(source("workOrder", id)), all.size() > rows.size());
    }
    private Payload taskDetail(long id) {
        JsonNode raw = json.valueToTree(tasks.getById(id));
        ObjectNode result = project(raw, TASK);
        ArrayNode equipment = json.createArrayNode();
        boolean truncated = false;
        for (JsonNode row : raw.path("equipment")) {
            if (equipment.size() >= 20) { truncated = true; break; }
            ObjectNode safe = project(row, "equipmentId equipmentCode equipmentName areaName status");
            ArrayNode items = json.createArrayNode();
            for (JsonNode item : row.path("inspectionItems")) {
                if (items.size() >= 20) { truncated = true; break; }
                items.add(project(item, "inspectionItemId itemCode itemName checkMethod standardDescription resultType unit minValue maxValue required"));
            }
            safe.set("inspectionItems", items); equipment.add(safe);
        }
        result.set("equipment", equipment);
        return new Payload(result, Map.of(), List.of(source("inspectionTask", id)), truncated);
    }
    private ObjectNode project(JsonNode node, String fields) {
        ObjectNode result = json.createObjectNode();
        for (String key : fields.split(" ")) {
            if (node.has(key)) result.set(key, node.get(key));
        }
        return result;
    }
    private Source source(String type, long id) { return new Source(type + ":" + id, type, id); }
    private long id(JsonNode arguments, String field) {
        if (!arguments.has(field)) throw AiGatewayException.invalid();
        return arguments.get(field).longValue();
    }
    private <T> T convert(JsonNode value, Class<T> type) {
        try {
            T result = json.treeToValue(value, type);
            if (!validator.validate(result).isEmpty()) throw AiGatewayException.invalid();
            return result;
        } catch (Exception ex) { throw AiGatewayException.invalid(); }
    }
    private void range(LocalDate from, LocalDate to) {
        if (from == null && to == null) return;
        if (from == null || to == null || to.isBefore(from) || ChronoUnit.DAYS.between(from, to) > 30) {
            throw AiGatewayException.invalid();
        }
    }
}
