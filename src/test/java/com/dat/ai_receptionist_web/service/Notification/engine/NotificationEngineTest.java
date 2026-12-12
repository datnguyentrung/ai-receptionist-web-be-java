package com.dat.ai_receptionist_web.service.Notification.engine;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Core.UserPerson;
import com.dat.ai_receptionist_web.domain.Notification.Notification;
import com.dat.ai_receptionist_web.domain.Notification.NotificationRecipient;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.domain.Training.LeaveRequest;
import com.dat.ai_receptionist_web.domain.Training.SessionAttendance;
import com.dat.ai_receptionist_web.enums.Security.RelationshipType;
import com.dat.ai_receptionist_web.enums.Training.AttendanceStatus;
import com.dat.ai_receptionist_web.enums.Training.LeaveRequestStatus;
import com.dat.ai_receptionist_web.mapper.Notification.NotificationMapper;
import com.dat.ai_receptionist_web.mapper.Notification.NotificationRecipientMapper;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Core.TenantMembershipRepository;
import com.dat.ai_receptionist_web.repository.Core.UserPersonRepository;
import com.dat.ai_receptionist_web.repository.Notification.NotificationRecipientRepository;
import com.dat.ai_receptionist_web.repository.Notification.NotificationRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.service.Notification.*;
import com.dat.ai_receptionist_web.service.Notification.engine.command.AttendanceRecordedCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.command.FaceCheckInSucceededCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.command.LeaveRequestRejectedCommand;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.*;

class NotificationEngineTest {

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void publishesOnlyAfterBusinessCommitAndPropagatesTenantContext() {
        NotificationTemplateRenderer renderer = new NotificationTemplateRenderer();
        NotificationRegistry registry = new NotificationRegistry(
                new YamlNotificationTemplateLoader(new NotificationRecipientEligibilityPolicy(), renderer));
        NotificationPayloadBuilder payloadBuilder = new NotificationPayloadBuilder(new ObjectMapper());
        NoOpTransactionManager txManager = new NoOpTransactionManager();
        TransactionAfterCommitExecutor executor = new TransactionAfterCommitExecutor(txManager);
        NotificationService notificationService = mock(NotificationService.class);

        NotificationEngine engine = new NotificationEngine(
                registry, renderer, payloadBuilder, executor, notificationService);

        UUID tenantId = UUID.randomUUID();
        UUID personId = UUID.randomUUID();
        SessionAttendance attendance = SessionAttendance.builder()
                .sessionAttendanceId(UUID.randomUUID())
                .person(Person.builder().personId(personId).fullName("Học viên A").build())
                .classSession(ClassSession.builder().classSessionId(UUID.randomUUID()).build())
                .attendanceStatus(AttendanceStatus.PRESENT)
                .build();

        List<UUID> observedTenantIds = new ArrayList<>();
        when(notificationService.createIfHasRecipients(any())).thenAnswer(inv -> {
            observedTenantIds.add(TenantContext.getTenantIdOrNull());
            return Optional.empty();
        });

        TenantContext.runWithTenant(tenantId, () ->
                new TransactionTemplate(txManager).executeWithoutResult(status -> {
                    engine.publish(AttendanceRecordedCommand.from(attendance));
                    verifyNoInteractions(notificationService);
                }));

        verify(notificationService, times(1)).createIfHasRecipients(any());
        assertThat(observedTenantIds).containsExactly(tenantId);
    }

    @Test
    void doesNotPublishWhenBusinessTransactionRollsBack() {
        NotificationTemplateRenderer renderer = new NotificationTemplateRenderer();
        NotificationRegistry registry = new NotificationRegistry(
                new YamlNotificationTemplateLoader(new NotificationRecipientEligibilityPolicy(), renderer));
        NotificationPayloadBuilder payloadBuilder = new NotificationPayloadBuilder(new ObjectMapper());
        NoOpTransactionManager txManager = new NoOpTransactionManager();
        TransactionAfterCommitExecutor executor = new TransactionAfterCommitExecutor(txManager);
        NotificationService notificationService = mock(NotificationService.class);

        NotificationEngine engine = new NotificationEngine(
                registry, renderer, payloadBuilder, executor, notificationService);

        SessionAttendance attendance = SessionAttendance.builder()
                .sessionAttendanceId(UUID.randomUUID())
                .person(Person.builder().personId(UUID.randomUUID()).fullName("Học viên A").build())
                .classSession(ClassSession.builder().classSessionId(UUID.randomUUID()).build())
                .attendanceStatus(AttendanceStatus.PRESENT)
                .build();

        new TransactionTemplate(txManager).executeWithoutResult(status ->
                TenantContext.runWithTenant(UUID.randomUUID(), () -> {
                    engine.publish(AttendanceRecordedCommand.from(attendance));
                    status.setRollbackOnly();
                }));

        verifyNoInteractions(notificationService);
    }

