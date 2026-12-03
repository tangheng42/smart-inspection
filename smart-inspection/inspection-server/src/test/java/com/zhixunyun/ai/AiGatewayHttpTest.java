package com.zhixunyun.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhixunyun.context.BaseContext;
import com.zhixunyun.entity.User;
import com.zhixunyun.enumeration.ErrorCode;
import com.zhixunyun.handler.GlobalExceptionHandler;
import com.zhixunyun.interceptor.*;
import com.zhixunyun.mapper.UserMapper;
import com.zhixunyun.properties.JwtProperties;
import com.zhixunyun.service.*;
import com.zhixunyun.utils.JwtUtil;
import com.zhixunyun.vo.WorkOrderDetailVO;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AiGatewayHttpTest {
    ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    AiRunStore store = mock(AiRunStore.class);
    UserMapper users = mock(UserMapper.class);
    WorkOrderService orders = mock(WorkOrderService.class);
    AiGatewayProperties properties = new AiGatewayProperties();
    ValidatorFactory factory;
    MockMvc mvc;
    User user;
    final String id = "01234567-1234-1234-1234-012345678901";
    final String grant = "a".repeat(43);
    @BeforeEach void setup() {
        factory = Validation.buildDefaultValidatorFactory();
        properties.setServiceKey("s".repeat(32));
        user = new User(); user.setId(2L); user.setRoleCode("MAINTAINER"); user.setEnabled(1); user.setTokenVersion(1L);
        when(users.getById(2L)).thenReturn(user);
        when(store.consume(eq(id),eq(AiRunService.hash(grant)),anyString(),anyInt())).thenAnswer(inv ->
                new AiRun(id,AiRunService.hash(grant),2L,"MAINTAINER",1L,System.currentTimeMillis()+60000,5,40,AiTool.forRole("MAINTAINER")));
        var service = new AiRunService(store,users,properties,Clock.systemUTC());
        var dispatcher = new AiToolDispatcher(json,factory.getValidator(),orders,mock(FaultRecordService.class),
                mock(InspectionTaskService.class),mock(StatisticsService.class));
        mvc = MockMvcBuilders.standaloneSetup(new AiToolGatewayController(service,dispatcher,json))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }
    @AfterEach void cleanup() { BaseContext.remove(); factory.close(); }
    org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder tool(String name, String body) {
        return post("/internal/ai-tools/"+name).contentType("application/json").content(body)
                .header("X-AI-Service-Key","s".repeat(32)).header("X-AI-Run-Id",id).header("X-AI-Run-Grant",grant);
    }
    @Test void missingServiceCredentialCannotTouchRedisOrBusiness() throws Exception {
        mvc.perform(post("/internal/ai-tools/get_work_order_detail").contentType("application/json")
                .content("{\"workOrderId\":9}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(ErrorCode.AI_UNAUTHORIZED.getCode()))
                .andExpect(jsonPath("$.message").value(ErrorCode.AI_UNAUTHORIZED.getMessage()))
                .andExpect(jsonPath("$.data").isEmpty())
                .andExpect(header().string("Cache-Control", "no-store"));
        verifyNoInteractions(store,orders);
    }
    @Test void roleMismatchDeniedBeforeBusinessCall() throws Exception {
        mvc.perform(tool("list_inspection_tasks","{}")).andExpect(status().isForbidden());
        verifyNoInteractions(orders);
        assertThat(BaseContext.getCurrentId()).isNull();
    }
    @Test void serviceSeesBoundIdentityAndContextIsAlwaysCleared() throws Exception {
        when(orders.getById(9L)).thenAnswer(inv -> {
            assertThat(BaseContext.getCurrentId()).isEqualTo(2L);
            assertThat(BaseContext.getCurrentRole()).isEqualTo("MAINTAINER");
            var detail = new WorkOrderDetailVO(); detail.setId(9L); detail.setMaintainerName("hidden"); return detail;
        });
        mvc.perform(tool("get_work_order_detail","{\"workOrderId\":9}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.result.data.id").value(9))
                .andExpect(jsonPath("$.data.result.data.maintainerName").doesNotExist())
                .andExpect(header().string("Cache-Control","no-store"));
        assertThat(BaseContext.getCurrentId()).isNull();
        verify(orders,times(2)).getById(9L);
    }
    @Test void ownershipFailureIsPreserved() throws Exception {
        when(orders.getById(9L)).thenThrow(new com.zhixunyun.exception.BusinessException(com.zhixunyun.enumeration.ErrorCode.FORBIDDEN));
        mvc.perform(tool("get_work_order_detail","{\"workOrderId\":9}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.data").isEmpty());
        assertThat(BaseContext.getCurrentRole()).isNull();
    }
    @Test void disabledDuringReadSuppressesResponse() throws Exception {
        when(orders.getById(9L)).thenAnswer(inv -> { user.setEnabled(0); var v=new WorkOrderDetailVO();v.setId(9L);return v; });
        mvc.perform(tool("get_work_order_detail","{\"workOrderId\":9}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.data").isEmpty());
    }
    @Test void duplicateKeysTrailingJsonAndOversizedBodiesRejected() throws Exception {
        mvc.perform(tool("get_work_order_detail","{\"workOrderId\":1,\"workOrderId\":2}"))
                .andExpect(status().isBadRequest());
        mvc.perform(tool("get_work_order_detail","{\"workOrderId\":1} {}"))
                .andExpect(status().isBadRequest());
        mvc.perform(tool("get_work_order_detail"," ".repeat(8193))).andExpect(status().isPayloadTooLarge());
        verifyNoInteractions(store,orders);
    }
    @Test void invalidWriteToolAndInvalidGrantAreRejected() throws Exception {
        mvc.perform(tool("assign_work_order","{}")).andExpect(status().isBadRequest());
        mvc.perform(post("/internal/ai-tools/get_work_order_detail").contentType("application/json")
                .content("{\"workOrderId\":1}").header("X-AI-Service-Key","s".repeat(32)))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(orders);
    }
    @Test void issueRouteRequiresJwtAndBindsCurrentOwner() throws Exception {
        var jwt = new JwtProperties(); jwt.setSecretKey("test-jwt-signing-secret-with-32-bytes-or-more");
        var service = new AiRunService(store,users,properties,Clock.systemUTC());
        var publicMvc = MockMvcBuilders.standaloneSetup(new AiRunController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addInterceptors(new JwtInterceptor(new TokenValidationService(jwt,users)), new PermissionInterceptor()).build();
        publicMvc.perform(post("/api/ai/tool-runs")).andExpect(status().isUnauthorized());
        String token = JwtUtil.createJWT(jwt.getSecretKey(),60000L,Map.of("userId",2L,"roleCode","MAINTAINER","tokenVersion",1L));
        publicMvc.perform(post("/api/ai/tool-runs").header("Authorization","Bearer "+token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.runGrant").isString())
                .andExpect(header().string("Cache-Control","no-store"));
        verify(store).create(argThat(r -> r.userId().equals(2L)),eq(60));
    }
}
