package com.zhixunyun.ai;

public interface AiRunStore {
    void create(AiRun run, int ttlSeconds);
    AiRun consume(String runId, String grantHash, String tool, int records);
    void assertActive(String runId, String grantHash);
    void revoke(String runId, long ownerId);
}
