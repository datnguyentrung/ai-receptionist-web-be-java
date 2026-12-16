package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.domain.Game.GamePlayerStats;
import com.dat.ai_receptionist_web.dto.Game.GameRunDtos.CombatStatsDto;
import com.dat.ai_receptionist_web.dto.Game.GameRunDtos.PhysicalSnapshotDto;
import com.dat.ai_receptionist_web.repository.Game.GamePlayerStatsRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Service
public class GamePhysicalStatAdapter {
    private final GamePlayerStatsRepository playerStatsRepository;

    @Autowired
    public GamePhysicalStatAdapter(GamePlayerStatsRepository playerStatsRepository) {
        this.playerStatsRepository = playerStatsRepository;
    }

    public PhysicalSnapshotDto loadPhysicalSnapshot(UUID tenantId, UUID studentId) {
        if (playerStatsRepository != null) {
            Optional<GamePlayerStats> statsOpt = playerStatsRepository.findByTenantIdAndStudentId(tenantId, studentId);
            if (statsOpt.isPresent()) {
                GamePlayerStats sf = statsOpt.get();
                double strength = effectiveStat(sf.getPStr(), sf.getFStr());
                double endurance = effectiveStat(sf.getPEnd(), sf.getFEnd());
                double speed = effectiveStat(sf.getPSpd(), sf.getFSpd());
                double agility = (effectiveStat(sf.getPRef(), sf.getFRef()) + effectiveStat(sf.getPAcc(), sf.getFAcc())) / 2.0;
                return new PhysicalSnapshotDto(
                        studentId.toString(),
                        Math.max(2, sf.getVersion()),
                        "stat_form",
                        (sf.getUpdatedAt() != null ? sf.getUpdatedAt() : Instant.now()).toString(),
                        clamp(round3(strength), 0, 100),
                        clamp(round3(endurance), 0, 100),
                        clamp(round3(speed), 0, 100),
                        clamp(round3(agility), 0, 100)
                );
            }
        }
        return createDefaultSnapshot(studentId.toString());
    }

    public PhysicalSnapshotDto createDefaultSnapshot(String studentId) {
        return new PhysicalSnapshotDto(
                studentId,
                1,
                "default_baseline",
                Instant.now().toString(),
                50.0,
                50.0,
                50.0,
                50.0
        );
    }

    /**
     * Exact bounded piecewise mapping matching TaekLink-web/src/features/game/v7/catalog/student-stat-adapter.ts.
     */
    public CombatStatsDto mapToCombatStats(PhysicalSnapshotDto snapshot) {
        PhysicalSnapshotDto safe = snapshot != null ? snapshot : createDefaultSnapshot("guest");
        double damageMult = clamp(round3(piecewise(safe.strength(), 0.9, 1.0, 1.3)), 0.9, 1.3);
        int maxHp = (int) Math.round(clamp(piecewise(safe.endurance(), 95.0, 100.0, 125.0), 95.0, 125.0));
        double speedMult = clamp(round3(piecewise(safe.speed(), 0.95, 1.0, 1.15)), 0.95, 1.15);
        double cadenceMult = clamp(round3(piecewise(safe.speed(), 1.05, 1.0, 0.92)), 0.92, 1.05);
        double agilityVal = Double.isFinite(safe.agility()) ? clamp(safe.agility(), 0, 100) : 50.0;
        double climbRecoverMult = clamp(round3(1.0 - (agilityVal / 100.0) * 0.15), 0.85, 1.0);

        return new CombatStatsDto(damageMult, maxHp, speedMult, cadenceMult, climbRecoverMult, safe.version());
    }

    private static double effectiveStat(double p, double f) {
        double safeP = Double.isFinite(p) ? clamp(p, 0, 100) : 0.0;
        double safeF = Double.isFinite(f) ? clamp(f, 50, 100) : 100.0;
        return clamp(safeP * (0.8 + 0.2 * (safeF / 100.0)), 0, 100);
    }

    private static double piecewise(double score, double minVal, double midVal, double maxVal) {
        double s = Double.isFinite(score) ? clamp(score, 0, 100) : 50.0;
        if (s <= 50.0) {
            return minVal + (s / 50.0) * (midVal - minVal);
        }
        return midVal + ((s - 50.0) / 50.0) * (maxVal - midVal);
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    private static double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }
}
