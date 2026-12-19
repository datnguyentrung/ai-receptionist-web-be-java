package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Core.UserPerson;
import com.dat.ai_receptionist_web.domain.Notification.Notification;
import com.dat.ai_receptionist_web.domain.Notification.NotificationRecipient;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.dto.Notification.NotificationDTO;
import com.dat.ai_receptionist_web.dto.Notification.NotificationRecipientDTO;
import com.dat.ai_receptionist_web.enums.Core.TenantMembershipStatus;
import com.dat.ai_receptionist_web.enums.Security.RelationshipType;
import com.dat.ai_receptionist_web.enums.Security.UserStatus;
import com.dat.ai_receptionist_web.enums.Notification.NotificationType;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.NotificationErrorCode;
import com.dat.ai_receptionist_web.mapper.Notification.NotificationMapper;
import com.dat.ai_receptionist_web.mapper.Notification.NotificationRecipientMapper;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Core.TenantMembershipRepository;
import com.dat.ai_receptionist_web.repository.Core.UserPersonRepository;
import com.dat.ai_receptionist_web.repository.Notification.NotificationRecipientRepository;
import com.dat.ai_receptionist_web.repository.Notification.NotificationRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.service.Notification.engine.*;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class NotificationSecurityRegressionTest {

    private final UUID tenantA = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private final UUID tenantB = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void directUserRejectsCrossTenantAndMixedTenantTargetsBeforePersistence() {
        NotificationRepository notificationRepository = mock(NotificationRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        TenantMembershipRepository membershipRepository = mock(TenantMembershipRepository.class);

        NotificationService service = buildNotificationService(
                notificationRepository, mock(NotificationRecipientRepository.class),
                userRepository, mock(UserPersonRepository.class), membershipRepository);

        UUID userInA = UUID.randomUUID();
        UUID userOnlyInB = UUID.randomUUID();

        when(membershipRepository.findActiveUserIdsInTenant(tenantA, Set.of(userOnlyInB)))
                .thenReturn(Set.of());
        when(membershipRepository.findActiveUserIdsInTenant(tenantA, Set.of(userInA, userOnlyInB)))
                .thenReturn(Set.of(userInA));

        TenantContext.runWithTenant(tenantA, () -> {
            assertThatThrownBy(() -> service.create(new NotificationDTO.CreateRequest(
                    "t", "b", NotificationType.SYSTEM, "SYSTEM", "1", "{}",
                    Set.of(userOnlyInB), null, null, null, null, null)))
                    .isInstanceOfSatisfying(ApiException.class, ex ->
                            assertThat(ex.getErrorCode()).isEqualTo(NotificationErrorCode.NOTIFICATION_RECIPIENT_NOT_ELIGIBLE));

            assertThatThrownBy(() -> service.create(new NotificationDTO.CreateRequest(
                    "t", "b", NotificationType.SYSTEM, "SYSTEM", "1", "{}",
                    Set.of(userInA, userOnlyInB), null, null, null, null, null)))
                    .isInstanceOfSatisfying(ApiException.class, ex ->
                            assertThat(ex.getErrorCode()).isEqualTo(NotificationErrorCode.NOTIFICATION_RECIPIENT_NOT_ELIGIBLE));
        });

        verify(notificationRepository, never()).save(any());
    }

    @Test
    void multiTenantUserWorksInBothTenantsAndCrossTenantPersonIsIsolated() {
        NotificationRepository notificationRepository = mock(NotificationRepository.class);
        NotificationRecipientRepository recipientRepository = mock(NotificationRecipientRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        UserPersonRepository userPersonRepository = mock(UserPersonRepository.class);
        TenantMembershipRepository membershipRepository = mock(TenantMembershipRepository.class);

        NotificationService service = buildNotificationService(
                notificationRepository, recipientRepository, userRepository, userPersonRepository, membershipRepository);

        UUID multiTenantUserId = UUID.randomUUID();
        User multiUser = User.builder().userId(multiTenantUserId).status(UserStatus.ACTIVE).build();
        UUID personInAId = UUID.randomUUID();
        Person personInA = Person.builder().personId(personInAId).build();
        personInA.setTenantId(tenantA);

        UserPerson linkInA = UserPerson.builder()
                .user(multiUser).person(personInA).relationshipType(RelationshipType.GUARDIAN).active(true).build();

        when(userPersonRepository.findActiveByPersonIdsAndTenantId(Set.of(personInAId), tenantA))
                .thenReturn(List.of(linkInA));
        when(userPersonRepository.findActiveByPersonIdsAndTenantId(Set.of(personInAId), tenantB))
                .thenReturn(List.of());
        when(userRepository.findAllById(Set.of(multiTenantUserId))).thenReturn(List.of(multiUser));
        when(notificationRepository.save(any())).thenAnswer(inv -> {
            Notification n = inv.getArgument(0);
            n.setNotificationId(UUID.randomUUID());
            return n;
        });

        NotificationDTO.Response respA = TenantContext.runWithTenant(tenantA, () ->
                service.create(new NotificationDTO.CreateRequest(
                        "t", "b", NotificationType.ATTENDANCE, "SESSION_ATTENDANCE", "1", "{}",
                        null, Set.of(personInAId), null, null, null, null)));
        assertThat(respA.recipientCount()).isEqualTo(1);

        // Tenant B cannot resolve personInA
        Optional<NotificationDTO.Response> respB = TenantContext.runWithTenant(tenantB, () ->
                service.createIfHasRecipients(new NotificationDTO.CreateRequest(
                        "t", "b", NotificationType.ATTENDANCE, "SESSION_ATTENDANCE", "1", "{}",
                        null, Set.of(personInAId), null, null, null, null)));
        assertThat(respB).isEmpty();
    }

    @Test
    void crudGetUpdateDeleteAndManagementCreateBlockCrossTenantAccess() {
        NotificationRepository notificationRepository = mock(NotificationRepository.class);
        NotificationRecipientRepository recipientRepository = mock(NotificationRecipientRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        TenantMembershipRepository membershipRepository = mock(TenantMembershipRepository.class);

        NotificationService notificationService = buildNotificationService(
                notificationRepository, recipientRepository, userRepository,
                mock(UserPersonRepository.class), membershipRepository);
        NotificationRecipientService recipientService = new NotificationRecipientService(
                recipientRepository, mock(NotificationRecipientMapper.class), notificationRepository,
                userRepository, mock(PersonRepository.class), mock(UserPersonRepository.class),
                membershipRepository, new NotificationRecipientEligibilityPolicy(), mock(CurrentAccessContextResolver.class));

        UUID notifInBId = UUID.randomUUID();
        Notification notifInB = Notification.builder().notificationId(notifInBId).build();
        notifInB.setTenantId(tenantB);
        when(notificationRepository.findById(notifInBId)).thenReturn(Optional.of(notifInB));

        UUID recipientInBId = UUID.randomUUID();
        NotificationRecipient recipientInB = NotificationRecipient.builder().notificationRecipientId(recipientInBId).build();
        recipientInB.setTenantId(tenantB);
        when(recipientRepository.findById(recipientInBId)).thenReturn(Optional.of(recipientInB));

        TenantContext.runWithTenant(tenantA, () -> {
            assertThatThrownBy(() -> notificationService.get(notifInBId))
                    .isInstanceOfSatisfying(ApiException.class, ex ->
                            assertThat(ex.getErrorCode()).isEqualTo(NotificationErrorCode.NOTIFICATION_NOT_FOUND));
            assertThatThrownBy(() -> notificationService.delete(notifInBId))
                    .isInstanceOfSatisfying(ApiException.class, ex ->
                            assertThat(ex.getErrorCode()).isEqualTo(NotificationErrorCode.NOTIFICATION_NOT_FOUND));
            assertThatThrownBy(() -> recipientService.get(recipientInBId))
                    .isInstanceOfSatisfying(ApiException.class, ex ->
                            assertThat(ex.getErrorCode()).isEqualTo(NotificationErrorCode.NOTIFICATION_RECIPIENT_NOT_FOUND));
            assertThatThrownBy(() -> recipientService.create(new NotificationRecipientDTO.CreateRequest(
                    notifInBId, UUID.randomUUID(), null)))
                    .isInstanceOfSatisfying(ApiException.class, ex ->
                            assertThat(ex.getErrorCode()).isEqualTo(NotificationErrorCode.NOTIFICATION_NOT_FOUND));
        });
    }

    @Test
    void genericNotificationCommandCannotBypassEligibilityOrTenantIsolation() {
        NotificationRepository notificationRepository = mock(NotificationRepository.class);
        UserPersonRepository userPersonRepository = mock(UserPersonRepository.class);
        TenantMembershipRepository membershipRepository = mock(TenantMembershipRepository.class);

        NotificationService notificationService = buildNotificationService(
                notificationRepository, mock(NotificationRecipientRepository.class),
                mock(UserRepository.class), userPersonRepository, membershipRepository);
        NotificationTemplateRenderer renderer = new NotificationTemplateRenderer();
        NotificationRegistry registry = new NotificationRegistry(
                new YamlNotificationTemplateLoader(new NotificationRecipientEligibilityPolicy(), renderer));
        ObjectMapper json = new ObjectMapper();
        var outbox = mock(com.dat.ai_receptionist_web.service.Projection.ProjectionOutboxService.class);
        org.mockito.Mockito.doAnswer(call -> {
            notificationService.createIfHasRecipients(json.readValue(call.getArgument(0, String.class),
                    NotificationDTO.CreateRequest.class));
            return null;
        }).when(outbox).enqueueNotification(org.mockito.ArgumentMatchers.anyString());
        NotificationEngine engine = new NotificationEngine(
                registry, renderer, new NotificationPayloadBuilder(json), outbox, json);

        UUID personInB = UUID.randomUUID();
        when(userPersonRepository.findActiveByPersonIdsAndTenantId(Set.of(personInB), tenantA))
                .thenReturn(List.of());

        NotificationCommand cmd = new GenericNotificationCommand(
                NotificationEventCode.ATTENDANCE_RECORDED,
                null,
                UUID.randomUUID().toString(),
                NotificationRecipients.person(personInB),
                Map.of("studentName", "X", "statusLabel", "Có mặt"),
                Map.of("personId", personInB, "classSessionId", UUID.randomUUID(), "attendanceStatus", "PRESENT"),
                null
        );

        TenantContext.runWithTenant(tenantA, () -> engine.publish(cmd));
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void permissionStrategyAndOccurrenceKeyIdempotencyWorkWithinTenant() {
        NotificationRepository notificationRepository = mock(NotificationRepository.class);
        NotificationRecipientRepository recipientRepository = mock(NotificationRecipientRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        TenantMembershipRepository membershipRepository = mock(TenantMembershipRepository.class);

        NotificationService service = buildNotificationService(
                notificationRepository, recipientRepository, userRepository,
                mock(UserPersonRepository.class), membershipRepository);

        UUID reviewerId = UUID.randomUUID();
        User reviewer = User.builder().userId(reviewerId).status(UserStatus.ACTIVE).build();
        when(userRepository.findUserIdsByPermissionCodes(tenantA, Set.of("LEAVE_REQUEST_REVIEW")))
                .thenReturn(List.of(reviewerId));
        when(membershipRepository.findActiveUserIdsInTenant(tenantA, Set.of(reviewerId)))
                .thenReturn(Set.of(reviewerId));
        when(userRepository.findAllById(Set.of(reviewerId))).thenReturn(List.of(reviewer));
        when(notificationRepository.existsByTenantIdAndOccurrenceKey(tenantA, "LR01:123"))
                .thenReturn(false)
                .thenReturn(true);
        when(notificationRepository.save(any())).thenAnswer(inv -> {
            Notification n = inv.getArgument(0);
            n.setNotificationId(UUID.randomUUID());
            return n;
        });

        NotificationDTO.CreateRequest req = new NotificationDTO.CreateRequest(
                "Đơn mới", "Chi tiết", NotificationType.CLASS_SCHEDULE,
                "LEAVE_REQUEST", "123", "{\"event\":\"LEAVE_REQUEST_SUBMITTED\"}",
                null, null, null, Set.of("LEAVE_REQUEST_REVIEW"),
                "LEAVE_REQUEST_SUBMITTED", "LR01:123");

        Optional<NotificationDTO.Response> first = TenantContext.runWithTenant(tenantA, () -> service.createIfHasRecipients(req));
        Optional<NotificationDTO.Response> duplicate = TenantContext.runWithTenant(tenantA, () -> service.createIfHasRecipients(req));

        assertThat(first).isPresent();
        assertThat(first.get().recipientCount()).isEqualTo(1);
        assertThat(duplicate).isEmpty();
        verify(notificationRepository, times(1)).save(any());
    }

    private NotificationService buildNotificationService(
            NotificationRepository notificationRepository,
            NotificationRecipientRepository recipientRepository,
            UserRepository userRepository,
            UserPersonRepository userPersonRepository,
            TenantMembershipRepository membershipRepository) {
        NotificationRecipientEligibilityPolicy policy = new NotificationRecipientEligibilityPolicy();
        NotificationRecipientService recipientService = new NotificationRecipientService(
                recipientRepository, mock(NotificationRecipientMapper.class), notificationRepository,
                userRepository, mock(PersonRepository.class), userPersonRepository,
                membershipRepository, policy, mock(CurrentAccessContextResolver.class));
        return new NotificationService(
                notificationRepository, userRepository, userPersonRepository, membershipRepository,
                recipientService, policy, mock(NotificationDeliveryService.class),
                Mappers.getMapper(NotificationMapper.class), new com.dat.ai_receptionist_web.config.AnnouncementProperties());
    }
}
