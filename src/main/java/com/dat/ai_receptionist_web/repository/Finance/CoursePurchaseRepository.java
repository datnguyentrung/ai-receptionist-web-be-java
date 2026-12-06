package com.dat.ai_receptionist_web.repository.Finance;

import com.dat.ai_receptionist_web.domain.Finance.CoursePurchase;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.*;

public interface CoursePurchaseRepository extends JpaRepository<CoursePurchase, UUID> {
    @Query(value = """
            select purchase
            from CoursePurchase purchase
            join fetch purchase.studentPerson
            join fetch purchase.trainingPlan
            join fetch purchase.debitTransaction
            """,
            countQuery = """
            select count(purchase)
            from CoursePurchase purchase
            """)
    Page<CoursePurchase> findAllDetailed(Pageable pageable);

    Optional<CoursePurchase> findByDebitTransaction_WalletTransactionId(UUID transactionId);
    boolean existsByTrainingPlan_TrainingPlanId(UUID trainingPlanId);

    /** One row per course/purchase; multiple enrollment schedules do not duplicate purchases. */
    interface HistoryRow {
        UUID getCourseId();
        String getCourseName();
        UUID getCoursePurchaseId();
        UUID getStudentEnrollmentId();
        UUID getTrainingPlanId();
        com.dat.ai_receptionist_web.enums.Core.ScheduleLevel getTrainingPlanLevel();
        int getDurationMonths();
        UUID getDebitTransactionId();
        java.time.LocalDateTime getPurchasedAt();
        java.time.LocalDate getStartDate();
        java.time.LocalDate getEndDate();
        com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus getEnrollmentStatus();
    }

    @Query("""
        select distinct c.courseId as courseId, c.name as courseName,
            p.coursePurchaseId as coursePurchaseId, e.studentEnrollmentId as studentEnrollmentId,
            tp.trainingPlanId as trainingPlanId, tp.course.level as trainingPlanLevel,
            tp.durationMonths as durationMonths, tx.walletTransactionId as debitTransactionId,
            tx.createdAt as purchasedAt, e.startDate as startDate, e.endDate as endDate,
            e.status as enrollmentStatus
        from StudentEnrollment e
        join e.coursePurchase p
        join p.trainingPlan tp
        join p.debitTransaction tx
        join e.schedules link
        join link.courseSchedule cs
        join cs.course c
        where e.studentPerson.personId = :personId and p.studentPerson.personId = :personId
            and e.tenantId = :tenantId and p.tenantId = :tenantId
            and tp.tenantId = :tenantId and tx.tenantId = :tenantId
            and link.tenantId = :tenantId and cs.tenantId = :tenantId and c.tenantId = :tenantId
        order by c.name, c.courseId, tx.createdAt desc, p.coursePurchaseId
        """)
    List<HistoryRow> findHistoryByPersonId(
        @org.springframework.data.repository.query.Param("personId") UUID personId,
        @org.springframework.data.repository.query.Param("tenantId") UUID tenantId);
}
