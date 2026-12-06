package com.dat.ai_receptionist_web.dto.Catalog;

import com.dat.ai_receptionist_web.dto.Core.BranchDTO;
import com.dat.ai_receptionist_web.dto.Core.PersonDTO;
import com.dat.ai_receptionist_web.dto.Training.CourseStaffAssignmentDTO;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Core.*;
import com.dat.ai_receptionist_web.enums.Training.AssignmentType;

import java.time.*;
import java.util.*;

/** Scalar result for the mutation response: no managed entities or lazy relationships. */
public record CourseScheduleResponseRow(
        UUID courseScheduleId, UUID courseId, LocalDate startDate, LocalDate endDate,
        ScheduleStatus status, SessionType sessionType, LocalDateTime createdAt, LocalDateTime updatedAt, UUID successorScheduleId,
        UUID classScheduleId, Weekday weekday, ScheduleStatus classScheduleStatus, LocalTime startTime, LocalTime endTime,
        Long branchId, String branchName, String address, String hotline, LocalDate openedDate,
        BranchLocation branchLocation, BranchStatus branchStatus, LocalDateTime branchCreatedAt, LocalDateTime branchUpdatedAt,
        UUID assignmentId, AssignmentType assignmentType, UUID personId, String fullName, String personCode,
        Belt currentBelt, PersonStatus personStatus, String faceImagePath) {

    public static CourseScheduleDTO.Response toResponse(List<CourseScheduleResponseRow> rows,
            java.util.function.BiFunction<UUID, String, String> faceImageUrl) {
        var first = rows.getFirst();
        var staff = rows.stream().filter(row -> row.assignmentId() != null)
                .map(row -> new CourseStaffAssignmentDTO.BriefResponse(row.assignmentId(),
                        new PersonDTO.BriefResponse(row.personId(), row.fullName(), row.personCode(),
                                row.currentBelt(), row.personStatus(), faceImageUrl.apply(row.personId(), row.faceImagePath())), row.assignmentType()))
                .sorted(Comparator.comparingInt((CourseStaffAssignmentDTO.BriefResponse a) -> a.assignmentType().ordinal())
                        .thenComparing(a -> a.staffPerson().fullName(), Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER))
                        .thenComparing(CourseStaffAssignmentDTO.BriefResponse::courseStaffAssignmentId))
                .toList();
        var branch = new BranchDTO.Response(first.branchId(), first.branchName(), first.address(), first.hotline(),
                first.openedDate(), first.branchLocation(), first.branchStatus(), first.branchCreatedAt(), first.branchUpdatedAt());
        var classSchedule = new ClassScheduleDTO.Response(first.classScheduleId(), branch, first.weekday(),
                first.classScheduleStatus(), first.startTime(), first.endTime());
        return new CourseScheduleDTO.Response(first.courseScheduleId(), first.courseId(), classSchedule, staff,
                first.startDate(), first.endDate(), first.status(), first.sessionType(), first.createdAt(), first.updatedAt(), first.successorScheduleId());
    }
}
