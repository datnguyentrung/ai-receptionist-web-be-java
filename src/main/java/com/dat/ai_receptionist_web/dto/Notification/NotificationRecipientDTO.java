package com.dat.ai_receptionist_web.dto.Notification;

import com.dat.ai_receptionist_web.dto.Core.PersonDTO;
import com.dat.ai_receptionist_web.dto.Security.UserDTO;
import com.dat.ai_receptionist_web.enums.Notification.NotificationRecipientStatus;
import com.dat.ai_receptionist_web.enums.Notification.NotificationType;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;
import java.util.UUID;

public final class NotificationRecipientDTO {
    private NotificationRecipientDTO() {
    }

    public record CreateRequest(
            @NotNull
            UUID notificationId,
            @NotNull
            UUID recipientUserId,
            UUID contextPersonId
    ) {
    }

    public record UpdateRequest(
            boolean read,
            LocalDateTime deliveredAt,
            @NotNull
            NotificationRecipientStatus notificationRecipientStatus
    ) {
    }

    public record Response(
            UUID notificationRecipientId,
            NotificationDTO.Response notification,
            UserDTO.SimpleResponse recipientUser,
            PersonDTO.SimpleResponse contextPerson,
            boolean read,
            LocalDateTime readAt,
            LocalDateTime deliveredAt,
            NotificationRecipientStatus notificationRecipientStatus,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
    }

    public record SimpleResponse(
            UUID notificationRecipientId,
            NotificationDTO.SimpleResponse notification,
            UserDTO.SimpleResponse recipientUser,
            PersonDTO.SimpleResponse contextPerson,
            boolean read,
            LocalDateTime readAt,
            LocalDateTime deliveredAt,
            NotificationRecipientStatus notificationRecipientStatus,
            LocalDateTime createdAt
    ) {
    }

    public record MineResponse(
            UUID notificationRecipientId,
            UUID notificationId,
            UUID contextPersonId,
            String title,
            String body,
            NotificationType notificationType,
            String referenceType,
            String referenceId,
            String payload,
            boolean read,
            LocalDateTime readAt,
            LocalDateTime deliveredAt,
            NotificationRecipientStatus notificationRecipientStatus,
            LocalDateTime createdAt
    ) {
    }

    public record UnreadCountResponse(long unreadCount) {
    }
}
