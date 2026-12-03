package com.zhixunyun.ai;

import java.util.List;
import com.fasterxml.jackson.annotation.JsonFormat;

/** 仅保存运行授权的摘要。 */
public record AiRun(String runId, String grantHash,
                    @JsonFormat(shape = JsonFormat.Shape.STRING) Long userId, String role,
                    @JsonFormat(shape = JsonFormat.Shape.STRING) Long tokenVersion,
                    long expiresAtEpochMs, int remainingCalls,
                    int remainingRecords, List<String> allowedTools) { }
