package com.zhixunyun.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhixunyun.enumeration.ErrorCode;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 测试使用显式指定的临时 Redis 端口。 */
@EnabledIfSystemProperty(named = "ai.test.redis.port", matches = "\\d+")
class AiRedisRunStoreTest {
    LettuceConnectionFactory connection;
    StringRedisTemplate redis;
    RedisAiRunStore store;
    ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    List<String> ids = new ArrayList<>();
    @BeforeEach void setup() {
        connection = new LettuceConnectionFactory("127.0.0.1", Integer.parseInt(System.getProperty("ai.test.redis.port")));
        connection.afterPropertiesSet(); connection.start();
        redis = new StringRedisTemplate(connection);
        store = new RedisAiRunStore(redis,json);
    }
    @AfterEach void cleanup() {
        for (String id : ids) redis.delete("zhixunyun:ai:run:"+id);
        connection.destroy();
    }
    AiRun create(int ttl, long userId) {
        String id = UUID.randomUUID().toString(); ids.add(id);
        AiRun run = new AiRun(id,"digest",userId,"MAINTAINER",Long.MAX_VALUE,
                System.currentTimeMillis()+ttl*1000L,6,40,List.of("get_work_order_detail","list_work_orders"));
        store.create(run,ttl); return run;
    }
    @Test void concurrentCallsCannotExceedQuota() throws Exception {
        AiRun run = create(60,2L);
        ExecutorService executor = Executors.newFixedThreadPool(12);
        try {
            List<Callable<Boolean>> calls = new ArrayList<>();
            for (int i=0;i<24;i++) calls.add(() -> {
                try { store.consume(run.runId(),"digest","get_work_order_detail",0);return true; }
                catch (AiGatewayException ex) { assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AI_LIMIT_REACHED);return false; }
            });
            long success=0;
            for (Future<Boolean> result : executor.invokeAll(calls)) if(result.get()) success++;
            assertThat(success).isEqualTo(6);
        } finally { executor.shutdownNow(); }
    }
    @Test void largeIdentityAndVersionSurviveLuaRoundTripAndOwnerRevocation() {
        AiRun run = create(60,Long.MAX_VALUE);
        AiRun result = store.consume(run.runId(),"digest","get_work_order_detail",0);
        assertThat(result.userId()).isEqualTo(Long.MAX_VALUE);
        assertThat(result.tokenVersion()).isEqualTo(Long.MAX_VALUE);
        assertThatThrownBy(() -> store.revoke(run.runId(),2L)).isInstanceOf(AiGatewayException.class);
        store.assertActive(run.runId(),"digest");
        store.revoke(run.runId(),Long.MAX_VALUE);
        assertThatThrownBy(() -> store.assertActive(run.runId(),"digest")).isInstanceOf(AiGatewayException.class);
        store.revoke(run.runId(),Long.MAX_VALUE); // 重复撤销仍然成功。
    }
    @Test void badGrantAndUnauthorizedToolDoNotSpendQuota() {
        AiRun run = create(60,2L);
        assertThatThrownBy(() -> store.consume(run.runId(),"wrong","get_work_order_detail",0)).isInstanceOf(AiGatewayException.class);
        assertThatThrownBy(() -> store.consume(run.runId(),"digest","assign_work_order",0)).isInstanceOf(AiGatewayException.class);
        assertThat(store.consume(run.runId(),"digest","get_work_order_detail",0).remainingCalls()).isEqualTo(5);
    }
    @Test void rowQuotaIsAtomicAndExpiryIsNotExtended() throws Exception {
        AiRun run = create(60,2L);
        long before = redis.getExpire("zhixunyun:ai:run:"+run.runId(),TimeUnit.MILLISECONDS);
        store.consume(run.runId(),"digest","list_work_orders",20);
        store.consume(run.runId(),"digest","list_work_orders",20);
        assertThatThrownBy(() -> store.consume(run.runId(),"digest","list_work_orders",1)).isInstanceOf(AiGatewayException.class);
        assertThat(redis.getExpire("zhixunyun:ai:run:"+run.runId(),TimeUnit.MILLISECONDS)).isLessThanOrEqualTo(before);
        AiRun shortRun = create(1,2L);
        Thread.sleep(1100);
        assertThatThrownBy(() -> store.consume(shortRun.runId(),"digest","get_work_order_detail",0)).isInstanceOf(AiGatewayException.class);
    }
    @Test void redisFailureCannotAuthorize() {
        StringRedisTemplate broken = mock(StringRedisTemplate.class);
        when(broken.execute(any(org.springframework.data.redis.core.script.RedisScript.class),anyList(),any(Object[].class)))
                .thenThrow(new IllegalStateException("offline"));
        assertThatThrownBy(() -> new RedisAiRunStore(broken,json).consume("id","hash","get_work_order_detail",0))
                .isInstanceOf(AiGatewayException.class).hasMessage("工具授权服务暂不可用");
    }
}
