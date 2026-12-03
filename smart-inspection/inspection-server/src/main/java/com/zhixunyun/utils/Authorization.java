package com.zhixunyun.utils;
import com.zhixunyun.context.BaseContext;
import com.zhixunyun.enumeration.ErrorCode;
import com.zhixunyun.exception.BusinessException;
public final class Authorization {
    private Authorization() {}
    public static void requireAdmin() {
        if (!"ADMIN".equals(BaseContext.getCurrentRole())) throw new BusinessException(ErrorCode.FORBIDDEN);
    }
}
