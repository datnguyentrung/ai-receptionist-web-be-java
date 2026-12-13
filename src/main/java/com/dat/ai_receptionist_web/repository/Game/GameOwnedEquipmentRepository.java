package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.GameOwnedEquipment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GameOwnedEquipmentRepository extends JpaRepository<GameOwnedEquipment, UUID> {
    List<GameOwnedEquipment> findByTenantIdAndStudentId(UUID tenantId, UUID studentId);
    Optional<GameOwnedEquipment> findByTenantIdAndStudentIdAndEquipmentId(UUID tenantId, UUID studentId, String equipmentId);
    List<GameOwnedEquipment> findByTenantIdAndStudentIdAndEquippedSlotIsNotNull(UUID tenantId, UUID studentId);
}
