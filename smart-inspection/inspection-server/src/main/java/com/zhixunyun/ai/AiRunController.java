package com.zhixunyun.ai;

import com.zhixunyun.annotation.RequireRole;
import com.zhixunyun.result.Result;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;

/** 从当前登录用户确定授权身份、角色和工具范围。 */
@RestController
@ConditionalOnProperty(prefix = "zhixunyun.ai.gateway", name = "enabled", havingValue = "true")
@RequestMapping("/api/ai/tool-runs")
public class AiRunController {
    private final AiRunService runs;
    public AiRunController(AiRunService runs) { this.runs = runs; }
    @PostMapping
    @RequireRole({"ADMIN", "INSPECTOR", "MAINTAINER"})
    public Result<AiRunService.IssuedRun> issue(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return Result.success(runs.issue());
    }
    @DeleteMapping("/{runId}")
    @RequireRole({"ADMIN", "INSPECTOR", "MAINTAINER"})
    public Result<Void> revoke(@PathVariable String runId, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        runs.revoke(runId);
        return Result.success();
    }
}
