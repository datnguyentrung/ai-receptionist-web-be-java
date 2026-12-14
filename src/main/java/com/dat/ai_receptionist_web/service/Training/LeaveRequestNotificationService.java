package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.domain.Training.LeaveRequest;
import com.dat.ai_receptionist_web.dto.Notification.NotificationDTO;
import com.dat.ai_receptionist_web.enums.Notification.NotificationType;
import com.dat.ai_receptionist_web.repository.Core.UserPersonRepository;
import com.dat.ai_receptionist_web.service.Notification.NotificationService;
import com.dat.ai_receptionist_web.service.Notification.TransactionAfterCommitExecutor;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Sends account-level notifications when an administrator approves or rejects a leave request.
 */
@Service
@RequiredArgsConstructor
public class LeaveRequestNotificationService {
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    private final UserPersonRepository userPersonRepository;
    private final NotificationService notificationService;
    private final TransactionAfterCommitExecutor afterCommitExecutor;
    private final ObjectMapper objectMapper;

    public void notifyApproved(LeaveRequest request) {
        ClassSession leaveSession = request.getClassSession();
        ClassSession makeupSession = request.getMakeupClassSession();
        String studentName = request.getPerson().getFullName();
        String leaveLabel = formatSession(leaveSession);

        String body;
        if (makeupSession != null) {
            body = "Đơn xin nghỉ buổi " + leaveLabel + " của " + studentName
                    + " đã được duyệt. Lịch tập bù: " + formatSession(makeupSession) + ".";
        } else {
            body = "Đơn xin nghỉ buổi " + leaveLabel + " của " + studentName
                    + " đã được duyệt. Không đăng ký tập bù (không hoàn lại 01 buổi tập).";
        }

        notifyPerson(
                request,
                "Đơn xin nghỉ đã được phê duyệt",
                body,
                "LEAVE_REQUEST_APPROVED"
        );
    }

    public void notifyRejected(LeaveRequest request) {
        String studentName = request.getPerson().getFullName();
        String leaveLabel = formatSession(request.getClassSession());
        String note = request.getReviewNote() != null ? request.getReviewNote().trim() : "";
        String detail = note.isEmpty()
                ? "Lịch tập ban đầu của học viên được giữ nguyên."
                : "Phản hồi: " + note;

        notifyPerson(
                request,
                "Đơn xin nghỉ không được phê duyệt",
                "Đơn xin nghỉ buổi " + leaveLabel + " của " + studentName
                        + " chưa được phê duyệt. " + detail,
                "LEAVE_REQUEST_REJECTED"
        );
    }

    private void notifyPerson(
            LeaveRequest request,
            String title,
            String body,
            String event
    ) {
        Person person = request.getPerson();
        if (person == null) {
            return;
        }
        List<UUID> recipientIds = userPersonRepository.findActiveUserIdsByPersonId(person.getPersonId());
        if (recipientIds.isEmpty()) {
            return;
        }

        String payload = buildPayload(
                request,
                event
        );
        Set<UUID> recipients = Set.copyOf(recipientIds);
        afterCommitExecutor.afterCommit(() -> notificationService.create(new NotificationDTO.CreateRequest(
                title,
                body,
                NotificationType.CLASS_SCHEDULE,
                "LEAVE_REQUEST",
                request.getLeaveRequestId().toString(),
                payload,
                recipients,
                null,
                null
        )));
    }

    private String buildPayload(
            LeaveRequest request,
            String event) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put(
                "event",
                event
        );
        value.put(
                "leaveRequestId",
                request.getLeaveRequestId()
        );
        value.put(
                "personId",
                request.getPerson().getPersonId()
        );
        value.put(
                "classSessionId",
                request.getClassSession().getClassSessionId()
        );
        if (request.getMakeupClassSession() != null) {
            value.put(
                    "makeupClassSessionId",
                    request.getMakeupClassSession().getClassSessionId()
            );
        }
        value.put(
                "status",
                request.getStatus().name()
        );
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(
                    "Cannot serialize leave request notification payload",
                    exception
            );
        }
    }

    private String formatSession(ClassSession session) {
        if (session == null) {
            return "";
        }
        String start = session.getStartTime() != null ? session.getStartTime().format(TIME_FORMAT) : "";
        String end = session.getEndTime() != null ? session.getEndTime().format(TIME_FORMAT) : "";
        String date = session.getSessionDate() != null ? session.getSessionDate().format(DATE_FORMAT) : "";
        return start + "–" + end + " · " + date;
    }
}
