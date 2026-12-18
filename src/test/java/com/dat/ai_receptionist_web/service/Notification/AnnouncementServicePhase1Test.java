package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.config.AnnouncementProperties;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Notification.Notification;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.dto.Notification.AnnouncementDTO.*;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementAudienceType;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementPublishStatus;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementTargetType;
import com.dat.ai_receptionist_web.enums.Notification.NotificationType;
import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import com.dat.ai_receptionist_web.enums.Security.RelationshipType;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.AnnouncementErrorCode;
import com.dat.ai_receptionist_web.repository.Core.TenantMembershipRepository;
import com.dat.ai_receptionist_web.repository.Core.UserPersonRepository;
import com.dat.ai_receptionist_web.repository.Notification.*;
import com.dat.ai_receptionist_web.repository.Notification.AnnouncementQueryRepository.TargetInfo;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.service.Notification.AnnouncementAccessPolicy.TargetKey;
import com.dat.ai_receptionist_web.service.Notification.AnnouncementPushPlanner.UserPush;
import com.dat.ai_receptionist_web.service.Notification.AnnouncementTargetResolver.RecipientKey;
import com.dat.ai_receptionist_web.service.Notification.AnnouncementTargetResolver.Resolution;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine.PreparedNotification;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.service.Training.access.StaffAssignmentScopeService;
import com.dat.ai_receptionist_web.service.Training.access.StaffAssignmentScopeService.Mode;
import com.dat.ai_receptionist_web.testing.TenantTestExtension;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Phase 1: preview token, hardening, validate/capabilities, requests lookup, target filter, actions. */
@ExtendWith(TenantTestExtension.class)
class AnnouncementServicePhase1Test {
    /** Giá trị GIẢ chỉ dành cho test. */
    private static final String FAKE_SECRET = "phase1-unit-test-only-fake-secret-0123456789";

    private final AnnouncementProperties properties = new AnnouncementProperties();
    private final CurrentAccessContextResolver contextResolver = mock(CurrentAccessContextResolver.class);
    private final StaffAssignmentScopeService scope = mock(StaffAssignmentScopeService.class);
    private final AnnouncementAccessPolicy realPolicy = new AnnouncementAccessPolicy(scope, properties);
    private AnnouncementAccessPolicy policy = spy(realPolicy);
    private final AnnouncementTargetResolver mockResolver = mock(AnnouncementTargetResolver.class);
    private final AnnouncementQueryRepository queries = mock(AnnouncementQueryRepository.class);
    private final AnnouncementPushPlanner pushPlanner = mock(AnnouncementPushPlanner.class);
    private final NotificationRepository notificationRepository = mock(NotificationRepository.class);
    private final NotificationRecipientRepository recipientRepository = mock(NotificationRecipientRepository.class);
    private final AnnouncementReadRepository readRepository = mock(AnnouncementReadRepository.class);
    private final NotificationEngine engine = mock(NotificationEngine.class);
    private final EntityManager em = mock(EntityManager.class);
    private final AnnouncementActionLogRepository actionLogRepository = mock(AnnouncementActionLogRepository.class);
    private final NotificationReminderStateRepository reminderRepo = mock(NotificationReminderStateRepository.class);
    private final AnnouncementDeliveryRepository deliveryRepository = mock(AnnouncementDeliveryRepository.class);
    private final AnnouncementPreviewTokenServiceTest.MutableClock clock = new AnnouncementPreviewTokenServiceTest.MutableClock();
    private AnnouncementService service;

    private final UUID tenant = TenantContext.DEFAULT_TENANT_ID;
    private final UUID sender = UUID.randomUUID();
    private final UUID senderPerson = UUID.randomUUID();
    private final UUID clientRequestId = UUID.randomUUID();
    private final UUID course = UUID.randomUUID();
    private final UUID student = UUID.randomUUID();
    private final UUID owner = UUID.randomUUID();
    private final UUID guardian = UUID.randomUUID();
    private Set<String> permissions = codes(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT);
    private UUID currentUser = sender;

    private static Set<String> codes(PermissionDefinition... defs) {
        Set<String> set = new HashSet<>();
        Arrays.stream(defs).forEach(d -> set.add(d.getCode()));
        return set;
    }

    private AnnouncementService build(AnnouncementTargetResolver resolver) {
        AnnouncementService s = new AnnouncementService(properties, contextResolver, policy, resolver, pushPlanner, queries,
                readRepository, deliveryRepository, notificationRepository, recipientRepository, engine,
                mock(PlatformTransactionManager.class), new ObjectMapper(), mock(NotificationDeliveryService.class),
                new AnnouncementPreviewTokenService(properties, new ObjectMapper(), clock));
        ReflectionTestUtils.setField(s, "em", em);
        ReflectionTestUtils.setField(s, "actionLogRepository", actionLogRepository);
        ReflectionTestUtils.setField(s, "reminderStateRepository", reminderRepo);
        return s;
    }

    @BeforeEach
    void setUp() {
        properties.setPreviewTokenSecret(FAKE_SECRET);
        service = build(mockResolver);
        when(em.getReference(eq(User.class), any())).thenAnswer(i -> User.builder().userId(i.getArgument(1)).build());
        when(em.getReference(eq(Person.class), any())).thenAnswer(i -> Person.builder().personId(i.getArgument(1)).build());
        when(contextResolver.current()).thenAnswer(i -> new AccessContext(currentUser, UUID.randomUUID(), senderPerson,
                RelationshipType.OWNER, Set.of(), permissions));
        TargetKey key = new TargetKey(AnnouncementTargetType.COURSE, course.toString());
        when(mockResolver.normalize(any(), any())).thenReturn(List.of(key));
        doCallRealMethod().when(mockResolver).normalizeOne(any(), any());
        when(mockResolver.normalizeAudiences(any())).thenAnswer(i -> i.getArgument(0));
        when(mockResolver.describe(any(), any(), any())).thenReturn(List.of(new TargetView(AnnouncementTargetType.COURSE, course.toString(), "Cơ bản")));
        when(notificationRepository.save(any(Notification.class))).thenAnswer(i -> {
            Notification n = i.getArgument(0);
            n.setNotificationId(UUID.randomUUID());
            return n;
        });
        when(engine.prepare(any())).thenAnswer(i -> Optional.of(new PreparedNotification("T", "B", NotificationType.ANNOUNCEMENT,
                "ANNOUNCEMENT", clientRequestId.toString(), "{}", "MANUAL_ANNOUNCEMENT", "k")));
        givenRecipients(Set.of(owner, guardian));
    }

    private Request request(String title, String token) {
        return new Request(title, "Nội dung", false, List.of(new TargetRef(AnnouncementTargetType.COURSE, course.toString())),
                EnumSet.of(AnnouncementAudienceType.STUDENT, AnnouncementAudienceType.GUARDIAN), clientRequestId.toString(),
                null, null, token);
    }

    private void givenRecipients(Set<UUID> users) {
        Map<RecipientKey, EnumSet<AnnouncementAudienceType>> map = new LinkedHashMap<>();
        users.forEach(u -> map.put(new RecipientKey(u, student), EnumSet.of(AnnouncementAudienceType.STUDENT)));
        when(mockResolver.resolve(any(), any(), any(), any(), any())).thenReturn(new Resolution(
                List.of(new TargetKey(AnnouncementTargetType.COURSE, course.toString())),
                List.of(new TargetView(AnnouncementTargetType.COURSE, course.toString(), "Cơ bản")),
                EnumSet.of(AnnouncementAudienceType.STUDENT, AnnouncementAudienceType.GUARDIAN), map,
                Set.of(student), Set.of(student), LocalDateTime.now()));
        Map<UUID, UserPush> push = new HashMap<>();
        users.forEach(u -> push.put(u, new UserPush(Set.of("tok-" + u), true)));
        when(pushPlanner.plan(any(), any(), any())).thenReturn(push);
    }

    private void assertCode(Runnable r, AnnouncementErrorCode code) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    // =============================================================== preview token

