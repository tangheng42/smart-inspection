package com.zhixunyun.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhixunyun.mapper.UserMapper;
import com.zhixunyun.service.*;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.core.StringRedisTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

class AiGatewayConfigurationTest {
    ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(AiGatewayConfiguration.class, AiRunController.class, AiToolGatewayController.class)
            .withBean(ObjectMapper.class, () -> new ObjectMapper().findAndRegisterModules())
            .withBean(jakarta.validation.Validator.class, () -> Validation.buildDefaultValidatorFactory().getValidator())
            .withBean(StringRedisTemplate.class, () -> mock(StringRedisTemplate.class))
            .withBean(UserMapper.class, () -> mock(UserMapper.class))
            .withBean(WorkOrderService.class, () -> mock(WorkOrderService.class))
            .withBean(FaultRecordService.class, () -> mock(FaultRecordService.class))
            .withBean(InspectionTaskService.class, () -> mock(InspectionTaskService.class))
            .withBean(StatisticsService.class, () -> mock(StatisticsService.class));
    @Test void disabledByDefaultDoesNotCreateRoutesOrRunStore() {
        runner.run(ctx -> {
            assertThat(ctx).hasNotFailed().doesNotHaveBean(AiRunStore.class)
                    .doesNotHaveBean(AiRunController.class).doesNotHaveBean(AiToolGatewayController.class);
        });
    }
    @Test void enabledRequiresStrongIndependentServiceKey() {
        runner.withPropertyValues("zhixunyun.ai.gateway.enabled=true").run(ctx -> assertThat(ctx).hasFailed());
    }
    @Test void enabledCreatesAllBeansWithoutStartingBusinessInfrastructure() {
        runner.withPropertyValues("zhixunyun.ai.gateway.enabled=true",
                "zhixunyun.ai.gateway.python-service-key="+"p".repeat(32),
                "zhixunyun.ai.gateway.service-key="+"s".repeat(32))
                .run(ctx -> assertThat(ctx).hasNotFailed().hasSingleBean(AiRunStore.class)
                        .hasSingleBean(AiRunController.class).hasSingleBean(AiToolGatewayController.class));
    }
}
