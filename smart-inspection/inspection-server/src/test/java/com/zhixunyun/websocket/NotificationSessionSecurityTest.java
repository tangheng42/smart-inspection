package com.zhixunyun.websocket;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhixunyun.entity.User;
import com.zhixunyun.event.NotificationEvent;
import com.zhixunyun.service.TokenValidationService;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.*;
import java.util.Map;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class NotificationSessionSecurityTest {
    @Test void revokedSessionCannotReceiveNotifications() throws Exception {
        var validator=mock(TokenValidationService.class); var session=mock(WebSocketSession.class);
        when(session.getAttributes()).thenReturn(Map.of("userId",2L,"token","token")); when(session.isOpen()).thenReturn(true);
        var handler=new NotificationWebSocketHandler(new ObjectMapper(),validator);
        handler.afterConnectionEstablished(session); clearInvocations(session);
        when(validator.validate("token")).thenThrow(new IllegalArgumentException("revoked"));
        handler.send(new NotificationEvent("event",2L,"TEST","title","body",null,null,null));
        verify(session,never()).sendMessage(any()); verify(session).close(CloseStatus.POLICY_VIOLATION);
    }
}
