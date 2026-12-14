package com.dat.ai_receptionist_web.repository.Game;
import com.dat.ai_receptionist_web.domain.Game.GameAchievementUnlock;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
public interface GameAchievementUnlockRepository extends JpaRepository<GameAchievementUnlock, UUID> {
    List<GameAchievementUnlock> findByTenantIdAndStudentId(UUID tenantId, UUID studentId);
    Optional<GameAchievementUnlock> findByTenantIdAndStudentIdAndAchievementId(UUID tenantId, UUID studentId, String achievementId);
}
