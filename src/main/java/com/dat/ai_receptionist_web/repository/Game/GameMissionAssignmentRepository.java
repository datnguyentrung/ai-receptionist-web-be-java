package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GameMissionAssignmentRepository extends JpaRepository<GameMissionAssignment, UUID> {
    List<GameMissionAssignment> findByTenantIdAndStudentIdAndLocalDate(UUID tenantId, UUID studentId, LocalDate localDate);
    Optional<GameMissionAssignment> findByTenantIdAndStudentIdAndLocalDateAndMissionGroup(UUID tenantId, UUID studentId, LocalDate localDate, String missionGroup);
}
