package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.config.AnnouncementProperties;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Core.UserPerson;
import com.dat.ai_receptionist_web.domain.Notification.AnnouncementSchedule;
import com.dat.ai_receptionist_web.dto.Notification.AnnouncementDTO.*;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementAudienceType;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementPublishStatus;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementTargetType;
import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import com.dat.ai_receptionist_web.enums.Security.RelationshipType;
import com.dat.ai_receptionist_web.enums.Security.UserStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.AnnouncementErrorCode;
import com.dat.ai_receptionist_web.repository.Core.UserPersonRepository;
import com.dat.ai_receptionist_web.repository.Notification.AnnouncementScheduleRepository;
import com.dat.ai_receptionist_web.service.Security.AuthorizationService;
import com.dat.ai_receptionist_web.service.Security.AuthorizationSnapshot;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.service.Training.access.StaffAssignmentScopeService;
import com.dat.ai_receptionist_web.testing.TenantTestExtension;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(TenantTestExtension.class)
class ScheduledAnnouncementServiceTest {
    private final AnnouncementService announcementService = mock(AnnouncementService.class);
    private final AnnouncementScheduleRepository repository = mock(AnnouncementScheduleRepository.class);
    private final CurrentAccessContextResolver resolver = mock(CurrentAccessContextResolver.class);
    private final AnnouncementProperties properties = new AnnouncementProperties();
    private final AnnouncementAccessPolicy policy = new AnnouncementAccessPolicy(mock(StaffAssignmentScopeService.class), properties);
    private final AuthorizationService authorization = mock(AuthorizationService.class);
    private final UserPersonRepository userPersons = mock(UserPersonRepository.class);
    private ScheduledAnnouncementService service;

    private final UUID tenant = TenantContext.DEFAULT_TENANT_ID;
    private final UUID user = UUID.randomUUID();
    private final UUID person = UUID.randomUUID();
    private UUID currentUser = user;
    private Set<String> permissions = Set.of(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT.getCode());

    private ScheduledAnnouncementService build() {
        return new ScheduledAnnouncementService(announcementService, repository, resolver, policy, properties,
                new ObjectMapper(), authorization, userPersons, mock(PlatformTransactionManager.class));
    }

    @BeforeEach
    void setUp() {
        service = build();
        when(resolver.current()).thenAnswer(i -> new AccessContext(currentUser, UUID.randomUUID(), person,
                RelationshipType.OWNER, Set.of(), permissions));
        when(announcementService.checkSchedulable(any(), any()))
                .thenReturn(new AnnouncementService.ScheduleCheck(10, "hash-10"));
        when(repository.save(any())).thenAnswer(i -> {
            AnnouncementSchedule s = i.getArgument(0);
            s.setAnnouncementScheduleId(UUID.randomUUID());
            return s;
        });
    }

    private ScheduleRequest request(LocalDateTime at, UUID crid) {
        return new ScheduleRequest("Nghỉ lễ", "Nội dung", false,
                List.of(new TargetRef(AnnouncementTargetType.COURSE, UUID.randomUUID().toString())),
                EnumSet.of(AnnouncementAudienceType.STUDENT), at == null ? null : at.withNano(0).toString(), crid == null ? null : crid.toString());
    }

    private static LocalDateTime inMinutes(long m) {
        return LocalDateTime.now(AnnouncementService.ZONE).plusMinutes(m);
    }

    private void assertCode(Runnable r, AnnouncementErrorCode code) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    // ------------------------------------------------------------ create / time window / permissions

    @Test
    void scheduledTimeMustBeBetweenMinLeadAndMaxHorizon() {
        UUID crid = UUID.randomUUID();
        for (LocalDateTime bad : new LocalDateTime[]{null, inMinutes(-5), inMinutes(0), LocalDateTime.now(AnnouncementService.ZONE).plusDays(31)}) {
            assertCode(() -> service.create(request(bad, crid)), AnnouncementErrorCode.ANNOUNCEMENT_SCHEDULE_INVALID_TIME);
        }
        verify(repository, never()).save(any());
        assertThat(service.create(request(inMinutes(2), crid)).status()).isEqualTo("SCHEDULED");
        properties.getScheduled().setMaxDaysAhead(1);
        assertCode(() -> service.create(request(LocalDateTime.now(AnnouncementService.ZONE).plusDays(2), UUID.randomUUID())),
                AnnouncementErrorCode.ANNOUNCEMENT_SCHEDULE_INVALID_TIME);
    }

