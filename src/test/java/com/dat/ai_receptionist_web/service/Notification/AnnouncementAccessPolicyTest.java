package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.config.AnnouncementProperties;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementAudienceType;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementTargetType;
import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import com.dat.ai_receptionist_web.enums.Training.SessionStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.AnnouncementErrorCode;
import com.dat.ai_receptionist_web.repository.Notification.AnnouncementQueryRepository;
import com.dat.ai_receptionist_web.repository.Notification.AnnouncementQueryRepository.SessionInfo;
import com.dat.ai_receptionist_web.service.Notification.AnnouncementAccessPolicy.TargetKey;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AnnouncementAccessPolicyTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);
    private final AnnouncementQueryRepository queries = mock(AnnouncementQueryRepository.class);
    private final AnnouncementAccessPolicy policy = new AnnouncementAccessPolicy(queries, new AnnouncementProperties());
    private final UUID staffPerson = UUID.randomUUID();

    private AccessContext ctx(PermissionDefinition... permissions) {
        Set<String> codes = new HashSet<>();
        Arrays.stream(permissions).forEach(p -> codes.add(p.getCode()));
        return new AccessContext(UUID.randomUUID(), UUID.randomUUID(), staffPerson, null, Set.of("ANY_ROLE"), codes);
    }

    private static Set<AnnouncementAudienceType> sg() {
        return EnumSet.of(AnnouncementAudienceType.STUDENT, AnnouncementAudienceType.GUARDIAN);
    }

    private static TargetKey key(AnnouncementTargetType type, UUID id) {
        return new TargetKey(type, id == null ? "x" : id.toString());
    }

    private void assertDenied(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED));
    }

    @Test
    void s01_tenantPermissionMayTargetWholeTenantWithoutAssignmentLookups() {
        AccessContext c = ctx(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT);
        assertThatCode(() -> policy.requireCanSend(c, List.of(new TargetKey(AnnouncementTargetType.TENANT, "t")),
                EnumSet.allOf(AnnouncementAudienceType.class), false, TODAY)).doesNotThrowAnyException();
        verifyNoInteractions(queries);
    }

    @Test
    void s02_coachMaySendToAssignedCourseSchedule() {
        UUID schedule = UUID.randomUUID();
        when(queries.assignedCourseScheduleIds(staffPerson, TODAY)).thenReturn(Set.of(schedule));
        assertThatCode(() -> policy.requireCanSend(ctx(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED),
                List.of(key(AnnouncementTargetType.COURSE_SCHEDULE, schedule)), sg(), false, TODAY)).doesNotThrowAnyException();
    }

    @Test
    void s03_coachMaySendToSessionOfAssignedScheduleOnItsDate() {
        UUID session = UUID.randomUUID();
        UUID schedule = UUID.randomUUID();
        LocalDate date = LocalDate.of(2026, 12, 22);
        when(queries.assignedCourseScheduleIds(staffPerson, TODAY)).thenReturn(Set.of(schedule));
        when(queries.findSession(session)).thenReturn(Optional.of(new SessionInfo(session, schedule, UUID.randomUUID(), date, SessionStatus.SCHEDULED)));
        when(queries.hasActiveAssignment(staffPerson, schedule, date)).thenReturn(true);
        assertThatCode(() -> policy.requireCanSend(ctx(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED),
                List.of(key(AnnouncementTargetType.CLASS_SESSION, session)), sg(), false, TODAY)).doesNotThrowAnyException();
    }

    @Test
    void s04_unassignedScheduleIsDenied() {
        when(queries.assignedCourseScheduleIds(staffPerson, TODAY)).thenReturn(Set.of(UUID.randomUUID()));
        assertDenied(() -> policy.requireCanSend(ctx(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED),
                List.of(key(AnnouncementTargetType.COURSE_SCHEDULE, UUID.randomUUID())), sg(), false, TODAY));
    }

    @Test
    void s05_s06_s08_assignedOnlyCannotUseTenantCourseUserRoleOrTrainingPlan() {
        when(queries.assignedCourseScheduleIds(staffPerson, TODAY)).thenReturn(Set.of(UUID.randomUUID()));
        AccessContext coach = ctx(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED);
        for (AnnouncementTargetType type : List.of(AnnouncementTargetType.TENANT, AnnouncementTargetType.COURSE,
                AnnouncementTargetType.USER, AnnouncementTargetType.ROLE, AnnouncementTargetType.TRAINING_PLAN,
                AnnouncementTargetType.BRANCH, AnnouncementTargetType.CLASS_SCHEDULE)) {
            assertDenied(() -> policy.requireCanSend(coach, List.of(key(type, UUID.randomUUID())), sg(), false, TODAY));
        }
    }

    @Test
    void s07_personOutsideAssignedSchedulesIsDenied() {
        UUID schedule = UUID.randomUUID();
        UUID person = UUID.randomUUID();
        when(queries.assignedCourseScheduleIds(staffPerson, TODAY)).thenReturn(Set.of(schedule));
        when(queries.studentPersonIdsInSchedules(any(), any(), any())).thenReturn(Set.of());
        assertDenied(() -> policy.requireCanSend(ctx(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED),
                List.of(key(AnnouncementTargetType.PERSON, person)), sg(), false, TODAY));
    }

    @Test
    void s09_noPermissionAtAll_evenWithNotificationCreate_isDenied() {
        assertDenied(() -> policy.requireCanSend(ctx(PermissionDefinition.NOTIFICATION_CREATE),
                List.of(key(AnnouncementTargetType.COURSE_SCHEDULE, UUID.randomUUID())), sg(), false, TODAY));
    }

    @Test
    void s12_oneForbiddenTargetRejectsTheWholeRequest() {
        UUID ok = UUID.randomUUID();
        when(queries.assignedCourseScheduleIds(staffPerson, TODAY)).thenReturn(Set.of(ok));
        assertDenied(() -> policy.requireCanSend(ctx(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED),
                List.of(key(AnnouncementTargetType.COURSE_SCHEDULE, ok), key(AnnouncementTargetType.COURSE, UUID.randomUUID())),
                sg(), false, TODAY));
    }

    @Test
    void assignedOnlyCannotAddressStaffAudience() {
        UUID schedule = UUID.randomUUID();
        when(queries.assignedCourseScheduleIds(staffPerson, TODAY)).thenReturn(Set.of(schedule));
        assertDenied(() -> policy.requireCanSend(ctx(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED),
                List.of(key(AnnouncementTargetType.COURSE_SCHEDULE, schedule)),
                EnumSet.of(AnnouncementAudienceType.STAFF), false, TODAY));
    }

    @Test
    void s13_urgentRequiresItsOwnPermission() {
        assertThatThrownBy(() -> policy.requireCanSend(ctx(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT),
                List.of(new TargetKey(AnnouncementTargetType.TENANT, "t")), sg(), true, TODAY))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode())
                        .isEqualTo(AnnouncementErrorCode.ANNOUNCEMENT_URGENT_ACCESS_DENIED));
        assertThatCode(() -> policy.requireCanSend(
                ctx(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT, PermissionDefinition.ANNOUNCEMENT_SEND_URGENT),
                List.of(new TargetKey(AnnouncementTargetType.TENANT, "t")), sg(), true, TODAY)).doesNotThrowAnyException();
    }

    @Test
    void capabilitiesReflectPermissions() {
        var tenant = policy.capabilities(ctx(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT, PermissionDefinition.ANNOUNCEMENT_RETRY));
        assertThat(tenant.canSend()).isTrue();
        assertThat(tenant.canRetry()).isTrue();
        assertThat(tenant.canSendUrgent()).isFalse();
        assertThat(tenant.allowedTargetTypes()).containsAll(EnumSet.allOf(AnnouncementTargetType.class));

        var coach = policy.capabilities(ctx(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED));
        assertThat(coach.allowedTargetTypes()).containsExactlyInAnyOrder(AnnouncementTargetType.COURSE_SCHEDULE,
                AnnouncementTargetType.CLASS_SESSION, AnnouncementTargetType.PERSON);
        assertThat(coach.allowedAudienceTypes()).doesNotContain(AnnouncementAudienceType.STAFF);
        assertThat(coach.limits().maxTargets()).isEqualTo(50);

        var none = policy.capabilities(ctx());
        assertThat(none.canSend()).isFalse();
        assertThat(none.allowedTargetTypes()).isEmpty();
    }
}
