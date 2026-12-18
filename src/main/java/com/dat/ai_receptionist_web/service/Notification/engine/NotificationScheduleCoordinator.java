package com.dat.ai_receptionist_web.service.Notification.engine;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Notification.NotificationReminderState;
import com.dat.ai_receptionist_web.repository.Notification.NotificationReminderStateRepository;
import com.dat.ai_receptionist_web.service.Notification.NotificationPolicyService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

@Component
@Slf4j
public class NotificationScheduleCoordinator {
    public static final ZoneId DEFAULT_TENANT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final NotificationEngine notificationEngine;
    private final NotificationPolicyService policyService;
    private final NotificationReminderStateRepository reminderStateRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Autowired
    public NotificationScheduleCoordinator(
            NotificationEngine notificationEngine,
            NotificationPolicyService policyService,
            NotificationReminderStateRepository reminderStateRepository,
            ObjectMapper objectMapper) {
        this(notificationEngine, policyService, reminderStateRepository, objectMapper, Clock.system(DEFAULT_TENANT_ZONE));
    }

    public NotificationScheduleCoordinator(
            NotificationEngine notificationEngine,
            NotificationPolicyService policyService,
            NotificationReminderStateRepository reminderStateRepository,
            ObjectMapper objectMapper,
            Clock clock) {
        this.notificationEngine = notificationEngine;
        this.policyService = policyService;
        this.reminderStateRepository = reminderStateRepository;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    public int getIntParam(UUID tenantId, NotificationEventCode key, String paramName, int defaultValue) {
        try {
            Optional<String> raw = policyService.findTenantParamsJson(tenantId, key.name());
            if (raw.isEmpty() || raw.get().isBlank()) {
                return defaultValue;
            }
            JsonNode node = objectMapper.readTree(raw.get());
            if (node.hasNonNull(paramName)) {
                return node.get(paramName).asInt(defaultValue);
            }
        } catch (Exception e) {
            log.warn("Cannot parse policy param {} for key={}, using default={}", paramName, key, defaultValue);
        }
        return defaultValue;
    }

    @Transactional
    public boolean fireOnce(NotificationEventCode key, UUID businessEntityId, Supplier<NotificationCommand> supplier) {
        UUID tenantId = TenantContext.requireTenantId();
        if (!policyService.isTenantEnabled(tenantId, key.name())) {
            return false;
        }
        NotificationReminderState state = reminderStateRepository
                .findByTenantIdAndNotificationKeyAndBusinessEntityId(tenantId, key.name(), businessEntityId)
                .orElseGet(() -> NotificationReminderState.builder()
                        .notificationKey(key.name())
                        .businessEntityId(businessEntityId)
                        .build());
        if (state.isStopped() || state.getReminderCount() > 0) {
            return false;
        }
        NotificationCommand command = supplier.get();
        if (command == null) {
            return false;
        }
        notificationEngine.publish(command);
        state.setLastSentAt(now());
        state.setReminderCount(1);
        state.setStopped(true);
        reminderStateRepository.save(state);
        return true;
    }

    @Transactional
    public boolean fireRepeated(
            NotificationEventCode key,
            UUID businessEntityId,
            Duration repeatInterval,
            Supplier<NotificationCommand> supplier) {
        UUID tenantId = TenantContext.requireTenantId();
        if (!policyService.isTenantEnabled(tenantId, key.name())) {
            return false;
        }
        if (repeatInterval == null || repeatInterval.isNegative() || repeatInterval.isZero()) {
            throw new IllegalArgumentException("repeatInterval must be positive");
        }
        LocalDateTime now = now();
        NotificationReminderState state = reminderStateRepository
                .findByTenantIdAndNotificationKeyAndBusinessEntityId(tenantId, key.name(), businessEntityId)
                .orElseGet(() -> NotificationReminderState.builder()
                        .notificationKey(key.name())
                        .businessEntityId(businessEntityId)
                        .build());
        if (state.isStopped()) {
            return false;
        }
        if (state.getNextDueAt() != null && now.isBefore(state.getNextDueAt())) {
            return false;
        }
        NotificationCommand command = supplier.get();
        if (command == null) {
            return false;
        }
        notificationEngine.publish(command);
        state.setLastSentAt(now);
        state.setReminderCount(state.getReminderCount() + 1);
        state.setNextDueAt(now.plus(repeatInterval));
        reminderStateRepository.save(state);
        return true;
    }

    @Transactional
    public void stopReminder(NotificationEventCode key, UUID businessEntityId) {
        UUID tenantId = TenantContext.requireTenantId();
        reminderStateRepository.findByTenantIdAndNotificationKeyAndBusinessEntityId(tenantId, key.name(), businessEntityId)
                .ifPresent(state -> {
                    if (!state.isStopped()) {
                        state.setStopped(true);
                        reminderStateRepository.save(state);
                    }
                });
    }
}