    @Test
    void createRequiresSendPermissionAFlagAndAClientRequestId() {
        permissions = Set.of(PermissionDefinition.SESSION_ATTENDANCE_CREATE.getCode(), PermissionDefinition.ANNOUNCEMENT_READ_ALL.getCode());
        assertCode(() -> service.create(request(inMinutes(5), UUID.randomUUID())), AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        permissions = Set.of(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT.getCode());
        assertCode(() -> service.create(request(inMinutes(5), null)), AnnouncementErrorCode.ANNOUNCEMENT_INVALID_CONTENT);
        properties.getScheduled().setEnabled(false);
        assertCode(() -> service.create(request(inMinutes(5), UUID.randomUUID())), AnnouncementErrorCode.ANNOUNCEMENT_SCHEDULE_DISABLED);
        assertThat(policy.capabilities(resolver.current()).canSchedule()).isFalse();
        properties.getScheduled().setEnabled(true);
        assertThat(policy.capabilities(resolver.current()).canSchedule()).isTrue();
        verify(repository, never()).save(any());
    }

    @Test
    void createValidatesPermissionAndRecipientsThroughTheSendPathAndStoresAPayload() {
        UUID crid = UUID.randomUUID();
        ScheduledAnnouncement s = service.create(request(inMinutes(10), crid));
        verify(announcementService).checkSchedulable(any(AccessContext.class), any(Request.class));
        ArgumentCaptor<AnnouncementSchedule> saved = ArgumentCaptor.forClass(AnnouncementSchedule.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getPayload()).contains("\"title\":\"Nghỉ lễ\"").contains("COURSE");
        assertThat(saved.getValue().getCreatedByUserId()).isEqualTo(user);
        assertThat(saved.getValue().getCreatedRelationshipType()).isEqualTo("OWNER");
        assertThat(s.canCancel()).isTrue();

        // checkSchedulable từ chối (mất quyền / không có người nhận) ⇒ không lưu
        doThrow(new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED)).when(announcementService).checkSchedulable(any(), any());
        clearInvocations(repository);
        assertCode(() -> service.create(request(inMinutes(10), UUID.randomUUID())), AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        verify(repository, never()).save(any());
    }

    @Test
    void createIsIdempotentPerClientRequestIdAndDetectsConflicts() {
        UUID crid = UUID.randomUUID();
        LocalDateTime at = inMinutes(30);
        ScheduleRequest original = request(at, crid);
        service.create(original);
        ArgumentCaptor<AnnouncementSchedule> saved = ArgumentCaptor.forClass(AnnouncementSchedule.class);
        verify(repository).save(saved.capture());
        when(repository.findByRequest(any(), eq(user), eq(crid))).thenReturn(Optional.of(saved.getValue()));
        clearInvocations(repository, announcementService);

        assertThat(service.create(original).scheduleId()).isEqualTo(saved.getValue().getAnnouncementScheduleId());
        verify(repository, never()).save(any());
        verify(announcementService, never()).checkSchedulable(any(), any());
        ScheduleRequest different = new ScheduleRequest("Khác", "Khác", false, original.targets(), null, at.withNano(0).toString(), crid.toString());
        assertCode(() -> service.create(different), AnnouncementErrorCode.ANNOUNCEMENT_IDEMPOTENCY_CONFLICT);
    }

    // ------------------------------------------------------------ cancel / update races

    private AnnouncementSchedule existing(String status, UUID owner) {
        AnnouncementSchedule s = AnnouncementSchedule.builder().announcementScheduleId(UUID.randomUUID()).createdByUserId(owner)
                .createdByPersonId(person).createdRelationshipType("OWNER").clientRequestId(UUID.randomUUID())
                .requestFingerprint("f").scheduledAt(inMinutes(60)).status(status)
                .payload("{\"title\":\"T\",\"body\":\"B\",\"urgent\":false,\"targets\":[{\"type\":\"COURSE\",\"id\":\"" + UUID.randomUUID()
                        + "\"}],\"audiences\":[\"STUDENT\"]}").build();
        s.setTenantId(tenant);
        when(repository.find(any(), eq(s.getAnnouncementScheduleId()))).thenReturn(Optional.of(s));
        return s;
    }

    @Test
    void cancelWinsOnlyWhileScheduledAndLosesCleanlyToTheWorker() {
        AnnouncementSchedule s = existing("SCHEDULED", user);
        UUID id = s.getAnnouncementScheduleId();
        when(repository.cancel(any(), eq(id), eq(user), any())).thenReturn(true);
        service.cancel(id);
        verify(repository).cancel(any(), eq(id), eq(user), any());

        // worker đã claim: CAS thất bại và trạng thái hiện tại là PROCESSING ⇒ 409
        when(repository.cancel(any(), eq(id), eq(user), any())).thenReturn(false);
        s.setStatus("PROCESSING");
        assertCode(() -> service.cancel(id), AnnouncementErrorCode.ANNOUNCEMENT_SCHEDULE_NOT_EDITABLE);
        s.setStatus("SENT");
        assertCode(() -> service.cancel(id), AnnouncementErrorCode.ANNOUNCEMENT_SCHEDULE_NOT_EDITABLE);
        // hủy lại lịch đã hủy ⇒ idempotent
        s.setStatus("CANCELED");
        assertThat(service.cancel(id).status()).isEqualTo("CANCELED");
    }

    @Test
    void otherUsersSchedulesAreNotFoundAndReadAllAloneCannotCancelOnlyRevokeCan() {
        AnnouncementSchedule s = existing("SCHEDULED", UUID.randomUUID());
        UUID id = s.getAnnouncementScheduleId();
        assertCode(() -> service.cancel(id), AnnouncementErrorCode.ANNOUNCEMENT_SCHEDULED_NOT_FOUND);
        assertCode(() -> service.update(id, request(inMinutes(5), UUID.randomUUID())), AnnouncementErrorCode.ANNOUNCEMENT_SCHEDULED_NOT_FOUND);
        // M4: READ_ALL là quyền đọc: thấy được nhưng KHÔNG hủy được
        permissions = Set.of(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT.getCode(), PermissionDefinition.ANNOUNCEMENT_READ_ALL.getCode());
        assertCode(() -> service.cancel(id), AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        assertThat(service.get(id).canCancel()).isFalse();
        verify(repository, never()).cancel(any(), any(), any(), any());
        // READ_ALL + ANNOUNCEMENT_REVOKE ⇒ hủy được
        permissions = Set.of(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT.getCode(), PermissionDefinition.ANNOUNCEMENT_READ_ALL.getCode(),
                PermissionDefinition.ANNOUNCEMENT_REVOKE.getCode());
        assertThat(service.get(id).canCancel()).isTrue();
        when(repository.cancel(any(), eq(id), eq(user), any())).thenReturn(true);
        assertThat(service.cancel(id)).isNotNull();
        // update vẫn chỉ cho chủ sở hữu
        assertCode(() -> service.update(id, request(inMinutes(5), UUID.randomUUID())), AnnouncementErrorCode.ANNOUNCEMENT_SCHEDULED_NOT_FOUND);
    }

    @Test
    void updateIsRejectedWhenTheActivePersonDiffersFromTheStoredCreatorContext() {
        AnnouncementSchedule s = existing("SCHEDULED", user);
        s.setCreatedByPersonId(UUID.randomUUID()); // lịch tạo dưới person khác; worker sẽ chạy dưới person này
        assertCode(() -> service.update(s.getAnnouncementScheduleId(), request(inMinutes(5), UUID.randomUUID())),
                AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        verify(repository, never()).update(any(), any(), any(), any(), any(), anyInt(), any(), any());
        verify(announcementService, never()).checkSchedulable(any(), any());
    }

    @Test
    void deferKeepsTheOriginalScheduledAtSoMaxLatenessStillApplies() throws Exception {
        String src = java.nio.file.Files.readString(java.nio.file.Path.of(
                "src/main/java/com/dat/ai_receptionist_web/repository/Notification/AnnouncementScheduleRepository.java"));
        String defer = src.substring(src.indexOf("public boolean defer"), src.indexOf("public boolean hasDue"));
        assertThat(defer).contains("s.nextAttemptAt = :next").doesNotContain("s.scheduledAt");
        assertThat(src).contains("COALESCE(q.next_attempt_at, q.scheduled_at) <= :now")
                .contains("coalesce(s.nextAttemptAt, s.scheduledAt) <= :now");
        // lateness vẫn tính từ scheduledAt gốc: lịch đã hoãn nhưng quá hạn ⇒ SCHEDULE_EXPIRED, không gửi
        AnnouncementSchedule s = existing("PROCESSING", user);
        s.setNextAttemptAt(LocalDateTime.now(AnnouncementService.ZONE).minusMinutes(1));
        s.setScheduledAt(LocalDateTime.now(AnnouncementService.ZONE).minusMinutes(properties.getScheduled().getMaxLatenessMinutes() + 1));
        UUID token = UUID.randomUUID();
        service.executeOne(tenant, s.getAnnouncementScheduleId(), token);
        verify(repository).markFailed(eq(s.getAnnouncementScheduleId()), eq(token), eq("SCHEDULE_EXPIRED"), any());
        verify(announcementService, never()).sendScheduled(any(), any());
    }

    @Test
    void updateIsRejectedWhenNotScheduledOrWhenTheWorkerClaimedItFirst() {
        AnnouncementSchedule s = existing("SENT", user);
        UUID id = s.getAnnouncementScheduleId();
        assertCode(() -> service.update(id, request(inMinutes(5), UUID.randomUUID())), AnnouncementErrorCode.ANNOUNCEMENT_SCHEDULE_NOT_EDITABLE);
        s.setStatus("SCHEDULED");
        when(repository.update(any(), eq(id), any(), any(), any(), anyInt(), any(), any())).thenReturn(false); // worker thắng ngay trước CAS
        assertCode(() -> service.update(id, request(inMinutes(5), UUID.randomUUID())), AnnouncementErrorCode.ANNOUNCEMENT_SCHEDULE_NOT_EDITABLE);
        when(repository.update(any(), eq(id), any(), any(), any(), anyInt(), any(), any())).thenReturn(true);
        assertThat(service.update(id, request(inMinutes(5), UUID.randomUUID()))).isNotNull();
    }

    // ------------------------------------------------------------ execution

    private void givenCreatorStillAllowed(AnnouncementSchedule s, Set<String> perms, UserStatus status) {
        when(authorization.loadSnapshot(eq(user), eq(tenant))).thenReturn(new AuthorizationSnapshot(user, "0900", status, 1L, tenant,
                Set.of(), Map.of(), perms));
        UserPerson link = mock(UserPerson.class);
        when(link.getRelationshipType()).thenReturn(RelationshipType.OWNER);
        when(link.getUserPersonId()).thenReturn(UUID.randomUUID());
        when(userPersons.findByUser_UserIdAndPerson_PersonIdAndActiveTrue(user, person)).thenReturn(Optional.of(link));
    }

    private static SendResponse sent(UUID announcementId) {
        return new SendResponse(announcementId, announcementId, AnnouncementPublishStatus.QUEUED, 3, 3, 3, LocalDateTime.now(), false, true);
    }

    @Test
    void executionRebuildsCurrentPermissionsAndSendsThroughTheSharedPathUsingTheScheduleIdAsRequestId() {
        AnnouncementSchedule s = existing("PROCESSING", user);
        UUID id = s.getAnnouncementScheduleId(), token = UUID.randomUUID(), announcement = UUID.randomUUID();
        givenCreatorStillAllowed(s, Set.of(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT.getCode()), UserStatus.ACTIVE);
        when(announcementService.sendScheduled(any(), any())).thenReturn(sent(announcement));
        when(repository.markSent(eq(id), eq(token), eq(announcement), any())).thenReturn(true);

        service.executeOne(tenant, id, token);

        ArgumentCaptor<AccessContext> ctx = ArgumentCaptor.forClass(AccessContext.class);
        ArgumentCaptor<Request> req = ArgumentCaptor.forClass(Request.class);
        verify(announcementService).sendScheduled(ctx.capture(), req.capture());
        assertThat(ctx.getValue().permissionCodes()).containsExactly(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT.getCode());
        assertThat(ctx.getValue().activePersonId()).isEqualTo(person);
        assertThat(req.getValue().clientRequestId()).isEqualTo(id.toString()); // idempotent theo id lịch
        assertThat(req.getValue().previewToken()).isNull();
        verify(repository).markSent(eq(id), eq(token), eq(announcement), any());
        verify(repository, never()).markFailed(any(), any(), any(), any());
    }

    @Test
    void executionFailsWithoutSendingWhenCreatorLostPermissionIsInactiveOrLostContext() {
        AnnouncementSchedule s = existing("PROCESSING", user);
        UUID id = s.getAnnouncementScheduleId(), token = UUID.randomUUID();
        // mất quyền: ctx dựng lại KHÔNG còn quyền ⇒ đường gửi chung từ chối ⇒ FAILED, không tạo announcement
        givenCreatorStillAllowed(s, Set.of(PermissionDefinition.SESSION_ATTENDANCE_CREATE.getCode()), UserStatus.ACTIVE);
        when(announcementService.sendScheduled(any(), any())).thenThrow(new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED));
        service.executeOne(tenant, id, token);
        verify(repository).markFailed(eq(id), eq(token), eq("ANNOUNCEMENT_ACCESS_DENIED"), any());
        verify(repository, never()).markSent(any(), any(), any(), any());

        // người tạo bị khóa
        clearInvocations(repository, announcementService);
        when(repository.find(any(), eq(id))).thenReturn(Optional.of(s));
        givenCreatorStillAllowed(s, Set.of(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT.getCode()), UserStatus.DISABLED);
        service.executeOne(tenant, id, token);
        verify(repository).markFailed(eq(id), eq(token), eq("ANNOUNCEMENT_ACCESS_DENIED"), any());
        verifyNoInteractions(announcementService);

        // context OWNER không còn
        clearInvocations(repository);
        givenCreatorStillAllowed(s, Set.of(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT.getCode()), UserStatus.ACTIVE);
        when(userPersons.findByUser_UserIdAndPerson_PersonIdAndActiveTrue(user, person)).thenReturn(Optional.empty());
        service.executeOne(tenant, id, token);
        verify(repository).markFailed(eq(id), eq(token), eq("ANNOUNCEMENT_ACCESS_DENIED"), any());
    }

    @Test
    void executionRecordsNoRecipientsAndRateLimitAsFailedWithTheErrorCode() {
        AnnouncementSchedule s = existing("PROCESSING", user);
        UUID id = s.getAnnouncementScheduleId(), token = UUID.randomUUID();
        givenCreatorStillAllowed(s, Set.of(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT.getCode()), UserStatus.ACTIVE);
        when(announcementService.sendScheduled(any(), any())).thenThrow(new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_NO_RECIPIENTS));
        service.executeOne(tenant, id, token);
        verify(repository).markFailed(eq(id), eq(token), eq("ANNOUNCEMENT_NO_RECIPIENTS"), any());
    }

    @Test
    void unexpectedErrorLeavesTheLeaseToExpireAndAttemptsAreCapped() {
        AnnouncementSchedule s = existing("PROCESSING", user);
        UUID id = s.getAnnouncementScheduleId(), token = UUID.randomUUID();
        givenCreatorStillAllowed(s, Set.of(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT.getCode()), UserStatus.ACTIVE);
        when(announcementService.sendScheduled(any(), any())).thenThrow(new IllegalStateException("db down"));
        assertThatThrownBy(() -> service.executeOne(tenant, id, token)).isInstanceOf(IllegalStateException.class);
        verify(repository, never()).markFailed(any(), any(), any(), any());
        verify(repository, never()).markSent(any(), any(), any(), any());

        clearInvocations(announcementService);
        s.setAttemptCount(properties.getScheduled().getMaxAttempts() + 1);
        service.executeOne(tenant, id, token);
        verify(repository).markFailed(eq(id), eq(token), eq("ATTEMPTS_EXHAUSTED"), any());
        verifyNoInteractions(announcementService);
    }

    @Test
    void migrationV87RelaxesTheActionCheckAndAddsTheRecipientSnapshot() throws Exception {
        String sql = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/db/migration/V87__announcement_security_followups.sql"));
        assertThat(sql).contains("'REMIND', 'REVOKE'").contains("recipient_set_hash").contains("recipient_count_at_schedule")
                .contains("DROP CONSTRAINT IF EXISTS ck_announcement_action_log_action");
    }

    @Test
    void scheduledAtWithOffsetOrZIsRejectedAsInvalidTime() {
        for (String bad : new String[]{"2030-01-01T08:00:00Z", "2030-01-01T08:00:00+07:00", "2030-01-01 08:00", "tomorrow", "2030-01-01"}) {
            ScheduleRequest r = new ScheduleRequest("t", "b", false, request(inMinutes(5), null).targets(), null, bad, UUID.randomUUID().toString());
            assertCode(() -> service.create(r), AnnouncementErrorCode.ANNOUNCEMENT_SCHEDULE_INVALID_TIME);
        }
        verify(repository, never()).save(any());
    }

    @Test
    void createStopsAtMaxPendingPerUser() {
        properties.getScheduled().setMaxPendingPerUser(20);
        when(repository.countPending(any(), eq(user))).thenReturn(20L);
        assertCode(() -> service.create(request(inMinutes(5), UUID.randomUUID())), AnnouncementErrorCode.ANNOUNCEMENT_RATE_LIMIT_EXCEEDED);
        verify(repository, never()).save(any());
        when(repository.countPending(any(), eq(user))).thenReturn(19L);
        assertThat(service.create(request(inMinutes(5), UUID.randomUUID()))).isNotNull();
    }

    @Test
    void createStoresRecipientSnapshotForLaterAudienceComparison() {
        service.create(request(inMinutes(5), UUID.randomUUID()));
        ArgumentCaptor<AnnouncementSchedule> saved = ArgumentCaptor.forClass(AnnouncementSchedule.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getRecipientCountAtSchedule()).isEqualTo(10);
        assertThat(saved.getValue().getRecipientSetHash()).isEqualTo("hash-10");
    }

    @Test
    void createRaceOnUniqueIndexReplaysTheWinnerInsteadOfFailing() {
        UUID crid = UUID.randomUUID();
        ScheduleRequest req = request(inMinutes(5), crid);
        ScheduledAnnouncementService other = build();
        AnnouncementSchedule[] winner = new AnnouncementSchedule[1];
        when(repository.findByRequest(any(), any(), eq(crid))).thenAnswer(i -> Optional.ofNullable(winner[0]));
        // pre-check rỗng; save ném lỗi unique vì "người kia" (cùng request) vừa commit
        doAnswer(i -> {
            AnnouncementSchedule s = i.getArgument(0);
            s.setAnnouncementScheduleId(UUID.randomUUID());
            winner[0] = s;
            throw new org.springframework.dao.DataIntegrityViolationException("uk_announcement_schedule_request");
        }).when(repository).save(any());
        ScheduledAnnouncement r = other.create(req);
        assertThat(r.scheduleId()).isEqualTo(winner[0].getAnnouncementScheduleId());
    }

    @Test
    void overdueScheduleBecomesExpiredNotSent() {
        AnnouncementSchedule s = existing("PROCESSING", user);
        s.setScheduledAt(LocalDateTime.now(AnnouncementService.ZONE).minusMinutes(properties.getScheduled().getMaxLatenessMinutes() + 5));
        UUID id = s.getAnnouncementScheduleId(), token = UUID.randomUUID();
        service.executeOne(tenant, id, token);
        verify(repository).markFailed(eq(id), eq(token), eq("SCHEDULE_EXPIRED"), any());
        verifyNoInteractions(authorization);
        verify(announcementService, never()).sendScheduled(any(), any());
    }

    @Test
    void expireStaleUsesTheLatenessCutoff() {
        properties.getScheduled().setMaxLatenessMinutes(30);
        when(repository.expireStale(any(), any(), any())).thenReturn(3);
        assertThat(service.expireStale(tenant)).isEqualTo(3);
        ArgumentCaptor<LocalDateTime> cutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(repository).expireStale(eq(tenant), cutoff.capture(), any());
        assertThat(cutoff.getValue()).isBefore(LocalDateTime.now(AnnouncementService.ZONE).minusMinutes(29));
    }

    @Test
    void rateLimitAtExecutionDefersInsteadOfFailingPermanently() {
        AnnouncementSchedule s = existing("PROCESSING", user);
        UUID id = s.getAnnouncementScheduleId(), token = UUID.randomUUID();
        givenCreatorStillAllowed(s, Set.of(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT.getCode()), UserStatus.ACTIVE);
        when(announcementService.sendScheduled(any(), any())).thenThrow(new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_RATE_LIMIT_EXCEEDED));
        service.executeOne(tenant, id, token);
        verify(repository).defer(eq(id), eq(token), any(), any());
        verify(repository, never()).markFailed(any(), any(), any(), any());
    }

