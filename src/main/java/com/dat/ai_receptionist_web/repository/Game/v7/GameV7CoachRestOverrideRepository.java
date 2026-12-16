package com.dat.ai_receptionist_web.repository.Game.v7;

import com.dat.ai_receptionist_web.domain.Game.v7.GameV7CoachRestOverride;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GameV7CoachRestOverrideRepository extends JpaRepository<GameV7CoachRestOverride, UUID> {
    List<GameV7CoachRestOverride> findByTenantIdAndStudentIdAndRestDateBetweenOrderByRestDateAsc(
            UUID tenantId, UUID studentId, LocalDate fromDate, LocalDate toDate);

    Optional<GameV7CoachRestOverride> findByTenantIdAndStudentIdAndRestDate(
            UUID tenantId, UUID studentId, LocalDate restDate);
}
