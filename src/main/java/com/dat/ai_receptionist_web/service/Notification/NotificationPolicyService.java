package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Notification.TenantNotificationPolicy;
import com.dat.ai_receptionist_web.domain.Notification.UserNotificationPreference;
import com.dat.ai_receptionist_web.enums.Training.NotificationPreferenceGroup;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.GeneralErrorCode;
import com.dat.ai_receptionist_web.repository.Notification.TenantNotificationPolicyRepository;
import com.dat.ai_receptionist_web.repository.Notification.UserNotificationPreferenceRepository;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@RequiredArgsConstructor
@lombok.extern.slf4j.Slf4j
public class NotificationPolicyService {
    private static final Set<String> MANDATORY_KEYS = Set.of(
            NotificationEventCode.NEW_DEVICE_LOGIN.name(),
            NotificationEventCode.PASSWORD_CHANGED.name(),
            NotificationEventCode.USER_ACCESS_CHANGED.name(),
            NotificationEventCode.PERSON_LINKAGE_CHANGED.name(),
            NotificationEventCode.URGENT_ANNOUNCEMENT.name(),
            NotificationEventCode.DEVICE_ALERT.name()
    );

    private final TenantNotificationPolicyRepository tenantPolicyRepository;
    private final UserNotificationPreferenceRepository userPreferenceRepository;
    private final CurrentAccessContextResolver accessContextResolver;
    private final org.springframework.cache.CacheManager cacheManager;

    public Optional<String> findTenantParamsJson(UUID tenantId, String notificationKey) {
        return findPolicy(tenantId, notificationKey).map(TenantNotificationPolicyRepository.PolicySnapshot::paramsJson);
    }

    public boolean isTenantEnabled(UUID tenantId, String notificationKey) {
        if (MANDATORY_KEYS.contains(notificationKey)) {
            return true;
        }
        return findPolicy(tenantId, notificationKey)
                .map(TenantNotificationPolicyRepository.PolicySnapshot::enabled)
                .orElse(true);
    }

    private Optional<TenantNotificationPolicyRepository.PolicySnapshot> findPolicy(UUID tenantId, String key) {
        if (!TenantContext.requireTenantId().equals(tenantId)) throw new IllegalArgumentException("Tenant mismatch");
        return tenantPolicyRepository.findPolicySnapshots(tenantId).stream()
                .filter(policy -> key.equals(policy.notificationKey())).findFirst();
    }

    public List<EffectiveTenantPolicyView> listEffectiveTenantPolicies() {
        UUID tenantId = TenantContext.requireTenantId();
        Map<String, TenantNotificationPolicyRepository.PolicySnapshot> overrides = new HashMap<>();
        tenantPolicyRepository.findPolicySnapshots(tenantId)
                .forEach(p -> overrides.put(p.notificationKey(), p));
        return Arrays.stream(NotificationEventCode.values())
                .map(code -> {
                    TenantNotificationPolicyRepository.PolicySnapshot override = overrides.get(code.name());
                    boolean mandatory = MANDATORY_KEYS.contains(code.name());
                    return new EffectiveTenantPolicyView(
                            code.name(),
                            mandatory,
                            override == null || mandatory ? true : override.enabled(),
                            override != null ? override.paramsJson() : "{}",
                            override != null
                    );
                })
                .toList();
    }

    @Transactional
    public EffectiveTenantPolicyView upsertTenantPolicy(String notificationKey, boolean enabled, String paramsJson) {
        validateEventCode(notificationKey);
        boolean mandatory = MANDATORY_KEYS.contains(notificationKey);
        if (mandatory && !enabled) {
            throw new ApiException(GeneralErrorCode.INVALID_REQUEST_BODY, "Mandatory notification key cannot be disabled");
        }
        UUID tenantId = TenantContext.requireTenantId();
        UUID actorUserId = accessContextResolver.current().userId();
        TenantNotificationPolicy entity = tenantPolicyRepository
                .findByTenantIdAndNotificationKey(tenantId, notificationKey)
                .orElseGet(() -> TenantNotificationPolicy.builder()
                        .notificationKey(notificationKey)
                        .build());
        entity.setEnabled(enabled);
        entity.setParamsJson(paramsJson == null || paramsJson.isBlank() ? "{}" : paramsJson);
        entity.setUpdatedByUserId(actorUserId);
        TenantNotificationPolicy saved = tenantPolicyRepository.save(entity);
        invalidateAfterCommit(tenantId);
        return new EffectiveTenantPolicyView(notificationKey, mandatory, saved.isEnabled(), saved.getParamsJson(), true);
    }

