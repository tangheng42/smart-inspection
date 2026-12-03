package com.zhixunyun.service;
import com.zhixunyun.entity.User;
import com.zhixunyun.enumeration.ErrorCode;
import com.zhixunyun.exception.BusinessException;
import com.zhixunyun.mapper.UserMapper;
import com.zhixunyun.properties.JwtProperties;
import com.zhixunyun.utils.JwtUtil;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.Objects;

/**
 * 结合 JWT 和数据库中的实时用户状态验证登录凭证，阻止停用账号或旧版本令牌继续访问。
 */
@Service
@RequiredArgsConstructor
public class TokenValidationService {
    private final JwtProperties properties;
    private final UserMapper userMapper;
    /**
     * 解析令牌后校验用户启用状态、令牌版本和角色是否与数据库一致。
     * @return 校验通过的当前用户；无效凭证通过异常拒绝，不返回 null
     */
    public User validate(String token) {
        Claims claims = JwtUtil.parseJWT(properties.getSecretKey(), token);
        Number id = claims.get("userId", Number.class);
        Number version = claims.get("tokenVersion", Number.class);
        if (id == null || version == null || claims.getExpiration() == null) throw new BusinessException(ErrorCode.TOKEN_INVALID);
        User user = userMapper.getById(id.longValue());
        if (user == null || !Integer.valueOf(1).equals(user.getEnabled())
                || !Objects.equals(user.getTokenVersion(), version.longValue())
                || !Objects.equals(user.getRoleCode(), claims.get("roleCode", String.class))) throw new BusinessException(ErrorCode.TOKEN_INVALID);
        return user;
    }
}
