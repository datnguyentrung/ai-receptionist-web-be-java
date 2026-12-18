package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Notification.Notification;
import com.dat.ai_receptionist_web.domain.Notification.NotificationRecipient;
import com.dat.ai_receptionist_web.dto.Notification.NotificationDTO;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementPublishStatus;
import com.dat.ai_receptionist_web.enums.Notification.NotificationType;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.AnnouncementErrorCode;
import com.dat.ai_receptionist_web.mapper.Notification.NotificationMapper;
import com.dat.ai_receptionist_web.mapper.Notification.NotificationRecipientMapper;
import com.dat.ai_receptionist_web.repository.Notification.NotificationRepository;
import com.dat.ai_receptionist_web.testing.TenantTestExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(TenantTestExtension.class)
class AnnouncementPhase1LockdownAndMappingTest {
    private final NotificationRepository repo = mock(NotificationRepository.class);
    private final com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver resolver =
            mock(com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver.class);
    private final NotificationService service = new NotificationService(repo, mock(com.dat.ai_receptionist_web.repository.Security.UserRepository.class),
            mock(com.dat.ai_receptionist_web.repository.Core.UserPersonRepository.class),
            mock(com.dat.ai_receptionist_web.repository.Core.TenantMembershipRepository.class),
            mock(NotificationRecipientService.class), mock(NotificationRecipientEligibilityPolicy.class),
            mock(NotificationDeliveryService.class), Mappers.getMapper(NotificationMapper.class),
            new com.dat.ai_receptionist_web.config.AnnouncementProperties());

    {
        org.springframework.test.util.ReflectionTestUtils.setField(service, "accessContextResolver", resolver);
    }

