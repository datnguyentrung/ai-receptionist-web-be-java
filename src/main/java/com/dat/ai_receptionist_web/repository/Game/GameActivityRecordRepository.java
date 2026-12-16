package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.GameActivityRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GameActivityRecordRepository extends JpaRepository<GameActivityRecord, UUID> {

    Optional<GameActivityRecord> findByIdAndTenantIdAndStudentIdAndActivityType(
            UUID id, UUID tenantId, UUID studentId, String activityType);

    Optional<GameActivityRecord> findByTenantIdAndStudentIdAndActivityTypeAndIdempotencyKey(
            UUID tenantId, UUID studentId, String activityType, String idempotencyKey);

    List<GameActivityRecord> findByTenantIdAndStudentIdAndActivityTypeAndStatusIn(
            UUID tenantId, UUID studentId, String activityType, Collection<String> statuses);

    Optional<GameActivityRecord> findByUnlockProofId(UUID unlockProofId);
}
