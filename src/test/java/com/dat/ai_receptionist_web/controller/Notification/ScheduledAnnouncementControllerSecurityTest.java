package com.dat.ai_receptionist_web.controller.Notification;

import com.dat.ai_receptionist_web.dto.Notification.AnnouncementDTO;
import com.dat.ai_receptionist_web.service.Notification.ScheduledAnnouncementService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class ScheduledAnnouncementControllerSecurityTest {
    @Configuration
    @EnableMethodSecurity
    static class Config {
        @Bean ScheduledAnnouncementController controller(ScheduledAnnouncementService s) { return new ScheduledAnnouncementController(s); }
    }

    private AnnotationConfigApplicationContext ctx;

    private ScheduledAnnouncementController as(String... authorities) {
        if (ctx == null) {
            ctx = new AnnotationConfigApplicationContext();
            ctx.getBeanFactory().registerSingleton("service", mock(ScheduledAnnouncementService.class));
            ctx.register(Config.class);
            ctx.refresh();
        }
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("u", "p", authorities));
        return ctx.getBean(ScheduledAnnouncementController.class);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        if (ctx != null) ctx.close();
    }

    @Test
    void createAndUpdateNeedASendPermissionButReadersMayListAndCancelTheirOwn() {
        AnnouncementDTO.ScheduleRequest body = new AnnouncementDTO.ScheduleRequest("t", "b", false, List.of(), null,
                LocalDateTime.now().plusHours(1).withNano(0).toString(), UUID.randomUUID().toString());
        for (String denied : new String[]{"SESSION_ATTENDANCE_CREATE", "ANNOUNCEMENT_READ_ALL", "ANNOUNCEMENT_REVOKE", "NOTIFICATION_CREATE"}) {
            ScheduledAnnouncementController c = as(denied);
            assertThatThrownBy(() -> c.create(body)).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> c.update(UUID.randomUUID(), body)).isInstanceOf(AccessDeniedException.class);
        }
        for (String ok : new String[]{"ANNOUNCEMENT_SEND_TENANT", "ANNOUNCEMENT_SEND_ASSIGNED"}) {
            ScheduledAnnouncementController c = as(ok);
            c.create(body);
            c.update(UUID.randomUUID(), body);
        }
        as("ANNOUNCEMENT_READ_ALL").list(null, 0, 20);
        as("ANNOUNCEMENT_READ_ALL").cancel(UUID.randomUUID());
        assertThatThrownBy(() -> as("ANNOUNCEMENT_RETRY").list(null, 0, 20)).isInstanceOf(AccessDeniedException.class);
    }
}
