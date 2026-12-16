package com.dat.ai_receptionist_web.repository.Game.v7;

import com.dat.ai_receptionist_web.domain.Game.v7.GameV7Profile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface GameV7ProfileRepository extends JpaRepository<GameV7Profile, UUID> {
    Optional<GameV7Profile> findByTenantIdAndStudentId(UUID tenantId, UUID studentId);
}