    @Test
    void audienceGrowthBeyondBothThresholdsFailsWithAudienceChanged() {
        AnnouncementSchedule s = existing("PROCESSING", user);
        s.setRecipientCountAtSchedule(100);
        UUID id = s.getAnnouncementScheduleId(), token = UUID.randomUUID();
        givenCreatorStillAllowed(s, Set.of(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT.getCode()), UserStatus.ACTIVE);
        when(announcementService.checkSchedulable(any(), any())).thenReturn(new AnnouncementService.ScheduleCheck(160, "h2"));
        service.executeOne(tenant, id, token);
        verify(repository).markFailed(eq(id), eq(token), eq("AUDIENCE_CHANGED"), any());
        verify(announcementService, never()).sendScheduled(any(), any());
    }

    @Test
    void audienceGrowthThresholdNeedsBothPercentAndAbsoluteAccounts() {
        assertThat(service.audienceGrewTooMuch(100, 151)).isTrue();   // +51% và +51 > 20
        assertThat(service.audienceGrewTooMuch(100, 150)).isFalse();  // đúng +50%
        assertThat(service.audienceGrewTooMuch(10, 25)).isFalse();    // +150% nhưng chỉ +15 tài khoản
        assertThat(service.audienceGrewTooMuch(10, 31)).isTrue();     // +210%, +21
        assertThat(service.audienceGrewTooMuch(100, 40)).isFalse();   // thu nhỏ luôn được
    }

