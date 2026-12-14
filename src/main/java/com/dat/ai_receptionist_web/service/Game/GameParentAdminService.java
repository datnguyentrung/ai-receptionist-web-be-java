package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Game.GameGameplayLease;
import com.dat.ai_receptionist_web.domain.Game.GameParentPolicy;
import com.dat.ai_receptionist_web.repository.Game.GameGameplayLeaseRepository;
import com.dat.ai_receptionist_web.repository.Game.GameParentPolicyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class GameParentAdminService {
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final GameParentPolicyRepository policyRepo;
    private final GameGameplayLeaseRepository leaseRepo;

    @Transactional
    public GameParentPolicy getOrCreatePolicy(UUID studentId) {
        UUID tenantId = TenantContext.requireTenantId();
        return policyRepo.findByTenantIdAndStudentId(tenantId, studentId).orElseGet(() -> {
            GameParentPolicy pol = new GameParentPolicy();
            pol.setId(UUID.randomUUID());
            pol.setTenantId(tenantId);
            pol.setStudentId(studentId);
            return policyRepo.save(pol);
        });
    }

    @Transactional
    public GameParentPolicy updatePolicy(UUID studentId, boolean gameEnabled, boolean cameraConsent, int gameplayLimitSec, int screenLimitSec, UUID actorUserId) {
        GameParentPolicy pol = getOrCreatePolicy(studentId);
        pol.setGameEnabled(gameEnabled);
        if (cameraConsent != pol.isCameraConsentGranted()) {
            pol.setCameraConsentGranted(cameraConsent);
            pol.setCameraConsentVersion(pol.getCameraConsentVersion() + 1);
            if (!cameraConsent) pol.setCameraProfile("P0");
        }
        pol.setDailyGameplayLimitSec(Math.max(0, Math.min(1200, gameplayLimitSec)));
        pol.setDailyScreenLimitSec(Math.max(0, Math.min(1800, screenLimitSec)));
        pol.setUpdatedByUserId(actorUserId);
        pol.setUpdatedAt(Instant.now());
        return policyRepo.save(pol);
    }

    @Transactional
    public Map<String, Object> heartbeatLease(UUID studentId, String sessionToken, boolean inBattle, int elapsedSec) {
        UUID tenantId = TenantContext.requireTenantId();
        LocalDate today = LocalDate.now(VN_ZONE);
        GameParentPolicy pol = getOrCreatePolicy(studentId);
        GameGameplayLease lease = leaseRepo.findByTenantIdAndStudentIdAndLocalDate(tenantId, studentId, today).orElseGet(() -> {
            GameGameplayLease l = new GameGameplayLease();
            l.setId(UUID.randomUUID());
            l.setTenantId(tenantId);
            l.setStudentId(studentId);
            l.setLocalDate(today);
            l.setActiveSessionToken(sessionToken);
            return leaseRepo.save(l);
        });
        int cappedDelta = Math.max(0, Math.min(15, elapsedSec));
        lease.setScreenUsedSec(lease.getScreenUsedSec() + cappedDelta);
        if (inBattle) {
            lease.setGameplayUsedSec(lease.getGameplayUsedSec() + cappedDelta);
        }
        lease.setActiveSessionToken(sessionToken);
        lease.setLastHeartbeatAt(Instant.now());
        leaseRepo.save(lease);

        boolean gameplayRemaining = lease.getGameplayUsedSec() < pol.getDailyGameplayLimitSec();
        boolean screenRemaining = lease.getScreenUsedSec() < pol.getDailyScreenLimitSec();
        return Map.of(
                "allowed", pol.isGameEnabled() && gameplayRemaining && screenRemaining,
                "gameplayUsedSec", lease.getGameplayUsedSec(),
                "gameplayLimitSec", pol.getDailyGameplayLimitSec(),
                "screenUsedSec", lease.getScreenUsedSec(),
                "screenLimitSec", pol.getDailyScreenLimitSec()
        );
    }
}
