package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.config.AnnouncementProperties;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementAudienceType;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementTargetType;
import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import com.dat.ai_receptionist_web.enums.Security.RelationshipType;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.AnnouncementErrorCode;
import com.dat.ai_receptionist_web.service.Notification.AnnouncementAccessPolicy.TargetKey;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Training.access.StaffAssignmentScopeService;
import com.dat.ai_receptionist_web.service.Training.access.StaffAssignmentScopeService.Mode;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Ma trận quyền gửi/xem announcement: permission × phân công × context. Không có role nào được dùng. */
class AnnouncementAccessPolicyTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);
    private final StaffAssignmentScopeService scope = mock(StaffAssignmentScopeService.class);
    private final AnnouncementAccessPolicy policy = new AnnouncementAccessPolicy(scope, new AnnouncementProperties());
    private final UUID staffPerson = UUID.randomUUID();

    private AccessContext ctx(PermissionDefinition... permissions) {
        return ctx(RelationshipType.OWNER, permissions);
    }

    private AccessContext ctx(RelationshipType relationship, PermissionDefinition... permissions) {
        Set<String> codes = new HashSet<>();
        Arrays.stream(permissions).forEach(p -> codes.add(p.getCode()));
        // Role cố tình "SYSTEM_ADMIN" để chứng minh role không cấp quyền gửi.
        return new AccessContext(UUID.randomUUID(), UUID.randomUUID(), staffPerson, relationship, Set.of("SYSTEM_ADMIN"), codes);
    }

    private static Set<AnnouncementAudienceType> sg() {
        return EnumSet.of(AnnouncementAudienceType.STUDENT, AnnouncementAudienceType.GUARDIAN);
    }

    private static TargetKey key(AnnouncementTargetType type, UUID id) {
        return new TargetKey(type, id.toString());
    }

    private static ApiException thrown(Runnable action) {
        try {
            action.run();
        } catch (ApiException e) {
            return e;
        }
        throw new AssertionError("expected ApiException");
    }

    private void assertDenied(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED));
    }

    private void givenAssigned(UUID... schedules) {
        when(scope.assignedCourseScheduleIds(eq(staffPerson), eq(TODAY), eq(Mode.SEND))).thenReturn(Set.of(schedules));
    }

    // ---------- tenant scope

    @Test
    void tenantPermissionMayTargetWholeTenantAndStaffWithoutAssignmentLookups() {
        AccessContext c = ctx(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT);
        assertThatCode(() -> policy.requireCanSend(c, List.of(new TargetKey(AnnouncementTargetType.TENANT, "t")),
                EnumSet.allOf(AnnouncementAudienceType.class), false, TODAY)).doesNotThrowAnyException();
        verifyNoInteractions(scope);
    }

    @Test
    void tenantPermissionWorksInNonOwnerContextBecauseNoAssignmentIsInvolved() {
        AccessContext c = ctx(RelationshipType.GUARDIAN, PermissionDefinition.ANNOUNCEMENT_SEND_TENANT);
        assertThatCode(() -> policy.requireCanSend(c, List.of(key(AnnouncementTargetType.COURSE, UUID.randomUUID())),
                sg(), false, TODAY)).doesNotThrowAnyException();
    }

    // ---------- matrix: permission x assignment

    @Test
    void m1_noPermissionAtAll_isDeniedWithoutTouchingAnyData() {
        assertDenied(() -> policy.requireCanSend(ctx(), List.of(key(AnnouncementTargetType.COURSE_SCHEDULE, UUID.randomUUID())),
                sg(), false, TODAY));
        verifyNoInteractions(scope);
    }

    @Test
    void m2_permissionWithoutAssignment_isDenied() {
        givenAssigned(); // không được phân công lịch nào
        assertDenied(() -> policy.requireCanSend(ctx(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED),
                List.of(key(AnnouncementTargetType.COURSE_SCHEDULE, UUID.randomUUID())), sg(), false, TODAY));
    }

    @Test
    void m3_assignmentWithoutPermission_isDenied() {
        UUID schedule = UUID.randomUUID();
        givenAssigned(schedule); // có phân công nhưng thiếu ANNOUNCEMENT_SEND_ASSIGNED
        assertDenied(() -> policy.requireCanSend(ctx(PermissionDefinition.ANNOUNCEMENT_READ_ASSIGNED, PermissionDefinition.NOTIFICATION_CREATE),
                List.of(key(AnnouncementTargetType.COURSE_SCHEDULE, schedule)), sg(), false, TODAY));
        verifyNoInteractions(scope);
    }

    @Test
    void m4_classA_isAllowed_classB_isDenied_andSessionFollowsItsOwnDate() {
        UUID classA = UUID.randomUUID();
        UUID classB = UUID.randomUUID();
        UUID sessionOk = UUID.randomUUID();
        UUID sessionOther = UUID.randomUUID();
        givenAssigned(classA);
        when(scope.assignedSessionIds(eq(staffPerson), anyCollection(), eq(Mode.SEND))).thenReturn(Set.of(sessionOk));
        AccessContext coach = ctx(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED);

        assertThatCode(() -> policy.requireCanSend(coach, List.of(key(AnnouncementTargetType.COURSE_SCHEDULE, classA)),
                sg(), false, TODAY)).doesNotThrowAnyException();
        assertThatCode(() -> policy.requireCanSend(coach, List.of(key(AnnouncementTargetType.CLASS_SESSION, sessionOk)),
                sg(), false, TODAY)).doesNotThrowAnyException();
        assertDenied(() -> policy.requireCanSend(coach, List.of(key(AnnouncementTargetType.COURSE_SCHEDULE, classB)),
                sg(), false, TODAY));
        assertDenied(() -> policy.requireCanSend(coach, List.of(key(AnnouncementTargetType.CLASS_SESSION, sessionOther)),
                sg(), false, TODAY));
        // một target sai ⇒ từ chối cả request
        assertDenied(() -> policy.requireCanSend(coach, List.of(key(AnnouncementTargetType.COURSE_SCHEDULE, classA),
                key(AnnouncementTargetType.COURSE_SCHEDULE, classB)), sg(), false, TODAY));
    }

    @Test
    void m5_personMustBeEnrolledInAnAssignedSchedule() {
        UUID schedule = UUID.randomUUID();
        UUID mine = UUID.randomUUID();
        UUID stranger = UUID.randomUUID();
        givenAssigned(schedule);
        when(scope.studentsEnrolledInSchedules(anyCollection(), anyCollection(), eq(TODAY))).thenReturn(Set.of(mine));
        AccessContext coach = ctx(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED);
        assertThatCode(() -> policy.requireCanSend(coach, List.of(key(AnnouncementTargetType.PERSON, mine)), sg(), false, TODAY))
                .doesNotThrowAnyException();
        assertDenied(() -> policy.requireCanSend(coach, List.of(key(AnnouncementTargetType.PERSON, stranger)), sg(), false, TODAY));
    }

    @Test
    void m6_attendancePermissionsAloneGrantNothing() {
        UUID schedule = UUID.randomUUID();
        givenAssigned(schedule);
        AccessContext attendanceOnly = ctx(PermissionDefinition.SESSION_ATTENDANCE_READ, PermissionDefinition.SESSION_ATTENDANCE_CREATE,
                PermissionDefinition.SESSION_ATTENDANCE_UPDATE, PermissionDefinition.NOTIFICATION_CREATE);
        assertDenied(() -> policy.requireCanSend(attendanceOnly, List.of(key(AnnouncementTargetType.COURSE_SCHEDULE, schedule)),
                sg(), false, TODAY));
        assertThat(policy.capabilities(attendanceOnly).canSend()).isFalse();
        assertThat(policy.capabilities(attendanceOnly).canReadOwn()).isFalse();
        verifyNoInteractions(scope);
    }

    @Test
    void m7_assignedScopeRequiresOwnerContext() {
        UUID schedule = UUID.randomUUID();
        givenAssigned(schedule);
        for (RelationshipType other : List.of(RelationshipType.GUARDIAN, RelationshipType.MANAGER)) {
            AccessContext c = ctx(other, PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED);
            assertDenied(() -> policy.requireCanSend(c, List.of(key(AnnouncementTargetType.COURSE_SCHEDULE, schedule)), sg(), false, TODAY));
            assertThat(policy.capabilities(c).canSend()).isFalse();
            assertThat(policy.listingRestriction(c, TODAY)).isEmpty();
        }
        AccessContext noContext = new AccessContext(UUID.randomUUID(), null, null, null, Set.of(),
                Set.of(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED.getCode()));
        assertDenied(() -> policy.requireCanSend(noContext, List.of(key(AnnouncementTargetType.COURSE_SCHEDULE, schedule)), sg(), false, TODAY));
        verifyNoInteractions(scope);
    }

    @Test
    void m8_assignedOnlyCannotUseTenantCourseUserRoleTrainingPlanBranchClassScheduleOrStaffAudience() {
        givenAssigned(UUID.randomUUID());
        AccessContext coach = ctx(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED);
        for (AnnouncementTargetType type : List.of(AnnouncementTargetType.TENANT, AnnouncementTargetType.COURSE,
                AnnouncementTargetType.USER, AnnouncementTargetType.ROLE, AnnouncementTargetType.TRAINING_PLAN,
                AnnouncementTargetType.BRANCH, AnnouncementTargetType.CLASS_SCHEDULE)) {
            assertDenied(() -> policy.requireCanSend(coach, List.of(key(type, UUID.randomUUID())), sg(), false, TODAY));
        }
        UUID schedule = UUID.randomUUID();
        givenAssigned(schedule);
        assertDenied(() -> policy.requireCanSend(coach, List.of(key(AnnouncementTargetType.COURSE_SCHEDULE, schedule)),
                EnumSet.of(AnnouncementAudienceType.STAFF), false, TODAY));
    }

    @Test
    void m9_unknownTargetAndOutOfScopeTargetAreIndistinguishable() {
        givenAssigned(UUID.randomUUID());
        when(scope.assignedSessionIds(eq(staffPerson), anyCollection(), eq(Mode.SEND))).thenReturn(Set.of());
        AccessContext coach = ctx(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED);
        ApiException nonExistent = thrown(() -> policy.requireCanSend(coach,
                List.of(key(AnnouncementTargetType.CLASS_SESSION, UUID.randomUUID())), sg(), false, TODAY));
        ApiException otherScope = thrown(() -> policy.requireCanSend(coach,
                List.of(key(AnnouncementTargetType.COURSE_SCHEDULE, UUID.randomUUID())), sg(), false, TODAY));
        assertThat(nonExistent.getErrorCode()).isEqualTo(otherScope.getErrorCode())
                .isEqualTo(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        assertThat(nonExistent.responseDetail()).isEqualTo(otherScope.responseDetail());
    }

    @Test
    void urgentRequiresItsOwnPermissionOnTopOfASendPermission() {
        assertThatThrownBy(() -> policy.requireCanSend(ctx(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT),
                List.of(new TargetKey(AnnouncementTargetType.TENANT, "t")), sg(), true, TODAY))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode())
                        .isEqualTo(AnnouncementErrorCode.ANNOUNCEMENT_URGENT_ACCESS_DENIED));
        assertThatCode(() -> policy.requireCanSend(
                ctx(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT, PermissionDefinition.ANNOUNCEMENT_SEND_URGENT),
                List.of(new TargetKey(AnnouncementTargetType.TENANT, "t")), sg(), true, TODAY)).doesNotThrowAnyException();
        // urgent một mình không đủ để gửi
        assertDenied(() -> policy.requireCanSend(ctx(PermissionDefinition.ANNOUNCEMENT_SEND_URGENT),
                List.of(new TargetKey(AnnouncementTargetType.TENANT, "t")), sg(), true, TODAY));
        assertThat(policy.capabilities(ctx(PermissionDefinition.ANNOUNCEMENT_SEND_URGENT)).canSendUrgent()).isFalse();
    }

    // ---------- batch helpers used by /targets/validate and /capabilities?target

    @Test
    void sendableTargetsIsBatchedIntoAtMostOneQueryPerKind() {
        UUID s1 = UUID.randomUUID();
        UUID s2 = UUID.randomUUID();
        UUID ses1 = UUID.randomUUID();
        UUID ses2 = UUID.randomUUID();
        UUID p1 = UUID.randomUUID();
        givenAssigned(s1);
        when(scope.assignedSessionIds(eq(staffPerson), anyCollection(), eq(Mode.SEND))).thenReturn(Set.of(ses1));
        when(scope.studentsEnrolledInSchedules(anyCollection(), anyCollection(), eq(TODAY))).thenReturn(Set.of(p1));

        Set<TargetKey> ok = policy.sendableTargets(ctx(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED), List.of(
                key(AnnouncementTargetType.COURSE_SCHEDULE, s1), key(AnnouncementTargetType.COURSE_SCHEDULE, s2),
                key(AnnouncementTargetType.CLASS_SESSION, ses1), key(AnnouncementTargetType.CLASS_SESSION, ses2),
                key(AnnouncementTargetType.PERSON, p1), key(AnnouncementTargetType.BRANCH, UUID.randomUUID())), TODAY);

        assertThat(ok).containsExactlyInAnyOrder(key(AnnouncementTargetType.COURSE_SCHEDULE, s1),
                key(AnnouncementTargetType.CLASS_SESSION, ses1), key(AnnouncementTargetType.PERSON, p1));
        verify(scope, times(1)).assignedCourseScheduleIds(any(), any(), any());
        verify(scope, times(1)).assignedSessionIds(any(), anyCollection(), any());
        verify(scope, times(1)).studentsEnrolledInSchedules(anyCollection(), anyCollection(), any());
    }

    @Test
    void readableTargetsUsesHistoryModeForAssignedScopeAndEverythingForReadAll() {
        UUID endedClass = UUID.randomUUID();
        when(scope.assignedCourseScheduleIds(eq(staffPerson), eq(TODAY), eq(Mode.HISTORY))).thenReturn(Set.of(endedClass));
        Set<TargetKey> own = policy.readableTargets(ctx(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED),
                List.of(key(AnnouncementTargetType.COURSE_SCHEDULE, endedClass), key(AnnouncementTargetType.COURSE_SCHEDULE, UUID.randomUUID())), TODAY);
        assertThat(own).containsExactly(key(AnnouncementTargetType.COURSE_SCHEDULE, endedClass));
        verify(scope, never()).assignedCourseScheduleIds(any(), any(), eq(Mode.SEND));

        UUID some = UUID.randomUUID();
        assertThat(policy.readableTargets(ctx(PermissionDefinition.ANNOUNCEMENT_READ_ALL), List.of(key(AnnouncementTargetType.COURSE, some)), TODAY))
                .containsExactly(key(AnnouncementTargetType.COURSE, some));
        assertThat(policy.readableTargets(ctx(), List.of(key(AnnouncementTargetType.COURSE, some)), TODAY)).isEmpty();
    }

    @Test
    void capabilitiesReflectPermissionsAndPhase5ActionsFollowTheirOwnPermissions() {
        var tenant = policy.capabilities(ctx(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT, PermissionDefinition.ANNOUNCEMENT_RETRY,
                PermissionDefinition.ANNOUNCEMENT_READ_ASSIGNED));
        assertThat(tenant.canSend()).isTrue();
        assertThat(tenant.canRetry()).isTrue();
        assertThat(tenant.canSendUrgent()).isFalse();
        assertThat(tenant.canReadAssigned()).isTrue();
        assertThat(tenant.allowedTargetTypes()).containsAll(EnumSet.allOf(AnnouncementTargetType.class));
        assertThat(tenant.canRemindUnread() || tenant.canRevoke() || tenant.canManageTemplates()).isFalse();
        assertThat(tenant.canSchedule()).isTrue(); // hẹn giờ dùng chính quyền gửi + cờ cấu hình
        var privileged = policy.capabilities(ctx(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT, PermissionDefinition.ANNOUNCEMENT_REVOKE,
                PermissionDefinition.ANNOUNCEMENT_REMIND));
        assertThat(privileged.canRevoke()).isTrue();
        assertThat(privileged.canRemindUnread()).isTrue();
        assertThat(privileged.canManageTemplates()).isFalse();
        // quyền thu hồi/nhắc đơn lẻ không cho phép gửi
        var onlyRevoke = policy.capabilities(ctx(PermissionDefinition.ANNOUNCEMENT_REVOKE));
        assertThat(onlyRevoke.canSend()).isFalse();
        assertThat(onlyRevoke.canSchedule()).isFalse();
        assertThat(tenant.targetAccess()).isNull();

        var coach = policy.capabilities(ctx(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED));
        assertThat(coach.allowedTargetTypes()).containsExactlyInAnyOrder(AnnouncementTargetType.COURSE_SCHEDULE,
                AnnouncementTargetType.CLASS_SESSION, AnnouncementTargetType.PERSON);
        assertThat(coach.allowedAudienceTypes()).doesNotContain(AnnouncementAudienceType.STAFF);
        assertThat(coach.canReadAssigned()).isFalse();
        assertThat(coach.limits().maxTargets()).isEqualTo(50);

        var none = policy.capabilities(ctx());
        assertThat(none.canSend()).isFalse();
        assertThat(none.allowedTargetTypes()).isEmpty();
    }
}