    @Test
    void twoInstancesPollingTheSameDueScheduleSendItExactlyOnce() {
        AnnouncementSchedule s = existing("SCHEDULED", user);
        UUID id = s.getAnnouncementScheduleId();
        givenCreatorStillAllowed(s, Set.of(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT.getCode()), UserStatus.ACTIVE);
        UUID announcement = UUID.randomUUID();
        when(announcementService.sendScheduled(any(), any())).thenReturn(sent(announcement));
        when(repository.markSent(any(), any(), any(), any())).thenReturn(true);
        // SKIP LOCKED mô phỏng: instance A claim được, instance B nhận danh sách rỗng
        when(repository.claimDue(any(), any(), any(), any(), anyInt())).thenReturn(List.of(id)).thenReturn(List.of());

        ScheduledAnnouncementService instanceB = build();
        assertThat(service.runDue(tenant)).isEqualTo(1);
        assertThat(instanceB.runDue(tenant)).isZero();
        verify(announcementService, times(1)).sendScheduled(any(), any());
    }

    // ------------------------------------------------------------ static contracts

    @Test
    void repositoryUsesSkipLockedAndCompareAndSetTransitions() throws Exception {
        String src = Files.readString(Path.of("src/main/java/com/dat/ai_receptionist_web/repository/Notification/AnnouncementScheduleRepository.java"));
        assertThat(src).contains("FOR UPDATE SKIP LOCKED").contains("status = 'SCHEDULED'")
                .contains("s.leaseToken = :token and s.status = 'PROCESSING'").contains("s.status = 'SCHEDULED'");
    }

    @Test
    void migrationsV84V85V86AreAdditiveTenantIsolatedAndIdempotent() throws Exception {
        Path dir = Path.of("src/main/resources/db/migration");
        String v84 = Files.readString(dir.resolve("V84__announcement_revoke.sql"));
        String v85 = Files.readString(dir.resolve("V85__announcement_remind_unread.sql"));
        String v86 = Files.readString(dir.resolve("V86__announcement_schedule.sql"));
        assertThat(v84).contains("revoked_at").contains("revoked_by_user_id").contains("revoke_reason")
                .doesNotContainIgnoringCase("DROP ").doesNotContainIgnoringCase("DELETE ");
        assertThat(v85).contains("uk_announcement_action_log_idempotency").contains("ENABLE ROW LEVEL SECURITY").contains("remind_pending")
                .doesNotContainIgnoringCase("DROP TABLE");
        assertThat(v86).contains("uk_announcement_schedule_request").contains("FORCE ROW LEVEL SECURITY")
                .contains("ck_announcement_schedule_status").doesNotContainIgnoringCase("DROP TABLE");
    }
}
