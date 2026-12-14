package com.dat.ai_receptionist_web.repository.Game;
import com.dat.ai_receptionist_web.domain.Game.GameGameplayLease;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
public interface GameGameplayLeaseRepository extends JpaRepository<GameGameplayLease, UUID> {
    Optional<GameGameplayLease> findByTenantIdAndStudentIdAndLocalDate(UUID tenantId, UUID studentId, LocalDate localDate);
}