    @Test
    void postCommitExceptionIsSwallowedSoBusinessCommitDoesNotFail() {
        NotificationTemplateRenderer renderer = new NotificationTemplateRenderer();
        NotificationRegistry registry = new NotificationRegistry(
                new YamlNotificationTemplateLoader(new NotificationRecipientEligibilityPolicy(), renderer));
        NotificationPayloadBuilder payloadBuilder = new NotificationPayloadBuilder(new ObjectMapper());
        TransactionAfterCommitExecutor executor = new TransactionAfterCommitExecutor(new NoOpTransactionManager());
        NotificationService notificationService = mock(NotificationService.class);
        when(notificationService.createIfHasRecipients(any())).thenThrow(new RuntimeException("DB hiccup"));

        NotificationEngine engine = new NotificationEngine(
                registry, renderer, payloadBuilder, executor, notificationService);

        SessionAttendance attendance = SessionAttendance.builder()
                .sessionAttendanceId(UUID.randomUUID())
                .person(Person.builder().personId(UUID.randomUUID()).fullName("Học viên A").build())
                .classSession(ClassSession.builder().classSessionId(UUID.randomUUID()).build())
                .attendanceStatus(AttendanceStatus.PRESENT)
                .build();

        assertThatCode(() -> TenantContext.runWithTenant(UUID.randomUUID(), () ->
                engine.publish(AttendanceRecordedCommand.from(attendance))))
                .doesNotThrowAnyException();
        verify(notificationService, times(1)).createIfHasRecipients(any());
    }

