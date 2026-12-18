package com.dat.ai_receptionist_web.service.Training.access;

import com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus;
import com.dat.ai_receptionist_web.repository.Training.StaffAssignmentScopeRepository;
import com.dat.ai_receptionist_web.service.Training.access.StaffAssignmentScopeService.Mode;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class StaffAssignmentScopeServiceTest {
    private final StaffAssignmentScopeRepository repo = mock(StaffAssignmentScopeRepository.class);
    private final StaffAssignmentScopeService service = new StaffAssignmentScopeService(repo);
    private final UUID staff = UUID.randomUUID();
    private final LocalDate day = LocalDate.of(2026, 12, 18);

    @Test
    void sendModeUsesActiveOnlyAndHonoursEndDate() {
        UUID s = UUID.randomUUID();
        when(repo.assignedCourseScheduleIds(eq(staff), eq(day), eq(Set.of(CourseStaffAssignmentStatus.ACTIVE)), eq(false))).thenReturn(Set.of(s));
        assertThat(service.assignedCourseScheduleIds(staff, day, Mode.SEND)).containsExactly(s);
        assertThat(service.isAssignedToSchedule(staff, s, day, Mode.SEND)).isTrue();
        assertThat(service.isAssignedToSchedule(staff, UUID.randomUUID(), day, Mode.SEND)).isFalse();
    }

    @Test
    void historyModeIncludesEndedAndIgnoresEndDate() {
        service.assignedCourseScheduleIds(staff, day, Mode.HISTORY);
        verify(repo).assignedCourseScheduleIds(staff, day,
                Set.of(CourseStaffAssignmentStatus.ACTIVE, CourseStaffAssignmentStatus.ENDED), true);
        service.assignedSessionIds(staff, List.of(UUID.randomUUID()), Mode.HISTORY);
        verify(repo).assignedSessionIds(eq(staff), any(), eq(Set.of(CourseStaffAssignmentStatus.ACTIVE, CourseStaffAssignmentStatus.ENDED)));
    }

    @Test
    void nullOrEmptyInputsNeverHitTheRepository() {
        assertThat(service.assignedCourseScheduleIds(null, day, Mode.SEND)).isEmpty();
        assertThat(service.assignedSessionIds(staff, List.of(), Mode.SEND)).isEmpty();
        assertThat(service.studentsEnrolledInSchedules(Set.of(), List.of(UUID.randomUUID()), day)).isEmpty();
        assertThat(service.studentsEnrolledInSchedules(Set.of(UUID.randomUUID()), List.of(), day)).isEmpty();
        verifyNoInteractions(repo);
    }
}
