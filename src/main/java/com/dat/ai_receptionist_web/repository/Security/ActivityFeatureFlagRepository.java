package com.dat.ai_receptionist_web.repository.Security;

import com.dat.ai_receptionist_web.domain.Security.ActivityFeatureFlag;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ActivityFeatureFlagRepository extends JpaRepository<ActivityFeatureFlag, String> {
}