    @Test
    void failsFastWhenTenantContextIsMissing() {
        NotificationTemplateRenderer renderer = new NotificationTemplateRenderer();
        NotificationRegistry registry = new NotificationRegistry(
                new YamlNotificationTemplateLoader(new NotificationRecipientEligibilityPolicy(), renderer));
        NotificationEngine engine = new NotificationEngine(
                registry,
                renderer,
                new NotificationPayloadBuilder(new ObjectMapper()),
                mock(TransactionAfterCommitExecutor.class),
                mock(NotificationService.class));

        SessionAttendance attendance = SessionAttendance.builder()
                .sessionAttendanceId(UUID.randomUUID())
                .person(Person.builder().personId(UUID.randomUUID()).fullName("Học viên A").build())
                .classSession(ClassSession.builder().classSessionId(UUID.randomUUID()).build())
                .attendanceStatus(AttendanceStatus.PRESENT)
                .build();

        assertThatThrownBy(() -> engine.publish(AttendanceRecordedCommand.from(attendance)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Tenant context");
    }

    @Test
    void failsFastOnRecipientStrategyMismatch() {
        NotificationTemplateRenderer renderer = new NotificationTemplateRenderer();
        NotificationRegistry registry = new NotificationRegistry(
                new YamlNotificationTemplateLoader(new NotificationRecipientEligibilityPolicy(), renderer));
        NotificationEngine engine = new NotificationEngine(
                registry,
                renderer,
                new NotificationPayloadBuilder(new ObjectMapper()),
                mock(TransactionAfterCommitExecutor.class),
                mock(NotificationService.class));

        NotificationCommand badCommand = new GenericNotificationCommand(
                NotificationEventCode.ATTENDANCE_RECORDED,
                null,
                UUID.randomUUID().toString(),
                NotificationRecipients.user(UUID.randomUUID()),
                Map.of("studentName", "A", "statusLabel", "Có mặt"),
                Map.of("personId", UUID.randomUUID(), "classSessionId", UUID.randomUUID(), "attendanceStatus", "PRESENT"),
                null
        );

        assertThatThrownBy(() -> engine.publish(badCommand))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Recipient strategy mismatch");
    }

    @Test
    @SuppressWarnings("unchecked")
    void endToEndFlowEnforcesEligibilityPolicyAndPreservesContextPerson() {
        NotificationRepository notificationRepository = mock(NotificationRepository.class);
        NotificationRecipientRepository recipientRepository = mock(NotificationRecipientRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        UserPersonRepository userPersonRepository = mock(UserPersonRepository.class);
        TenantMembershipRepository tenantMembershipRepository = mock(TenantMembershipRepository.class);
        NotificationRecipientEligibilityPolicy policy = new NotificationRecipientEligibilityPolicy();
        NotificationRecipientService recipientService = new NotificationRecipientService(
                recipientRepository,
                mock(NotificationRecipientMapper.class),
                notificationRepository,
                userRepository,
                mock(PersonRepository.class),
                userPersonRepository,
                tenantMembershipRepository,
                policy,
                mock(CurrentAccessContextResolver.class)
        );
        NotificationDeliveryService deliveryService = mock(NotificationDeliveryService.class);
        NoOpTransactionManager txManager = new NoOpTransactionManager();
        TransactionAfterCommitExecutor executor = new TransactionAfterCommitExecutor(txManager);

        NotificationService notificationService = new NotificationService(
                notificationRepository,
                userRepository,
                userPersonRepository,
                tenantMembershipRepository,
                recipientService,
                policy,
                deliveryService,
                Mappers.getMapper(NotificationMapper.class),
                executor
        );

        NotificationTemplateRenderer renderer = new NotificationTemplateRenderer();
        NotificationRegistry registry = new NotificationRegistry(
                new YamlNotificationTemplateLoader(policy, renderer));
        NotificationEngine engine = new NotificationEngine(
                registry, renderer, new NotificationPayloadBuilder(new ObjectMapper()), executor, notificationService);

        UUID studentId = UUID.randomUUID();
        UUID guardianUserId = UUID.randomUUID();
        UUID managerUserId = UUID.randomUUID();
        Person student = Person.builder().personId(studentId).fullName("Lê C").build();
        User guardian = User.builder().userId(guardianUserId).build();
        User manager = User.builder().userId(managerUserId).build();

        UserPerson guardianLink = UserPerson.builder()
                .user(guardian).person(student).relationshipType(RelationshipType.GUARDIAN).active(true).build();
        UserPerson managerLink = UserPerson.builder()
                .user(manager).person(student).relationshipType(RelationshipType.MANAGER).active(true).build();

        when(userPersonRepository.findActiveByPersonIdsAndTenantId(eq(Set.of(studentId)), any()))
                .thenReturn(List.of(guardianLink, managerLink));
        when(userRepository.findAllById(anySet())).thenReturn(List.of(guardian));
        when(notificationRepository.save(any(Notification.class))).thenAnswer(inv -> {
            Notification n = inv.getArgument(0);
            n.setNotificationId(UUID.randomUUID());
            return n;
        });
        when(recipientRepository.saveAll(anyIterable())).thenAnswer(inv -> {
            List<NotificationRecipient> list = new ArrayList<>();
            inv.<Iterable<NotificationRecipient>>getArgument(0).forEach(list::add);
            return list;
        });

        LeaveRequest leaveRequest = new LeaveRequest();
        leaveRequest.setLeaveRequestId(UUID.randomUUID());
        leaveRequest.setPerson(student);
        leaveRequest.setClassSession(ClassSession.builder()
                .classSessionId(UUID.randomUUID())
                .sessionDate(LocalDate.of(2026, 12, 20))
                .startTime(LocalTime.of(18, 0))
                .endTime(LocalTime.of(19, 30))
                .build());
        leaveRequest.setReviewNote("Lớp đã đủ sĩ số");
        leaveRequest.setStatus(LeaveRequestStatus.REJECTED);

        TenantContext.runWithTenant(UUID.randomUUID(), () ->
                engine.publish(LeaveRequestRejectedCommand.from(leaveRequest)));

        ArgumentCaptor<Iterable<NotificationRecipient>> savedCaptor = ArgumentCaptor.forClass(Iterable.class);
        verify(recipientRepository).saveAll(savedCaptor.capture());
        List<NotificationRecipient> firstSaved = new ArrayList<>();
        savedCaptor.getValue().forEach(firstSaved::add);
        assertThat(firstSaved).hasSize(1);
        assertThat(firstSaved.getFirst().getRecipientUser().getUserId()).isEqualTo(guardianUserId);
        assertThat(firstSaved.getFirst().getContextPerson().getPersonId()).isEqualTo(studentId);
        verify(deliveryService, times(1)).deliver(any());

        // Coach timesheet check-in denies GUARDIAN and allows only OWNER
        UUID coachId = UUID.randomUUID();
        UUID coachOwnerUserId = UUID.randomUUID();
        Person coach = Person.builder().personId(coachId).fullName("HLV D").build();
        User coachOwner = User.builder().userId(coachOwnerUserId).build();
        UserPerson coachOwnerLink = UserPerson.builder()
                .user(coachOwner).person(coach).relationshipType(RelationshipType.OWNER).active(true).build();
        UserPerson coachGuardianLink = UserPerson.builder()
                .user(guardian).person(coach).relationshipType(RelationshipType.GUARDIAN).active(true).build();

        when(userPersonRepository.findActiveByPersonIdsAndTenantId(eq(Set.of(coachId)), any()))
                .thenReturn(List.of(coachOwnerLink, coachGuardianLink));
        when(userRepository.findAllById(Set.of(coachOwnerUserId))).thenReturn(List.of(coachOwner));

        TenantContext.runWithTenant(UUID.randomUUID(), () ->
                engine.publish(FaceCheckInSucceededCommand.forCoach(coach, UUID.randomUUID(), UUID.randomUUID())));

        verify(recipientRepository, times(2)).saveAll(savedCaptor.capture());
        List<NotificationRecipient> coachSaved = new ArrayList<>();
        savedCaptor.getValue().forEach(coachSaved::add);
        assertThat(coachSaved).hasSize(1);
        assertThat(coachSaved.getFirst().getRecipientUser().getUserId()).isEqualTo(coachOwnerUserId);
        assertThat(coachSaved.getFirst().getContextPerson().getPersonId()).isEqualTo(coachId);
    }

    private static final class NoOpTransactionManager extends AbstractPlatformTransactionManager {
        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
        }
    }
}
