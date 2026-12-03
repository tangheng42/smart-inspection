package com.zhixunyun.ai;

import com.zhixunyun.context.BaseContext;
import com.zhixunyun.entity.User;
import com.zhixunyun.mapper.UserMapper;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import java.time.*;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AiRunServiceTest {
    AiRunStore store = mock(AiRunStore.class);
    UserMapper users = mock(UserMapper.class);
    AiGatewayProperties properties = new AiGatewayProperties();
    Clock clock = Clock.fixed(Instant.parse("2026-11-10T00:00:00Z"), ZoneOffset.UTC);
    AiRunService service;
    User user;
    final String id = "01234567-1234-1234-1234-012345678901";
    final String grant = "a".repeat(43);
    @BeforeEach void setUp() {
        properties.setServiceKey("s".repeat(32));
        service = new AiRunService(store, users, properties, clock);
        user = new User(); user.setId(2L); user.setRoleCode("MAINTAINER");
        user.setEnabled(1); user.setTokenVersion(3L);
        when(users.getById(2L)).thenReturn(user);
        BaseContext.setCurrentId(2L); BaseContext.setCurrentRole("MAINTAINER");
    }
    @AfterEach void cleanup() { BaseContext.remove(); }
    AiRun run(long expires) {
        return new AiRun(id, AiRunService.hash(grant), 2L, "MAINTAINER", 3L,
                expires, 5, 40, List.of("get_work_order_detail"));
    }
    @Test void issueUsesCurrentIdentityAndStoresOnlyDigest() {
        var result = service.issue();
        var capture = ArgumentCaptor.forClass(AiRun.class);
        verify(store).create(capture.capture(), eq(60));
        assertThat(capture.getValue().userId()).isEqualTo(2L);
        assertThat(capture.getValue().grantHash()).isEqualTo(AiRunService.hash(result.runGrant()));
        assertThat(capture.getValue().grantHash()).isNotEqualTo(result.runGrant());
        assertThat(result.allowedTools()).contains("get_work_order_detail").doesNotContain("list_inspection_tasks");
        assertThat(result.expiresAt()).isEqualTo(clock.instant().plusSeconds(60));
    }
    @Test void noIdentityCannotIssue() {
        BaseContext.remove();
        assertThatThrownBy(service::issue).isInstanceOf(AiGatewayException.class);
        verifyNoInteractions(store);
    }
    @Test void serviceCredentialIsIndependentAndRequired() {
        service.authenticateService("s".repeat(32));
        assertThatThrownBy(() -> service.authenticateService(null)).isInstanceOf(AiGatewayException.class);
        assertThatThrownBy(() -> service.authenticateService("wrong")).isInstanceOf(AiGatewayException.class);
    }
    @Test void userVersionRoleAndEnabledAreRevalidated() {
        AiRun run = run(clock.millis() + 60000);
        service.revalidate(run);
        user.setTokenVersion(4L);
        assertThatThrownBy(() -> service.revalidate(run)).isInstanceOf(AiGatewayException.class);
        user.setTokenVersion(3L); user.setRoleCode("ADMIN");
        assertThatThrownBy(() -> service.revalidate(run)).isInstanceOf(AiGatewayException.class);
        user.setRoleCode("MAINTAINER"); user.setEnabled(0);
        assertThatThrownBy(() -> service.revalidate(run)).isInstanceOf(AiGatewayException.class);
    }
    @Test void expiredRunIsRejectedEvenIfStoreStillReturnsIt() {
        assertThatThrownBy(() -> service.revalidate(run(clock.millis()))).isInstanceOf(AiGatewayException.class);
        verifyNoInteractions(store);
    }
    @Test void authorizeBindsRunToolAndCurrentUser() {
        when(store.consume(id, AiRunService.hash(grant), "get_work_order_detail", 0))
                .thenReturn(run(clock.millis() + 60000));
        assertThat(service.authorize(id, grant, AiTool.get_work_order_detail, 0).userId()).isEqualTo(2L);
        verify(store).assertActive(id, AiRunService.hash(grant));
    }
    @Test void revokeUsesAuthenticatedOwnerNotRequestParameters() {
        service.revoke(id);
        verify(store).revoke(id, 2L);
    }
}
