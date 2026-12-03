package com.zhixunyun.service;
import com.zhixunyun.entity.User;
import com.zhixunyun.mapper.UserMapper;
import com.zhixunyun.properties.JwtProperties;
import com.zhixunyun.utils.JwtUtil;
import com.zhixunyun.exception.BusinessException;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class TokenValidationServiceTest {
    final String secret = "smart-inspection-test-secret-key-123456789";
    final UserMapper mapper = mock(UserMapper.class);
    final User user = new User();
    TokenValidationService validator() {
        var p = new JwtProperties(); p.setSecretKey(secret);
        user.setId(3L); user.setEnabled(1); user.setRoleCode("ADMIN"); user.setTokenVersion(0L);
        when(mapper.getById(3L)).thenReturn(user);
        return new TokenValidationService(p,mapper);
    }
    String token() { return JwtUtil.createJWT(secret,60000L,Map.of("userId",3L,"roleCode","ADMIN","tokenVersion",0L)); }
    @Test void validTokenUsesCurrentAccount() { var v=validator(); assertThat(v.validate(token())).isSameAs(user); }
    @Test void disabledAccountIsRejected() { var v=validator(); user.setEnabled(0); assertThatThrownBy(()->v.validate(token())).isInstanceOf(BusinessException.class); }
    @Test void passwordResetOrReenableCannotReviveOldToken() { var v=validator(); user.setTokenVersion(1L); assertThatThrownBy(()->v.validate(token())).isInstanceOf(BusinessException.class); }
    @Test void changedRoleIsRejected() { var v=validator(); user.setRoleCode("INSPECTOR"); assertThatThrownBy(()->v.validate(token())).isInstanceOf(BusinessException.class); }
    @Test void oldVersionlessTokenIsRejected() { var v=validator(); String t=JwtUtil.createJWT(secret,60000L,Map.of("userId",3L,"roleCode","ADMIN")); assertThatThrownBy(()->v.validate(t)).isInstanceOf(BusinessException.class); }
    @Test void deletedAccountIsRejected() { var v=validator(); when(mapper.getById(3L)).thenReturn(null); assertThatThrownBy(()->v.validate(token())).isInstanceOf(BusinessException.class); }
}