    @Test
    void previewIssuesAToken_onlyWhenEnabled_andNeverForEmptyPreview() {
        PreviewResponse preview = service.preview(request("A", null));
        assertThat(preview.canSend()).isTrue();
        assertThat(preview.previewToken()).isNotBlank();
        assertThat(preview.previewExpiresAt()).isEqualTo(LocalDateTime.ofInstant(clock.now.plusSeconds(600), AnnouncementService.ZONE));

        properties.setPreviewTokenSecret("");
        PreviewResponse off = service.preview(request("A", null));
        assertThat(off.canSend()).isTrue();
        assertThat(off.previewToken()).isNull();
        assertThat(off.previewExpiresAt()).isNull();

        properties.setPreviewTokenSecret(FAKE_SECRET);
        givenRecipients(Set.of());
        PreviewResponse empty = service.preview(request("A", null));
        assertThat(empty.canSend()).isFalse();
        assertThat(empty.previewToken()).isNull();
    }

    @Test
    void sendWithValidTokenPersistsAndTokenIsNotPartOfTheStoredFingerprint() {
        String token = service.preview(request("Nghỉ lễ", null)).previewToken();

        SendResponse response = service.send(request("Nghỉ lễ", token));

        assertThat(response.idempotentReplay()).isFalse();
        ArgumentCaptor<Notification> saved = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(saved.capture());
        assertThat(saved.getValue().getRequestFingerprint()).isEqualTo(AnnouncementService.fingerprint("Nghỉ lễ", "Nội dung", false,
                List.of(new TargetKey(AnnouncementTargetType.COURSE, course.toString())),
                EnumSet.of(AnnouncementAudienceType.STUDENT, AnnouncementAudienceType.GUARDIAN)));
    }

    @Test
    void sendWithoutTokenKeepsLegacyBehaviourWhileFlagIsOff() {
        assertThat(service.send(request("A", null)).idempotentReplay()).isFalse();
        verify(notificationRepository).save(any());
    }

