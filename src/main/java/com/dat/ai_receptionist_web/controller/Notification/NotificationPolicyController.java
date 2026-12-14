package com.dat.ai_receptionist_web.controller.Notification;

import com.dat.ai_receptionist_web.enums.Training.NotificationPreferenceGroup;
import com.dat.ai_receptionist_web.service.Notification.NotificationPolicyService;
import com.dat.ai_receptionist_web.service.Notification.NotificationPolicyService.EffectiveTenantPolicyView;
import com.dat.ai_receptionist_web.service.Notification.NotificationPolicyService.EffectiveUserPreferenceView;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationPolicyController {
    private final NotificationPolicyService policyService;

    @GetMapping("/policies")
    @PreAuthorize("hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).NOTIFICATION_READ.getCode())")
    public List<EffectiveTenantPolicyView> listTenantPolicies() {
        return policyService.listEffectiveTenantPolicies();
    }

    @PutMapping("/policies/{notificationKey}")
    @PreAuthorize("hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).NOTIFICATION_UPDATE.getCode())")
    public EffectiveTenantPolicyView updateTenantPolicy(
            @PathVariable String notificationKey,
            @RequestBody UpdateTenantPolicyRequest request) {
        return policyService.upsertTenantPolicy(notificationKey, request.enabled(), request.paramsJson());
    }

    @DeleteMapping("/policies/{notificationKey}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).NOTIFICATION_UPDATE.getCode())")
    public void resetTenantPolicy(@PathVariable String notificationKey) {
        policyService.resetTenantPolicy(notificationKey);
    }

    @GetMapping("/preferences/mine")
    @PreAuthorize("isAuthenticated()")
    public List<EffectiveUserPreferenceView> listMyPreferences() {
        return policyService.listMyPreferences();
    }

    @PutMapping("/preferences/mine/{group}")
    @PreAuthorize("isAuthenticated()")
    public EffectiveUserPreferenceView updateMyPreference(
            @PathVariable NotificationPreferenceGroup group,
            @RequestBody UpdateUserPreferenceRequest request) {
        return policyService.updateMyPreference(group, request.enabled(), request.pushEnabled());
    }

    public record UpdateTenantPolicyRequest(boolean enabled, String paramsJson) {
    }

    public record UpdateUserPreferenceRequest(boolean enabled, boolean pushEnabled) {
    }
}
