package com.zhixunyun.ai;

import com.zhixunyun.enumeration.ErrorCode;
import com.zhixunyun.exception.BusinessException;

public class AiGatewayException extends BusinessException {
    public AiGatewayException(ErrorCode errorCode) {
        super(errorCode);
    }

    public AiGatewayException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    public static AiGatewayException invalid() {
        return new AiGatewayException(ErrorCode.AI_INVALID_ARGUMENT);
    }
    public static AiGatewayException unauthorized() {
        return new AiGatewayException(ErrorCode.AI_UNAUTHORIZED);
    }
    public static AiGatewayException forbidden() {
        return new AiGatewayException(ErrorCode.AI_FORBIDDEN);
    }
    public static AiGatewayException unavailable() {
        return new AiGatewayException(ErrorCode.AI_UNAVAILABLE);
    }
}
