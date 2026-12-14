package com.dat.ai_receptionist_web.dto.Training;

import com.dat.ai_receptionist_web.dto.Catalog.CourseDTO;
import com.dat.ai_receptionist_web.dto.Core.PersonDTO;
import com.dat.ai_receptionist_web.enums.Core.ScheduleLevel;
import com.dat.ai_receptionist_web.enums.Training.AttendanceStatus;
import com.dat.ai_receptionist_web.enums.Training.EvaluationStatus;
import com.dat.ai_receptionist_web.enums.Training.SessionStatus;
import com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public final class ClassSessionDTO {
    private ClassSessionDTO() {
    }

    public record CreateRequest(
            @NotNull
            UUID courseId,
            @NotNull
            LocalDate sessionDate,
            @NotNull
            SessionStatus status,
            @NotNull
            LocalTime startTime,
            @NotNull
            LocalTime endTime,
            @NotNull
            String note
    ) {
    }

    public record UpdateRequest(
            @NotNull
            UUID courseId,
            @NotNull
            LocalDate sessionDate,
            @NotNull
            SessionStatus status,
            @NotNull
            LocalTime startTime,
            @NotNull
            LocalTime endTime,
            @NotNull
            String note
    ) {
    }

    public record Response(
            UUID classSessionId,
            CourseDTO.Response course,
            ScheduleLevel scheduleLevel,
            LocalDate sessionDate,
            SessionStatus status,
            boolean attendanceClosed,
            LocalDateTime attendanceReopenedUntil,
            LocalTime startTime,
            LocalTime endTime,
            String note,
            LearningProgress learningProgress,
            PersonDTO.SimpleResponse primaryCoach
    ) {
    }

    public record LearningProgress(
            long scheduled,
            long active,
            long completed,
            long terminated,
            long cancelled,
            long postponed,
            long total
    ) {
    }

    public record SimpleResponse(
            UUID classSessionId,
            CourseDTO.SimpleResponse course,
            ScheduleLevel scheduleLevel,
            LocalDate sessionDate,
            SessionStatus status,
            boolean attendanceClosed,
            LocalTime startTime,
            LocalTime endTime,
            PersonDTO.SimpleResponse primaryCoach
    ) {
    }

    public record CalendarResponse(
            UUID classSessionId,
            UUID courseId,
            String courseName,
            LocalDate sessionDate,
            LocalTime startTime,
            LocalTime endTime,
            SessionStatus status,
            boolean attendanceClosed,
            PersonDTO.SimpleResponse primaryCoach
    ) {
    }

    public record EvaluationResponse(
            SimpleResponse classSession,
            List<EvaluationStudent> students
    ) {
    }

    public record EvaluationStudent(
            EvaluationStudentEnrollment studentEnrollment,
            PersonDTO.SimpleResponse studentPerson,
            EvaluationAttendance attendance,
            boolean recorded
    ) {
    }

    public record EvaluationStudentEnrollment(
            UUID studentEnrollmentId,
            PersonDTO.SimpleResponse studentPerson,
            UUID coursePurchaseId,
            LocalDate startDate,
            LocalDate endDate,
            StudentEnrollmentStatus status
    ) {
    }

    public record EvaluationAttendance(
            UUID sessionAttendanceId,
            LocalDateTime checkInTime,
            AttendanceStatus attendanceStatus,
            EvaluationStatus evaluationStatus,
            String note
    ) {
    }

    public record ReopenAttendanceRequest(
            @NotNull
            LocalDateTime attendanceReopenedUntil
    ) {
    }
}
