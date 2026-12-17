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

    @GetMapping("/capabilities")
    @PreAuthorize("isAuthenticated()")
    public AnnouncementDTO.Capabilities capabilities() {
        return announcementService.capabilities();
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
            @RequestParam(required = false) String targetType,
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
}
