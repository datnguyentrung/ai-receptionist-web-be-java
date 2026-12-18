package com.dat.ai_receptionist_web.controller.Notification;

import com.dat.ai_receptionist_web.dto.Notification.AnnouncementDTO;
import com.dat.ai_receptionist_web.dto.Notification.AnnouncementDTO.*;
import com.dat.ai_receptionist_web.service.Notification.AnnouncementService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/** Chứng minh @PreAuthorize của các endpoint mới được method security thực thi (proxy thật, authority thật). */
class ManualAnnouncementControllerSecurityTest {
    @Configuration
    @EnableMethodSecurity
    static class Config {
        // Service mock đăng ký ở ctx.registerSingleton (bỏ qua post-processor @PersistenceContext).
        @Bean ManualAnnouncementController controller(AnnouncementService s) { return new ManualAnnouncementController(s); }
    }

    private AnnotationConfigApplicationContext ctx;

    private ManualAnnouncementController as(String... authorities) {
        if (ctx == null) {
            ctx = new AnnotationConfigApplicationContext();
            ctx.getBeanFactory().registerSingleton("service", mock(AnnouncementService.class));
            ctx.register(Config.class);
            ctx.refresh();
        }
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("u", "p", authorities));
        return ctx.getBean(ManualAnnouncementController.class);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        if (ctx != null) ctx.close();
    }

    @Test
    void validateAndRequestsRequireASendPermission() {
        ValidateTargetsRequest body = new ValidateTargetsRequest(List.of());
        for (String denied : new String[]{"SESSION_ATTENDANCE_CREATE", "ANNOUNCEMENT_READ_ALL", "ANNOUNCEMENT_SEND_URGENT", "NOTIFICATION_CREATE"}) {
            ManualAnnouncementController c = as(denied);
            assertThatThrownBy(() -> c.validateTargets(body)).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> c.requestStatus(UUID.randomUUID())).isInstanceOf(AccessDeniedException.class);
        }
        for (String ok : new String[]{"ANNOUNCEMENT_SEND_TENANT", "ANNOUNCEMENT_SEND_ASSIGNED"}) {
            ManualAnnouncementController c = as(ok);
            c.validateTargets(body);
            c.requestStatus(UUID.randomUUID());
        }
    }

    @Test
    void capabilitiesRequireAuthenticationOnly() {
        assertThat(as().capabilities(null, null)).isNull(); // mock service trả null: chỉ chứng minh không bị chặn
        SecurityContextHolder.clearContext();
        ManualAnnouncementController c = ctx.getBean(ManualAnnouncementController.class);
        assertThatThrownBy(() -> c.capabilities(null, null)).isInstanceOf(org.springframework.security.core.AuthenticationException.class);
    }

    @Test
    void revokeRequiresTheRevokePermissionOnly() {
        UUID id = UUID.randomUUID();
        AnnouncementDTO.RevokeRequest body = new AnnouncementDTO.RevokeRequest("Gửi nhầm lớp", null);
        for (String denied : new String[]{"ANNOUNCEMENT_RETRY", "ANNOUNCEMENT_SEND_TENANT", "ANNOUNCEMENT_READ_ALL", "NOTIFICATION_DELETE"}) {
            ManualAnnouncementController c = as(denied);
            assertThatThrownBy(() -> c.revoke(id, body)).isInstanceOf(AccessDeniedException.class);
        }
        as("ANNOUNCEMENT_REVOKE").revoke(id, body);
    }

    @Test
    void remindUnreadRequiresTheRemindPermissionOnly() {
        AnnouncementDTO.RemindRequest body = new AnnouncementDTO.RemindRequest(UUID.randomUUID().toString(), "PUSH");
        for (String denied : new String[]{"ANNOUNCEMENT_RETRY", "ANNOUNCEMENT_REVOKE", "ANNOUNCEMENT_SEND_TENANT"}) {
            ManualAnnouncementController c = as(denied);
            assertThatThrownBy(() -> c.remindUnread(UUID.randomUUID(), body)).isInstanceOf(AccessDeniedException.class);
        }
        as("ANNOUNCEMENT_REMIND").remindUnread(UUID.randomUUID(), body);
    }
}
