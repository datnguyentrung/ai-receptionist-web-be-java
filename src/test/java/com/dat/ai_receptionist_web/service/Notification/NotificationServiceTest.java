package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Core.UserPerson;
import com.dat.ai_receptionist_web.domain.Notification.Notification;
import com.dat.ai_receptionist_web.domain.Notification.NotificationRecipient;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.dto.Notification.NotificationDTO;
import com.dat.ai_receptionist_web.enums.Security.RelationshipType;
import com.dat.ai_receptionist_web.enums.Notification.NotificationType;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.NotificationErrorCode;
import com.dat.ai_receptionist_web.mapper.Notification.NotificationMapper;
import com.dat.ai_receptionist_web.repository.Core.TenantMembershipRepository;
import com.dat.ai_receptionist_web.repository.Core.UserPersonRepository;
import com.dat.ai_receptionist_web.repository.Notification.NotificationRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.service.Notification.NotificationRecipientEligibilityPolicy.TargetSource;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.dat.ai_receptionist_web.service.Notification.NotificationRecipientEligibilityPolicy.EligibilityResult.ALLOW;
import static com.dat.ai_receptionist_web.service.Notification.NotificationRecipientEligibilityPolicy.EligibilityResult.UNSUPPORTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@org.junit.jupiter.api.extension.ExtendWith(com.dat.ai_receptionist_web.testing.TenantTestExtension.class)
class NotificationServiceTest {

