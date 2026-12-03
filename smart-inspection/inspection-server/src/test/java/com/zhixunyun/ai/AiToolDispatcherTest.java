package com.zhixunyun.ai;

import com.fasterxml.jackson.databind.*;
import com.zhixunyun.dto.*;
import com.zhixunyun.service.*;
import com.zhixunyun.result.PageResult;
import com.zhixunyun.vo.*;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AiToolDispatcherTest {
    ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    WorkOrderService orders = mock(WorkOrderService.class);
    FaultRecordService faults = mock(FaultRecordService.class);
    InspectionTaskService tasks = mock(InspectionTaskService.class);
    StatisticsService stats = mock(StatisticsService.class);
    ValidatorFactory factory;
    AiToolDispatcher dispatcher;
    @BeforeEach void setup() {
        factory = Validation.buildDefaultValidatorFactory();
        dispatcher = new AiToolDispatcher(json, factory.getValidator(), orders, faults, tasks, stats);
    }
    @AfterEach void cleanup() { factory.close(); }
    @ParameterizedTest
    @ValueSource(strings = {"{\"maintainerId\":2}", "{\"userId\":2}", "{\"url\":\"http://example.org\"}",
            "{\"pageSize\":21}", "{\"pageSize\":null}", "{\"pageSize\":\"10\"}",
            "{\"status\":0}", "{\"status\":\"NO_SUCH_STATUS\"}", "{\"equipmentId\":0}",
            "{\"createdFrom\":\"2026-01-01\"}", "{\"createdFrom\":\"2026-01-01\",\"createdTo\":\"2026-03-01\"}",
            "{\"createdFrom\":\"2026-02-01\",\"createdTo\":\"2026-01-01\"}"})
    void rejectsUnsupportedIdentityAndInvalidParameters(String body) throws Exception {
        assertThatThrownBy(() -> dispatcher.prepare(AiTool.list_work_orders, json.readTree(body)))
                .isInstanceOf(AiGatewayException.class);
        verifyNoInteractions(orders);
    }
    @Test void queryDtoDoesNotContainCallerSuppliedOwner() throws Exception {
        var prepared = dispatcher.prepare(AiTool.list_work_orders, json.readTree("{\"pageSize\":20}"));
        assertThat(((WorkOrderQueryDTO) prepared.arguments()).getMaintainerId()).isNull();
        assertThat(prepared.reservedRecords()).isEqualTo(20);
    }
    @Test void strictIdsAndDashboardArguments() throws Exception {
        for (String body : List.of("{}", "{\"workOrderId\":1.5}", "{\"workOrderId\":\"1\"}")) {
            assertThatThrownBy(() -> dispatcher.prepare(AiTool.get_work_order_detail, json.readTree(body)))
                    .isInstanceOf(AiGatewayException.class);
        }
        assertThatThrownBy(() -> dispatcher.prepare(AiTool.get_dashboard_overview, json.readTree("{\"role\":\"ADMIN\"}")))
                .isInstanceOf(AiGatewayException.class);
    }
    @Test void projectsOutNamesAndAttachmentUrlsAndRechecksOwnership() throws Exception {
        var detail = new WorkOrderDetailVO(); detail.setId(9L); detail.setMaintainerName("private name");
        detail.setFaultImageUrls(List.of("private-url")); detail.setFaultDescription("reported fault");
        when(orders.getById(9L)).thenReturn(detail);
        var result = dispatcher.execute(dispatcher.prepare(AiTool.get_work_order_detail, json.readTree("{\"workOrderId\":9}")));
        assertThat(result.data().has("maintainerName")).isFalse();
        assertThat(result.data().has("faultImageUrls")).isFalse();
        assertThat(result.data().get("faultDescription").asText()).isEqualTo("reported fault");
        assertThat(result.sources().get(0).sourceId()).isEqualTo("workOrder:9");
        dispatcher.recheckResources(result);
        verify(orders, times(2)).getById(9L);
    }
    @Test void paginationRetainsTotalAndIncompleteCoverage() throws Exception {
        WorkOrderVO row = new WorkOrderVO(); row.setId(9L);
        when(orders.pageQuery(any())).thenReturn(new PageResult<>(1, 10, 25L, List.of(row)));
        var result = dispatcher.execute(dispatcher.prepare(AiTool.list_work_orders, json.readTree("{}")));
        assertThat(result.pagination()).containsEntry("total", 25L).containsEntry("hasMore", true);
        assertThat(result.truncated()).isTrue();
    }
    @Test void allEightToolsDispatchOnlyToReadMethods() throws Exception {
        when(orders.pageQuery(any())).thenReturn(new PageResult<>(1,10,0L,List.of()));
        when(faults.pageQuery(any())).thenReturn(new PageResult<>(1,10,0L,List.of()));
        when(tasks.pageQuery(any())).thenReturn(new PageResult<>(1,10,0L,List.of()));
        when(orders.getById(1L)).thenReturn(new WorkOrderDetailVO());
        when(faults.getById(1L)).thenReturn(new FaultRecordDetailVO());
        when(tasks.getById(1L)).thenReturn(new InspectionTaskDetailVO());
        when(orders.listOperations(1L)).thenReturn(List.of());
        when(stats.getDashboard()).thenReturn(new DashboardStatisticsVO());
        for (AiTool tool : AiTool.values()) {
            String body = switch(tool) {
                case get_work_order_detail, list_work_order_operations -> "{\"workOrderId\":1}";
                case get_fault_record_detail -> "{\"faultRecordId\":1}";
                case get_inspection_task_detail -> "{\"inspectionTaskId\":1}";
                default -> "{}";
            };
            assertThat(dispatcher.execute(dispatcher.prepare(tool,json.readTree(body)))).isNotNull();
        }
        verify(orders).pageQuery(any()); verify(orders).getById(1L); verify(orders).listOperations(1L);
        verify(faults).pageQuery(any()); verify(faults).getById(1L);
        verify(tasks).pageQuery(any()); verify(tasks).getById(1L); verify(stats).getDashboard();
        verifyNoMoreInteractions(orders,faults,tasks,stats);
    }
    @Test void roleMatrixAndWriteToolsAreClosed() {
        assertThat(AiTool.forRole("ADMIN")).hasSize(8);
        assertThat(AiTool.forRole("INSPECTOR")).hasSize(5).doesNotContain("get_work_order_detail");
        assertThat(AiTool.forRole("MAINTAINER")).hasSize(6).doesNotContain("list_inspection_tasks");
        assertThatThrownBy(() -> AiTool.parse("assign_work_order")).isInstanceOf(AiGatewayException.class);
    }
}
