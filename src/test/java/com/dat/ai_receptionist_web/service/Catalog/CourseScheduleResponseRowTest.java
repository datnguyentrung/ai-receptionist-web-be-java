package com.dat.ai_receptionist_web.service.Catalog;

import com.dat.ai_receptionist_web.dto.Catalog.CourseScheduleResponseRow;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import com.dat.ai_receptionist_web.enums.Core.Weekday;
import com.dat.ai_receptionist_web.enums.Training.AssignmentType;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class CourseScheduleResponseRowTest {
    static final UUID ID = UUID.randomUUID(), COURSE = UUID.randomUUID(), CLASS = UUID.randomUUID(), PERSON = UUID.randomUUID();
    static final LocalDate DATE = LocalDate.of(2026, 12, 6);
    static final LocalDateTime CREATED = DATE.atTime(8, 0), UPDATED = DATE.atTime(9, 0);

    CourseScheduleResponseRow row(UUID assignment, AssignmentType type, String name, String image) {
        return new CourseScheduleResponseRow(ID, COURSE, DATE, DATE.plusMonths(1), ScheduleStatus.ACTIVE, SessionType.REQUIRED,
                CREATED, UPDATED, null, CLASS, Weekday.MONDAY, ScheduleStatus.ACTIVE, LocalTime.NOON, LocalTime.of(13, 0),
                1L, "Branch", "Address", "012345", DATE, null, null, CREATED, UPDATED,
                assignment, type, PERSON, name, "P001", null, null, image);
    }

    @Test void preservesResponseMetadataAndEmptyStaffWithoutResolvingAnAvatar() {
        var count = new AtomicInteger();
        var response = CourseScheduleResponseRow.toResponse(List.of(row(null, null, null, null)), (id, path) -> {
            count.incrementAndGet(); return "unexpected";
        });
        assertThat(response.courseScheduleId()).isEqualTo(ID);
        assertThat(response.courseId()).isEqualTo(COURSE);
        assertThat(response.createdAt()).isEqualTo(CREATED);
        assertThat(response.updatedAt()).isEqualTo(UPDATED);
        assertThat(response.classSchedule().scheduleId()).isEqualTo(CLASS);
        assertThat(response.classSchedule().branch().address()).isEqualTo("Address");
        assertThat(response.classSchedule().branch().updatedAt()).isEqualTo(UPDATED);
        assertThat(response.staffAssignments()).isEmpty();
        assertThat(count.get()).isZero();
    }

    @Test void signsProjectedAvatarPathsUsingTheExistingResolver() {
        var response = CourseScheduleResponseRow.toResponse(List.of(row(UUID.randomUUID(), AssignmentType.PRIMARY_COACH, "Coach", "private/image.jpg")),
                (id, path) -> {
                    assertThat(id).isEqualTo(PERSON);
                    assertThat(path).isEqualTo("private/image.jpg");
                    return "https://signed.example/image";
                });
        assertThat(response.staffAssignments().getFirst().staffPerson().faceImagePath()).isEqualTo("https://signed.example/image");
    }

    @Test void preservesRoleThenCaseInsensitiveNameOrdering() {
        var response = CourseScheduleResponseRow.toResponse(List.of(
                row(UUID.randomUUID(), AssignmentType.ASSISTANT_COACH, "Z", null),
                row(UUID.randomUUID(), AssignmentType.PRIMARY_COACH, "z", null),
                row(UUID.randomUUID(), AssignmentType.PRIMARY_COACH, "An", null)), (id, path) -> null);
        assertThat(response.staffAssignments()).extracting(a -> a.staffPerson().fullName()).containsExactly("An", "z", "Z");
    }
}