    @Test
    void createDirectUserCreatesAccountLevelRecipient() {
        NotificationRepository notificationRepository = mock(NotificationRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        UserPersonRepository userPersonRepository = mock(UserPersonRepository.class);
        TenantMembershipRepository tenantMembershipRepository = mock(TenantMembershipRepository.class);
        NotificationRecipientService recipientService = mock(NotificationRecipientService.class);
        NotificationDeliveryService deliveryService = mock(NotificationDeliveryService.class);

        NotificationService service = new NotificationService(
                notificationRepository,
                userRepository,
                userPersonRepository,
                tenantMembershipRepository,
                recipientService,
                mock(NotificationRecipientEligibilityPolicy.class),
                deliveryService,
                Mappers.getMapper(NotificationMapper.class),
                new com.dat.ai_receptionist_web.config.AnnouncementProperties());

        UUID userId = UUID.randomUUID();
        User user = User.builder().userId(userId).build();
        when(tenantMembershipRepository.findActiveUserIdsInTenant(any(), eq(Set.of(userId))))
                .thenReturn(Set.of(userId));
        when(userRepository.findAllById(Set.of(userId))).thenReturn(List.of(user));
        when(notificationRepository.save(any(Notification.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(recipientService.createRecipient(any(), eq(user), isNull(), any(), isNull(), eq(ALLOW)))
                .thenAnswer(invocation -> NotificationRecipient.builder()
                        .notification(invocation.getArgument(0))
                        .recipientUser(user)
                        .build());

        NotificationDTO.Response response = service.create(new NotificationDTO.CreateRequest(
                "title", "body", NotificationType.CLASS_SCHEDULE, "COURSE_SCHEDULE_CHANGE",
                UUID.randomUUID().toString(), "{}", Set.of(userId), null, null, null, null, null));

        assertThat(response.recipientCount()).isEqualTo(1);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Iterable<NotificationRecipient>> captor = ArgumentCaptor.forClass(Iterable.class);
        verify(recipientService).saveAll(captor.capture());
        NotificationRecipient recipient = captor.getValue().iterator().next();
        assertThat(recipient.getRecipientUser().getUserId()).isEqualTo(userId);
        assertThat(recipient.getContextPerson()).isNull();
        verify(deliveryService).signalAfterCommit();
    }

    @Test
    void createRoleTargetCreatesAccountLevelRecipients() {
        NotificationRepository notificationRepository = mock(NotificationRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        TenantMembershipRepository tenantMembershipRepository = mock(TenantMembershipRepository.class);
        NotificationRecipientService recipientService = mock(NotificationRecipientService.class);

        NotificationService service = new NotificationService(
                notificationRepository,
                userRepository,
                mock(UserPersonRepository.class),
                tenantMembershipRepository,
                recipientService,
                mock(NotificationRecipientEligibilityPolicy.class),
                mock(NotificationDeliveryService.class),
                Mappers.getMapper(NotificationMapper.class),
                new com.dat.ai_receptionist_web.config.AnnouncementProperties());

        // HTTP create theo role chỉ được phép với quyền gửi toàn tenant (review bảo mật H1).
        var resolver = mock(com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver.class);
        when(resolver.current()).thenReturn(new com.dat.ai_receptionist_web.service.Security.access.AccessContext(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                com.dat.ai_receptionist_web.enums.Security.RelationshipType.OWNER, Set.of(),
                Set.of(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition.ANNOUNCEMENT_SEND_TENANT.getCode())));
        org.springframework.test.util.ReflectionTestUtils.setField(service, "accessContextResolver", resolver);

        UUID userId = UUID.randomUUID();
        User user = User.builder().userId(userId).build();
        when(userRepository.findUserIdsByRoleCodes(any(), eq(Set.of("SYSTEM_ADMIN")))).thenReturn(List.of(userId));
        when(tenantMembershipRepository.findActiveUserIdsInTenant(any(), eq(Set.of(userId))))
                .thenReturn(Set.of(userId));
        when(userRepository.findAllById(Set.of(userId))).thenReturn(List.of(user));
        when(notificationRepository.save(any(Notification.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(recipientService.createRecipient(any(), eq(user), isNull(), any(), isNull(), eq(ALLOW)))
                .thenReturn(NotificationRecipient.builder().recipientUser(user).build());

        NotificationDTO.Response response = service.create(new NotificationDTO.CreateRequest(
                "schedule changed", "body", NotificationType.CLASS_SCHEDULE, "COURSE_SCHEDULE_CHANGE",
                UUID.randomUUID().toString(), "{}", null, null, Set.of("system_admin"), null, null, null));

        assertThat(response.recipientCount()).isEqualTo(1);
        verify(recipientService).createRecipient(any(), eq(user), isNull(), any(), isNull(), eq(ALLOW));
    }

    @Test
    void unsupportedPersonTargetFailsBeforeSideEffects() {
        NotificationRepository notificationRepository = mock(NotificationRepository.class);
        UserPersonRepository userPersonRepository = mock(UserPersonRepository.class);
        NotificationRecipientEligibilityPolicy eligibilityPolicy = mock(NotificationRecipientEligibilityPolicy.class);

        NotificationService service = new NotificationService(
                notificationRepository,
                mock(UserRepository.class),
                userPersonRepository,
                mock(TenantMembershipRepository.class),
                mock(NotificationRecipientService.class),
                eligibilityPolicy,
                mock(NotificationDeliveryService.class),
                mock(NotificationMapper.class),
                new com.dat.ai_receptionist_web.config.AnnouncementProperties());

        UUID personId = UUID.randomUUID();
        UserPerson candidate = UserPerson.builder()
                .user(User.builder().userId(UUID.randomUUID()).build())
                .person(Person.builder().personId(personId).build())
                .relationshipType(RelationshipType.GUARDIAN)
                .active(true)
                .build();
        when(userPersonRepository.findActiveByPersonIdsAndTenantId(eq(Set.of(personId)), any()))
                .thenReturn(List.of(candidate));
        when(eligibilityPolicy.decide(any())).thenReturn(UNSUPPORTED);

        assertThatThrownBy(() -> service.create(new NotificationDTO.CreateRequest(
                "title", "body", NotificationType.ATTENDANCE, "STUDENT_CHECK_IN",
                UUID.randomUUID().toString(), "{}", null, Set.of(personId), null, null, null, null)))
                .isInstanceOfSatisfying(ApiException.class, exception ->
                        assertThat(exception.getErrorCode())
                                .isEqualTo(NotificationErrorCode.NOTIFICATION_RECIPIENT_NOT_ELIGIBLE))
                .isInstanceOfSatisfying(ApiException.class, exception ->
                        assertThat(exception.responseDetail())
                                .isEqualTo(NotificationRecipientService.UNSUPPORTED_DETAIL));

        verify(notificationRepository, never()).save(any());
    }

    @Test
    void mixedUnsupportedPersonTargetFailsWithoutPartialDirectRecipient() {
        NotificationRepository notificationRepository = mock(NotificationRepository.class);
        UserPersonRepository userPersonRepository = mock(UserPersonRepository.class);
        TenantMembershipRepository tenantMembershipRepository = mock(TenantMembershipRepository.class);
        UUID directUserId = UUID.randomUUID();
        when(tenantMembershipRepository.findActiveUserIdsInTenant(any(), eq(Set.of(directUserId))))
                .thenReturn(Set.of(directUserId));

        NotificationService service = new NotificationService(
                notificationRepository,
                mock(UserRepository.class),
                userPersonRepository,
                tenantMembershipRepository,
                mock(NotificationRecipientService.class),
                new NotificationRecipientEligibilityPolicy(),
                mock(NotificationDeliveryService.class),
                mock(NotificationMapper.class),
                new com.dat.ai_receptionist_web.config.AnnouncementProperties());

        when(userPersonRepository.findActiveByPersonIdsAndTenantId(anySet(), any())).thenReturn(List.of(UserPerson.builder()
                .user(User.builder().userId(UUID.randomUUID()).build())
                .person(Person.builder().personId(UUID.randomUUID()).build())
                .relationshipType(RelationshipType.OWNER)
                .active(true)
                .build()));

        assertThatThrownBy(() -> service.create(new NotificationDTO.CreateRequest(
                "title", "body", NotificationType.SYSTEM, "SYSTEM", "1", "{}",
                Set.of(directUserId), Set.of(UUID.randomUUID()), null, null, null, null)))
                .isInstanceOf(ApiException.class);

        verify(notificationRepository, never()).save(any());
    }

    @Test
    void createPersonTargetFiltersDeniedAndCreatesContextRecipients() {
        NotificationRepository notificationRepository = mock(NotificationRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        UserPersonRepository userPersonRepository = mock(UserPersonRepository.class);
        NotificationRecipientService recipientService = mock(NotificationRecipientService.class);
        NotificationDeliveryService deliveryService = mock(NotificationDeliveryService.class);

        NotificationService service = new NotificationService(
                notificationRepository,
                userRepository,
                userPersonRepository,
                mock(TenantMembershipRepository.class),
                recipientService,
                new NotificationRecipientEligibilityPolicy(),
                deliveryService,
                Mappers.getMapper(NotificationMapper.class),
                new com.dat.ai_receptionist_web.config.AnnouncementProperties());

        UUID personId = UUID.randomUUID();
        UUID guardianUserId = UUID.randomUUID();
        UUID managerUserId = UUID.randomUUID();
        Person person = Person.builder().personId(personId).build();
        User guardianUser = User.builder().userId(guardianUserId).build();
        User managerUser = User.builder().userId(managerUserId).build();

        UserPerson guardianCandidate = UserPerson.builder()
                .user(guardianUser)
                .person(person)
                .relationshipType(RelationshipType.GUARDIAN)
                .active(true)
                .build();
        UserPerson managerCandidate = UserPerson.builder()
                .user(managerUser)
                .person(person)
                .relationshipType(RelationshipType.MANAGER)
                .active(true)
                .build();

        when(userPersonRepository.findActiveByPersonIdsAndTenantId(eq(Set.of(personId)), any()))
                .thenReturn(List.of(guardianCandidate, managerCandidate));
        when(userRepository.findAllById(Set.of(guardianUserId))).thenReturn(List.of(guardianUser));
        when(notificationRepository.save(any(Notification.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(recipientService.createRecipient(any(), eq(guardianUser), eq(person), eq(TargetSource.PERSON), eq(guardianCandidate), eq(ALLOW)))
                .thenReturn(NotificationRecipient.builder()
                        .recipientUser(guardianUser)
                        .contextPerson(person)
                        .build());

        NotificationDTO.Response response = service.create(new NotificationDTO.CreateRequest(
                "title", "body", NotificationType.ATTENDANCE, "SESSION_ATTENDANCE",
                UUID.randomUUID().toString(), "{}", null, Set.of(personId), null, null, null, null));

        assertThat(response.recipientCount()).isEqualTo(1);
        verify(recipientService).createRecipient(any(), eq(guardianUser), eq(person), eq(TargetSource.PERSON), eq(guardianCandidate), eq(ALLOW));
        verify(recipientService, never()).createRecipient(any(), eq(managerUser), any(), any(), any(), any());
        verify(deliveryService).signalAfterCommit();
    }

    @Test
    void createIfHasRecipientsReturnsEmptyWhenNoEligiblePersonTargets() {
        NotificationRepository notificationRepository = mock(NotificationRepository.class);
        UserPersonRepository userPersonRepository = mock(UserPersonRepository.class);

        NotificationService service = new NotificationService(
                notificationRepository,
                mock(UserRepository.class),
                userPersonRepository,
                mock(TenantMembershipRepository.class),
                mock(NotificationRecipientService.class),
                new NotificationRecipientEligibilityPolicy(),
                mock(NotificationDeliveryService.class),
                Mappers.getMapper(NotificationMapper.class),
                new com.dat.ai_receptionist_web.config.AnnouncementProperties());

        UUID personId = UUID.randomUUID();
        when(userPersonRepository.findActiveByPersonIdsAndTenantId(eq(Set.of(personId)), any())).thenReturn(List.of());

        Optional<NotificationDTO.Response> response = service.createIfHasRecipients(new NotificationDTO.CreateRequest(
                "title", "body", NotificationType.ATTENDANCE, "SESSION_ATTENDANCE",
                UUID.randomUUID().toString(), "{}", null, Set.of(personId), null, null, null, null));

        assertThat(response).isEmpty();
        verify(notificationRepository, never()).save(any());
    }
}
