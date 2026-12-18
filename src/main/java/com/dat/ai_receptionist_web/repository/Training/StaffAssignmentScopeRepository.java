package com.dat.ai_receptionist_web.repository.Training;

import com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Truy vấn "nhân sự này được phân công vào lịch/buổi nào" dùng chung (Manual Announcement là consumer đầu tiên).
 * Chỉ trả id/scalar; tenant isolation do RLS bảo đảm. KHÔNG thay thế các truy vấn phân công của attendance/class-session.
 */
@Repository
public class StaffAssignmentScopeRepository {
    /** Enrollment còn hiệu lực hôm nay (alias {@code e} = StudentEnrollment, tham số {@code :today}). */
    public static final String VALID_ENROLLMENT_TODAY = """
            e.status in (com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus.ACTIVE,
                         com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus.PENDING_START)
            and (e.endDate is null or e.endDate >= :today)""";

    @PersistenceContext
    private EntityManager em;

    /**
     * CourseSchedule mà nhân sự được phân công (trạng thái trong {@code statuses}) tại ngày {@code date}.
     *
     * @param ignoreEndDate true ⇒ bỏ ràng buộc endDate (dùng cho ngữ cảnh lịch sử: từng được phân công, đã kết thúc).
     */
    public Set<UUID> assignedCourseScheduleIds(UUID staffPersonId, LocalDate date,
                                                Collection<CourseStaffAssignmentStatus> statuses, boolean ignoreEndDate) {
        String endClause = ignoreEndDate ? "" : " and (a.endDate is null or a.endDate >= :date)";
        return new LinkedHashSet<>(em.createQuery("""
                select distinct a.courseSchedule.courseScheduleId from CourseStaffAssignment a
                where a.staffPerson.personId = :staff and a.assignmentStatus in :statuses
                  and a.startDate <= :date""" + endClause, UUID.class)
                .setParameter("staff", staffPersonId).setParameter("statuses", statuses)
                .setParameter("date", date).getResultList());
    }

    /**
     * Trong số {@code sessionIds}, những buổi học mà nhân sự được phân công vào lịch của buổi đó TẠI NGÀY CỦA BUỔI.
     * Một query cho cả batch (không N+1).
     */
    public Set<UUID> assignedSessionIds(UUID staffPersonId, Collection<UUID> sessionIds,
                                         Collection<CourseStaffAssignmentStatus> statuses) {
        if (sessionIds.isEmpty()) return Set.of();
        return new LinkedHashSet<>(em.createQuery("""
                select distinct s.classSessionId from ClassSession s, CourseStaffAssignment a
                where s.classSessionId in :ids and a.courseSchedule = s.courseSchedule
                  and a.staffPerson.personId = :staff and a.assignmentStatus in :statuses
                  and a.startDate <= s.sessionDate and (a.endDate is null or a.endDate >= s.sessionDate)""", UUID.class)
                .setParameter("ids", sessionIds).setParameter("staff", staffPersonId)
                .setParameter("statuses", statuses).getResultList());
    }

    /** Person id học viên đang đăng ký lịch cố định thuộc một trong các courseSchedule cho trước. */
    public Set<UUID> studentPersonIdsInSchedules(Collection<UUID> courseScheduleIds, Collection<UUID> candidatePersonIds,
                                                  LocalDate today) {
        if (courseScheduleIds.isEmpty() || candidatePersonIds.isEmpty()) return Set.of();
        return new LinkedHashSet<>(em.createQuery("""
                select distinct e.studentPerson.personId from StudentEnrollmentSchedule ses join ses.studentEnrollment e
                where ses.courseSchedule.courseScheduleId in :cs and e.studentPerson.personId in :persons
                  and ses.status = com.dat.ai_receptionist_web.enums.Training.EnrollmentScheduleStatus.ACTIVE
                  and (ses.effectiveTo is null or ses.effectiveTo >= :today) and\s""" + VALID_ENROLLMENT_TODAY, UUID.class)
                .setParameter("cs", courseScheduleIds).setParameter("persons", candidatePersonIds)
                .setParameter("today", today).getResultList());
    }
}
