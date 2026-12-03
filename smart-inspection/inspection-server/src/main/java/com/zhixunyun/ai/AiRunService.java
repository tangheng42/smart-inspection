package com.zhixunyun.ai;

import com.zhixunyun.context.BaseContext;
import com.zhixunyun.entity.User;
import com.zhixunyun.mapper.UserMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

public class AiRunService {
    public record IssuedRun(String runId, String runGrant, Instant expiresAt,
                            int maxCalls, int maxListRecords, List<String> allowedTools) { }
    private final AiRunStore store;
    private final UserMapper users;
    private final AiGatewayProperties properties;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    public AiRunService(AiRunStore store, UserMapper users, AiGatewayProperties properties, Clock clock) {
        this.store = store; this.users = users; this.properties = properties; this.clock = clock;
    }
    /** JWT 拦截器已建立当前用户上下文，授权身份从该上下文读取。 */
    public IssuedRun issue() {
        Long id = BaseContext.getCurrentId();
        if (id == null) throw AiGatewayException.forbidden();
        User user = users.getById(id);
        if (user == null || !Integer.valueOf(1).equals(user.getEnabled())
                || !Objects.equals(user.getRoleCode(), BaseContext.getCurrentRole())
                || user.getTokenVersion() == null || AiTool.forRole(user.getRoleCode()).isEmpty()) {
            throw AiGatewayException.forbidden();
        }
        byte[] bytes = new byte[32]; random.nextBytes(bytes);
        String grant = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String idRun = UUID.randomUUID().toString();
        Instant expires = clock.instant().plusSeconds(properties.getGrantTtlSeconds());
        var tools = AiTool.forRole(user.getRoleCode());
        store.create(new AiRun(idRun, hash(grant), id, user.getRoleCode(), user.getTokenVersion(),
                expires.toEpochMilli(), properties.getMaxCalls(), properties.getMaxListRecords(), tools),
                properties.getGrantTtlSeconds());
        return new IssuedRun(idRun, grant, expires, properties.getMaxCalls(), properties.getMaxListRecords(), tools);
    }
    public void authenticateService(String key) {
        if (key == null || key.length() > 512 || !MessageDigest.isEqual(
                properties.getServiceKey().getBytes(StandardCharsets.UTF_8), key.getBytes(StandardCharsets.UTF_8))) {
            throw AiGatewayException.unauthorized();
        }
    }
    public AiRun authorize(String id, String grant, AiTool tool, int records) {
        validateId(id);
        if (grant == null || !grant.matches("[A-Za-z0-9_-]{43}")) throw AiGatewayException.unauthorized();
        AiRun run = store.consume(id, hash(grant), tool.name(), records);
        if (!id.equals(run.runId()) || !run.allowedTools().contains(tool.name()) || !tool.allows(run.role())) {
            throw AiGatewayException.forbidden();
        }
        revalidate(run);
        return run;
    }
    public void revalidate(AiRun run) {
        if (clock.millis() >= run.expiresAtEpochMs()) throw AiGatewayException.unauthorized();
        store.assertActive(run.runId(), run.grantHash());
        User user = users.getById(run.userId());
        if (user == null || !Integer.valueOf(1).equals(user.getEnabled())
                || !Objects.equals(run.role(), user.getRoleCode())
                || !Objects.equals(run.tokenVersion(), user.getTokenVersion())) {
            throw AiGatewayException.forbidden();
        }
    }
    public void revoke(String id) {
        validateId(id);
        if (BaseContext.getCurrentId() == null) throw AiGatewayException.forbidden();
        store.revoke(id, BaseContext.getCurrentId());
    }
    static void validateId(String id) {
        if (id == null || !id.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) {
            throw AiGatewayException.unauthorized();
        }
    }
    static String hash(String grant) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(grant.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }
}