    @Test
    void requireFlagTurnsMissingTokenIntoPreviewRequired() {
        properties.setRequirePreviewToken(true);
        assertCode(() -> service.send(request("A", null)), AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_REQUIRED);
        assertCode(() -> service.send(request("A", "  ")), AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_REQUIRED);
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void changedRecipientSetBetweenPreviewAndSendIsA409WithTheAgreedMessage() {
        String token = service.preview(request("A", null)).previewToken();
        givenRecipients(Set.of(owner, guardian, UUID.randomUUID())); // một người nhận mới xuất hiện

        assertThatThrownBy(() -> service.send(request("A", token))).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.getErrorCode()).isEqualTo(AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_CHANGED);
            assertThat(e.getErrorCode().status().value()).isEqualTo(409);
            assertThat(e.responseDetail()).isEqualTo("Danh sách người nhận đã thay đổi. Vui lòng xem trước lại.");
        });
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void tamperedExpiredForeignSenderAndEditedRequestsAreRejected() {
        String token = service.preview(request("A", null)).previewToken();
        String tampered = token.substring(0, token.length() - 2) + (token.endsWith("AA") ? "BB" : "AA");
        assertCode(() -> service.send(request("A", tampered)), AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_INVALID);
        // sửa nội dung sau khi preview ⇒ fingerprint khác ⇒ token vô hiệu
        assertCode(() -> service.send(request("A (đã sửa)", token)), AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_INVALID);
        // token của người khác
        currentUser = UUID.randomUUID();
        assertCode(() -> service.send(request("A", token)), AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_INVALID);
        currentUser = sender;
        // hết hạn
        clock.now = clock.now.plusSeconds(601);
        assertCode(() -> service.send(request("A", token)), AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_EXPIRED);
        // tính năng tắt mà vẫn gửi token ⇒ không tin
        properties.setPreviewTokenSecret("");
        assertCode(() -> service.send(request("A", token)), AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_INVALID);
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void replayAfterTheTokenExpiredStillReturnsTheOriginalAnnouncementWithoutVerifyingTheToken() {
        String token = service.preview(request("A", null)).previewToken();
        clock.now = clock.now.plusSeconds(3600); // token đã hết hạn từ lâu
        UUID existingId = UUID.randomUUID();
        Notification existing = Notification.builder().notificationId(existingId)
                .requestFingerprint(AnnouncementService.fingerprint("A", "Nội dung", false,
                        List.of(new TargetKey(AnnouncementTargetType.COURSE, course.toString())),
                        EnumSet.of(AnnouncementAudienceType.STUDENT, AnnouncementAudienceType.GUARDIAN)))
                .publishStatus(AnnouncementPublishStatus.COMPLETED).publishedAt(LocalDateTime.now()).build();
        when(notificationRepository.findByTenantIdAndCreatedByUserIdAndClientRequestId(any(), eq(sender), eq(clientRequestId)))
                .thenReturn(Optional.of(existing));
        when(readRepository.recipientTotals(existingId)).thenReturn(new long[]{2, 2, 0});
        when(readRepository.pushStatusCounts(existingId)).thenReturn(Map.of("ACCEPTED", 2L));

        SendResponse replay = service.send(request("A", token));

        assertThat(replay.idempotentReplay()).isTrue();
        assertThat(replay.announcementId()).isEqualTo(existingId);
        // cả token rác cũng bị bỏ qua khi replay
        assertThat(service.send(request("A", "garbage")).idempotentReplay()).isTrue();
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void recipientSetHashIsOrderInsensitiveAndSensitiveToMembershipAndAudience() {
        UUID u1 = UUID.randomUUID(), u2 = UUID.randomUUID();
        Resolution a = resolutionOf(new LinkedHashMap<>(Map.of(new RecipientKey(u1, student), EnumSet.of(AnnouncementAudienceType.STUDENT),
                new RecipientKey(u2, null), EnumSet.of(AnnouncementAudienceType.STAFF))));
        LinkedHashMap<RecipientKey, EnumSet<AnnouncementAudienceType>> reversed = new LinkedHashMap<>();
        reversed.put(new RecipientKey(u2, null), EnumSet.of(AnnouncementAudienceType.STAFF));
        reversed.put(new RecipientKey(u1, student), EnumSet.of(AnnouncementAudienceType.STUDENT));
        assertThat(AnnouncementService.recipientSetHash(a)).isEqualTo(AnnouncementService.recipientSetHash(resolutionOf(reversed)));
        reversed.put(new RecipientKey(u1, student), EnumSet.of(AnnouncementAudienceType.GUARDIAN));
        assertThat(AnnouncementService.recipientSetHash(a)).isNotEqualTo(AnnouncementService.recipientSetHash(resolutionOf(reversed)));
    }

    private Resolution resolutionOf(Map<RecipientKey, EnumSet<AnnouncementAudienceType>> map) {
        return new Resolution(List.of(), List.of(), EnumSet.of(AnnouncementAudienceType.STUDENT), map, Set.of(), Set.of(), LocalDateTime.now());
    }

    // =============================================================== hardening

    @Test
    void permissionIsReverifiedInsideTheWriteTransactionAndStopsThePersist() {
        doNothing().doThrow(new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED))
                .when(policy).requireCanSend(any(), any(), any(), anyBoolean(), any());

        assertCode(() -> service.send(request("A", null)), AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);

        verify(policy, times(2)).requireCanSend(any(), any(), any(), anyBoolean(), any());
        verify(notificationRepository, never()).save(any());
        verify(recipientRepository, never()).saveAll(anyCollection());
    }

    @Test
    void rateLimitIsSerialisedPerSenderBeforeCountingAndWriting() {
        service.send(request("A", null));

        InOrder order = inOrder(notificationRepository);
        order.verify(notificationRepository).lockSenderRateWindow("announcement.send:" + tenant + ":" + sender);
        order.verify(notificationRepository).countByTenantIdAndCreatedByUserIdAndPublishedAtAfter(eq(tenant), eq(sender), any());
        order.verify(notificationRepository).save(any(Notification.class));
    }

    @Test
    void aRequestThatLostTheRaceWhileWaitingForTheLockIsReplayedWithoutConsumingRateLimit() {
        UUID winnerId = UUID.randomUUID();
        String fp = AnnouncementService.fingerprint("A", "Nội dung", false,
                List.of(new TargetKey(AnnouncementTargetType.COURSE, course.toString())),
                EnumSet.of(AnnouncementAudienceType.STUDENT, AnnouncementAudienceType.GUARDIAN));
        Notification winner = Notification.builder().notificationId(winnerId).requestFingerprint(fp)
                .publishStatus(AnnouncementPublishStatus.QUEUED).publishedAt(LocalDateTime.now()).build();
        when(notificationRepository.findByTenantIdAndCreatedByUserIdAndClientRequestId(any(), any(), any()))
                .thenReturn(Optional.empty())     // buildPlan
                .thenReturn(Optional.of(winner)); // sau khi giữ khóa
        when(readRepository.recipientTotals(winnerId)).thenReturn(new long[]{2, 2, 0});
        when(readRepository.pushStatusCounts(winnerId)).thenReturn(Map.of("PENDING", 2L));

        SendResponse response = service.send(request("A", null));

        assertThat(response.idempotentReplay()).isTrue();
        verify(notificationRepository, never()).countByTenantIdAndCreatedByUserIdAndPublishedAtAfter(any(), any(), any());
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void rateLimitStillRejectsAfterTheLockIsHeld() {
        when(notificationRepository.countByTenantIdAndCreatedByUserIdAndPublishedAtAfter(any(), any(), any()))
                .thenReturn((long) properties.getRateLimitPerWindow());
        assertCode(() -> service.send(request("A", null)), AnnouncementErrorCode.ANNOUNCEMENT_RATE_LIMIT_EXCEEDED);
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void permissionIsCheckedBeforeAnyTargetLookup() {
        permissions = codes(PermissionDefinition.SESSION_ATTENDANCE_CREATE); // chỉ quyền điểm danh
        assertCode(() -> service.preview(request("A", null)), AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        verify(mockResolver, never()).describe(any(), any(), any());
        verify(mockResolver, never()).resolve(any(), any(), any(), any(), any());
        verifyNoInteractions(queries);
    }

    // =============================================================== validate / capabilities (real resolver)

    private AnnouncementService withRealResolver() {
        AnnouncementTargetResolver real = new AnnouncementTargetResolver(queries, mock(UserPersonRepository.class),
                mock(TenantMembershipRepository.class), mock(UserRepository.class), new NotificationRecipientEligibilityPolicy(), properties);
        return build(real);
    }

    private static TargetInfo info(AnnouncementTargetType type, UUID id, String name) {
        return TargetInfo.builder().type(type).id(id.toString()).displayName(name).build();
    }

    @Test
    void validateIsOneBatchedQuerySetAndReportsPerTargetResultsInRequestOrder() {
        AnnouncementService svc = withRealResolver();
        UUID known = UUID.randomUUID(), unknown = UUID.randomUUID();
        when(queries.findInfo(eq(AnnouncementTargetType.COURSE), anyCollection()))
                .thenReturn(Map.of(known.toString(), info(AnnouncementTargetType.COURSE, known, "Cơ bản")));

        ValidateTargetsResponse r = svc.validateTargets(new ValidateTargetsRequest(List.of(
                new TargetRef(AnnouncementTargetType.COURSE, known.toString()),
                new TargetRef(AnnouncementTargetType.COURSE, unknown.toString()),
                new TargetRef(AnnouncementTargetType.BRANCH, "not-a-number"),
                new TargetRef(AnnouncementTargetType.TENANT, null))));

        assertThat(r.canSend()).isTrue();
        assertThat(r.canSendUrgent()).isFalse();
        assertThat(r.allowedAudiences()).containsExactlyInAnyOrder(AnnouncementAudienceType.STUDENT,
                AnnouncementAudienceType.GUARDIAN, AnnouncementAudienceType.STAFF);
        assertThat(r.targets()).hasSize(4);
        TargetAccess ok = r.targets().get(0);
        assertThat(ok.allowed()).isTrue();
        assertThat(ok.canSend()).isTrue();
        assertThat(ok.canReadHistory()).isTrue();
        assertThat(ok.displayName()).isEqualTo("Cơ bản");
        assertThat(ok.denialCode()).isNull();
        assertThat(ok.allowedAudiences()).containsExactlyInAnyOrder(AnnouncementAudienceType.STUDENT,
                AnnouncementAudienceType.GUARDIAN, AnnouncementAudienceType.STAFF);
        TargetAccess missing = r.targets().get(1);
        assertThat(missing.allowed()).isFalse();
        assertThat(missing.canSend()).isFalse();
        assertThat(missing.displayName()).isNull();
        assertThat(missing.denialCode()).isEqualTo("ANNOUNCEMENT_ACCESS_DENIED");
        assertThat(r.targets().get(2).denialCode()).isEqualTo("ANNOUNCEMENT_INVALID_TARGET");
        TargetAccess tenantAccess = r.targets().get(3);
        assertThat(tenantAccess.allowed()).isTrue();
        assertThat(tenantAccess.id()).isEqualTo(tenant.toString());
        verify(queries, times(1)).findInfo(eq(AnnouncementTargetType.COURSE), anyCollection()); // một query cho cả hai COURSE
        verifyNoMoreInteractions(queries);
    }

    @Test
    void validateForAssignedScopeDeniesOutOfScopeAndNonExistentIdentically() {
        permissions = codes(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED);
        AnnouncementService svc = withRealResolver();
        UUID classA = UUID.randomUUID(), classB = UUID.randomUUID(), ghost = UUID.randomUUID();
        when(scope.assignedCourseScheduleIds(eq(senderPerson), any(), eq(Mode.SEND))).thenReturn(Set.of(classA));
        when(scope.assignedCourseScheduleIds(eq(senderPerson), any(), eq(Mode.HISTORY))).thenReturn(Set.of(classA));
        when(queries.findInfo(eq(AnnouncementTargetType.COURSE_SCHEDULE), anyCollection()))
                .thenReturn(Map.of(classA.toString(), info(AnnouncementTargetType.COURSE_SCHEDULE, classA, "Lớp A"),
                        classB.toString(), info(AnnouncementTargetType.COURSE_SCHEDULE, classB, "Lớp B")));

        ValidateTargetsResponse r = svc.validateTargets(new ValidateTargetsRequest(List.of(
                new TargetRef(AnnouncementTargetType.COURSE_SCHEDULE, classA.toString()),
                new TargetRef(AnnouncementTargetType.COURSE_SCHEDULE, classB.toString()),
                new TargetRef(AnnouncementTargetType.COURSE_SCHEDULE, ghost.toString()),
                new TargetRef(AnnouncementTargetType.COURSE, UUID.randomUUID().toString()))));

        assertThat(r.allowedAudiences()).containsExactlyInAnyOrder(AnnouncementAudienceType.STUDENT, AnnouncementAudienceType.GUARDIAN);
        assertThat(r.targets().get(0).allowed()).isTrue();
        assertThat(r.targets().get(0).allowedAudiences()).doesNotContain(AnnouncementAudienceType.STAFF);
        for (int i = 1; i < 4; i++) { // class B (tồn tại nhưng ngoài phạm vi), không tồn tại, loại target bị cấm
            TargetAccess t = r.targets().get(i);
            assertThat(t.allowed()).isFalse();
            assertThat(t.canSend()).isFalse();
            assertThat(t.canReadHistory()).isFalse();
            assertThat(t.displayName()).as("không lộ tên của target ngoài phạm vi").isNull();
            assertThat(t.allowedAudiences()).isEmpty();
            assertThat(t.denialCode()).isEqualTo("ANNOUNCEMENT_ACCESS_DENIED");
        }
        // class B không lọt vào truy vấn mô tả (chỉ các target được phép mới được tra tên)
        ArgumentCaptor<Collection<String>> asked = ArgumentCaptor.forClass(Collection.class);
        verify(queries).findInfo(eq(AnnouncementTargetType.COURSE_SCHEDULE), asked.capture());
        assertThat(asked.getValue()).containsExactly(classA.toString());
    }

    @Test
    void endedAssignmentKeepsHistoryAccessButNotSendAccess() {
        permissions = codes(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED);
        AnnouncementService svc = withRealResolver();
        UUID ended = UUID.randomUUID();
        when(scope.assignedCourseScheduleIds(eq(senderPerson), any(), eq(Mode.SEND))).thenReturn(Set.of());
        when(scope.assignedCourseScheduleIds(eq(senderPerson), any(), eq(Mode.HISTORY))).thenReturn(Set.of(ended));
        when(queries.findInfo(eq(AnnouncementTargetType.COURSE_SCHEDULE), anyCollection()))
                .thenReturn(Map.of(ended.toString(), info(AnnouncementTargetType.COURSE_SCHEDULE, ended, "Lớp cũ")));

        TargetAccess t = svc.capabilities(AnnouncementTargetType.COURSE_SCHEDULE, ended.toString()).targetAccess();

        assertThat(t.canSend()).isFalse();
        assertThat(t.allowed()).isFalse();
        assertThat(t.canReadHistory()).isTrue();
        assertThat(t.denialCode()).isEqualTo("ANNOUNCEMENT_ACCESS_DENIED");
    }

    @Test
    void validateRejectsCallersWithoutSendPermissionBeforeAnyLookup() {
        permissions = codes(PermissionDefinition.SESSION_ATTENDANCE_UPDATE);
        AnnouncementService svc = withRealResolver();
        assertCode(() -> svc.validateTargets(new ValidateTargetsRequest(List.of(new TargetRef(AnnouncementTargetType.TENANT, null)))),
                AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        verifyNoInteractions(queries, scope);
    }

    @Test
    void validateEnforcesTargetCountLimits() {
        AnnouncementService svc = withRealResolver();
        assertCode(() -> svc.validateTargets(new ValidateTargetsRequest(List.of())), AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET);
        List<TargetRef> tooMany = new ArrayList<>();
        for (int i = 0; i <= properties.getMaxTargets(); i++) tooMany.add(new TargetRef(AnnouncementTargetType.COURSE, UUID.randomUUID().toString()));
        assertCode(() -> svc.validateTargets(new ValidateTargetsRequest(tooMany)), AnnouncementErrorCode.ANNOUNCEMENT_TARGET_LIMIT_EXCEEDED);
    }

    @Test
    void crossTenantTargetIsIndistinguishableFromANonExistentOne() {
        // RLS làm id của tenant khác "biến mất" khỏi findInfo ⇒ giống hệt id không tồn tại.
        AnnouncementService svc = withRealResolver();
        when(queries.findInfo(any(), anyCollection())).thenReturn(Map.of());
        UUID otherTenantCourse = UUID.randomUUID();
        TargetAccess t = svc.capabilities(AnnouncementTargetType.COURSE, otherTenantCourse.toString()).targetAccess();
        assertThat(t.allowed()).isFalse();
        assertThat(t.displayName()).isNull();
        assertThat(t.canReadHistory()).isFalse();
        assertThat(t.denialCode()).isEqualTo("ANNOUNCEMENT_ACCESS_DENIED");
        // TENANT id của tenant khác bị coi là sai cú pháp, không tiết lộ gì
        assertThat(svc.capabilities(AnnouncementTargetType.TENANT, UUID.randomUUID().toString()).targetAccess().denialCode())
                .isEqualTo("ANNOUNCEMENT_INVALID_TARGET");
    }

    @Test
    void capabilitiesWithoutTargetHaveNoTargetAccessAndIdWithoutTypeIsRejected() {
        AnnouncementService svc = withRealResolver();
        assertThat(svc.capabilities(null, null).targetAccess()).isNull();
        assertThat(svc.capabilities(null, "  ").targetAccess()).isNull();
        assertCode(() -> svc.capabilities(null, UUID.randomUUID().toString()), AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET);
        assertThat(svc.capabilities(AnnouncementTargetType.TENANT, null).targetAccess().allowed()).isTrue();
    }

    @Test
    void capabilitiesTargetAccessForCallerWithoutAnyAnnouncementPermissionDoesNotQuery() {
        permissions = codes(PermissionDefinition.SESSION_ATTENDANCE_READ);
        AnnouncementService svc = withRealResolver();
        TargetAccess t = svc.capabilities(AnnouncementTargetType.CLASS_SESSION, UUID.randomUUID().toString()).targetAccess();
        assertThat(t.allowed()).isFalse();
        assertThat(t.denialCode()).isEqualTo("ANNOUNCEMENT_ACCESS_DENIED");
        verifyNoInteractions(queries, scope);
    }

    // =============================================================== GET /requests/{clientRequestId}

    @Test
    void requestStatusIsScopedToTenantAndCurrentSender() {
        UUID id = UUID.randomUUID();
        Notification mine = Notification.builder().notificationId(id).notificationKey("MANUAL_ANNOUNCEMENT")
                .publishStatus(AnnouncementPublishStatus.PROCESSING).build();
        when(notificationRepository.findByTenantIdAndCreatedByUserIdAndClientRequestId(tenant, sender, clientRequestId))
                .thenReturn(Optional.of(mine));
        when(readRepository.recipientTotals(id)).thenReturn(new long[]{5, 3, 1});

        RequestStatusResponse r = service.requestStatus(clientRequestId);

        assertThat(r.clientRequestId()).isEqualTo(clientRequestId);
        assertThat(r.announcementId()).isEqualTo(id);
        assertThat(r.notificationId()).isEqualTo(id);
        assertThat(r.status()).isEqualTo(AnnouncementPublishStatus.PROCESSING);
        assertThat(r.recipientCount()).isEqualTo(5);
        assertThat(r.uniqueAccountCount()).isEqualTo(3);

        // cùng clientRequestId nhưng người gửi khác ⇒ truy vấn theo (tenant, người đó) ⇒ không thấy ⇒ 404
        currentUser = UUID.randomUUID();
        assertCode(() -> service.requestStatus(clientRequestId), AnnouncementErrorCode.ANNOUNCEMENT_NOT_FOUND);
        verify(notificationRepository).findByTenantIdAndCreatedByUserIdAndClientRequestId(eq(tenant), eq(currentUser), eq(clientRequestId));
    }

    @Test
    void requestStatusRejectsUnknownNonAnnouncementAndUnauthorizedCallers() {
        assertCode(() -> service.requestStatus(UUID.randomUUID()), AnnouncementErrorCode.ANNOUNCEMENT_NOT_FOUND);
        Notification other = Notification.builder().notificationId(UUID.randomUUID()).notificationKey("SOMETHING_ELSE").build();
        when(notificationRepository.findByTenantIdAndCreatedByUserIdAndClientRequestId(any(), any(), eq(clientRequestId)))
                .thenReturn(Optional.of(other));
        assertCode(() -> service.requestStatus(clientRequestId), AnnouncementErrorCode.ANNOUNCEMENT_NOT_FOUND);
        permissions = codes(PermissionDefinition.ANNOUNCEMENT_READ_ALL); // đọc được nhưng không có quyền gửi
        assertCode(() -> service.requestStatus(clientRequestId), AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
    }

    // =============================================================== history target filter / detail actions / targets

    @SuppressWarnings("unchecked")
    private AnnouncementReadRepository.HistoryFilter historyFilter(AnnouncementTargetType type, String id) {
        permissions = codes(PermissionDefinition.ANNOUNCEMENT_READ_ALL);
        when(readRepository.history(any(), anyInt(), anyInt(), anyBoolean())).thenReturn(new AnnouncementReadRepository.Page<>(List.of(), 0));
        service.history(null, type, id, null, null, null, null, null, 0, 20, null);
        ArgumentCaptor<AnnouncementReadRepository.HistoryFilter> captor = ArgumentCaptor.forClass(AnnouncementReadRepository.HistoryFilter.class);
        verify(readRepository, atLeastOnce()).history(captor.capture(), anyInt(), anyInt(), anyBoolean());
        return captor.getValue();
    }

    @Test
    void historyTargetFilterNormalisesIdPerTypeAndAllowsTypeOnly() {
        var f = historyFilter(AnnouncementTargetType.BRANCH, " 007 ");
        assertThat(f.targetType()).isEqualTo("BRANCH");
        assertThat(f.targetId()).isEqualTo("7");
        UUID id = UUID.randomUUID();
        assertThat(historyFilter(AnnouncementTargetType.CLASS_SESSION, id.toString().toUpperCase()).targetId()).isEqualTo(id.toString());
        var typeOnly = historyFilter(AnnouncementTargetType.COURSE, null);
        assertThat(typeOnly.targetType()).isEqualTo("COURSE");
        assertThat(typeOnly.targetId()).isNull();
        assertThat(historyFilter(null, null).targetType()).isNull();
    }

    @Test
    void historyTargetFilterRejectsBadIdAndIdWithoutType() {
        permissions = codes(PermissionDefinition.ANNOUNCEMENT_READ_ALL);
        assertCode(() -> service.history(null, AnnouncementTargetType.COURSE, "not-a-uuid", null, null, null, null, null, 0, 20, null),
                AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET);
        assertCode(() -> service.history(null, null, UUID.randomUUID().toString(), null, null, null, null, null, 0, 20, null),
                AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET);
        verify(readRepository, never()).history(any(), anyInt(), anyInt(), anyBoolean());
    }

    @Test
    void jsonbContainmentSpecKeepsTypeAndIdInOneTargetElementAndEscapes() {
        assertThat(AnnouncementReadRepository.targetSpecJson("CLASS_SESSION", "abc"))
                .isEqualTo("{\"targets\":[{\"type\":\"CLASS_SESSION\",\"id\":\"abc\"}]}");
        assertThat(AnnouncementReadRepository.targetSpecJson("COURSE", null)).isEqualTo("{\"targets\":[{\"type\":\"COURSE\"}]}");
        assertThat(AnnouncementReadRepository.targetSpecJson("ROLE", "a\"b\\c")).contains("\"id\":\"a\\\"b\\\\c\"");
    }

    private Notification announcement(UUID id, UUID owner) {
        Notification n = Notification.builder().notificationId(id).notificationKey("MANUAL_ANNOUNCEMENT").title("T").body("B")
                .createdByUserId(owner).publishStatus(AnnouncementPublishStatus.PARTIALLY_FAILED).build();
        n.setTenantId(tenant);
        when(notificationRepository.findById(id)).thenReturn(Optional.of(n));
        when(readRepository.recipientTotals(id)).thenReturn(new long[]{4, 3, 1});
        when(readRepository.pushStatusCounts(id)).thenReturn(Map.of("FAILED", 2L));
        return n;
    }

    @Test
    void detailActionsReflectRetryPermissionAndRetryableCountAndKeepPhase5Off() {
        UUID id = UUID.randomUUID();
        announcement(id, sender);
        when(readRepository.retryableFailedCount(eq(id), any(), anyInt(), anyInt())).thenReturn(2L);

        permissions = codes(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT, PermissionDefinition.ANNOUNCEMENT_RETRY);
        Actions withPermission = service.detail(id).actions();
        assertThat(withPermission.canRetry()).isTrue();
        assertThat(withPermission.retryableFailedCount()).isEqualTo(2);
        assertThat(withPermission.canRevoke()).isFalse();
        assertThat(withPermission.canRemindUnread()).isFalse();
        assertThat(withPermission.nextRemindAvailableAt()).isNull();
        assertThat(withPermission.remindCount()).isZero();
        assertThat(withPermission.remindMax()).isZero();

        permissions = codes(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT); // không có ANNOUNCEMENT_RETRY
        Actions noPermission = service.detail(id).actions();
        assertThat(noPermission.canRetry()).isFalse();
        assertThat(noPermission.retryableFailedCount()).isEqualTo(2);

        when(readRepository.retryableFailedCount(eq(id), any(), anyInt(), anyInt())).thenReturn(0L);
        permissions = codes(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT, PermissionDefinition.ANNOUNCEMENT_RETRY);
        assertThat(service.detail(id).actions().canRetry()).as("không còn dòng nào retry được").isFalse();
    }

    @Test
    void detailStillHidesOtherUsersAnnouncementsWithoutReadAll() {
        UUID id = UUID.randomUUID();
        announcement(id, UUID.randomUUID());
        permissions = codes(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT);
        assertCode(() -> service.detail(id), AnnouncementErrorCode.ANNOUNCEMENT_NOT_FOUND);
    }

    @Test
    void targetOptionsCarryStructuredFieldsAndNeverAPhoneNumber() {
        AnnouncementService svc = service;
        TargetInfo session = TargetInfo.builder().type(AnnouncementTargetType.CLASS_SESSION).id("s1").displayName("Cơ bản - 2026-12-22")
                .description("18:00-19:00").branchId(1L).branchName("CS1").courseId(course).courseName("Cơ bản")
                .status("SCHEDULED").sessionStatus("SCHEDULED").sessionDate("2026-12-22").startTime("18:00").endTime("19:00")
                .weekday("MONDAY").courseScheduleId(UUID.randomUUID()).branchAddress("1 Nguyễn Huệ").build();
        TargetInfo user = TargetInfo.builder().type(AnnouncementTargetType.USER).id("u1")
                .displayName(AnnouncementQueryRepository.anonymousAccountName(UUID.randomUUID().toString())).build();
        when(queries.listTargets(eq(AnnouncementTargetType.CLASS_SESSION), any(), any(), any(), any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(new AnnouncementQueryRepository.TargetPage(List.of(session), 1));
        when(queries.listTargets(eq(AnnouncementTargetType.USER), any(), any(), any(), any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(new AnnouncementQueryRepository.TargetPage(List.of(user), 1));

        TargetOption o = svc.targets(AnnouncementTargetType.CLASS_SESSION, null, null, null, null, null, null, 0, 20).getContent().get(0);
        assertThat(o.status()).isEqualTo("SCHEDULED");
        assertThat(o.weekday()).isEqualTo("MONDAY");
        assertThat(o.startTime()).isEqualTo("18:00");
        assertThat(o.endTime()).isEqualTo("19:00");
        assertThat(o.sessionDate()).isEqualTo("2026-12-22");
        assertThat(o.sessionStatus()).isEqualTo("SCHEDULED");
        assertThat(o.courseScheduleId()).isNotNull();
        assertThat(o.branchAddress()).isEqualTo("1 Nguyễn Huệ");
        assertThat(o.selectable()).isTrue();
        assertThat(o.disabledReason()).isNull();

        TargetOption u = svc.targets(AnnouncementTargetType.USER, "x", null, null, null, null, null, 0, 20).getContent().get(0);
        assertThat(u.displayName()).startsWith("Tài khoản #").matches("Tài khoản #[0-9a-f]{8}");
        assertThat(u.selectable()).isTrue();
    }

    @Test
    void anonymousAccountNameNeverUsesPhoneLikeData() {
        assertThat(AnnouncementQueryRepository.anonymousAccountName("123e4567-e89b-12d3-a456-426614174000")).isEqualTo("Tài khoản #123e4567");
        assertThat(AnnouncementQueryRepository.anonymousAccountName(null)).isEqualTo("Tài khoản #");
    }

    @Test
    void assignedCallerInANonOwnerContextCannotSendOrListTargets() {
        permissions = codes(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED);
        when(contextResolver.current()).thenAnswer(i -> new AccessContext(sender, UUID.randomUUID(), senderPerson,
                RelationshipType.GUARDIAN, Set.of(), permissions));
        assertCode(() -> service.preview(request("A", null)), AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        assertCode(() -> service.targets(AnnouncementTargetType.COURSE_SCHEDULE, null, null, null, null, null, null, 0, 20),
                AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        verifyNoInteractions(scope);
    }

    // =============================================================== security fixes (review round 1)

    @Test
    void previewWithoutClientRequestIdIssuesNoTokenAndTokenIsBoundToItsClientRequestId() {
        Request noCrid = new Request("A", "Nội dung", false, List.of(new TargetRef(AnnouncementTargetType.COURSE, course.toString())),
                EnumSet.of(AnnouncementAudienceType.STUDENT, AnnouncementAudienceType.GUARDIAN), null, null, null, null);
        assertThat(service.preview(noCrid).previewToken()).isNull();

        String token = service.preview(request("A", null)).previewToken();
        assertThat(token).isNotBlank();
        // cùng token nhưng clientRequestId mới ⇒ không dùng lại được để gửi thêm
        Request replayWithFreshId = new Request("A", "Nội dung", false,
                List.of(new TargetRef(AnnouncementTargetType.COURSE, course.toString())),
                EnumSet.of(AnnouncementAudienceType.STUDENT, AnnouncementAudienceType.GUARDIAN), UUID.randomUUID().toString(), null, null, token);
        assertCode(() -> service.send(replayWithFreshId), AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_INVALID);
        verify(notificationRepository, never()).save(any());
        // đúng clientRequestId ⇒ gửi được
        assertThat(service.send(request("A", token)).idempotentReplay()).isFalse();
    }

    private Notification storedAnnouncement(UUID id, UUID classId, String key) {
        Notification n = Notification.builder().notificationId(id).notificationKey(key).title("T").body("B")
                .createdByUserId(sender).createdByPersonId(senderPerson)
                .audienceSpec("{\"targets\":[{\"type\":\"COURSE_SCHEDULE\",\"id\":\"" + classId + "\",\"displayName\":\"Lớp\"}],\"audiences\":[\"STUDENT\"]}")
                .publishStatus(AnnouncementPublishStatus.COMPLETED).publishedAt(LocalDateTime.now()).build();
        n.setTenantId(tenant);
        when(notificationRepository.findById(id)).thenReturn(Optional.of(n));
        return n;
    }

    @Test
    void detailRecipientsAndRetryRecheckTheSendersCurrentAssignment() {
        permissions = codes(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED, PermissionDefinition.ANNOUNCEMENT_READ_ASSIGNED,
                PermissionDefinition.ANNOUNCEMENT_RETRY);
        UUID id = UUID.randomUUID(), classA = UUID.randomUUID();
        storedAnnouncement(id, classA, "MANUAL_ANNOUNCEMENT");
        // mất phân công hoàn toàn ⇒ 404 cho detail/recipients/retry
        when(scope.assignedCourseScheduleIds(eq(senderPerson), any(), any())).thenReturn(Set.of());
        assertCode(() -> service.detail(id), AnnouncementErrorCode.ANNOUNCEMENT_NOT_FOUND);
        assertCode(() -> service.recipients(id, null, null, null, null, 0, 20), AnnouncementErrorCode.ANNOUNCEMENT_NOT_FOUND);
        assertCode(() -> service.retry(id), AnnouncementErrorCode.ANNOUNCEMENT_NOT_FOUND);

        // phân công đã KẾT THÚC: còn xem được lịch sử (HISTORY) nhưng retry bị chặn (SEND không còn phạm vi)
        when(scope.assignedCourseScheduleIds(eq(senderPerson), any(), eq(Mode.HISTORY))).thenReturn(Set.of(classA));
        when(readRepository.recipientTotals(id)).thenReturn(new long[]{0, 0, 0});
        when(readRepository.pushStatusCounts(id)).thenReturn(Map.of());
        assertThat(service.detail(id).announcementId()).isEqualTo(id);
        assertCode(() -> service.retry(id), AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
    }

    @Test
    void readAllViewerIsNotSubjectToTheAssignmentRecheck() {
        permissions = codes(PermissionDefinition.ANNOUNCEMENT_READ_ALL);
        UUID id = UUID.randomUUID();
        storedAnnouncement(id, UUID.randomUUID(), "MANUAL_ANNOUNCEMENT");
        when(readRepository.recipientTotals(id)).thenReturn(new long[]{0, 0, 0});
        when(readRepository.pushStatusCounts(id)).thenReturn(Map.of());
        assertThat(service.detail(id).announcementId()).isEqualTo(id);
        verifyNoInteractions(scope);
    }

    @Test
    void classSessionTargetsOutsideTheAssignmentDatesAreListedButNotSelectable() {
        permissions = codes(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED);
        UUID classA = UUID.randomUUID(), okSession = UUID.randomUUID(), badSession = UUID.randomUUID();
        when(scope.assignedCourseScheduleIds(eq(senderPerson), any(), eq(Mode.SEND))).thenReturn(Set.of(classA));
        when(scope.assignedSessionIds(eq(senderPerson), anyCollection(), eq(Mode.SEND))).thenReturn(Set.of(okSession));
        when(queries.listTargets(eq(AnnouncementTargetType.CLASS_SESSION), any(), any(), any(), any(), any(), any(), any(), any(),
                anyInt(), anyInt())).thenReturn(new AnnouncementQueryRepository.TargetPage(
                List.of(info(AnnouncementTargetType.CLASS_SESSION, okSession, "Buổi 1"),
                        info(AnnouncementTargetType.CLASS_SESSION, badSession, "Buổi cũ")), 2));

        var page = service.targets(AnnouncementTargetType.CLASS_SESSION, null, null, null, null, null, null, 0, 20);

        assertThat(page.getContent().get(0).selectable()).isTrue();
        assertThat(page.getContent().get(1).selectable()).isFalse();
        assertThat(page.getContent().get(1).disabledReason()).isEqualTo("OUT_OF_ASSIGNMENT_SCOPE");
    }

    @Test
    void nullTargetElementsAreA400NotA500() {
        for (List<TargetRef> bad : List.of(Collections.singletonList((TargetRef) null),
                Arrays.asList(new TargetRef(AnnouncementTargetType.COURSE, course.toString()), null))) {
            assertThatThrownBy(() -> service.validateTargets(new ValidateTargetsRequest(bad)))
                    .isInstanceOfSatisfying(ApiException.class, e -> {
                        assertThat(e.getErrorCode()).isEqualTo(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET);
                        assertThat(e.getErrorCode().status().value()).isEqualTo(400);
                    });
            Request r = new Request("A", "B", false, bad, EnumSet.of(AnnouncementAudienceType.STUDENT), clientRequestId.toString(), null, null, null);
            assertCode(() -> service.preview(r), AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET);
        }
    }

    // =============================================================== Phase 5A: revoke

    private static Set<String> revokeCodes(PermissionDefinition... extra) {
        Set<String> s = codes(PermissionDefinition.ANNOUNCEMENT_REVOKE);
        Arrays.stream(extra).forEach(d -> s.add(d.getCode()));
        return s;
    }

    @Test
    void retryRechecksRevokedAfterTheRowLockAndNeverRequeues() {
        permissions = revokeCodes(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT, PermissionDefinition.ANNOUNCEMENT_RETRY,
                PermissionDefinition.ANNOUNCEMENT_READ_ALL);
        UUID id = UUID.randomUUID();
        Notification n = storedAnnouncement(id, UUID.randomUUID(), "MANUAL_ANNOUNCEMENT");
        org.mockito.Mockito.doAnswer(i -> { // revoke commit trong lúc chờ khóa
            n.setRevokedAt(LocalDateTime.now());
            return null;
        }).when(em).refresh(n);
        assertCode(() -> service.retry(id), AnnouncementErrorCode.ANNOUNCEMENT_REVOKED);
        verify(deliveryRepository, never()).requeueFailed(any(), any(), anyInt(), anyInt(), any());
        assertThat(n.getPublishStatus()).isNotEqualTo(AnnouncementPublishStatus.QUEUED);
    }

    @Test
    void revokeRequiresItsOwnPermissionAndAValidReason() {
        UUID id = UUID.randomUUID();
        storedAnnouncement(id, UUID.randomUUID(), "MANUAL_ANNOUNCEMENT");
        permissions = codes(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT, PermissionDefinition.ANNOUNCEMENT_RETRY, PermissionDefinition.ANNOUNCEMENT_READ_ALL);
        assertCode(() -> service.revoke(id, new RevokeRequest("Gửi nhầm lớp", null)), AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        permissions = revokeCodes(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT);
        for (String bad : new String[]{null, "", "  ngắn ", "x".repeat(501)}) {
            assertCode(() -> service.revoke(id, new RevokeRequest(bad, null)), AnnouncementErrorCode.ANNOUNCEMENT_INVALID_CONTENT);
        }
        verify(deliveryRepository, never()).skipUnsentForRevoked(any(), any());
    }

    @Test
    void revokeStampsAuditColumnsSkipsPendingPushAndIsIdempotent() {
        permissions = revokeCodes(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT);
        UUID id = UUID.randomUUID();
        Notification n = storedAnnouncement(id, UUID.randomUUID(), "MANUAL_ANNOUNCEMENT");
        when(deliveryRepository.skipUnsentForRevoked(eq(id), any())).thenReturn(7);

        RevokeResponse first = service.revoke(id, new RevokeRequest("  Gửi nhầm lớp  ", null));

        assertThat(first.revoked()).isTrue();
        assertThat(first.alreadyRevoked()).isFalse();
        assertThat(first.skippedPendingPushCount()).isEqualTo(7);
        assertThat(n.getRevokedAt()).isNotNull();
        assertThat(n.getRevokedByUserId()).isEqualTo(sender);
        assertThat(n.getRevokeReason()).isEqualTo("Gửi nhầm lớp");
        verify(em).lock(eq(n), eq(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE));
        // M5: publishStatus tính lại trong transaction thu hồi (không còn QUEUED/PROCESSING vĩnh viễn)
        verify(deliveryRepository).statusCounts(Set.of(id));
        // LOW: audit bền vững trong announcement_action_log
        ArgumentCaptor<com.dat.ai_receptionist_web.domain.Notification.AnnouncementActionLog> log =
                ArgumentCaptor.forClass(com.dat.ai_receptionist_web.domain.Notification.AnnouncementActionLog.class);
        verify(actionLogRepository).save(log.capture());
        assertThat(log.getValue().getAction()).isEqualTo("REVOKE");
        assertThat(log.getValue().getActorUserId()).isEqualTo(sender);
        assertThat(log.getValue().getAffectedAccountCount()).isEqualTo(7);

        RevokeResponse second = service.revoke(id, new RevokeRequest("Lý do khác hẳn", null));
        assertThat(second.alreadyRevoked()).isTrue();
        assertThat(second.revokeReason()).isEqualTo("Gửi nhầm lớp");
        assertThat(second.revokedAt()).isEqualTo(first.revokedAt());
        verify(deliveryRepository, times(1)).skipUnsentForRevoked(any(), any()); // không chạy lại
    }

    @Test
    void assignedSenderWhoLostSendScopeCannotRevoke() {
        permissions = revokeCodes(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED, PermissionDefinition.ANNOUNCEMENT_READ_ASSIGNED);
        UUID id = UUID.randomUUID(), classA = UUID.randomUUID();
        storedAnnouncement(id, classA, "MANUAL_ANNOUNCEMENT");
        when(scope.assignedCourseScheduleIds(eq(senderPerson), any(), eq(Mode.HISTORY))).thenReturn(Set.of(classA)); // chỉ còn xem được
        assertCode(() -> service.revoke(id, new RevokeRequest("Gửi nhầm lớp", null)), AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        verify(deliveryRepository, never()).skipUnsentForRevoked(any(), any());
    }

    @Test
    void revokedAnnouncementBlocksRetryAndDetailExposesLifecycleAndActions() {
        permissions = revokeCodes(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT, PermissionDefinition.ANNOUNCEMENT_RETRY,
                PermissionDefinition.ANNOUNCEMENT_READ_ALL);
        UUID id = UUID.randomUUID();
        Notification n = storedAnnouncement(id, UUID.randomUUID(), "MANUAL_ANNOUNCEMENT");
        when(readRepository.recipientTotals(id)).thenReturn(new long[]{0, 0, 0});
        when(readRepository.pushStatusCounts(id)).thenReturn(Map.of());
        when(readRepository.retryableFailedCount(eq(id), any(), anyInt(), anyInt())).thenReturn(3L);
        Detail before = service.detail(id);
        assertThat(before.actions().canRevoke()).isTrue();
        assertThat(before.actions().canRetry()).isTrue();
        assertThat(before.lifecycle().revoked()).isFalse();

        n.setRevokedAt(LocalDateTime.of(2026, 12, 18, 9, 0));
        n.setRevokedByUserId(sender);
        n.setRevokeReason("Gửi nhầm lớp");
        when(readRepository.userNames(any())).thenReturn(Map.of(sender, "Huấn luyện viên A"));
        Detail after = service.detail(id);
        assertThat(after.lifecycle().revoked()).isTrue();
        assertThat(after.lifecycle().revokedByName()).isEqualTo("Huấn luyện viên A");
        assertThat(after.lifecycle().revokeReason()).isEqualTo("Gửi nhầm lớp");
        assertThat(after.actions().canRevoke()).isFalse();
        assertThat(after.actions().canRetry()).isFalse();
        assertThat(after.actions().retryableFailedCount()).isZero();
        assertCode(() -> service.retry(id), AnnouncementErrorCode.ANNOUNCEMENT_REVOKED);
        assertThat(AnnouncementErrorCode.ANNOUNCEMENT_REVOKED.status().value()).isEqualTo(410);
    }

    // =============================================================== Phase 5B: remind unread

    private Set<String> remindCodes() {
        return codes(PermissionDefinition.ANNOUNCEMENT_REMIND, PermissionDefinition.ANNOUNCEMENT_SEND_TENANT);
    }

    private RemindRequest remindRequest(UUID crid) {
        return new RemindRequest(crid == null ? null : crid.toString(), "PUSH");
    }

    private static com.dat.ai_receptionist_web.domain.Notification.NotificationReminderState state(int count, LocalDateTime next) {
        return com.dat.ai_receptionist_web.domain.Notification.NotificationReminderState.builder()
                .reminderCount(count).nextDueAt(next).lastSentAt(LocalDateTime.now().minusHours(1)).build();
    }

    @Test
    void remindRequiresPermissionAndAClientRequestId() {
        UUID id = UUID.randomUUID();
        storedAnnouncement(id, UUID.randomUUID(), "MANUAL_ANNOUNCEMENT");
        permissions = codes(PermissionDefinition.ANNOUNCEMENT_RETRY, PermissionDefinition.ANNOUNCEMENT_SEND_TENANT);
        assertCode(() -> service.remindUnread(id, remindRequest(UUID.randomUUID())), AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        permissions = remindCodes();
        assertCode(() -> service.remindUnread(id, remindRequest(null)), AnnouncementErrorCode.ANNOUNCEMENT_INVALID_CONTENT);
        assertCode(() -> service.remindUnread(id, new RemindRequest(UUID.randomUUID().toString(), "SMS")),
                AnnouncementErrorCode.ANNOUNCEMENT_INVALID_CONTENT);
        verify(deliveryRepository, never()).requeueUnreadLeads(any(), anyInt(), anyInt(), any(), any());
    }

    @Test
    void remindRequeuesUnreadLeadsRecordsStateAndAuditAndSetsCooldown() {
        permissions = remindCodes();
        UUID id = UUID.randomUUID(), crid = UUID.randomUUID();
        Notification n = storedAnnouncement(id, UUID.randomUUID(), "MANUAL_ANNOUNCEMENT");
        when(reminderRepo.findByTenantIdAndNotificationKeyAndBusinessEntityId(any(), any(), eq(id))).thenReturn(Optional.empty());
        when(actionLogRepository.findByTenantIdAndNotificationIdAndActionAndClientRequestId(any(), eq(id), any(), eq(crid)))
                .thenReturn(Optional.empty());
        when(deliveryRepository.requeueUnreadLeads(eq(id), eq(properties.getMaxAttempts()), anyInt(), any(), any())).thenReturn(5);

        RemindResponse r = service.remindUnread(id, remindRequest(crid));

        assertThat(r.targetedAccountCount()).isEqualTo(5);
        assertThat(r.remindCount()).isEqualTo(1);
        assertThat(r.remindMax()).isEqualTo(3);
        assertThat(r.idempotentReplay()).isFalse();
        assertThat(r.nextRemindAvailableAt()).isAfter(LocalDateTime.now().plusHours(23));
        ArgumentCaptor<com.dat.ai_receptionist_web.domain.Notification.NotificationReminderState> st =
                ArgumentCaptor.forClass(com.dat.ai_receptionist_web.domain.Notification.NotificationReminderState.class);
        verify(reminderRepo).save(st.capture());
        assertThat(st.getValue().getReminderCount()).isEqualTo(1);
        assertThat(st.getValue().getNotificationKey()).isEqualTo("ANNOUNCEMENT_REMIND");
        assertThat(st.getValue().getBusinessEntityId()).isEqualTo(id);
        ArgumentCaptor<com.dat.ai_receptionist_web.domain.Notification.AnnouncementActionLog> logRow =
                ArgumentCaptor.forClass(com.dat.ai_receptionist_web.domain.Notification.AnnouncementActionLog.class);
        verify(actionLogRepository).save(logRow.capture());
        assertThat(logRow.getValue().getClientRequestId()).isEqualTo(crid);
        assertThat(logRow.getValue().getActorUserId()).isEqualTo(sender);
        assertThat(n.getPublishStatus()).isEqualTo(AnnouncementPublishStatus.COMPLETED); // remind không đổi trạng thái phát hành gốc
        verify(em).lock(eq(n), eq(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE));
        verifyNoInteractions(recipientRepository); // không tạo/ghi inbox mới
    }

    @Test
    void remindIsIdempotentPerClientRequestIdAndDoesNotRequeueTwice() {
        permissions = remindCodes();
        UUID id = UUID.randomUUID(), crid = UUID.randomUUID();
        storedAnnouncement(id, UUID.randomUUID(), "MANUAL_ANNOUNCEMENT");
        var logged = com.dat.ai_receptionist_web.domain.Notification.AnnouncementActionLog.builder().notificationId(id)
                .affectedAccountCount(4).sequenceNo(2).createdAt(LocalDateTime.now()).build();
        when(actionLogRepository.findByTenantIdAndNotificationIdAndActionAndClientRequestId(any(), eq(id), any(), eq(crid)))
                .thenReturn(Optional.of(logged));

        RemindResponse r = service.remindUnread(id, remindRequest(crid));

        assertThat(r.idempotentReplay()).isTrue();
        assertThat(r.targetedAccountCount()).isEqualTo(4);
        assertThat(r.remindCount()).isEqualTo(2);
        verify(deliveryRepository, never()).requeueUnreadLeads(any(), anyInt(), anyInt(), any(), any());
        verify(reminderRepo, never()).save(any());
    }

    @Test
    void cooldownLimitNothingToSendRevokedAndStillPublishingAreRejected() {
        permissions = remindCodes();
        UUID id = UUID.randomUUID();
        Notification n = storedAnnouncement(id, UUID.randomUUID(), "MANUAL_ANNOUNCEMENT");
        when(actionLogRepository.findByTenantIdAndNotificationIdAndActionAndClientRequestId(any(), any(), any(), any()))
                .thenReturn(Optional.empty());
        LocalDateTime next = LocalDateTime.now().plusHours(5);
        when(reminderRepo.findByTenantIdAndNotificationKeyAndBusinessEntityId(any(), any(), eq(id)))
                .thenReturn(Optional.of(state(1, next)));
        assertThatThrownBy(() -> service.remindUnread(id, remindRequest(UUID.randomUUID()))).isInstanceOfSatisfying(ApiException.class, e -> {
            assertThat(e.getErrorCode()).isEqualTo(AnnouncementErrorCode.ANNOUNCEMENT_REMIND_COOLDOWN);
            assertThat(e.getErrorCode().status().value()).isEqualTo(429);
            assertThat(e.responseDetail()).contains("nextRemindAvailableAt=" + next);
        });

        when(reminderRepo.findByTenantIdAndNotificationKeyAndBusinessEntityId(any(), any(), eq(id)))
                .thenReturn(Optional.of(state(3, LocalDateTime.now().minusHours(1))));
        assertCode(() -> service.remindUnread(id, remindRequest(UUID.randomUUID())), AnnouncementErrorCode.ANNOUNCEMENT_REMIND_LIMIT_REACHED);

        when(reminderRepo.findByTenantIdAndNotificationKeyAndBusinessEntityId(any(), any(), eq(id)))
                .thenReturn(Optional.of(state(1, LocalDateTime.now().minusHours(1))));
        when(deliveryRepository.requeueUnreadLeads(any(), anyInt(), anyInt(), any(), any())).thenReturn(0);
        assertCode(() -> service.remindUnread(id, remindRequest(UUID.randomUUID())), AnnouncementErrorCode.ANNOUNCEMENT_REMIND_NOTHING_TO_SEND);
        verify(reminderRepo, never()).save(any());
        verify(actionLogRepository, never()).save(any());

        n.setPublishStatus(AnnouncementPublishStatus.PROCESSING);
        assertCode(() -> service.remindUnread(id, remindRequest(UUID.randomUUID())), AnnouncementErrorCode.ANNOUNCEMENT_REMIND_NOTHING_TO_SEND);
        n.setPublishStatus(AnnouncementPublishStatus.COMPLETED);
        n.setRevokedAt(LocalDateTime.now());
        assertCode(() -> service.remindUnread(id, remindRequest(UUID.randomUUID())), AnnouncementErrorCode.ANNOUNCEMENT_REVOKED);
    }

    @Test
    void detailActionsExposeRemindStateComputedOnTheServer() {
        permissions = codes(PermissionDefinition.ANNOUNCEMENT_REMIND, PermissionDefinition.ANNOUNCEMENT_READ_ALL);
        UUID id = UUID.randomUUID();
        storedAnnouncement(id, UUID.randomUUID(), "MANUAL_ANNOUNCEMENT");
        when(readRepository.recipientTotals(id)).thenReturn(new long[]{10, 10, 4}); // 6 chưa đọc
        when(readRepository.pushStatusCounts(id)).thenReturn(Map.of());
        when(reminderRepo.findByTenantIdAndNotificationKeyAndBusinessEntityId(any(), any(), eq(id))).thenReturn(Optional.empty());
        Actions open = service.detail(id).actions();
        assertThat(open.canRemindUnread()).isTrue();
        assertThat(open.remindCount()).isZero();
        assertThat(open.remindMax()).isEqualTo(3);
        assertThat(open.nextRemindAvailableAt()).isNull();

        LocalDateTime next = LocalDateTime.now().plusHours(3);
        when(reminderRepo.findByTenantIdAndNotificationKeyAndBusinessEntityId(any(), any(), eq(id))).thenReturn(Optional.of(state(2, next)));
        Actions cooling = service.detail(id).actions();
        assertThat(cooling.canRemindUnread()).isFalse();
        assertThat(cooling.nextRemindAvailableAt()).isEqualTo(next);
        assertThat(cooling.remindCount()).isEqualTo(2);

        when(readRepository.recipientTotals(id)).thenReturn(new long[]{10, 10, 10}); // tất cả đã đọc
        when(reminderRepo.findByTenantIdAndNotificationKeyAndBusinessEntityId(any(), any(), eq(id))).thenReturn(Optional.empty());
        assertThat(service.detail(id).actions().canRemindUnread()).isFalse();
    }
}
