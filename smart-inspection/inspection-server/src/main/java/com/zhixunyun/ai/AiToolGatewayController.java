package com.zhixunyun.ai;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import com.zhixunyun.context.BaseContext;
import com.zhixunyun.result.Result;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import com.zhixunyun.enumeration.ErrorCode;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;

/** 内部工具路由在此独立验证服务凭据和运行授权。 */
@RestController
@ConditionalOnProperty(prefix = "zhixunyun.ai.gateway", name = "enabled", havingValue = "true")
@RequestMapping("/internal/ai-tools")
public class AiToolGatewayController {
    private static final Logger log = LoggerFactory.getLogger(AiToolGatewayController.class);
    private final AiRunService runs;
    private final AiToolDispatcher dispatcher;
    private final ObjectMapper json;
    public AiToolGatewayController(AiRunService runs, AiToolDispatcher dispatcher, ObjectMapper json) {
        this.runs = runs; this.dispatcher = dispatcher;
        this.json = json.copy().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }
    public record ToolResponse(String runId, String tool, Instant fetchedAt, String scope,
                               JsonNode filters, AiToolDispatcher.Payload result) { }

    @PostMapping(value = "/{toolName}", consumes = "application/json")
    public Result<ToolResponse> execute(@PathVariable String toolName,
                                       HttpServletRequest request, HttpServletResponse response) {
        BaseContext.remove();
        response.setHeader("Cache-Control", "no-store");
        AiRun run = null;
        long start = System.nanoTime();
        boolean success = false;
        try {
            runs.authenticateService(request.getHeader("X-AI-Service-Key"));
            AiTool tool = AiTool.parse(toolName);
            JsonNode arguments = readArguments(request);
            var prepared = dispatcher.prepare(tool, arguments);
            run = runs.authorize(request.getHeader("X-AI-Run-Id"), request.getHeader("X-AI-Run-Grant"), tool, prepared.reservedRecords());
            BaseContext.setCurrentId(run.userId());
            BaseContext.setCurrentRole(run.role());
            var payload = dispatcher.execute(prepared);
            dispatcher.recheckResources(payload);
            runs.revalidate(run);
            var result = new ToolResponse(run.runId(), tool.name(), Instant.now(),
                    "ADMIN".equals(run.role()) ? "GLOBAL" : "CURRENT_USER", arguments, payload);
            // 限制响应大小，超过上限时返回错误，确保响应 JSON 完整。
            if (json.writeValueAsBytes(result).length > 65536) {
                throw new AiGatewayException(ErrorCode.AI_PAYLOAD_TOO_LARGE, "工具结果过大，请缩小查询范围");
            }
            success = true;
            return Result.success(result);
        } catch (AiGatewayException ex) { throw ex; }
        catch (java.io.IOException ex) { throw AiGatewayException.invalid(); }
        finally {
            // 日志只记录已校验的标识与调用结果。
            if (run != null) log.info("AI tool run={} tool={} success={} durationMs={}", run.runId(),
                    toolName, success, (System.nanoTime() - start) / 1_000_000);
            BaseContext.remove();
        }
    }
    private JsonNode readArguments(HttpServletRequest request) throws java.io.IOException {
        byte[] body = request.getInputStream().readNBytes(8193);
        if (body.length > 8192) throw new AiGatewayException(ErrorCode.AI_PAYLOAD_TOO_LARGE, "工具请求体过大");
        return json.readTree(body);
    }
}
