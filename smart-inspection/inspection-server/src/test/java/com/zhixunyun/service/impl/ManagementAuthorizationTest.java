package com.zhixunyun.service.impl;
import com.zhixunyun.context.BaseContext;
import com.zhixunyun.exception.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
class ManagementAuthorizationTest {
    @AfterEach void clear() { BaseContext.remove(); }
    @Test void ordinaryUserCannotCallUserManagementDirectly() {
        BaseContext.setCurrentRole("INSPECTOR");
        var service = new UserServiceImpl();
        assertThatThrownBy(()->service.createUser(null)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->service.updateUser(1L,null)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->service.updateUserStatus(1L,null)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->service.resetPassword(1L,null)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->service.getUser(1L)).isInstanceOf(BusinessException.class);
    }
}
