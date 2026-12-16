package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.GameMissionDay;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GameMissionDayRepository extends JpaRepository<GameMissionDay, UUID> {

    Optional<GameMissionDay> findByTenantIdAndStudentIdAndBusinessDateAndMissionGroup(
            UUID tenantId, UUID studentId, LocalDate businessDate, String missionGroup);

    List<GameMissionDay> findByTenantIdAndStudentIdAndBusinessDate(
            UUID tenantId, UUID studentId, LocalDate businessDate);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM GameMissionDay d WHERE d.id = :id")
    Optional<GameMissionDay> findByIdForUpdate(@Param("id") UUID id);

    @Query("""
            SELECT d FROM GameMissionDay d
            WHERE d.tenantId = :tenantId
              AND d.studentId = :studentId
              AND d.businessDate BETWEEN :startDate AND :endDate
              AND d.restOverrideJson IS NOT NULL
            """)
    List<GameMissionDay> findRestOverridesInRange(
            @Param("tenantId") UUID tenantId,
            @Param("studentId") UUID studentId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate
    );
}
