package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.config.AnnouncementProperties;
import com.dat.ai_receptionist_web.domain.Notification.Notification;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementPublishStatus;
import com.dat.ai_receptionist_web.repository.Notification.AnnouncementDeliveryRepository;
import com.dat.ai_receptionist_web.repository.Notification.AnnouncementDeliveryRepository.Claimed;
import com.dat.ai_receptionist_web.repository.Security.AuthSessionRepository;
import com.dat.ai_receptionist_web.service.Notification.AnnouncementPushPlanner.UserPush;
import com.dat.ai_receptionist_web.service.Notification.FirebaseNotificationSender.PushResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AnnouncementDeliveryProcessorTest {
    private final AnnouncementDeliveryRepository repository = mock(AnnouncementDeliveryRepository.class);
    private final AnnouncementPushPlanner planner = mock(AnnouncementPushPlanner.class);
    private final FirebaseNotificationSender sender = mock(FirebaseNotificationSender.class);
    private final AuthSessionRepository sessions = mock(AuthSessionRepository.class);
    private final AnnouncementProperties properties = new AnnouncementProperties();
    private AnnouncementDeliveryProcessor processor;
    private final UUID tenant = UUID.randomUUID();
    private final UUID notificationId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        processor = new AnnouncementDeliveryProcessor(repository, planner, sender, sessions,
                mock(PlatformTransactionManager.class), properties);
    }

    private Claimed claim(UUID recipient, UUID user, int attempt, int limit) {
        return new Claimed(recipient, notificationId, user, attempt, limit, "Tiêu đề", "Nội dung", "{\"event\":\"X\"}", "MANUAL_ANNOUNCEMENT", null, true);
    }

    private void givenClaimed(Claimed... rows) {
        when(repository.claim(any(), any(), any(), any(), anyInt(), anyBoolean())).thenReturn(Arrays.stream(rows).map(Claimed::recipientId).toList());
        when(repository.load(anyCollection())).thenReturn(List.of(rows));
        when(repository.singleContextByNotificationUser(any(), any())).thenReturn(Map.of());
        when(repository.statusCounts(Set.of(notificationId))).thenReturn(Map.of(notificationId, Map.of("ACCEPTED", 1L)));
        when(repository.lockAnnouncements(Set.of(notificationId))).thenReturn(List.of(Notification.builder()
                .notificationId(notificationId).publishStatus(AnnouncementPublishStatus.QUEUED).build()));
    }

    @Test
    void emptyQueueDoesNothing() {
        when(repository.claim(any(), any(), any(), any(), anyInt(), anyBoolean())).thenReturn(List.of());
        when(repository.load(anyCollection())).thenReturn(List.of());
        assertThat(processor.processBatch(tenant)).isZero();
        verifyNoInteractions(sender, planner);
    }

    @Test
    void d01_acceptedPushIsRecordedAndStatusCompleted() {
        UUID r = UUID.randomUUID(), u = UUID.randomUUID();
        givenClaimed(claim(r, u, 1, 5));
        when(planner.plan(any(), any(), any(), any())).thenReturn(Map.of(u, new UserPush(Set.of("t1", "t2"), true)));
        when(sender.sendAnnouncement(any(), any(), any(), any())).thenReturn(new PushResult(2, 0, 0, Set.of(), false));

        assertThat(processor.processBatch(tenant)).isEqualTo(1);

        verify(repository).finish(eq(List.of(r)), any(), eq("ACCEPTED"), isNull(), any());
        verify(repository, never()).reschedule(any(), any(), any(), any());
        ArgumentCaptor<Map<String, String>> data = ArgumentCaptor.forClass(Map.class);
        verify(sender).sendAnnouncement(eq(Set.of("t1", "t2")), eq("Tiêu đề"), eq("Nội dung"), data.capture());
        assertThat(data.getValue()).containsEntry("type", "ANNOUNCEMENT").containsEntry("notificationId", notificationId.toString())
                .containsEntry("tenantId", tenant.toString()).containsEntry("urgent", "false");
        assertThat(data.getValue().keySet()).doesNotContain("fcmToken");
    }

    @Test
    void d03_transientFailureIsRescheduledWithBackoffNotFailed() {
        UUID r = UUID.randomUUID(), u = UUID.randomUUID();
        givenClaimed(claim(r, u, 2, 5));
        when(planner.plan(any(), any(), any(), any())).thenReturn(Map.of(u, new UserPush(Set.of("t1"), true)));
        when(sender.sendAnnouncement(any(), any(), any(), any())).thenReturn(new PushResult(0, 1, 0, Set.of(), false));

        processor.processBatch(tenant);

        verify(repository).reschedule(eq(List.of(r)), any(), any(), eq("TRANSIENT"));
        verify(repository, never()).finish(any(), any(), eq("FAILED"), any(), any());
    }

    @Test
    void d13_transientFailureAtAttemptLimitBecomesFailedRetryable() {
        UUID r = UUID.randomUUID(), u = UUID.randomUUID();
        givenClaimed(claim(r, u, 5, 5));
        when(planner.plan(any(), any(), any(), any())).thenReturn(Map.of(u, new UserPush(Set.of("t1"), true)));
        when(sender.sendAnnouncement(any(), any(), any(), any())).thenReturn(new PushResult(0, 1, 0, Set.of(), false));

        processor.processBatch(tenant);

        verify(repository).finish(eq(List.of(r)), any(), eq("FAILED"), eq("TRANSIENT_EXHAUSTED"), any());
        assertThat(AnnouncementDeliveryProcessor.MANUAL_RETRYABLE).contains("TRANSIENT_EXHAUSTED");
    }

    @Test
    void d04_invalidTokensAreClearedAndFailureIsPermanent() {
        UUID r = UUID.randomUUID(), u = UUID.randomUUID();
        givenClaimed(claim(r, u, 1, 5));
        when(planner.plan(any(), any(), any(), any())).thenReturn(Map.of(u, new UserPush(Set.of("bad"), true)));
        when(sender.sendAnnouncement(any(), any(), any(), any())).thenReturn(new PushResult(0, 0, 1, Set.of("bad"), false));

        processor.processBatch(tenant);

        verify(repository).finish(eq(List.of(r)), any(), eq("FAILED"), eq("INVALID_TOKEN"), any());
        verify(sessions).clearFcmTokens(tenant, Set.of("bad"));
        assertThat(AnnouncementDeliveryProcessor.MANUAL_RETRYABLE).doesNotContain("INVALID_TOKEN");
    }

    @Test
    void d05_d06_noDeviceAndPushDisabledAreSkippedNotFailedAndNeverCallFirebase() {
        UUID r1 = UUID.randomUUID(), u1 = UUID.randomUUID(), r2 = UUID.randomUUID(), u2 = UUID.randomUUID();
        givenClaimed(claim(r1, u1, 1, 5), claim(r2, u2, 1, 5));
        when(planner.plan(any(), any(), any(), any())).thenReturn(Map.of(
                u1, new UserPush(Set.of(), true), u2, new UserPush(Set.of("t"), false)));

        processor.processBatch(tenant);

        verify(repository).finish(eq(List.of(r1)), any(), eq("SKIPPED"), eq("NO_DEVICE"), any());
        verify(repository).finish(eq(List.of(r2)), any(), eq("SKIPPED"), eq("PUSH_DISABLED"), any());
        verifyNoInteractions(sender);
    }

    @Test
    void firebaseNotConfiguredIsAConfigErrorThatCanBeRetriedManually() {
        UUID r = UUID.randomUUID(), u = UUID.randomUUID();
        givenClaimed(claim(r, u, 1, 5));
        when(planner.plan(any(), any(), any(), any())).thenReturn(Map.of(u, new UserPush(Set.of("t"), true)));
        when(sender.sendAnnouncement(any(), any(), any(), any())).thenReturn(PushResult.notConfigured());

        processor.processBatch(tenant);

        verify(repository).finish(eq(List.of(r)), any(), eq("FAILED"), eq("CONFIG_ERROR"), any());
        assertThat(AnnouncementDeliveryProcessor.MANUAL_RETRYABLE).contains("CONFIG_ERROR");
    }

    @Test
    void d14_rowReclaimedAfterLeaseExpiryBeyondLimitIsFailedWithoutSending() {
        UUID r = UUID.randomUUID(), u = UUID.randomUUID();
        givenClaimed(claim(r, u, 6, 5)); // attempt_count đã tăng khi claim lại dòng PROCESSING hết lease
        when(planner.plan(any(), any(), any(), any())).thenReturn(Map.of(u, new UserPush(Set.of("t"), true)));

        processor.processBatch(tenant);

        verify(repository).finish(eq(List.of(r)), any(), eq("FAILED"), eq("ATTEMPTS_EXHAUSTED"), any());
        verifyNoInteractions(sender);
    }

    @Test
    void firebaseExceptionIsContainedAndTreatedAsTransient() {
        UUID r = UUID.randomUUID(), u = UUID.randomUUID();
        givenClaimed(claim(r, u, 1, 5));
        when(planner.plan(any(), any(), any(), any())).thenReturn(Map.of(u, new UserPush(Set.of("t"), true)));
        when(sender.sendAnnouncement(any(), any(), any(), any())).thenThrow(new IllegalStateException("boom"));

        processor.processBatch(tenant);

        verify(repository).reschedule(eq(List.of(r)), any(), any(), eq("TRANSIENT"));
    }

    @Test
    void backoffGrowsExponentiallyAndIsCapped() {
        assertThat(processor.backoffSeconds(1)).isEqualTo(30);
        assertThat(processor.backoffSeconds(2)).isEqualTo(60);
        assertThat(processor.backoffSeconds(3)).isEqualTo(120);
        assertThat(processor.backoffSeconds(30)).isEqualTo(properties.getBackoffMaxSeconds());
    }

    @Test
    void publishStatusAggregation() {
        Notification n = Notification.builder().notificationId(notificationId).publishStatus(AnnouncementPublishStatus.QUEUED).build();

        processor.refreshPublishStatus(n, Map.of("PENDING", 1L, "ACCEPTED", 3L), java.time.LocalDateTime.now());
        assertThat(n.getPublishStatus()).isEqualTo(AnnouncementPublishStatus.QUEUED);
        assertThat(n.getPublishCompletedAt()).isNull();

        processor.refreshPublishStatus(n, Map.of("PROCESSING", 1L), java.time.LocalDateTime.now());
        assertThat(n.getPublishStatus()).isEqualTo(AnnouncementPublishStatus.PROCESSING);

        processor.refreshPublishStatus(n, Map.of("ACCEPTED", 2L, "FAILED", 1L, "SKIPPED", 4L), java.time.LocalDateTime.now());
        assertThat(n.getPublishStatus()).isEqualTo(AnnouncementPublishStatus.PARTIALLY_FAILED);
        assertThat(n.getPublishCompletedAt()).isNotNull();

        processor.refreshPublishStatus(n, Map.of("FAILED", 2L, "SKIPPED", 1L), java.time.LocalDateTime.now());
        assertThat(n.getPublishStatus()).isEqualTo(AnnouncementPublishStatus.FAILED);

        processor.refreshPublishStatus(n, Map.of("SKIPPED", 5L, "ACCEPTED", 1L, "COALESCED", 2L), java.time.LocalDateTime.now());
        assertThat(n.getPublishStatus()).isEqualTo(AnnouncementPublishStatus.COMPLETED);
    }

    @Test
    void revokedBetweenClaimAndSendIsSkippedAndNeverPushed() {
        UUID r = UUID.randomUUID(), u = UUID.randomUUID();
        givenClaimed(new Claimed(r, notificationId, u, 1, 5, "T", "B", "{}", "MANUAL_ANNOUNCEMENT", null, true, true));
        when(planner.plan(any(), any(), any(), any())).thenReturn(Map.of(u, new UserPush(Set.of("t1"), true)));

        processor.processBatch(tenant);

        verify(repository).finish(eq(List.of(r)), any(), eq("SKIPPED"), eq("ANNOUNCEMENT_REVOKED"), any());
        verifyNoInteractions(sender);
    }

    @Test
    void revokeCommittedAfterLoadButBeforeSendStopsTheFcmCall() {
        UUID r = UUID.randomUUID(), u = UUID.randomUUID();
        givenClaimed(claim(r, u, 1, 5)); // lúc load: revoked=false
        when(planner.plan(any(), any(), any(), any())).thenReturn(Map.of(u, new UserPush(Set.of("t1"), true)));
        when(repository.revokedNotificationIds(anyCollection())).thenReturn(Set.of(notificationId)); // revoke commit sau khi load

        processor.processBatch(tenant);

        verify(repository).finish(eq(List.of(r)), any(), eq("SKIPPED"), eq("ANNOUNCEMENT_REVOKED"), any());
        verifyNoInteractions(sender);
    }

    @Test
    void revokeRecheckIsCachedPerAnnouncementWithinTheShortWindow() {
        UUID r1 = UUID.randomUUID(), r2 = UUID.randomUUID(), u1 = UUID.randomUUID(), u2 = UUID.randomUUID();
        givenClaimed(claim(r1, u1, 1, 5), claim(r2, u2, 1, 5));
        when(planner.plan(any(), any(), any(), any())).thenReturn(Map.of(u1, new UserPush(Set.of("t1"), true), u2, new UserPush(Set.of("t2"), true)));
        when(repository.revokedNotificationIds(anyCollection())).thenReturn(Set.of());
        when(sender.sendAnnouncement(any(), any(), any(), any())).thenReturn(new PushResult(1, 0, 0, Set.of(), false));

        processor.processBatch(tenant);

        verify(repository, times(1)).revokedNotificationIds(anyCollection());
        verify(sender, times(2)).sendAnnouncement(any(), any(), any(), any());
    }

    @Test
    void reminderIsNotSentWhenTheAccountReadTheAnnouncementMeanwhile() {
        UUID r = UUID.randomUUID(), u = UUID.randomUUID();
        givenClaimed(new Claimed(r, notificationId, u, 1, 5, "T", "B", "{}", "MANUAL_ANNOUNCEMENT", null, true, false, true, false));
        when(planner.plan(any(), any(), any(), any())).thenReturn(Map.of(u, new UserPush(Set.of("t1"), true)));

        processor.processBatch(tenant);

        verify(repository).finish(eq(List.of(r)), any(), eq("SKIPPED"), eq("ALREADY_READ"), any());
        verifyNoInteractions(sender);
    }

    @Test
    void reminderForAStillUnreadAccountIsPushedWithTheReminderFlag() {
        UUID r = UUID.randomUUID(), u = UUID.randomUUID();
        givenClaimed(new Claimed(r, notificationId, u, 1, 5, "T", "B", "{}", "MANUAL_ANNOUNCEMENT", null, true, false, true, true));
        when(planner.plan(any(), any(), any(), any())).thenReturn(Map.of(u, new UserPush(Set.of("t1"), true)));
        when(sender.sendAnnouncement(any(), any(), any(), any())).thenReturn(new PushResult(1, 0, 0, Set.of(), false));

        processor.processBatch(tenant);

        ArgumentCaptor<Map<String, String>> data = ArgumentCaptor.forClass(Map.class);
        verify(sender).sendAnnouncement(any(), any(), any(), data.capture());
        assertThat(data.getValue()).containsEntry("reminder", "true");
        verify(repository).finish(eq(List.of(r)), any(), eq("ACCEPTED"), isNull(), any());
    }

    @Test
    void reminderRespectsDisabledPushPreferences() {
        UUID r = UUID.randomUUID(), u = UUID.randomUUID();
        givenClaimed(new Claimed(r, notificationId, u, 1, 5, "T", "B", "{}", "MANUAL_ANNOUNCEMENT", null, true, false, true, true));
        when(planner.plan(any(), any(), any(), any())).thenReturn(Map.of(u, new UserPush(Set.of("t1"), false)));
        processor.processBatch(tenant);
        verify(repository).finish(eq(List.of(r)), any(), eq("SKIPPED"), eq("PUSH_DISABLED"), any());
        verifyNoInteractions(sender);
    }
}
