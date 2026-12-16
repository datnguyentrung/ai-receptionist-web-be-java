package com.dat.ai_receptionist_web.repository.Game.v7;

import com.dat.ai_receptionist_web.domain.Game.v7.GameV7MissionEntitlement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GameV7MissionEntitlementRepository extends JpaRepository<GameV7MissionEntitlement, UUID> {
    List<GameV7MissionEntitlement> findByDailyAssignmentIdOrderBySlotIdAscEntitlementIndexAsc(UUID dailyAssignmentId);

    List<GameV7MissionEntitlement> findByDailyAssignmentIdAndSlotIdOrderByEntitlementIndexAsc(
            UUID dailyAssignmentId, String slotId);

    Optional<GameV7MissionEntitlement> findByDailyAssignmentIdAndSlotIdAndEntitlementIndex(
            UUID dailyAssignmentId, String slotId, int entitlementIndex);

    Optional<GameV7MissionEntitlement> findByUnlockProofId(UUID unlockProofId);
}
