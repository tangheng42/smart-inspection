package com.zhixunyun.interceptor;

import com.zhixunyun.context.BaseContext;
import com.zhixunyun.enumeration.ErrorCode;
import com.zhixunyun.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 校验 API 请求的 JWT 并将用户 ID、角色写入当前请求线程。
 * 请求结束清理 ThreadLocal，避免容器线程复用时泄漏上一请求身份。
 */
@Component
@RequiredArgsConstructor
public class JwtInterceptor implements HandlerInterceptor {

    private final com.zhixunyun.service.TokenValidationService tokenValidationService;

    @Override
    public boolean preHandle(
            jakarta.servlet.http.HttpServletRequest request,
            jakarta.servlet.http.HttpServletResponse response,
            Object handler) {

        BaseContext.remove();
        // 浏览器跨域预检请求不携带 Token，应直接放行。
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            return true;
        }

        String authorization =
                request.getHeader("Authorization");

        if (authorization == null ||
                !authorization.startsWith("Bearer ")) {

            throw new BusinessException(
                    ErrorCode.TOKEN_MISSING
            );
        }

        String token =
                authorization.substring(7);

        try {

            com.zhixunyun.entity.User user = tokenValidationService.validate(token);
            BaseContext.setCurrentId(user.getId());
            BaseContext.setCurrentRole(user.getRoleCode());
            return true;

        } catch (Exception e) {

            throw new BusinessException(
                    ErrorCode.TOKEN_INVALID
            );
        }
    }

    @Override
    public void afterCompletion(
            jakarta.servlet.http.HttpServletRequest request,
            jakarta.servlet.http.HttpServletResponse response,
            Object handler,
            Exception ex) {

        BaseContext.remove();
    }
}
