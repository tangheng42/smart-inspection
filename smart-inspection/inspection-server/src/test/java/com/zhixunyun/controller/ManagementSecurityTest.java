package com.zhixunyun.controller;
import com.zhixunyun.entity.User;
import com.zhixunyun.mapper.UserMapper;
import com.zhixunyun.properties.JwtProperties;
import com.zhixunyun.service.*;
import com.zhixunyun.interceptor.*;
import com.zhixunyun.handler.GlobalExceptionHandler;
import com.zhixunyun.utils.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.http.HttpMethod;
import java.util.Map;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
class ManagementSecurityTest {
    @Test void ordinaryUserIsForbiddenBeforeManagementServiceRuns() throws Exception {
        var users = mock(UserService.class); var areas = mock(AreaService.class);
        var controller = new UserController(); ReflectionTestUtils.setField(controller,"userService",users);
        var mapper = mock(UserMapper.class); var user = new User();
        user.setId(2L); user.setRoleCode("INSPECTOR"); user.setEnabled(1); user.setTokenVersion(0L);
        when(mapper.getById(2L)).thenReturn(user);
        var props = new JwtProperties(); props.setSecretKey("smart-inspection-test-secret-key-123456789");
        var mvc = MockMvcBuilders.standaloneSetup(controller,new AreaController(areas))
            .setControllerAdvice(new GlobalExceptionHandler())
            .addInterceptors(new JwtInterceptor(new TokenValidationService(props,mapper)),new PermissionInterceptor()).build();
        String token = JwtUtil.createJWT(props.getSecretKey(),60000L,Map.of("userId",2L,"roleCode","INSPECTOR","tokenVersion",0L));
        String[][] routes={{"POST","/api/users"},{"PUT","/api/users/1"},{"PATCH","/api/users/1/status"},
            {"POST","/api/users/1/password/reset"},{"GET","/api/users/1"},{"POST","/api/areas"},
            {"PUT","/api/areas/1"},{"PATCH","/api/areas/1/status"}};
        for (var route: routes) mvc.perform(request(HttpMethod.valueOf(route[0]),route[1]).header("Authorization","Bearer "+token)).andExpect(status().isForbidden());
        verifyNoInteractions(users,areas);
        mvc.perform(get("/api/users/me").header("Authorization","Bearer "+token)).andExpect(status().isOk());
        verify(users).getCurrentUser(2L);
        user.setTokenVersion(1L);
        mvc.perform(get("/api/users/me").header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());
    }
}