    @Transactional
    public void resetTenantPolicy(String notificationKey) {
        validateEventCode(notificationKey);
        UUID tenantId = TenantContext.requireTenantId();
        tenantPolicyRepository.deleteByTenantIdAndNotificationKey(tenantId, notificationKey);
        invalidateAfterCommit(tenantId);
    }

    private void invalidateAfterCommit(UUID tenantId) {
        TransactionAfterCommitExecutor.afterSuccessfulCommit(() -> {
            try {
                var cache = cacheManager.getCache(TenantNotificationPolicyRepository.CACHE_NAME);
                if (cache != null) cache.evict(tenantId.toString());
            } catch (RuntimeException ex) {
                log.warn("Policy cache eviction failed for tenant {}", tenantId, ex);
            }
        });
    }

    @Transactional(readOnly = true)
    public List<EffectiveUserPreferenceView> listMyPreferences() {
        UUID tenantId = TenantContext.requireTenantId();
        UUID userId = accessContextResolver.current().userId();
        Map<NotificationPreferenceGroup, UserNotificationPreference> saved = new EnumMap<>(NotificationPreferenceGroup.class);
        userPreferenceRepository.findAllByTenantIdAndUserId(tenantId, userId)
                .forEach(p -> saved.put(p.getPreferenceGroup(), p));
        return Arrays.stream(NotificationPreferenceGroup.values())
                .map(group -> {
                    UserNotificationPreference pref = saved.get(group);
                    boolean enabled = pref != null ? pref.isEnabled() : group.isDefaultEnabled();
                    boolean pushEnabled = pref != null ? pref.isPushEnabled() : group.isDefaultEnabled();
                    return new EffectiveUserPreferenceView(
                            group,
                            group.getLabelVi(),
                            group.isMandatory(),
                            group.isMandatory() || enabled,
                            group.isMandatory() || pushEnabled
                    );
                })
                .toList();
    }

    @Transactional
    public EffectiveUserPreferenceView updateMyPreference(
            NotificationPreferenceGroup group, boolean enabled, boolean pushEnabled) {
        if (group.isMandatory() && (!enabled || !pushEnabled)) {
            throw new ApiException(GeneralErrorCode.INVALID_REQUEST_BODY, "Mandatory preference group cannot be disabled");
        }
        UUID tenantId = TenantContext.requireTenantId();
        UUID userId = accessContextResolver.current().userId();
        UserNotificationPreference entity = userPreferenceRepository
                .findByTenantIdAndUserIdAndPreferenceGroup(tenantId, userId, group)
                .orElseGet(() -> UserNotificationPreference.builder()
                        .userId(userId)
                        .preferenceGroup(group)
                        .build());
        entity.setEnabled(enabled);
        entity.setPushEnabled(pushEnabled);
        UserNotificationPreference saved = userPreferenceRepository.save(entity);
        return new EffectiveUserPreferenceView(
                group, group.getLabelVi(), group.isMandatory(), saved.isEnabled(), saved.isPushEnabled());
    }

    private void validateEventCode(String key) {
        try {
            NotificationEventCode.valueOf(key);
        } catch (IllegalArgumentException e) {
            throw new ApiException(GeneralErrorCode.INVALID_REQUEST_BODY, "Unknown notificationKey: " + key);
        }
    }

    public record EffectiveTenantPolicyView(
            String notificationKey, boolean mandatory, boolean enabled, String paramsJson, boolean overridden) {
    }

    public record EffectiveUserPreferenceView(
            NotificationPreferenceGroup group, String labelVi, boolean mandatory, boolean enabled, boolean pushEnabled) {
    }
}
