package com.zhixunyun.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.zhixunyun.context.BaseContext;
import com.zhixunyun.entity.User;
import com.zhixunyun.mapper.UserMapper;
import org.junit.jupiter.api.*;
import org.springframework.data.redis.core.*;
import java.time.*;
import java.util.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

class AiConversationServiceTest {
    StringRedisTemplate redis=mock(StringRedisTemplate.class);
    ValueOperations<String,String> values=mock(ValueOperations.class);
    UserMapper users=mock(UserMapper.class);
    AiRunService runs=mock(AiRunService.class);
    AiToolDispatcher tools=mock(AiToolDispatcher.class);
    AiPythonClient python=mock(AiPythonClient.class);
    ObjectMapper json=new ObjectMapper().findAndRegisterModules();
    AiConversationService service;
    final String id=UUID.randomUUID().toString();
    final String runId=UUID.randomUUID().toString();
    User user;
    @BeforeEach void setup() throws Exception {
        BaseContext.setCurrentId(2L);BaseContext.setCurrentRole("MAINTAINER");
        user=new User();user.setId(2L);user.setRoleCode("MAINTAINER");user.setEnabled(1);user.setTokenVersion(1L);
        when(users.getById(2L)).thenReturn(user);when(redis.opsForValue()).thenReturn(values);
        var conversation=new AiConversationService.Conversation(id,2L,"MAINTAINER",1L,Instant.now().toString(),List.of(),List.of());
        when(values.get("zhixunyun:ai:conversation:"+id)).thenReturn(json.writeValueAsString(conversation));
        when(values.setIfAbsent(anyString(),anyString(),any(Duration.class))).thenAnswer(inv->{
            when(values.get(inv.getArgument(0,String.class))).thenReturn(inv.getArgument(1,String.class));return true;});
        when(runs.issue()).thenReturn(new AiRunService.IssuedRun(runId,"a".repeat(43),Instant.now().plusSeconds(60),6,40,List.of()));
        when(python.run(anyMap())).thenReturn(json.readTree("{\"conversationId\":\""+id+"\",\"runId\":\""+runId+"\",\"answer\":\"完成查询\",\"citations\":[{\"businessType\":\"workOrder\",\"businessId\":9}]}"));
        service=new AiConversationService(redis,json,runs,users,tools,python);
    }
    @AfterEach void clear(){BaseContext.remove();}
    @Test void successfulAnswerChecksResourcesAndAlwaysRevokes(){
        assertThat(service.ask(id,"查工单").path("answer").asText()).isEqualTo("完成查询");
        verify(runs).revalidate(any());verify(runs).revoke(runId);
        verify(tools).recheckResources(argThat(p->p.sources().size()==1));
        verify(values).set(eq("zhixunyun:ai:conversation:"+id),contains("完成查询"),eq(Duration.ofHours(24)));
    }
    @Test void anotherUserCannotReadHistory(){
        BaseContext.setCurrentId(3L);
        assertThatThrownBy(()->service.get(id)).isInstanceOf(AiGatewayException.class);
        verifyNoInteractions(python,runs);
    }
    @Test void disabledUserCannotReadHistory(){
        user.setEnabled(0);
        assertThatThrownBy(()->service.get(id)).isInstanceOf(AiGatewayException.class);
    }
    @Test void upstreamFailureRevokesWithoutSavingAnswer(){
        when(python.run(anyMap())).thenThrow(AiGatewayException.unavailable());
        assertThatThrownBy(()->service.ask(id,"查询")).isInstanceOf(AiGatewayException.class);
        verify(runs).revoke(runId);verify(values,never()).set(anyString(),anyString(),any(Duration.class));
    }
    @Test void lostResourceAccessRejectsAnswer(){
        doAnswer(inv->{if(!inv.getArgument(0,AiToolDispatcher.Payload.class).sources().isEmpty()) throw AiGatewayException.forbidden();return null;}).when(tools).recheckResources(any());
        assertThatThrownBy(()->service.ask(id,"查询")).isInstanceOf(AiGatewayException.class);
        verify(runs).revoke(runId);verify(values,never()).set(anyString(),anyString(),any(Duration.class));
    }
    @Test void busyConversationDoesNotIssueGrant(){
        when(values.setIfAbsent(anyString(),anyString(),any(Duration.class))).thenReturn(false);
        assertThatThrownBy(()->service.ask(id,"查询")).isInstanceOf(AiGatewayException.class);
        verifyNoInteractions(runs,python);
    }
}
