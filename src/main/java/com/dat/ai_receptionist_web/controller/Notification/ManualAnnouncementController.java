package com.dat.ai_receptionist_web.controller.Notification;

import com.dat.ai_receptionist_web.dto.Notification.AnnouncementDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementPublishStatus;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementTargetType;
import com.dat.ai_receptionist_web.service.Notification.AnnouncementService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Manual Announcement API. Controller chỉ ủy quyền cho {@link AnnouncementService}; quyền chi tiết theo
 * target/phạm vi phân công được kiểm tra trong service (AnnouncementAccessPolicy), không tin client.
 */
@RestController
@RequestMapping("/api/v1/notifications/announcements")
@RequiredArgsConstructor
public class ManualAnnouncementController {
    private static final String CAN_SEND = "hasAnyAuthority('ANNOUNCEMENT_SEND_TENANT','ANNOUNCEMENT_SEND_ASSIGNED')";
    private static final String CAN_READ = "hasAnyAuthority('ANNOUNCEMENT_READ_ALL','ANNOUNCEMENT_READ_ASSIGNED',"
            + "'ANNOUNCEMENT_SEND_TENANT','ANNOUNCEMENT_SEND_ASSIGNED')";

    private final AnnouncementService announcementService;

    /**
     * Quyền chung và (tùy chọn) quyền trên MỘT target. Cả hai tham số đều tùy chọn; TENANT không cần id.
     * Gating UI chỉ dựa vào endpoint này + permission code, không dựa vào role.
     */
    @GetMapping("/capabilities")
    @PreAuthorize("isAuthenticated()")
    public AnnouncementDTO.Capabilities capabilities(
            @RequestParam(required = false) AnnouncementTargetType targetType,
            @RequestParam(required = false) String targetId) {
        return announcementService.capabilities(targetType, targetId);
    }

    /** Dry-run hàng loạt: kiểm tra quyền gửi tới nhiều target mà không tạo gì (always 200; lỗi nằm trong body). */
    @PostMapping("/targets/validate")
    @PreAuthorize(CAN_SEND)
    public AnnouncementDTO.ValidateTargetsResponse validateTargets(
            @Valid @RequestBody AnnouncementDTO.ValidateTargetsRequest request) {
        return announcementService.validateTargets(request);
    }

    /** Tra cứu send theo clientRequestId của chính người gửi (phục hồi khi mất response). 404 nếu không có. */
    @GetMapping("/requests/{clientRequestId}")
    @PreAuthorize(CAN_SEND)
    public AnnouncementDTO.RequestStatusResponse requestStatus(@PathVariable UUID clientRequestId) {
        return announcementService.requestStatus(clientRequestId);
    }

    @GetMapping("/targets")
    @PreAuthorize(CAN_SEND)
    public PageResponse<AnnouncementDTO.TargetOption> targets(
            @RequestParam AnnouncementTargetType type,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Long branchId,
            @RequestParam(required = false) UUID courseId,
            @RequestParam(required = false) UUID courseScheduleId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return announcementService.targets(type, keyword, branchId, courseId, courseScheduleId, fromDate, toDate, page, size);
    }

    @PostMapping("/preview")
    @PreAuthorize(CAN_SEND)
    public AnnouncementDTO.PreviewResponse preview(@Valid @RequestBody AnnouncementDTO.Request request) {
        return announcementService.preview(request);
    }

    @PostMapping("/send")
    @PreAuthorize(CAN_SEND)
    public AnnouncementDTO.SendResponse send(@Valid @RequestBody AnnouncementDTO.Request request) {
        return announcementService.send(request);
    }

    @GetMapping
    @PreAuthorize(CAN_READ)
    public PageResponse<AnnouncementDTO.HistoryItem> history(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) AnnouncementTargetType targetType,
            @RequestParam(required = false) String targetId,
            @RequestParam(required = false) UUID senderUserId,
            @RequestParam(required = false) AnnouncementPublishStatus status,
            @RequestParam(required = false) Boolean urgent,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String sort) {
        return announcementService.history(keyword, targetType, targetId, senderUserId, status, urgent,
                fromDate, toDate, page, size, sort);
    }

    @GetMapping("/{announcementId}")
    @PreAuthorize(CAN_READ)
    public AnnouncementDTO.Detail detail(@PathVariable UUID announcementId) {
        return announcementService.detail(announcementId);
    }

    @GetMapping("/{announcementId}/recipients")
    @PreAuthorize(CAN_READ)
    public PageResponse<AnnouncementDTO.RecipientItem> recipients(
            @PathVariable UUID announcementId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) Boolean read,
            @RequestParam(required = false) String pushStatus,
            @RequestParam(required = false) String audienceType,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return announcementService.recipients(announcementId, keyword, read, pushStatus, audienceType, page, size);
    }

    @PostMapping("/{announcementId}/retry")
    @PreAuthorize("hasAuthority('ANNOUNCEMENT_RETRY')")
    public AnnouncementDTO.RetryResponse retry(@PathVariable UUID announcementId) {
        return announcementService.retry(announcementId);
    }

    @PostMapping("/{announcementId}/remind-unread")
    @PreAuthorize("hasAuthority('ANNOUNCEMENT_REMIND')")
    public AnnouncementDTO.RemindResponse remindUnread(@PathVariable UUID announcementId,
                                                       @Valid @RequestBody AnnouncementDTO.RemindRequest request) {
        return announcementService.remindUnread(announcementId, request);
    }

    @PostMapping("/{announcementId}/revoke")
    @PreAuthorize("hasAuthority('ANNOUNCEMENT_REVOKE')")
    public AnnouncementDTO.RevokeResponse revoke(@PathVariable UUID announcementId,
                                                 @Valid @RequestBody AnnouncementDTO.RevokeRequest request) {
        return announcementService.revoke(announcementId, request);
    }
}
