package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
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
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.dat.ai_receptionist_web.service.Notification.engine.command.FaceCheckInSucceededCommand;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;

/**
 * Dịch vụ điều phối nghiệp vụ điểm danh bằng khuôn mặt.
 * Nhận ảnh, xác định danh tính, tìm ngữ cảnh điểm danh phù hợp và chuyển
 * sang nghiệp vụ điểm danh học viên hoặc chấm công nhân sự.
 * Chuẩn hóa kết quả trả về cho client và gửi thông báo khi thao tác thành công.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class FaceCheckInService {
    /**
     * Nhận diện danh tính từ ảnh khuôn mặt và trả về mã cá nhân cùng độ tin cậy.
     */
    private final FaceIdentificationService faceIdentificationService;
    /**
     * Xác định buổi tập và đối tượng tham gia phù hợp tại thời điểm quét.
     */
    private final AttendanceContextQueryService attendanceContextQueryService;
    /**
     * Xử lý nghiệp vụ điểm danh học viên theo ngữ cảnh đã xác định.
     */
    private final SessionAttendanceService sessionAttendanceService;
    /**
     * Xử lý nghiệp vụ chấm công vào/ra của nhân sự.
     */
    private final CoachTimesheetService coachTimesheetService;
    /**
     * Tra cứu bản ghi điểm danh học viên đã tồn tại trong buổi tập.
     */
    private final SessionAttendanceRepository sessionAttendanceRepository;
    /**
     * Tra cứu bản ghi chấm công nhân sự theo buổi tập và phân công.
     */
    private final CoachTimesheetRepository coachTimesheetRepository;
    /**
     * Truy vấn thông tin cá nhân sau khi nhận diện thành công.
     */
    private final PersonRepository personRepository;
    /**
     * Xác định URL ảnh khuôn mặt để trả về cho client.
     */
    private final PersonFaceImageUrlResolver faceImageUrlResolver;
    /**
     * Gửi thông báo khi thao tác điểm danh hoặc chấm công thành công.
     */
    private final NotificationEngine notificationEngine;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    /**
     * Tiếp nhận ảnh và thực hiện luồng điểm danh bằng khuôn mặt trong một giao dịch.
     * Lỗi nhận diện hoặc không tìm thấy cá nhân được truyền ra ngoài;
     * ApiException phát sinh khi xác định ngữ cảnh hoặc xử lý nghiệp vụ được
     * chuyển thành phản hồi REJECTED có kèm thông tin cá nhân đã nhận diện.
     *
     * @param file Tệp ảnh khuôn mặt do client gửi lên.
     * @return Kết quả điểm danh hoặc chấm công, bao gồm danh tính và độ tin cậy.
     */
    public FaceCheckInResponse checkIn(MultipartFile file) {
        // Lấy một mốc thời gian chung cho toàn bộ lần xử lý.
        LocalDateTime now = LocalDateTime.now();
        long identifyStartNanos = System.nanoTime();
        // Nhận diện người trong ảnh và lấy kết quả định danh cùng độ tin cậy.
        var identifiedPerson = faceIdentificationService.identify(file);
        long identifyMs = elapsedMillis(identifyStartNanos);

        long contextStartNanos = System.nanoTime();
        var contexts = attendanceContextQueryService.find(
                identifiedPerson.personId(),
                now
        );
        long contextQueryMs = elapsedMillis(contextStartNanos);

        var view = contexts.stream().map(AttendanceContextQueryService.Context::response).toList();
        if (contexts.isEmpty()) {
            var response = contextResponse(identifiedPerson, view, "Không có buổi tập hôm nay.");
            log.info("Face check-in timing: personId={}, decision=REVIEW_CONTEXT, identifyMs={}, contextQueryMs={}",
                    identifiedPerson.personId(), identifyMs, contextQueryMs);
            return response;
        }
        if (contexts.stream().anyMatch(AttendanceContextQueryService.Context::open)) {
            var response = contextResponse(identifiedPerson, view, "Đang có ca chưa ra về.");
            log.info("Face check-in timing: personId={}, decision=REVIEW_CONTEXT, identifyMs={}, contextQueryMs={}",
                    identifiedPerson.personId(), identifyMs, contextQueryMs);
            return response;
        }
        var eligible = contexts.stream().filter(AttendanceContextQueryService.Context::eligibleForFace).toList();
        if (eligible.size() == 1) {
            long dispatchStartNanos = System.nanoTime();
            try {
                var response = dispatch(
                        identifiedPerson,
                        eligible.getFirst().candidate(),
                        now
                );
                log.info("Face check-in timing: personId={}, status={}, identifyMs={}, contextQueryMs={}, dispatchMs={}",
                        identifiedPerson.personId(), response.status(), identifyMs, contextQueryMs,
                        elapsedMillis(dispatchStartNanos));
                return response;
            } catch (ApiException exception) {
                var response = rejectedResponse(
                        identifiedPerson,
                        exception
                );
                log.info("Face check-in timing: personId={}, status=REJECTED, identifyMs={}, contextQueryMs={}, dispatchMs={}",
                        identifiedPerson.personId(), identifyMs, contextQueryMs,
                        elapsedMillis(dispatchStartNanos));
                return response;
            }
        }
        var response = contextResponse(identifiedPerson, view, "Hãy chọn thao tác phù hợp trong lịch.");
        log.info("Face check-in timing: personId={}, decision=REVIEW_CONTEXT, identifyMs={}, contextQueryMs={}",
                identifiedPerson.personId(), identifyMs, contextQueryMs);
        return response;
    }

    private FaceCheckInResponse contextResponse(
            FaceIdentificationService.IdentifiedPerson identifiedPerson,
            java.util.List<FaceCheckInResponse.AttendanceContextItem> contexts,
            String message) {
        return new FaceCheckInResponse(
                FaceCheckInResponse.Status.REJECTED,
                null,
                personSummary(identifiedPerson),
                null,
                null,
                null,
                null,
                null,
                identifiedPerson.confidence(),
                null,
                message,
                null,
                FaceCheckInResponse.Decision.REVIEW_CONTEXT,
                contexts
        );
    }

    /**
     * Điều phối nghiệp vụ theo loại ngữ cảnh điểm danh đã xác định.
     * Học viên được xử lý qua bản ghi điểm danh; các ngữ cảnh còn lại
     * được xử lý theo nhánh chấm công nhân sự của logic hiện tại.
     *
     * @param person     Cá nhân đã được nhận diện.
     * @param confidence Độ tin cậy của kết quả nhận diện.
     * @param candidate  Ngữ cảnh chứa loại đối tượng, mã buổi tập và mã tham gia.
     * @param now        Thời điểm thực hiện thao tác.
     * @return Phản hồi tương ứng với kết quả nghiệp vụ.
     */
    private FaceCheckInResponse dispatch(
            FaceIdentificationService.IdentifiedPerson identifiedPerson,
            CheckInCandidate candidate,
            LocalDateTime now) {
        float confidence = identifiedPerson.confidence();
        FaceCheckInResponse.PersonSummary summary = personSummary(identifiedPerson);
        // Nhánh 1: Điểm danh học viên.
        if (candidate.contextType() == CheckInCandidate.ContextType.STUDENT) {
            // Kiểm tra bản ghi điểm danh theo buổi tập và mã đăng ký học trước khi gọi service.
            boolean existed = sessionAttendanceRepository
                    .findByClassSession_ClassSessionIdAndStudentEnrollment_StudentEnrollmentId(
                            candidate.classSessionId(),
                            candidate.participationId()
                    )
                    .isPresent();
            // Gọi service điểm danh với ngữ cảnh đã được xác định, kể cả khi bản ghi đã tồn tại.
            SessionAttendance attendance = sessionAttendanceService.checkInResolvedStudent(
                    candidate.classSessionId(),
                    candidate.participationId(),
                    now
            );
            // Nếu bản ghi đã tồn tại trước thao tác, trả về lỗi đã điểm danh.
            if (existed) {
                return attendanceResponse(
                        summary,
                        attendance,
                        confidence,
                        FaceCheckInResponse.Status.REJECTED,
                        FaceCheckInResponse.Action.STUDENT_CHECK_IN,
                        error(TrainingErrorCode.FACE_CHECK_IN_ALREADY_CHECKED_IN)
                );
            }
            // Chỉ gọi gửi thông báo khi bản ghi chưa tồn tại trước thao tác và service xử lý thành công.
            if (attendance.getPerson() != null && attendance.getPerson().getPersonId() != null) {
                notificationEngine.publish(FaceCheckInSucceededCommand.forStudent(attendance));
            }
            // Bump only ATTENDANCE (not SESSION): session list/calendar caches do not contain attendance rows,
            // but attendance-derived statistics (yearly summary) must refresh.
            if (cacheInvalidator != null) {
                cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.ATTENDANCE);
            }
            return attendanceResponse(
                    summary,
                    attendance,
                    confidence,
                    FaceCheckInResponse.Status.SUCCESS,
                    FaceCheckInResponse.Action.STUDENT_CHECK_IN,
                    null
            );
        }

        // Nhánh 2: Chấm công nhân sự theo buổi tập và mã phân công giảng dạy.
        var existing = coachTimesheetRepository
                .findByClassSession_ClassSessionIdAndCourseStaffAssignment_CourseStaffAssignmentId(
                        candidate.classSessionId(),
                        candidate.participationId()
                );
        // Ghi nhận bản ghi chấm công có tồn tại trước khi xử lý hay không.
        boolean existed = existing.isPresent();
        // Ghi nhận trạng thái đã chấm công ra trước thao tác để phân biệt các trường hợp quét lại.
        boolean existingHadCheckOut = existing
                .map(timesheet -> timesheet.getCheckOutTime() != null)
                .orElse(false);
        // Gọi service chấm công; kết quả có thể là bản ghi vào hoặc bản ghi đã có giờ ra.
        CoachTimesheet timesheet = coachTimesheetService.checkInResolvedCoach(
                candidate.classSessionId(),
                candidate.participationId(),
                now
        );
        // So sánh trạng thái trước và sau xử lý để xác định thao tác thành công hay bị từ chối.
        FaceCheckInResponse.Status status = resolveCoachStatus(
                existed,
                existingHadCheckOut,
                timesheet
        );
        if (status == FaceCheckInResponse.Status.SUCCESS && cacheInvalidator != null) {
            cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.ATTENDANCE);
        }
        // Xác định loại hành động trả về dựa vào giờ chấm công ra của bản ghi hiện tại.
        FaceCheckInResponse.Action action = timesheet.getCheckOutTime() == null
                ? FaceCheckInResponse.Action.STAFF_TIMESHEET_CHECKED_IN
                : FaceCheckInResponse.Action.STAFF_TIMESHEET_CHECKED_OUT;
        // Chỉ gửi thông báo cho thao tác chấm công được xác định là thành công.
        if (status == FaceCheckInResponse.Status.SUCCESS) {
            Person person = personRepository.findById(identifiedPerson.personId())
                    .orElseThrow(() -> new ApiException(CoreErrorCode.PERSON_NOT_FOUND));
            notificationEngine.publish(FaceCheckInSucceededCommand.forCoach(
                    person,
                    candidate.classSessionId(),
                    timesheet.getCoachTimesheetId()
            ));
        }
        // Tạo phản hồi chấm công và đính kèm lỗi nghiệp vụ nếu thao tác bị từ chối.
        return coachResponse(
                summary,
                timesheet,
                confidence,
                status,
                action,
                coachError(
                        status,
                        existingHadCheckOut
                )
        );
    }

    /**
     * Xác định kết quả chấm công bằng cách đối chiếu trạng thái trước và sau thao tác.
     *
     * @param existed             Bản ghi chấm công đã tồn tại trước thao tác hay chưa.
     * @param existingHadCheckOut Bản ghi trước thao tác đã có giờ ra hay chưa.
     * @param current             Bản ghi chấm công do service trả về sau xử lý.
     * @return SUCCESS hoặc REJECTED theo quy tắc hiện tại.
     */
    private FaceCheckInResponse.Status resolveCoachStatus(
            boolean existed,
            boolean existingHadCheckOut,
            CoachTimesheet current
    ) {
        // Chưa có bản ghi trước thao tác: xác định là chấm công thành công.
        if (!existed) {
            return FaceCheckInResponse.Status.SUCCESS;
        }
        // Đã có giờ ra từ trước: từ chối thao tác quét lại.
        if (existingHadCheckOut) {
            return FaceCheckInResponse.Status.REJECTED;
        }
        // Đã có bản ghi nhưng chưa có giờ ra từ trước: chỉ thành công nếu hiện tại đã có giờ ra.
        return current.getCheckOutTime() == null
                ? FaceCheckInResponse.Status.REJECTED
                : FaceCheckInResponse.Status.SUCCESS;
    }

    /**
     * Ánh xạ bản ghi điểm danh học viên sang cấu trúc phản hồi chung.
     *
     * @param person     Cá nhân đã nhận diện.
     * @param attendance Bản ghi điểm danh học viên.
     * @param confidence Độ tin cậy nhận diện.
     * @param status     Trạng thái thành công hoặc từ chối.
     * @param action     Loại hành động điểm danh.
     * @param error      Thông tin lỗi, hoặc null nếu không có lỗi.
     * @return Phản hồi chứa thông tin cá nhân, buổi tập và kết quả điểm danh.
     */
    private FaceCheckInResponse attendanceResponse(
            FaceCheckInResponse.PersonSummary personSummary,
            SessionAttendance attendance,
            float confidence,
            FaceCheckInResponse.Status status,
            FaceCheckInResponse.Action action,
            FaceCheckInResponse.ErrorSummary error
    ) {
        return new FaceCheckInResponse(
                status,
                action,
                personSummary,
                sessionSummary(attendance.getClassSession()),
                // Mã bản ghi điểm danh học viên.
                attendance.getSessionAttendanceId(),
                attendance.getCheckInTime(),
                null,
                null,
                confidence,
                // Trạng thái điểm danh học viên; không phải trạng thái thành công của yêu cầu quét.
                attendance.getAttendanceStatus(),
                error == null ? "Face check-in completed" : error.detail(),
                error,
                status == FaceCheckInResponse.Status.SUCCESS
                        ? FaceCheckInResponse.Decision.AUTO_CHECKED_IN
                        : FaceCheckInResponse.Decision.REJECTED,
                java.util.List.of()
        );
    }

    /**
     * Ánh xạ bản ghi chấm công nhân sự sang cấu trúc phản hồi chung.
     * Giờ vào được kết hợp với ngày của buổi tập để tạo LocalDateTime nếu có.
     *
     * @param person     Cá nhân đã nhận diện.
     * @param timesheet  Bản ghi chấm công nhân sự.
     * @param confidence Độ tin cậy nhận diện.
     * @param status     Trạng thái thành công hoặc từ chối.
     * @param action     Loại hành động chấm công vào hoặc ra.
     * @param error      Thông tin lỗi, hoặc null nếu không có lỗi.
     * @return Phản hồi chứa thông tin cá nhân, buổi tập và thời gian chấm công.
     */
    private FaceCheckInResponse coachResponse(
            FaceCheckInResponse.PersonSummary personSummary,
            CoachTimesheet timesheet,
            float confidence,
            FaceCheckInResponse.Status status,
            FaceCheckInResponse.Action action,
            FaceCheckInResponse.ErrorSummary error
    ) {
        return new FaceCheckInResponse(
                status,
                action,
                personSummary,
                sessionSummary(timesheet.getClassSession()),
                // Mã bản ghi chấm công nhân sự.
                timesheet.getCoachTimesheetId(),
                // Giữ null nếu chưa có giờ vào; nếu có, ghép ngày buổi tập và giờ vào.
                timesheet.getCheckInTime() == null
                        ? null
                        : LocalDateTime.of(
                        timesheet.getClassSession().getSessionDate(),
                        timesheet.getCheckInTime()
                ),
                timesheet.getCheckOutTime(),
                null,
                confidence,
                null,
                error == null ? "Coach timesheet updated" : error.detail(),
                error,
                status == FaceCheckInResponse.Status.SUCCESS
                        ? FaceCheckInResponse.Decision.AUTO_CHECKED_IN
                        : FaceCheckInResponse.Decision.REJECTED,
                java.util.List.of()
        );
    }

    /**
     * Tạo phản hồi từ chối khi đã nhận diện được cá nhân nhưng phát sinh lỗi nghiệp vụ.
     * Không gán hành động, buổi tập hoặc bản ghi điểm danh/chấm công trong phản hồi này.
     *
     * @param person     Cá nhân đã nhận diện.
     * @param confidence Độ tin cậy nhận diện.
     * @param exception  Ngoại lệ nghiệp vụ chứa mã lỗi và nội dung chi tiết.
     * @return Phản hồi REJECTED có thông tin cá nhân và lỗi.
     */
    private FaceCheckInResponse rejectedResponse(
            FaceIdentificationService.IdentifiedPerson identifiedPerson,
            ApiException exception) {
        // Chuyển thông tin ngoại lệ thành cấu trúc lỗi dùng chung của phản hồi.
        FaceCheckInResponse.ErrorSummary error = new FaceCheckInResponse.ErrorSummary(
                exception.getErrorCode().code(),
                exception.getErrorCode().title(),
                exception.responseDetail()
        );
        return new FaceCheckInResponse(
                FaceCheckInResponse.Status.REJECTED,
                null,
                personSummary(identifiedPerson),
                null,
                null,
                null,
                null,
                null,
                identifiedPerson.confidence(),
                null,
                exception.responseDetail(),
                error,
                FaceCheckInResponse.Decision.REJECTED,
                java.util.List.of()
        );
    }

    /**
     * Xác định lỗi chấm công dựa trên kết quả xử lý và trạng thái giờ ra trước thao tác.
     *
     * @param status              Trạng thái kết quả chấm công.
     * @param existingHadCheckOut Trước thao tác đã có giờ ra hay chưa.
     * @return Lỗi đã chấm công vào/ra nếu bị từ chối; null nếu không bị từ chối.
     */
    private FaceCheckInResponse.ErrorSummary coachError(
            FaceCheckInResponse.Status status,
            boolean existingHadCheckOut
    ) {
        // Không đính kèm lỗi nếu thao tác không bị từ chối.
        if (status != FaceCheckInResponse.Status.REJECTED) {
            return null;
        }
        // Phân biệt lỗi đã chấm công ra với lỗi đã chấm công vào.
        return existingHadCheckOut
                ? error(TrainingErrorCode.FACE_CHECK_IN_ALREADY_CHECKED_OUT)
                : error(TrainingErrorCode.FACE_CHECK_IN_ALREADY_CHECKED_IN);
    }

    /**
     * Chuyển mã lỗi nghiệp vụ đào tạo thành thông tin lỗi trả về cho client.
     *
     * @param errorCode Mã lỗi nghiệp vụ đào tạo.
     * @return Thông tin gồm mã lỗi, tiêu đề và nội dung mặc định.
     */
    private FaceCheckInResponse.ErrorSummary error(TrainingErrorCode errorCode) {
        return new FaceCheckInResponse.ErrorSummary(
                errorCode.code(),
                errorCode.title(),
                errorCode.defaultDetail()
        );
    }

    /**
     * Tạo thông tin tóm tắt của cá nhân đã được nhận diện.
     *
     * @param person Cá nhân cần ánh xạ.
     * @return Mã định danh, họ tên, mã cá nhân và URL ảnh khuôn mặt.
     */
    private FaceCheckInResponse.PersonSummary personSummary(
            FaceIdentificationService.IdentifiedPerson identifiedPerson) {
        long startNanos = System.nanoTime();
        String resolvedUrl = faceImageUrlResolver.resolve(
                identifiedPerson.personId(),
                identifiedPerson.faceImagePath()
        );
        log.debug("Face check-in avatar URL resolve: personId={}, avatarUrlResolveMs={}",
                identifiedPerson.personId(), elapsedMillis(startNanos));
        return new FaceCheckInResponse.PersonSummary(
                identifiedPerson.personId(),
                identifiedPerson.fullName(),
                identifiedPerson.personCode(),
                resolvedUrl
        );
    }

    private static long elapsedMillis(long startedAtNanos) {
        return (System.nanoTime() - startedAtNanos) / 1_000_000;
    }

    /**
     * Tạo thông tin tóm tắt của buổi tập liên quan đến thao tác.
     *
     * @param session Buổi tập cần ánh xạ.
     * @return Mã buổi tập, tên khóa học, ngày tập, giờ bắt đầu và giờ kết thúc.
     */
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
