package com.zhixunyun.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhixunyun.mapper.UserMapper;
import com.zhixunyun.service.*;
import jakarta.validation.Validator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import java.time.Clock;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "zhixunyun.ai.gateway", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(AiGatewayProperties.class)
public class AiGatewayConfiguration {
    @Bean public AiPythonClient aiPythonClient(AiGatewayProperties properties,ObjectMapper json) { return new AiPythonClient(properties,json); }
    @Bean public AiConversationService aiConversationService(StringRedisTemplate redis,ObjectMapper json,AiRunService runs,
            UserMapper users,AiToolDispatcher dispatcher,AiPythonClient python) {
        return new AiConversationService(redis,json,runs,users,dispatcher,python);
    }
    @Bean public AiRunStore aiRunStore(StringRedisTemplate redis, ObjectMapper json) {
        return new RedisAiRunStore(redis, json);
    }
    @Bean public AiRunService aiRunService(AiRunStore store, UserMapper users, AiGatewayProperties properties) {
        return new AiRunService(store, users, properties, Clock.systemUTC());
    }
    @Bean public AiToolDispatcher aiToolDispatcher(ObjectMapper json, Validator validator,
            WorkOrderService orders, FaultRecordService faults, InspectionTaskService tasks, StatisticsService statistics) {
        return new AiToolDispatcher(json, validator, orders, faults, tasks, statistics);
    }
}
