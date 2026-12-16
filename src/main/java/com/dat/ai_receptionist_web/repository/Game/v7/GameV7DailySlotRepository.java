package com.dat.ai_receptionist_web.repository.Game.v7;

import com.dat.ai_receptionist_web.domain.Game.v7.GameV7DailySlot;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GameV7DailySlotRepository extends JpaRepository<GameV7DailySlot, UUID> {
    List<GameV7DailySlot> findByDailyAssignmentIdOrderBySlotIdAsc(UUID dailyAssignmentId);

    Optional<GameV7DailySlot> findByDailyAssignmentIdAndSlotId(UUID dailyAssignmentId, String slotId);

    Optional<GameV7DailySlot> findByTenantIdAndStudentIdAndBusinessDateAndSlotId(
            UUID tenantId, UUID studentId, LocalDate businessDate, String slotId);
}
