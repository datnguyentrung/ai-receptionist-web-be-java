package com.dat.ai_receptionist_web.service.Security;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ActivityFeatureAccess {
    private final ActivityFeatureFlagService activityFeatureFlagService;

    public boolean isEnabled(String featureId) {
        return activityFeatureFlagService.isEnabled(featureId);
    }

    public String currentVersion() {
        return activityFeatureFlagService == null ? null : activityFeatureFlagService.currentVersion();
    }
}
