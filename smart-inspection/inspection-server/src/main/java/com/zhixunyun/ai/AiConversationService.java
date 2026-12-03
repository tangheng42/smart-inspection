package com.zhixunyun.ai;

import com.fasterxml.jackson.databind.*;
import com.zhixunyun.context.BaseContext;
import com.zhixunyun.mapper.UserMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import com.zhixunyun.enumeration.ErrorCode;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/** Redis 保存有限的历史记录。读取历史或返回答案前重新校验资源权限。 */
public class AiConversationService {
    public record Message(String role, String text, JsonNode result) { }
    public record Conversation(String id, Long owner, String role, Long version, String createdAt,
                               List<AiToolDispatcher.Source> sources, List<Message> messages) { }
    private static final String PREFIX="zhixunyun:ai:conversation:";
    private final StringRedisTemplate redis;
    private final ObjectMapper json;
    private final AiRunService runs;
    private final UserMapper users;
    private final AiToolDispatcher dispatcher;
    private final AiPythonClient python;
    public AiConversationService(StringRedisTemplate redis,ObjectMapper json,AiRunService runs,UserMapper users,AiToolDispatcher dispatcher,AiPythonClient python) {
        this.redis=redis;this.json=json;this.runs=runs;this.users=users;this.dispatcher=dispatcher;this.python=python;
    }
    private String index() { return PREFIX+"user:"+BaseContext.getCurrentId(); }
    public Conversation create() {
        var user=users.getById(BaseContext.getCurrentId());
        if(user==null || !Integer.valueOf(1).equals(user.getEnabled())) throw AiGatewayException.forbidden();
        if(redis.opsForSet().size(index()) != null && redis.opsForSet().size(index()) >= 50) {
            list();
            if(redis.opsForSet().size(index()) >= 50) throw new AiGatewayException(ErrorCode.AI_LIMIT_REACHED,"会话数量已达上限，请删除旧会话");
        }
        var c=new Conversation(UUID.randomUUID().toString(),user.getId(),user.getRoleCode(),user.getTokenVersion(),Instant.now().toString(),List.of(),List.of());
        save(c); redis.opsForSet().add(index(),c.id()); redis.expire(index(),Duration.ofHours(25)); return c;
    }
    public List<Map<String,String>> list() {
        Set<String> ids=redis.opsForSet().members(index());
        List<Map<String,String>> result=new ArrayList<>();
        if(ids!=null) for(String id:ids) {
            String raw=redis.opsForValue().get(PREFIX+id);
            if(raw==null) { redis.opsForSet().remove(index(),id);continue; }
            var c=decode(raw);
            if(Objects.equals(c.owner(),BaseContext.getCurrentId())) result.add(Map.of("id",id,"createdAt",c.createdAt()));
        }
        result.sort(Comparator.comparing((Map<String,String> m)->m.get("createdAt")).reversed()); return result;
    }
    public Conversation get(String id) {
        AiRunService.validateId(id);
        String raw=redis.opsForValue().get(PREFIX+id);
        if(raw==null) throw new AiGatewayException(ErrorCode.AI_CONVERSATION_NOT_FOUND,"会话不存在或已过期");
        var c=decode(raw); var u=users.getById(BaseContext.getCurrentId());
        if(!Objects.equals(c.owner(),BaseContext.getCurrentId()) || u==null || !Integer.valueOf(1).equals(u.getEnabled())
                || !Objects.equals(c.role(),u.getRoleCode()) || !Objects.equals(c.version(),u.getTokenVersion())) throw AiGatewayException.forbidden();
        check(c.sources()); return c;
    }
    private void check(List<AiToolDispatcher.Source> refs) {
        for(var ref:refs) {
            AiTool tool=switch(ref.businessType()) {
                case "workOrder" -> AiTool.get_work_order_detail;
                case "faultRecord" -> AiTool.get_fault_record_detail;
                case "inspectionTask" -> AiTool.get_inspection_task_detail;
                default -> throw AiGatewayException.invalid();
            };
            if(!tool.allows(BaseContext.getCurrentRole())) throw AiGatewayException.forbidden();
        }
        dispatcher.recheckResources(new AiToolDispatcher.Payload(null,Map.of(),refs,false));
    }
    private void save(Conversation c) {
        try { redis.opsForValue().set(PREFIX+c.id(),json.writeValueAsString(c),Duration.ofHours(24)); }
        catch(Exception ex) { throw AiGatewayException.unavailable(); }
    }
    private Conversation decode(String raw) {
        try { return json.readValue(raw,Conversation.class); }
        catch(Exception ex) { throw AiGatewayException.unavailable(); }
    }
    public JsonNode ask(String id,String message) {
        var c=get(id);
        String lock=PREFIX+id+":lock", token=UUID.randomUUID().toString();
        if(!Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(lock,token,Duration.ofSeconds(55))))
            throw new AiGatewayException(ErrorCode.AI_CONVERSATION_BUSY,"该会话正在处理，请等待本轮结束");
        AiRunService.IssuedRun grant=null;
        try {
            c=get(id);
            grant=runs.issue();
            var response=python.run(Map.of("conversation_id",id,"run_id",grant.runId(),"user_id",c.owner(),"role",c.role(),
                    "token_version",c.version(),"run_grant",grant.runGrant(),"message",message));
            if(!id.equals(response.path("conversationId").asText()) || !grant.runId().equals(response.path("runId").asText())
                    || !response.path("answer").isTextual() || response.path("answer").asText().isBlank()
                    || response.path("answer").asText().length()>12000 || !response.path("citations").isArray()) throw AiGatewayException.invalid();
            var refs=new ArrayList<>(c.sources());
            for(JsonNode source:response.path("citations")) {
                String type=source.path("businessType").asText();long businessId=source.path("businessId").asLong();
                if(!Set.of("workOrder","faultRecord","inspectionTask").contains(type) || businessId<1) throw AiGatewayException.invalid();
                var ref=new AiToolDispatcher.Source(type+":"+businessId,type,businessId);
                if(!refs.contains(ref)) refs.add(ref);
            }
            if(refs.size()>30) throw new AiGatewayException(ErrorCode.AI_INVALID_ARGUMENT,"会话资源过多，请创建新会话");
            get(id); check(refs);
            if(!token.equals(redis.opsForValue().get(lock))) throw AiGatewayException.forbidden();
            runs.revalidate(new AiRun(grant.runId(),AiRunService.hash(grant.runGrant()),c.owner(),c.role(),c.version(),grant.expiresAt().toEpochMilli(),0,0,grant.allowedTools()));
            var messages=new ArrayList<>(c.messages());
            messages.add(new Message("user",message,null)); messages.add(new Message("assistant",response.path("answer").asText(),response));
            if(messages.size()>20) messages=new ArrayList<>(messages.subList(messages.size()-20,messages.size()));
            save(new Conversation(c.id(),c.owner(),c.role(),c.version(),c.createdAt(),refs,messages)); return response;
        } finally {
            try { if(grant!=null) runs.revoke(grant.runId()); }
            finally { redis.execute(new DefaultRedisScript<>("if redis.call('GET',KEYS[1]) == ARGV[1] then return redis.call('DEL',KEYS[1]) else return 0 end",Long.class),List.of(lock),token); }
        }
    }
    public void delete(String id) {
        // 只允许会话所有者删除历史，包括已失去访问权限的旧会话。
        AiRunService.validateId(id);
        String raw=redis.opsForValue().get(PREFIX+id);
        if(raw!=null && !Objects.equals(decode(raw).owner(),BaseContext.getCurrentId())) throw AiGatewayException.forbidden();
        if(Boolean.TRUE.equals(redis.hasKey(PREFIX+id+":lock"))) throw new AiGatewayException(ErrorCode.AI_CONVERSATION_BUSY,"请等待本轮结束后删除");
        python.delete(id,BaseContext.getCurrentId());
        redis.delete(PREFIX+id);redis.opsForSet().remove(index(),id);
    }
}
