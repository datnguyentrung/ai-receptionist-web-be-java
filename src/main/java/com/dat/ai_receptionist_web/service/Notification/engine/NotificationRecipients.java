package com.dat.ai_receptionist_web.service.Notification.engine;

import com.dat.ai_receptionist_web.service.Notification.NotificationRecipientEligibilityPolicy.TargetSource;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public record NotificationRecipients(
        TargetSource strategy,
        Set<UUID> userIds,
        Set<UUID> personIds,
        Set<String> roleCodes
) {
    public NotificationRecipients {
        Objects.requireNonNull(strategy, "Recipient strategy must not be null");
        userIds = userIds == null ? Set.of() : Set.copyOf(userIds);
        personIds = personIds == null ? Set.of() : Set.copyOf(personIds);
        roleCodes = roleCodes == null ? Set.of() : Set.copyOf(roleCodes);
    }

    public static NotificationRecipients person(UUID personId) {
        Objects.requireNonNull(personId, "personId must not be null");
        return new NotificationRecipients(TargetSource.PERSON, Set.of(), Set.of(personId), Set.of());
    }

    public static NotificationRecipients persons(Set<UUID> personIds) {
        if (personIds == null || personIds.isEmpty()) {
            throw new IllegalArgumentException("personIds must not be empty");
        }
        return new NotificationRecipients(TargetSource.PERSON, Set.of(), personIds, Set.of());
    }

    public static NotificationRecipients user(UUID userId) {
        Objects.requireNonNull(userId, "userId must not be null");
        return new NotificationRecipients(TargetSource.DIRECT_USER, Set.of(userId), Set.of(), Set.of());
    }

    public static NotificationRecipients users(Set<UUID> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            throw new IllegalArgumentException("userIds must not be empty");
        }
        return new NotificationRecipients(TargetSource.DIRECT_USER, userIds, Set.of(), Set.of());
    }

    public static NotificationRecipients roles(String... roleCodes) {
        if (roleCodes == null || roleCodes.length == 0) {
            throw new IllegalArgumentException("roleCodes must not be empty");
        }
        return roles(Set.of(roleCodes));
    }

    public static NotificationRecipients roles(Set<String> roleCodes) {
        if (roleCodes == null || roleCodes.isEmpty()) {
            throw new IllegalArgumentException("roleCodes must not be empty");
        }
        return new NotificationRecipients(TargetSource.ROLE, Set.of(), Set.of(), roleCodes);
    }

    public boolean isEmpty() {
        return switch (strategy) {
            case PERSON -> personIds.isEmpty();
            case DIRECT_USER -> userIds.isEmpty();
            case ROLE -> roleCodes.isEmpty();
        };
    }
}