    private void denied(Runnable r) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED));
    }

    @Test
    void legacyPostCannotCreateAnnouncementRows() {
        UUID u = UUID.randomUUID();
        denied(() -> service.create(new NotificationDTO.CreateRequest("t", "b", NotificationType.ANNOUNCEMENT, "X", "1", "{}",
                Set.of(u), null, null, null, "MANUAL_ANNOUNCEMENT", null)));
        denied(() -> service.create(new NotificationDTO.CreateRequest("t", "b", NotificationType.SYSTEM, "X", "1", "{}",
                Set.of(u), null, null, null, "URGENT_ANNOUNCEMENT", null)));
        verify(repo, never()).save(any());
    }

    @Test
    void legacyPutAndDeleteRefuseAnnouncementRowsButNotOtherNotifications() {
        UUID id = UUID.randomUUID();
        Notification ann = Notification.builder().notificationId(id).notificationKey("MANUAL_ANNOUNCEMENT")
                .publishStatus(AnnouncementPublishStatus.COMPLETED).build();
        ann.setTenantId(TenantContext.DEFAULT_TENANT_ID);
        when(repo.findById(id)).thenReturn(Optional.of(ann));
        denied(() -> service.update(id, new NotificationDTO.UpdateRequest("t", "b", NotificationType.ANNOUNCEMENT, "X", "1", "{}")));
        denied(() -> service.delete(id));
        verify(repo, never()).delete(any());
        verify(repo, never()).save(any());

        UUID otherId = UUID.randomUUID();
        Notification plain = Notification.builder().notificationId(otherId).notificationKey("COURSE_SCHEDULE_CHANGED").title("t").body("b").build();
        plain.setTenantId(TenantContext.DEFAULT_TENANT_ID);
        when(repo.findById(otherId)).thenReturn(Optional.of(plain));
        service.delete(otherId);
        verify(repo).delete(plain);
    }

    @Test
    void mineResponseExposesUrgentFlagAndRevokedPlaceholder() {
        NotificationRecipientMapper mapper = Mappers.getMapper(NotificationRecipientMapper.class);
        Notification urgent = Notification.builder().notificationId(UUID.randomUUID()).notificationKey("URGENT_ANNOUNCEMENT").build();
        Notification normal = Notification.builder().notificationId(UUID.randomUUID()).notificationKey("MANUAL_ANNOUNCEMENT").build();
        assertThat(mapper.toMineResponse(NotificationRecipient.builder().notification(urgent).build()).urgent()).isTrue();
        var n = mapper.toMineResponse(NotificationRecipient.builder().notification(normal).build());
        assertThat(n.urgent()).isFalse();
        assertThat(n.revoked()).isFalse();
    }

    @Test
    void v83IsAdditiveGinIndexOnAudienceSpecAndV82IsNotRewritten() throws Exception {
        String sql = Files.readString(Path.of("src/main/resources/db/migration/V83__announcement_target_filter_index.sql"));
        assertThat(sql).contains("CREATE INDEX IF NOT EXISTS idx_notification_audience_spec_gin")
                .contains("USING GIN (audience_spec jsonb_path_ops)").contains("WHERE audience_spec IS NOT NULL")
                .doesNotContainIgnoringCase("DROP ").doesNotContainIgnoringCase("DELETE ")
                .doesNotContainIgnoringCase("UPDATE ").doesNotContainIgnoringCase("ALTER TABLE");
        assertThat(Files.readString(Path.of("src/main/resources/db/migration/V82__manual_announcement_extension.sql")))
                .doesNotContain("idx_notification_audience_spec_gin");
    }

    // ---- security review fixes: H1 / H2 / M3

    private com.dat.ai_receptionist_web.service.Security.access.AccessContext ctx(
            com.dat.ai_receptionist_web.enums.Security.PermissionDefinition... perms) {
        Set<String> codes = new java.util.HashSet<>();
        for (var p : perms) codes.add(p.getCode());
        return new com.dat.ai_receptionist_web.service.Security.access.AccessContext(UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), com.dat.ai_receptionist_web.enums.Security.RelationshipType.OWNER, Set.of(), codes);
    }

    @Test
    void httpCreateRejectsRoleAndPermissionBroadcastWithoutTenantWidePermission() {
        when(resolver.current()).thenReturn(ctx(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition.NOTIFICATION_CREATE));
        denied(() -> service.create(new NotificationDTO.CreateRequest("Khẩn", "b", NotificationType.SYSTEM, "X", "1", "{}",
                null, null, Set.of("GUARDIAN"), null, null, null)));
        denied(() -> service.create(new NotificationDTO.CreateRequest("Khẩn", "b", NotificationType.SYSTEM, "X", "1", "{}",
                null, null, null, Set.of("ANY_PERMISSION"), null, null)));
        verify(repo, never()).save(any());
    }

    @Test
    void legacyListExcludesAnnouncementsAndGetNeedsReadAll() {
        when(repo.findLegacyVisible(any())).thenReturn(org.springframework.data.domain.Page.empty());
        service.list(org.springframework.data.domain.Pageable.unpaged());
        verify(repo).findLegacyVisible(any());
        verify(repo, never()).findAll(any(org.springframework.data.domain.Pageable.class));

        UUID id = UUID.randomUUID();
        Notification ann = Notification.builder().notificationId(id).notificationKey("URGENT_ANNOUNCEMENT").title("t").body("b").build();
        ann.setTenantId(TenantContext.DEFAULT_TENANT_ID);
        when(repo.findById(id)).thenReturn(Optional.of(ann));
        when(resolver.current()).thenReturn(ctx(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition.NOTIFICATION_READ));
        denied(() -> service.get(id));
        when(resolver.current()).thenReturn(ctx(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition.ANNOUNCEMENT_READ_ALL));
        assertThat(service.get(id)).isNotNull();
    }

    @Test
    void legacyRecipientCrudCannotTouchAnnouncementRecipients() {
        var recipientRepo = mock(com.dat.ai_receptionist_web.repository.Notification.NotificationRecipientRepository.class);
        var recipientService = new NotificationRecipientService(recipientRepo,
                Mappers.getMapper(NotificationRecipientMapper.class), repo,
                mock(com.dat.ai_receptionist_web.repository.Security.UserRepository.class),
                mock(com.dat.ai_receptionist_web.repository.Core.PersonRepository.class),
                mock(com.dat.ai_receptionist_web.repository.Core.UserPersonRepository.class),
                mock(com.dat.ai_receptionist_web.repository.Core.TenantMembershipRepository.class),
                mock(NotificationRecipientEligibilityPolicy.class), resolver);
        Notification ann = Notification.builder().notificationId(UUID.randomUUID()).notificationKey("MANUAL_ANNOUNCEMENT").build();
        ann.setTenantId(TenantContext.DEFAULT_TENANT_ID);
        when(repo.findById(ann.getNotificationId())).thenReturn(Optional.of(ann));
        NotificationRecipient row = NotificationRecipient.builder().notification(ann).build();
        UUID rid = UUID.randomUUID();
        when(recipientRepo.findById(rid)).thenReturn(Optional.of(row));

        denied(() -> recipientService.create(new com.dat.ai_receptionist_web.dto.Notification.NotificationRecipientDTO.CreateRequest(
                ann.getNotificationId(), UUID.randomUUID(), null)));
        denied(() -> recipientService.update(rid, new com.dat.ai_receptionist_web.dto.Notification.NotificationRecipientDTO.UpdateRequest(
                true, null, com.dat.ai_receptionist_web.enums.Notification.NotificationRecipientStatus.SENT)));
        denied(() -> recipientService.delete(rid));
        assertThatThrownBy(() -> recipientService.get(rid)).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(
                        com.dat.ai_receptionist_web.error.code.NotificationErrorCode.NOTIFICATION_RECIPIENT_NOT_FOUND));
        verify(recipientRepo, never()).save(any());
    }
}
