package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.GameInventory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GameInventoryRepository extends JpaRepository<GameInventory, UUID> {
    List<GameInventory> findByTenantIdAndStudentId(UUID tenantId, UUID studentId);

    List<GameInventory> findByTenantIdAndStudentIdAndItemType(UUID tenantId, UUID studentId, String itemType);

    Optional<GameInventory> findByTenantIdAndStudentIdAndItemTypeAndItemCode(
            UUID tenantId,
            UUID studentId,
            String itemType,
            String itemCode
    );

    boolean existsByTenantIdAndStudentIdAndItemType(UUID tenantId, UUID studentId, String itemType);
}
