package com.zhixunyun.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import com.zhixunyun.enumeration.ErrorCode;
import java.time.Duration;
import java.util.List;

/** 原子扣减授权额度并保留到期时间。Redis 故障时拒绝授权。 */
public class RedisAiRunStore implements AiRunStore {
    private static final String PREFIX = "zhixunyun:ai:run:";
    static final String CONSUME = """
        local raw = redis.call('GET', KEYS[1])
        if not raw then return 'INVALID' end
        local r = cjson.decode(raw)
        if r.grantHash ~= ARGV[1] then return 'INVALID' end
        local allowed = false
        for _, t in ipairs(r.allowedTools) do if t == ARGV[2] then allowed = true end end
        if not allowed then return 'FORBIDDEN' end
        local n = tonumber(ARGV[3])
        if r.remainingCalls <= 0 or r.remainingRecords < n then return 'LIMIT' end
        local ttl = redis.call('PTTL', KEYS[1])
        if ttl <= 0 then return 'INVALID' end
        r.remainingCalls = r.remainingCalls - 1
        r.remainingRecords = r.remainingRecords - n
        local updated = cjson.encode(r)
        redis.call('SET', KEYS[1], updated, 'PX', ttl)
        return updated
        """;
    private static final String CHECK = """
        local raw = redis.call('GET', KEYS[1])
        if not raw then return 'INVALID' end
        local r = cjson.decode(raw)
        if r.grantHash ~= ARGV[1] then return 'INVALID' end
        return 'OK'
        """;
    private static final String REVOKE = """
        local raw = redis.call('GET', KEYS[1])
        if not raw then return 'OK' end
        local r = cjson.decode(raw)
        if tostring(r.userId) ~= ARGV[1] then return 'FORBIDDEN' end
        redis.call('DEL', KEYS[1])
        return 'OK'
        """;
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    public RedisAiRunStore(StringRedisTemplate redis, ObjectMapper json) {
        this.redis = redis;
        this.json = json;
    }
    @Override public void create(AiRun run, int ttlSeconds) {
        try {
            if (!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(PREFIX + run.runId(),
                    json.writeValueAsString(run), Duration.ofSeconds(ttlSeconds)))) {
                throw AiGatewayException.unavailable();
            }
        } catch (Exception ex) { throw AiGatewayException.unavailable(); }
    }
    @Override public AiRun consume(String runId, String hash, String tool, int records) {
        String result = execute(CONSUME, runId, hash, tool, Integer.toString(records));
        reject(result);
        try { return json.readValue(result, AiRun.class); }
        catch (Exception ex) { throw AiGatewayException.unavailable(); }
    }
    @Override public void assertActive(String runId, String hash) { reject(execute(CHECK, runId, hash)); }
    @Override public void revoke(String runId, long ownerId) {
        reject(execute(REVOKE, runId, Long.toString(ownerId)));
    }
    private String execute(String script, String id, String... args) {
        try {
            String result = redis.execute(new DefaultRedisScript<>(script, String.class),
                    List.of(PREFIX + id), (Object[]) args);
            if (result == null) throw AiGatewayException.unavailable();
            return result;
        } catch (AiGatewayException ex) { throw ex; }
        catch (Exception ex) { throw AiGatewayException.unavailable(); }
    }
    private void reject(String result) {
        switch (result) {
            case "INVALID" -> throw AiGatewayException.unauthorized();
            case "FORBIDDEN" -> throw AiGatewayException.forbidden();
            case "LIMIT" -> throw new AiGatewayException(ErrorCode.AI_LIMIT_REACHED, "本轮工具调用或查询条数额度已用尽");
            default -> { }
        }
    }
}
