package com.zhixunyun.ai;

import jakarta.validation.constraints.*;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** 启用网关后绑定此配置。内部服务密钥与 JWT 密钥应分别设置。 */
@Data
@Validated
@ConfigurationProperties("zhixunyun.ai.gateway")
public class AiGatewayProperties {
    @NotBlank @Size(min = 32, max = 512) private String serviceKey;
    @Min(1) @Max(60) private int grantTtlSeconds = 60;
    @Min(1) @Max(6) private int maxCalls = 6;
    @Min(1) @Max(40) private int maxListRecords = 40;
    private String pythonUrl = "http://127.0.0.1:8001";
    @NotBlank @Size(min = 32, max = 512) private String pythonServiceKey;
}
