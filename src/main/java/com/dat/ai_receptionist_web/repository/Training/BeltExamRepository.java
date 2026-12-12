package com.dat.ai_receptionist_web.repository.Training;

import com.dat.ai_receptionist_web.domain.Training.BeltExam;
import com.dat.ai_receptionist_web.enums.Training.BeltExamResult;
import com.dat.ai_receptionist_web.enums.Training.BeltExamType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BeltExamRepository extends JpaRepository<BeltExam, UUID> {
    @Query("""
        select b
        from BeltExam b
        join fetch b.person person
        where b.year = :year
          and b.quarter = :quarter
          and (:type is null or b.type = :type)
          and b.result <> :pending
          and b.published = false
    """)
    List<BeltExam> findPublishable(
            @Param("year") Integer year,
            @Param("quarter") Integer quarter,
            @Param("type") BeltExamType type,
            @Param("pending") BeltExamResult pending
    );

    @Query("""
        select b
        from BeltExam b
        join fetch b.person person
        where b.tenantId = :tenantId
          and b.examDate in :examDates
          and b.result = :pending
    """)
    List<BeltExam> findUpcomingPendingByExamDates(
            @Param("tenantId") UUID tenantId,
            @Param("examDates") List<LocalDate> examDates,
            @Param("pending") BeltExamResult pending
    );
    @Query(value = """
        select b
        from BeltExam b
        left join fetch b.person person
    """,
            countQuery = """
        select count(b)
        from BeltExam b
    """)
    Page<BeltExam> findAllDetailed(Pageable pageable);

    @Query("""
        select b
        from BeltExam b
        left join fetch b.person person
        left join fetch person.position
        left join fetch b.createdByUser
        where b.beltExamId = :id
    """)
    Optional<BeltExam> findDetailedById(@Param("id") UUID id);
}
