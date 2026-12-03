package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.domain.Training.CoachTimesheet;
import com.dat.ai_receptionist_web.domain.Training.SessionAttendance;
import com.dat.ai_receptionist_web.dto.Training.CheckInCandidate;
import com.dat.ai_receptionist_web.dto.Training.FaceCheckInResponse;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CoreErrorCode;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Training.CoachTimesheetRepository;
import com.dat.ai_receptionist_web.repository.Training.SessionAttendanceRepository;
import com.dat.ai_receptionist_web.service.Core.PersonFaceImageUrlResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class FaceCheckInService {
    private final FaceIdentificationService faceIdentificationService;
    private final AttendanceContextResolver attendanceContextResolver;
    private final SessionAttendanceService sessionAttendanceService;
    private final CoachTimesheetService coachTimesheetService;
    private final SessionAttendanceRepository sessionAttendanceRepository;
    private final CoachTimesheetRepository coachTimesheetRepository;
    private final PersonRepository personRepository;
    private final PersonFaceImageUrlResolver faceImageUrlResolver;
    private final AttendanceNotificationService attendanceNotificationService;

    @Transactional
    public FaceCheckInResponse checkIn(MultipartFile file) {
        LocalDateTime now = LocalDateTime.now();
        var identifiedPerson = faceIdentificationService.identify(file);
        Person person = personRepository.findById(identifiedPerson.personId())
                .orElseThrow(() -> new ApiException(CoreErrorCode.PERSON_NOT_FOUND));
        try {
            CheckInCandidate candidate = attendanceContextResolver.resolve(person.getPersonId(), now);
            return dispatch(person, identifiedPerson.confidence(), candidate, now);
        } catch (ApiException exception) {
            return rejectedResponse(person, identifiedPerson.confidence(), exception);
        }
    }

    private FaceCheckInResponse dispatch(Person person, float confidence, CheckInCandidate candidate, LocalDateTime now) {
        if (candidate.contextType() == CheckInCandidate.ContextType.STUDENT) {
            boolean existed = sessionAttendanceRepository
                    .findByClassSession_ClassSessionIdAndStudentEnrollment_StudentEnrollmentId(
                            candidate.classSessionId(), candidate.participationId())
                    .isPresent();
            SessionAttendance attendance = sessionAttendanceService.checkInResolvedStudent(
                    candidate.classSessionId(), candidate.participationId(), now);
            if (existed) {
                return attendanceResponse(
                        person,
                        attendance,
                        confidence,
                        FaceCheckInResponse.Status.REJECTED,
                        FaceCheckInResponse.Action.STUDENT_CHECK_IN,
                        error(TrainingErrorCode.FACE_CHECK_IN_ALREADY_CHECKED_IN)
                );
            }
            attendanceNotificationService.notifyFaceCheckIn(attendance);
            return attendanceResponse(
                    person,
                    attendance,
                    confidence,
                    FaceCheckInResponse.Status.SUCCESS,
                    FaceCheckInResponse.Action.STUDENT_CHECK_IN,
                    null
            );
        }

        var existing = coachTimesheetRepository
                .findByClassSession_ClassSessionIdAndCourseStaffAssignment_CourseStaffAssignmentId(
                        candidate.classSessionId(), candidate.participationId());
        boolean existed = existing.isPresent();
        boolean existingHadCheckOut = existing
                .map(timesheet -> timesheet.getCheckOutTime() != null)
                .orElse(false);
        CoachTimesheet timesheet = coachTimesheetService.checkInResolvedCoach(
                candidate.classSessionId(), candidate.participationId(), now);
        FaceCheckInResponse.Status status = resolveCoachStatus(existed, existingHadCheckOut, timesheet);
        FaceCheckInResponse.Action action = timesheet.getCheckOutTime() == null
                ? FaceCheckInResponse.Action.STAFF_TIMESHEET_CHECKED_IN
                : FaceCheckInResponse.Action.STAFF_TIMESHEET_CHECKED_OUT;
        if (status == FaceCheckInResponse.Status.SUCCESS) {
            attendanceNotificationService.notifyFaceCheckIn(
                    person,
                    candidate.classSessionId(),
                    timesheet.getCoachTimesheetId()
            );
        }
        return coachResponse(person, timesheet, confidence, status, action, coachError(status, existingHadCheckOut));
    }

    private FaceCheckInResponse.Status resolveCoachStatus(
            boolean existed,
            boolean existingHadCheckOut,
            CoachTimesheet current
    ) {
        if (!existed) {
            return FaceCheckInResponse.Status.SUCCESS;
        }
        if (existingHadCheckOut) {
            return FaceCheckInResponse.Status.REJECTED;
        }
        return current.getCheckOutTime() == null
                ? FaceCheckInResponse.Status.REJECTED
                : FaceCheckInResponse.Status.SUCCESS;
    }

    private FaceCheckInResponse attendanceResponse(
            Person person,
            SessionAttendance attendance,
            float confidence,
            FaceCheckInResponse.Status status,
            FaceCheckInResponse.Action action,
            FaceCheckInResponse.ErrorSummary error
    ) {
        return new FaceCheckInResponse(
                status,
                action,
                personSummary(person),
                sessionSummary(attendance.getClassSession()),
                attendance.getSessionAttendanceId(),
                attendance.getCheckInTime(),
                null,
                null,
                confidence,
                attendance.getAttendanceStatus(),
                error == null ? "Face check-in completed" : error.detail(),
                error
        );
    }

    private FaceCheckInResponse coachResponse(
            Person person,
            CoachTimesheet timesheet,
            float confidence,
            FaceCheckInResponse.Status status,
            FaceCheckInResponse.Action action,
            FaceCheckInResponse.ErrorSummary error
    ) {
        return new FaceCheckInResponse(
                status,
                action,
                personSummary(person),
                sessionSummary(timesheet.getClassSession()),
                timesheet.getCoachTimesheetId(),
                timesheet.getCheckInTime() == null
                        ? null
                        : LocalDateTime.of(timesheet.getClassSession().getSessionDate(), timesheet.getCheckInTime()),
                timesheet.getCheckOutTime(),
                null,
                confidence,
                null,
                error == null ? "Coach timesheet updated" : error.detail(),
                error
        );
    }

    private FaceCheckInResponse rejectedResponse(Person person, float confidence, ApiException exception) {
        FaceCheckInResponse.ErrorSummary error = new FaceCheckInResponse.ErrorSummary(
                exception.getErrorCode().code(),
                exception.getErrorCode().title(),
                exception.responseDetail()
        );
        return new FaceCheckInResponse(
                FaceCheckInResponse.Status.REJECTED,
                null,
                personSummary(person),
                null,
                null,
                null,
                null,
                null,
                confidence,
                null,
                exception.responseDetail(),
                error
        );
    }

    private FaceCheckInResponse.ErrorSummary coachError(
            FaceCheckInResponse.Status status,
            boolean existingHadCheckOut
    ) {
        if (status != FaceCheckInResponse.Status.REJECTED) {
            return null;
        }
        return existingHadCheckOut
                ? error(TrainingErrorCode.FACE_CHECK_IN_ALREADY_CHECKED_OUT)
                : error(TrainingErrorCode.FACE_CHECK_IN_ALREADY_CHECKED_IN);
    }

    private FaceCheckInResponse.ErrorSummary error(TrainingErrorCode errorCode) {
        return new FaceCheckInResponse.ErrorSummary(
                errorCode.code(),
                errorCode.title(),
                errorCode.defaultDetail()
        );
    }

    private FaceCheckInResponse.PersonSummary personSummary(Person person) {
        return new FaceCheckInResponse.PersonSummary(
                person.getPersonId(),
                person.getFullName(),
                person.getPersonCode(),
                faceImageUrlResolver.resolve(person.getPersonId(), person.getFaceImagePath())
        );
    }

    private FaceCheckInResponse.SessionSummary sessionSummary(ClassSession session) {
        return new FaceCheckInResponse.SessionSummary(
                session.getClassSessionId(),
                session.getCourse().getName(),
                session.getSessionDate(),
                session.getStartTime(),
                session.getEndTime()
        );
    }
}
