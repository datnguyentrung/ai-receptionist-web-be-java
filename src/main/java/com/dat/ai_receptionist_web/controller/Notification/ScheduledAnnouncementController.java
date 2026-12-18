package com.dat.ai_receptionist_web.controller.Notification;

import com.dat.ai_receptionist_web.dto.Notification.AnnouncementDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.service.Notification.ScheduledAnnouncementService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/** Hẹn giờ gửi announcement. Không có permission mới: dùng chính quyền gửi (SEND_TENANT / SEND_ASSIGNED). */
@RestController
@RequestMapping("/api/v1/notifications/announcements/scheduled")
@RequiredArgsConstructor
public class ScheduledAnnouncementController {
    private static final String CAN_SEND = "hasAnyAuthority('ANNOUNCEMENT_SEND_TENANT','ANNOUNCEMENT_SEND_ASSIGNED')";
    private static final String CAN_SEE = "hasAnyAuthority('ANNOUNCEMENT_SEND_TENANT','ANNOUNCEMENT_SEND_ASSIGNED','ANNOUNCEMENT_READ_ALL')";

    private final ScheduledAnnouncementService service;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(CAN_SEND)
    public AnnouncementDTO.ScheduledAnnouncement create(@Valid @RequestBody AnnouncementDTO.ScheduleRequest request) {
        return service.create(request);
    }

    @GetMapping
    @PreAuthorize(CAN_SEE)
    public PageResponse<AnnouncementDTO.ScheduledAnnouncement> list(@RequestParam(required = false) String status,
                                                                    @RequestParam(defaultValue = "0") int page,
                                                                    @RequestParam(defaultValue = "20") int size) {
        return service.list(status, page, size);
    }

    @GetMapping("/{scheduleId}")
    @PreAuthorize(CAN_SEE)
    public AnnouncementDTO.ScheduledAnnouncement get(@PathVariable UUID scheduleId) {
        return service.get(scheduleId);
    }

    @PutMapping("/{scheduleId}")
    @PreAuthorize(CAN_SEND)
    public AnnouncementDTO.ScheduledAnnouncement update(@PathVariable UUID scheduleId,
                                                        @Valid @RequestBody AnnouncementDTO.ScheduleRequest request) {
        return service.update(scheduleId, request);
    }

    @PostMapping("/{scheduleId}/cancel")
    @PreAuthorize(CAN_SEE)
    public AnnouncementDTO.ScheduledAnnouncement cancel(@PathVariable UUID scheduleId) {
        return service.cancel(scheduleId);
    }
}
