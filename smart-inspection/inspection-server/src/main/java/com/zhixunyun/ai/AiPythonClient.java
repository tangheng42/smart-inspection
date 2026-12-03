package com.zhixunyun.ai;

import com.fasterxml.jackson.databind.*;
import com.zhixunyun.enumeration.ErrorCode;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Map;

/** 通过内部连接传递服务凭据，禁用重定向和业务重试。 */
public class AiPythonClient {
    private final AiGatewayProperties config;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(3)).build();
    public AiPythonClient(AiGatewayProperties config, ObjectMapper json) {
        this.config = config; this.json = json;
        URI uri = URI.create(config.getPythonUrl());
        if (!java.util.Set.of("http", "https").contains(uri.getScheme()) || uri.getHost() == null
                || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                || !(uri.getPath().isEmpty() || uri.getPath().equals("/"))) throw new IllegalArgumentException("Invalid Python root URL");
    }
    public JsonNode run(Map<String,Object> body) {
        try {
            var request = HttpRequest.newBuilder(URI.create(config.getPythonUrl().replaceAll("/$", "")+"/internal/agent/runs"))
                    .timeout(Duration.ofSeconds(45)).header("Content-Type", "application/json")
                    .header("X-AI-Service-Key", config.getPythonServiceKey())
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (var input = response.body()) {
                if (response.statusCode() != 200) throw new AiGatewayException(ErrorCode.AI_UPSTREAM_FAILED,"AI 服务暂不可用或本轮查询受限，请稍后重试");
                byte[] bytes = input.readNBytes(262145);
                if (bytes.length > 262144) throw AiGatewayException.invalid();
                JsonNode result = json.readTree(bytes);
                if (result.path("code").asInt(-1) != 0 || !result.path("data").isObject()) throw AiGatewayException.invalid();
                return result.path("data");
            }
        } catch (AiGatewayException ex) { throw ex; }
        catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw AiGatewayException.unavailable(); }
        catch (Exception ex) { throw new AiGatewayException(ErrorCode.AI_UPSTREAM_FAILED,"无法连接 AI 服务，请确认 Python 服务和模型配置"); }
    }
    public void delete(String id,long userId) {
        try {
            var request=HttpRequest.newBuilder(URI.create(config.getPythonUrl().replaceAll("/$", "")+"/internal/agent/conversations/"+id))
                    .timeout(Duration.ofSeconds(5)).header("X-AI-Service-Key",config.getPythonServiceKey())
                    .header("X-AI-User-Id",Long.toString(userId)).DELETE().build();
            var response=http.send(request,HttpResponse.BodyHandlers.discarding());
            if(response.statusCode()!=200) throw AiGatewayException.unavailable();
        } catch(InterruptedException ex) {Thread.currentThread().interrupt();throw AiGatewayException.unavailable();}
        catch(Exception ex){throw AiGatewayException.unavailable();}
    }
}
