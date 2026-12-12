package com.dat.ai_receptionist_web.controller.Notification;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.repository.Core.TenantMembershipRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.service.Notification.engine.GenericNotificationCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/v1/notifications/announcements")
@RequiredArgsConstructor
public class ManualAnnouncementController {
    private final TenantMembershipRepository membershipRepository;
    private final UserRepository userRepository;
    private final NotificationEngine notificationEngine;

    @PostMapping("/preview")
    @PreAuthorize("hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).NOTIFICATION_CREATE.getCode())")
    public PreviewResponse preview(@Valid @RequestBody AnnouncementRequest request) {
        Set<UUID> resolvedUserIds = resolveScopedUsers(request);
        return new PreviewResponse(resolvedUserIds.size());
    }

    @PostMapping("/send")
    @PreAuthorize("hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).NOTIFICATION_CREATE.getCode())")
    public SendResponse send(@Valid @RequestBody AnnouncementRequest request) {
        Set<UUID> resolvedUserIds = resolveScopedUsers(request);
        if (resolvedUserIds.isEmpty()) {
            return new SendResponse(0, false);
        }
        NotificationEventCode eventCode = request.urgent()
                ? NotificationEventCode.URGENT_ANNOUNCEMENT
                : NotificationEventCode.MANUAL_ANNOUNCEMENT;
        String referenceId = request.clientRequestId() != null && !request.clientRequestId().isBlank()
                ? request.clientRequestId().trim()
                : UUID.randomUUID().toString();
        String occurrenceKey = eventCode.name() + ":" + referenceId;

        notificationEngine.publish(new GenericNotificationCommand(
                eventCode,
                null,
                referenceId,
                occurrenceKey,
                NotificationRecipients.users(resolvedUserIds),
                Map.of("announcementTitle", request.title().trim(), "announcementBody", request.body().trim()),
                Map.of(),
                null
        ));
        return new SendResponse(resolvedUserIds.size(), true);
    }

    private Set<UUID> resolveScopedUsers(AnnouncementRequest request) {
        UUID tenantId = TenantContext.requireTenantId();
        Set<UUID> candidates = new LinkedHashSet<>();
        if (request.userIds() != null) {
            candidates.addAll(request.userIds());
        }
        if (request.roleCodes() != null) {
            for (String role : request.roleCodes()) {
                if (role != null && !role.isBlank()) {
                    candidates.addAll(userRepository.findUserIdsByRoleCode(tenantId, role.trim().toUpperCase(Locale.ROOT)));
                }
            }
        }
        if (candidates.isEmpty()) {
            return Set.of();
        }
        return membershipRepository.findActiveUserIdsInTenant(tenantId, candidates);
    }

    public record AnnouncementRequest(
            @NotBlank String title,
            @NotBlank String body,
            boolean urgent,
            String clientRequestId,
            Set<UUID> userIds,
            Set<String> roleCodes
    ) {
    }

    public record PreviewResponse(@NotNull int recipientCount) {
    }

    public record SendResponse(@NotNull int recipientCount, boolean queued) {
    }
}
