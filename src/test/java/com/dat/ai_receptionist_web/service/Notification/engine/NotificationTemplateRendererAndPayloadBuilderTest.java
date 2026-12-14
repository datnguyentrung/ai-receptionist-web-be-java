package com.dat.ai_receptionist_web.service.Notification.engine;

import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Iot.DeviceEvent;
import com.dat.ai_receptionist_web.domain.Iot.ManagedDevice;
import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.domain.Training.LeaveRequest;
import com.dat.ai_receptionist_web.domain.Training.SessionAttendance;
import com.dat.ai_receptionist_web.enums.Training.AttendanceStatus;
import com.dat.ai_receptionist_web.enums.Training.LeaveRequestStatus;
import com.dat.ai_receptionist_web.enums.Training.ScheduleImpactType;
import com.dat.ai_receptionist_web.service.Notification.NotificationRecipientEligibilityPolicy;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationTemplateRenderer.RenderedText;
import com.dat.ai_receptionist_web.service.Notification.engine.command.*;
import com.dat.ai_receptionist_web.service.Training.scheduling.CourseScheduleChangeNotifier.AffectedLeaveRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationTemplateRendererAndPayloadBuilderTest {

    private final NotificationTemplateRenderer renderer = new NotificationTemplateRenderer();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final NotificationPayloadBuilder payloadBuilder = new NotificationPayloadBuilder(objectMapper);
    private final NotificationRegistry registry = new NotificationRegistry(
            new YamlNotificationTemplateLoader(new NotificationRecipientEligibilityPolicy(), renderer)
    );

    @Test
    void rendersAttendanceRecordedAndPayloadMatchesContract() throws Exception {
        UUID personId = UUID.randomUUID();
        UUID attendanceId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        SessionAttendance attendance = SessionAttendance.builder()
                .sessionAttendanceId(attendanceId)
                .person(Person.builder().personId(personId).fullName("Nguyễn Văn A").build())
                .classSession(ClassSession.builder().classSessionId(sessionId).build())
                .attendanceStatus(AttendanceStatus.LATE)
                .build();

        AttendanceRecordedCommand cmd = AttendanceRecordedCommand.from(attendance);
        NotificationTemplate template = registry.get(cmd.eventCode(), cmd.variant());

        RenderedText text = renderer.render(template, cmd.variables());
        String payload = payloadBuilder.build(template, cmd.payloadFields(), cmd.arrayPayload());
        JsonNode json = objectMapper.readTree(payload);

        assertThat(text.title()).isEqualTo("Điểm danh đã được cập nhật");
        assertThat(text.body()).isEqualTo("Nguyễn Văn A đã được ghi nhận: Đi muộn.");
        assertThat(json.get("event").asText()).isEqualTo("ATTENDANCE_RECORDED");
        assertThat(json.get("personId").asText()).isEqualTo(personId.toString());
        assertThat(json.get("classSessionId").asText()).isEqualTo(sessionId.toString());
        assertThat(json.get("attendanceStatus").asText()).isEqualTo("LATE");
    }

    @Test
    void rendersLeaveRequestVariantsWithExactVietnameseDateFormat() throws Exception {
        UUID leaveId = UUID.randomUUID();
        UUID personId = UUID.randomUUID();
        UUID leaveSessionId = UUID.randomUUID();
        UUID makeupSessionId = UUID.randomUUID();

        ClassSession leaveSession = ClassSession.builder()
                .classSessionId(leaveSessionId)
                .sessionDate(LocalDate.of(2026, 12, 15))
                .startTime(LocalTime.of(17, 30))
                .endTime(LocalTime.of(19, 0))
                .build();
        ClassSession makeupSession = ClassSession.builder()
                .classSessionId(makeupSessionId)
                .sessionDate(LocalDate.of(2026, 12, 17))
                .startTime(LocalTime.of(18, 0))
                .endTime(LocalTime.of(19, 30))
                .build();

        LeaveRequest approvedWithMakeup = new LeaveRequest();
        approvedWithMakeup.setLeaveRequestId(leaveId);
        approvedWithMakeup.setPerson(Person.builder().personId(personId).fullName("Trần B").build());
        approvedWithMakeup.setClassSession(leaveSession);
        approvedWithMakeup.setMakeupClassSession(makeupSession);
        approvedWithMakeup.setStatus(LeaveRequestStatus.APPROVED);

        LeaveRequestApprovedCommand cmd = LeaveRequestApprovedCommand.from(approvedWithMakeup);
        NotificationTemplate template = registry.get(cmd.eventCode(), cmd.variant());
        RenderedText text = renderer.render(template, cmd.variables());
        JsonNode json = objectMapper.readTree(payloadBuilder.build(template, cmd.payloadFields(), null));

        assertThat(text.title()).isEqualTo("Đơn xin nghỉ đã được phê duyệt");
        assertThat(text.body()).isEqualTo(
                "Đơn xin nghỉ buổi 17:30–19:00 · 15/12/2026 của Trần B đã được duyệt. Lịch tập bù: 18:00–19:30 · 17/12/2026.");
        assertThat(json.get("makeupClassSessionId").asText()).isEqualTo(makeupSessionId.toString());
    }

    @Test
    void rendersCourseScheduleArrayPayloadAndDeviceAlert() throws Exception {
        UUID courseId = UUID.randomUUID();
        UUID leaveId = UUID.randomUUID();
        UUID personId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();

        CourseScheduleChangedCommand scheduleCmd = CourseScheduleChangedCommand.of(courseId, List.of(
                new AffectedLeaveRequest(
                        leaveId, personId, courseId, sessionId,
                        ScheduleImpactType.LEAVE_SESSION, LeaveRequestStatus.APPROVED)
        ));
        NotificationTemplate scheduleTpl = registry.get(scheduleCmd.eventCode(), scheduleCmd.variant());
        JsonNode arrayJson = objectMapper.readTree(payloadBuilder.build(scheduleTpl, null, scheduleCmd.arrayPayload()));
        assertThat(arrayJson.isArray()).isTrue();
        assertThat(arrayJson.get(0).get("leaveRequestId").asText()).isEqualTo(leaveId.toString());

        DeviceAlertCommand deviceCmd = DeviceAlertCommand.of(
                ManagedDevice.builder().deviceCode("kiosk-01").displayName("Kiosk Cửa Chính").build(),
                DeviceEvent.builder().deviceEventId(UUID.randomUUID()).build(),
                "Mất kết nối"
        );
        NotificationTemplate deviceTpl = registry.get(deviceCmd.eventCode(), deviceCmd.variant());
        RenderedText deviceText = renderer.render(deviceTpl, deviceCmd.variables());
        assertThat(deviceText.title()).isEqualTo("Cảnh báo thiết bị: Kiosk Cửa Chính");
        assertThat(deviceText.body()).isEqualTo("Mất kết nối");
    }

    @Test
    void dropsUndeclaredPayloadFieldsAndFailsOnMissingRequiredVariable() throws Exception {
        NotificationTemplate template = registry.get(NotificationEventCode.ATTENDANCE_RECORDED);

        assertThatThrownBy(() -> renderer.render(template, Map.of("studentName", "A")))
                .isInstanceOf(NotificationTemplateException.class)
                .hasMessageContaining("statusLabel");

        String payload = payloadBuilder.build(template, Map.of(
                "personId", UUID.randomUUID(),
                "classSessionId", UUID.randomUUID(),
                "attendanceStatus", "PRESENT",
                "internalSecret", "should-not-leak"
        ), null);
        JsonNode json = objectMapper.readTree(payload);
        assertThat(json.has("internalSecret")).isFalse();
        assertThat(json.get("event").asText()).isEqualTo("ATTENDANCE_RECORDED");
    }
}
