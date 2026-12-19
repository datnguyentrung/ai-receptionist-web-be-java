package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.config.AnnouncementProperties;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Notification.Notification;
import com.dat.ai_receptionist_web.domain.Notification.NotificationRecipient;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.dto.Notification.AnnouncementDTO.*;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementAudienceType;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementPublishStatus;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementTargetType;
import com.dat.ai_receptionist_web.enums.Notification.NotificationType;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.AnnouncementErrorCode;
import com.dat.ai_receptionist_web.repository.Notification.*;
import com.dat.ai_receptionist_web.service.Notification.AnnouncementAccessPolicy.TargetKey;
import com.dat.ai_receptionist_web.service.Notification.AnnouncementPushPlanner.UserPush;
import com.dat.ai_receptionist_web.service.Notification.AnnouncementTargetResolver.RecipientKey;
import com.dat.ai_receptionist_web.service.Notification.AnnouncementTargetResolver.Resolution;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine.PreparedNotification;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.testing.TenantTestExtension;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(TenantTestExtension.class)
class AnnouncementServiceTest {
    private final AnnouncementProperties properties = new AnnouncementProperties();
    private final CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);
    private final AnnouncementAccessPolicy accessPolicy = mock(AnnouncementAccessPolicy.class);
    private final AnnouncementTargetResolver resolver = mock(AnnouncementTargetResolver.class);
    private final AnnouncementPushPlanner pushPlanner = mock(AnnouncementPushPlanner.class);
    private final NotificationRepository notificationRepository = mock(NotificationRepository.class);
    private final NotificationRecipientRepository recipientRepository = mock(NotificationRecipientRepository.class);
    private final NotificationEngine engine = mock(NotificationEngine.class);
    private final AnnouncementReadRepository readRepository = mock(AnnouncementReadRepository.class);
    private final EntityManager em = mock(EntityManager.class);
    private AnnouncementService service;

    private final UUID sender = UUID.randomUUID();
    private final UUID clientRequestId = UUID.randomUUID();
    private final UUID course = UUID.randomUUID();
    private final UUID student = UUID.randomUUID();
    private final UUID owner = UUID.randomUUID();
    private final UUID guardian = UUID.randomUUID();
    private final UUID noDevice = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new AnnouncementService(properties, contextResolver, accessPolicy, resolver, pushPlanner,
                mock(AnnouncementQueryRepository.class), readRepository, mock(AnnouncementDeliveryRepository.class),
                notificationRepository, recipientRepository, engine, mock(PlatformTransactionManager.class), new ObjectMapper(), mock(NotificationDeliveryService.class),
                new AnnouncementPreviewTokenService(properties, new ObjectMapper()));
        ReflectionTestUtils.setField(service, "em", em);
        when(em.getReference(eq(User.class), any())).thenAnswer(i -> User.builder().userId(i.getArgument(1)).build());
        when(em.getReference(eq(Person.class), any())).thenAnswer(i -> Person.builder().personId(i.getArgument(1)).build());
        when(contextResolver.current()).thenReturn(new AccessContext(sender, UUID.randomUUID(), UUID.randomUUID(), null,
                Set.of("X"), Set.of()));
        TargetKey key = new TargetKey(AnnouncementTargetType.COURSE, course.toString());
        when(resolver.normalize(any(), any())).thenReturn(List.of(key));
        when(resolver.normalizeAudiences(any())).thenAnswer(i -> i.getArgument(0));
        when(resolver.describe(any(), any(), any())).thenReturn(List.of(new TargetView(AnnouncementTargetType.COURSE, course.toString(), "Cơ bản")));
        when(notificationRepository.save(any(Notification.class))).thenAnswer(i -> {
            Notification n = i.getArgument(0);
            n.setNotificationId(UUID.randomUUID());
            return n;
        });
        when(engine.prepare(any())).thenAnswer(i -> Optional.of(new PreparedNotification("T", "B", NotificationType.ANNOUNCEMENT,
                "ANNOUNCEMENT", clientRequestId.toString(), "{\"event\":\"MANUAL_ANNOUNCEMENT\"}", "MANUAL_ANNOUNCEMENT", "k")));
    }

    private Request request(String title, String body, boolean urgent) {
        return new Request(title, body, urgent, List.of(new TargetRef(AnnouncementTargetType.COURSE, course.toString())),
                EnumSet.of(AnnouncementAudienceType.STUDENT, AnnouncementAudienceType.GUARDIAN), clientRequestId.toString(), null, null, null);
    }

    private Resolution resolution(Map<RecipientKey, EnumSet<AnnouncementAudienceType>> recipients) {
        return new Resolution(List.of(new TargetKey(AnnouncementTargetType.COURSE, course.toString())),
                List.of(new TargetView(AnnouncementTargetType.COURSE, course.toString(), "Cơ bản")),
                EnumSet.of(AnnouncementAudienceType.STUDENT, AnnouncementAudienceType.GUARDIAN), recipients,
                Set.of(student), Set.of(student), LocalDateTime.now());
    }

    private void givenRecipients() {
        Map<RecipientKey, EnumSet<AnnouncementAudienceType>> map = new LinkedHashMap<>();
        UUID student2 = UUID.randomUUID();
        map.put(new RecipientKey(owner, student), EnumSet.of(AnnouncementAudienceType.STUDENT));
        map.put(new RecipientKey(guardian, student), EnumSet.of(AnnouncementAudienceType.GUARDIAN));
        map.put(new RecipientKey(guardian, student2), EnumSet.of(AnnouncementAudienceType.GUARDIAN)); // một phụ huynh, hai con
        map.put(new RecipientKey(noDevice, student), EnumSet.of(AnnouncementAudienceType.GUARDIAN));
        when(resolver.resolve(any(), any(), any(), any(), any())).thenReturn(resolution(map));
        when(pushPlanner.plan(any(), any(), any())).thenReturn(Map.of(
                owner, new UserPush(Set.of("tok-1", "tok-2"), true),
                guardian, new UserPush(Set.of("tok-3"), true),
                noDevice, new UserPush(Set.of(), true)));
    }

    @SuppressWarnings("unchecked")
    private List<NotificationRecipient> savedRecipients() {
        ArgumentCaptor<List<NotificationRecipient>> captor = ArgumentCaptor.forClass(List.class);
        verify(recipientRepository).saveAll(captor.capture());
        return captor.getValue();
    }

    @Test
    void a05_a06_sendCreatesOneNotificationAndOneRecipientPerContextWithOnePushPerAccount() {
        givenRecipients();

        SendResponse response = service.send(request("Nghỉ lễ", "Nghỉ ngày 1/1", false));

        assertThat(response.idempotentReplay()).isFalse();
        assertThat(response.status()).isEqualTo(AnnouncementPublishStatus.QUEUED);
        assertThat(response.recipientCount()).isEqualTo(4);
        assertThat(response.uniqueAccountCount()).isEqualTo(3);
        assertThat(response.pushEligibleAccountCount()).isEqualTo(2);
        assertThat(response.announcementId()).isEqualTo(response.notificationId());

        ArgumentCaptor<Notification> saved = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository, times(1)).save(saved.capture());
        Notification n = saved.getValue();
        assertThat(n.getCreatedByUserId()).isEqualTo(sender);
        assertThat(n.getClientRequestId()).isEqualTo(clientRequestId);
        assertThat(n.getRequestFingerprint()).hasSize(64);
        assertThat(n.getAudienceSpec()).contains("\"schemaVersion\":1").contains("\"displayName\":\"Cơ bản\"");

        List<NotificationRecipient> rows = savedRecipients();
        assertThat(rows).hasSize(4);
        Map<AnnouncementPushStatus, Long> byStatus = new EnumMap<>(AnnouncementPushStatus.class);
        rows.forEach(r -> byStatus.merge(r.getPushStatus(), 1L, Long::sum));
        // owner: PENDING, guardian lead: PENDING, guardian 2nd child: COALESCED, noDevice: SKIPPED
        assertThat(byStatus).containsEntry(AnnouncementPushStatus.PENDING, 2L)
                .containsEntry(AnnouncementPushStatus.COALESCED, 1L)
                .containsEntry(AnnouncementPushStatus.SKIPPED, 1L);
        assertThat(rows).filteredOn(r -> r.getPushStatus() == AnnouncementPushStatus.SKIPPED)
                .allSatisfy(r -> assertThat(r.getPushLastErrorCode()).isEqualTo("NO_DEVICE"));
        assertThat(rows).filteredOn(r -> r.getPushStatus() == AnnouncementPushStatus.PENDING)
                .allSatisfy(r -> assertThat(r.getPushNextAttemptAt()).isNotNull());
        // inbox: mỗi (user, contextPerson) có một dòng, đủ ngữ cảnh
        assertThat(rows).extracting(r -> r.getRecipientUser().getUserId()).containsOnly(owner, guardian, noDevice);
    }

    @Test
    void sendWithNoDevicesAtAllCompletesImmediatelyWithoutQueue() {
        Map<RecipientKey, EnumSet<AnnouncementAudienceType>> map = new LinkedHashMap<>();
        map.put(new RecipientKey(owner, student), EnumSet.of(AnnouncementAudienceType.STUDENT));
        when(resolver.resolve(any(), any(), any(), any(), any())).thenReturn(resolution(map));
        when(pushPlanner.plan(any(), any(), any())).thenReturn(Map.of(owner, new UserPush(Set.of(), true)));

        SendResponse response = service.send(request("A", "B", false));

        assertThat(response.status()).isEqualTo(AnnouncementPublishStatus.COMPLETED);
        assertThat(response.pushEligibleAccountCount()).isZero();
    }

    @Test
    void c01_secondSendWithSameClientRequestIdReplaysWithoutPersisting() {
        givenRecipients();
        String fp = AnnouncementService.fingerprint("Nghỉ lễ", "Nghỉ ngày 1/1", false,
                List.of(new TargetKey(AnnouncementTargetType.COURSE, course.toString())),
                EnumSet.of(AnnouncementAudienceType.STUDENT, AnnouncementAudienceType.GUARDIAN));
        UUID existingId = UUID.randomUUID();
        Notification existing = Notification.builder().notificationId(existingId).requestFingerprint(fp)
                .publishStatus(AnnouncementPublishStatus.COMPLETED).publishedAt(LocalDateTime.now()).build();
        when(notificationRepository.findByTenantIdAndCreatedByUserIdAndClientRequestId(any(), eq(sender), eq(clientRequestId)))
                .thenReturn(Optional.of(existing));
        when(readRepository.recipientTotals(existingId)).thenReturn(new long[]{4, 3, 0});
        when(readRepository.pushStatusCounts(existingId)).thenReturn(Map.of("ACCEPTED", 2L));

        SendResponse response = service.send(request("Nghỉ lễ", "Nghỉ ngày 1/1", false));

        assertThat(response.idempotentReplay()).isTrue();
        assertThat(response.announcementId()).isEqualTo(existingId);
        assertThat(response.recipientCount()).isEqualTo(4);
        verify(notificationRepository, never()).save(any());
        verify(recipientRepository, never()).saveAll(anyCollection());
    }

    @Test
    void c03_c04_sameClientRequestIdWithDifferentPayloadIsAConflict() {
        givenRecipients();
        Notification existing = Notification.builder().notificationId(UUID.randomUUID()).requestFingerprint("different").build();
        when(notificationRepository.findByTenantIdAndCreatedByUserIdAndClientRequestId(any(), any(), any()))
                .thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.send(request("Khác", "Nội dung khác", false)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode())
                        .isEqualTo(AnnouncementErrorCode.ANNOUNCEMENT_IDEMPOTENCY_CONFLICT));
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void c02_concurrentInsertLosingTheRaceReturnsTheWinnerAsReplay() {
        givenRecipients();
        String fp = AnnouncementService.fingerprint("A", "B", false,
                List.of(new TargetKey(AnnouncementTargetType.COURSE, course.toString())),
                EnumSet.of(AnnouncementAudienceType.STUDENT, AnnouncementAudienceType.GUARDIAN));
        UUID winnerId = UUID.randomUUID();
        Notification winner = Notification.builder().notificationId(winnerId).requestFingerprint(fp)
                .publishStatus(AnnouncementPublishStatus.QUEUED).publishedAt(LocalDateTime.now()).build();
        when(notificationRepository.findByTenantIdAndCreatedByUserIdAndClientRequestId(any(), any(), any()))
                .thenReturn(Optional.empty())            // lúc buildPlan: chưa có
                .thenReturn(Optional.empty())            // trong transaction ghi, sau khi giữ khóa: vẫn chưa có
                .thenReturn(Optional.of(winner));        // sau khi unique index từ chối
        when(recipientRepository.saveAll(anyCollection())).thenThrow(new org.springframework.dao.DataIntegrityViolationException("uk_notification_announcement_request"));
        when(readRepository.recipientTotals(winnerId)).thenReturn(new long[]{4, 3, 0});
        when(readRepository.pushStatusCounts(winnerId)).thenReturn(Map.of("PENDING", 2L));

        SendResponse response = service.send(request("A", "B", false));

        assertThat(response.idempotentReplay()).isTrue();
        assertThat(response.announcementId()).isEqualTo(winnerId);
    }

    @Test
    void emptyResolutionIsRejectedWithoutWriting() {
        when(resolver.resolve(any(), any(), any(), any(), any())).thenReturn(resolution(new LinkedHashMap<>()));

        assertThatThrownBy(() -> service.send(request("A", "B", false)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode())
                        .isEqualTo(AnnouncementErrorCode.ANNOUNCEMENT_NO_RECIPIENTS));
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void s17_authorizationIsRecheckedOnSendAndFailureStopsEverything() {
        doThrow(new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED))
                .when(accessPolicy).requireCanSend(any(), any(), any(), anyBoolean(), any());

        assertThatThrownBy(() -> service.send(request("A", "B", false))).isInstanceOf(ApiException.class);
        verify(resolver, never()).resolve(any(), any(), any(), any(), any());
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void a03_a04_previewNeverWritesAndReportsDistinctAccountCounts() {
        givenRecipients();

        PreviewResponse preview = service.preview(request("A", "B", false));

        assertThat(preview.canSend()).isTrue();
        assertThat(preview.recipientCount()).isEqualTo(4);
        assertThat(preview.uniqueAccountCount()).isEqualTo(3);          // không phải 1 + 3
        assertThat(preview.studentAccountCount()).isEqualTo(1);
        assertThat(preview.guardianAccountCount()).isEqualTo(2);
        assertThat(preview.pushEligibleAccountCount()).isEqualTo(2);
        assertThat(preview.noDeviceAccountCount()).isEqualTo(1);
        verifyNoInteractions(recipientRepository, engine);
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void a18_previewOfEmptyScopeIsNotSendable() {
        when(resolver.resolve(any(), any(), any(), any(), any())).thenReturn(resolution(new LinkedHashMap<>()));
        PreviewResponse preview = service.preview(request("A", "B", false));
        assertThat(preview.canSend()).isFalse();
        assertThat(preview.recipientCount()).isZero();
    }

    @Test
    void a20_contentValidation() {
        assertContentRejected("", "body", false);
        assertContentRejected("title", "   ", false);
        assertContentRejected("x".repeat(151), "body", false);
        assertContentRejected("x".repeat(145), "body", true);          // "Khẩn: " prefix phải còn vừa 150 ký tự
        assertContentRejected("title", "y".repeat(1001), false);
        assertContentRejected("title", "hello <script>alert(1)</script>", false);
        assertContentRejected("<b>bold</b>", "body", false);
    }

    @Test
    void legacyFieldsAndTargetsCannotBeCombined() {
        Request mixed = new Request("A", "B", false, List.of(new TargetRef(AnnouncementTargetType.TENANT, null)),
                EnumSet.of(AnnouncementAudienceType.STAFF), clientRequestId.toString(), Set.of(UUID.randomUUID()), null, null);
        assertThatThrownBy(() -> service.preview(mixed)).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET));
    }

    @Test
    void s16_legacyUserIdsAreNormalizedIntoUserTargetsAndPassThroughTheSamePolicy() {
        UUID legacyUser = UUID.randomUUID();
        Request legacy = new Request("A", "B", false, null, null, "legacy-key", Set.of(legacyUser), Set.of("COACH"), null);
        when(resolver.normalize(any(), any())).thenReturn(List.of(new TargetKey(AnnouncementTargetType.USER, legacyUser.toString()),
                new TargetKey(AnnouncementTargetType.ROLE, "COACH")));
        when(resolver.resolve(any(), any(), any(), any(), any())).thenReturn(resolution(new LinkedHashMap<>()));

        assertThatThrownBy(() -> service.send(legacy)).isInstanceOf(ApiException.class); // NO_RECIPIENTS sau policy

        @SuppressWarnings("unchecked") ArgumentCaptor<List<TargetRef>> refs = ArgumentCaptor.forClass(List.class);
        verify(resolver).normalize(refs.capture(), any());
        assertThat(refs.getValue()).extracting(TargetRef::type)
                .containsExactlyInAnyOrder(AnnouncementTargetType.USER, AnnouncementTargetType.ROLE);
        verify(accessPolicy).requireCanSend(any(), any(), eq(EnumSet.of(AnnouncementAudienceType.STAFF)), eq(false), any());
    }

    @Test
    void newContractRequiresAUuidClientRequestId() {
        givenRecipients();
        Request missing = new Request("A", "B", false, List.of(new TargetRef(AnnouncementTargetType.COURSE, course.toString())),
                EnumSet.of(AnnouncementAudienceType.STUDENT), null, null, null, null);
        assertThatThrownBy(() -> service.send(missing)).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_CONTENT));
    }

    @Test
    void rateLimitRejectsBurstsBeforeAnyWrite() {
        givenRecipients();
        when(notificationRepository.countByTenantIdAndCreatedByUserIdAndPublishedAtAfter(any(), eq(sender), any()))
                .thenReturn((long) properties.getRateLimitPerWindow());
        assertThatThrownBy(() -> service.send(request("A", "B", false))).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(AnnouncementErrorCode.ANNOUNCEMENT_RATE_LIMIT_EXCEEDED));
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void tenantDisabledEventIsRejectedAndNothingIsStored() {
        givenRecipients();
        when(engine.prepare(any())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.send(request("A", "B", false))).isInstanceOf(ApiException.class);
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void fingerprintIsOrderInsensitiveForTargetsAndAudiences() {
        TargetKey a = new TargetKey(AnnouncementTargetType.COURSE, "1");
        TargetKey b = new TargetKey(AnnouncementTargetType.BRANCH, "2");
        assertThat(AnnouncementService.fingerprint("t", "b", false, List.of(a, b), EnumSet.of(AnnouncementAudienceType.STUDENT, AnnouncementAudienceType.STAFF)))
                .isEqualTo(AnnouncementService.fingerprint("t", "b", false, List.of(b, a), EnumSet.of(AnnouncementAudienceType.STAFF, AnnouncementAudienceType.STUDENT)));
        assertThat(AnnouncementService.fingerprint("t", "b", false, List.of(a), EnumSet.of(AnnouncementAudienceType.STUDENT)))
                .isNotEqualTo(AnnouncementService.fingerprint("t", "b", true, List.of(a), EnumSet.of(AnnouncementAudienceType.STUDENT)));
    }

    private void assertContentRejected(String title, String body, boolean urgent) {
        assertThatThrownBy(() -> service.preview(request(title, body, urgent))).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_CONTENT));
    }
}
