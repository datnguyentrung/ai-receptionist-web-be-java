package com.dat.ai_receptionist_web.repository.Notification;

import com.dat.ai_receptionist_web.enums.Notification.AnnouncementTargetType;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;

/**
 * Read-only truy vấn phục vụ Manual Announcement. Toàn bộ là projection (id/scalar), không load entity graph.
 * Tenant isolation do RLS (app.tenant_id) bảo đảm; các query native vẫn lọc tenant_id rõ ràng.
 */
@Repository
public class AnnouncementQueryRepository {
    private static final String VALID_ENROLLMENT_TODAY = """
            e.status in (com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus.ACTIVE,
                         com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus.PENDING_START)
            and (e.endDate is null or e.endDate >= :today)""";

    @PersistenceContext
    private EntityManager em;

    public record TargetInfo(AnnouncementTargetType type, String id, String displayName, String description,
                             Long branchId, String branchName, UUID courseId, String courseName) {
    }

    public record SessionInfo(UUID sessionId, UUID courseScheduleId, UUID courseId, LocalDate sessionDate,
                              com.dat.ai_receptionist_web.enums.Training.SessionStatus status) {
    }

    public record TargetPage(List<TargetInfo> content, long total) {
    }

    // ---------- Target existence + display (snapshot names come from DB only) ----------

    public Map<String, TargetInfo> findInfo(AnnouncementTargetType type, Collection<String> ids) {
        if (ids.isEmpty()) return Map.of();
        Map<String, TargetInfo> result = new LinkedHashMap<>();
        switch (type) {
            case BRANCH -> {
                Set<Long> keys = new LinkedHashSet<>();
                ids.forEach(id -> keys.add(Long.parseLong(id)));
                for (Object[] r : rows("select b.branchId, b.name, b.address from Branch b where b.branchId in :ids", "ids", keys)) {
                    result.put(String.valueOf(r[0]), new TargetInfo(type, String.valueOf(r[0]), (String) r[1], (String) r[2],
                            (Long) r[0], (String) r[1], null, null));
                }
            }
            case COURSE -> {
                for (Object[] r : rows("select c.courseId, c.name from Course c where c.courseId in :ids", "ids", uuids(ids))) {
                    result.put(r[0].toString(), new TargetInfo(type, r[0].toString(), (String) r[1], null,
                            null, null, (UUID) r[0], (String) r[1]));
                }
            }
            case COURSE_SCHEDULE -> {
                for (Object[] r : rows("""
                        select cs.courseScheduleId, cs.course.name, cs.course.courseId, cs.classSchedule.weekday,
                               cs.classSchedule.startTime, cs.classSchedule.endTime,
                               cs.classSchedule.branch.branchId, cs.classSchedule.branch.name
                        from CourseSchedule cs where cs.courseScheduleId in :ids""", "ids", uuids(ids))) {
                    result.put(r[0].toString(), new TargetInfo(type, r[0].toString(), (String) r[1],
                            slot(r[3], r[4], r[5]), (Long) r[6], (String) r[7], (UUID) r[2], (String) r[1]));
                }
            }
            case CLASS_SCHEDULE -> {
                for (Object[] r : rows("""
                        select s.scheduleId, s.weekday, s.startTime, s.endTime, s.branch.branchId, s.branch.name
                        from ClassSchedule s where s.scheduleId in :ids""", "ids", uuids(ids))) {
                    result.put(r[0].toString(), new TargetInfo(type, r[0].toString(), r[5] + " - " + slot(r[1], r[2], r[3]),
                            slot(r[1], r[2], r[3]), (Long) r[4], (String) r[5], null, null));
                }
            }
            case CLASS_SESSION -> {
                for (Object[] r : rows("""
                        select s.classSessionId, s.course.name, s.course.courseId, s.sessionDate, s.startTime, s.endTime,
                               s.courseSchedule.classSchedule.branch.branchId, s.courseSchedule.classSchedule.branch.name
                        from ClassSession s where s.classSessionId in :ids""", "ids", uuids(ids))) {
                    result.put(r[0].toString(), new TargetInfo(type, r[0].toString(),
                            r[1] + " - " + r[3], r[4] + "-" + r[5], (Long) r[6], (String) r[7], (UUID) r[2], (String) r[1]));
                }
            }
            case TRAINING_PLAN -> {
                for (Object[] r : rows("""
                        select p.trainingPlanId, p.course.name, p.course.courseId, p.durationMonths, p.requiredSessionsPerWeek
                        from TrainingPlan p where p.trainingPlanId in :ids""", "ids", uuids(ids))) {
                    result.put(r[0].toString(), new TargetInfo(type, r[0].toString(),
                            r[1] + " - " + r[3] + " tháng", r[4] + " buổi/tuần", null, null, (UUID) r[2], (String) r[1]));
                }
            }
            case PERSON -> {
                for (Object[] r : rows("select p.personId, p.fullName from Person p where p.personId in :ids", "ids", uuids(ids))) {
                    result.put(r[0].toString(), new TargetInfo(type, r[0].toString(), (String) r[1], null, null, null, null, null));
                }
            }
            case USER -> {
                for (Object[] r : rows("""
                        select u.userId, coalesce(
                            (select min(up.person.fullName) from UserPerson up
                              where up.user = u and up.relationshipType = com.dat.ai_receptionist_web.enums.Security.RelationshipType.OWNER
                                and up.active = true), u.phoneNumber)
                        from User u where u.userId in :ids
                          and exists (select 1 from TenantMembership tm where tm.user = u
                                      and tm.status = com.dat.ai_receptionist_web.enums.Core.TenantMembershipStatus.ACTIVE)""", "ids", uuids(ids))) {
                    result.put(r[0].toString(), new TargetInfo(type, r[0].toString(), (String) r[1], null, null, null, null, null));
                }
            }
            case ROLE -> {
                for (Object[] r : rows("select r.code, r.name from Role r where r.code in :ids", "ids", ids)) {
                    result.put((String) r[0], new TargetInfo(type, (String) r[0], (String) r[1], null, null, null, null, null));
                }
            }
            case TENANT -> {
                // TENANT được dựng ở service từ access context, không truy vấn ở đây.
            }
        }
        return result;
    }

    // ---------- Paged target listing for /targets ----------

    /**
     * @param restrictToCourseScheduleIds null = toàn tenant; non-null = chỉ trong các lịch được phân công.
     */
    public TargetPage listTargets(AnnouncementTargetType type, String keyword, Long branchId, UUID courseId,
                                  UUID courseScheduleId, LocalDate from, LocalDate to,
                                  Set<UUID> restrictToCourseScheduleIds, LocalDate today, int page, int size) {
        String kw = keyword == null || keyword.isBlank() ? null : "%" + keyword.trim().toLowerCase(Locale.ROOT) + "%";
        boolean restricted = restrictToCourseScheduleIds != null;
        if (restricted && restrictToCourseScheduleIds.isEmpty()) return new TargetPage(List.of(), 0);
        Map<String, Object> params = new HashMap<>();
        StringBuilder where = new StringBuilder(" where 1=1");
        String idExpr;
        String entity;
        String order;
        if (kw != null) params.put("kw", kw);
        switch (type) {
            case BRANCH -> {
                entity = "Branch x"; idExpr = "cast(x.branchId as string)"; order = "x.name";
                if (kw != null) where.append(" and lower(x.name) like :kw");
            }
            case COURSE -> {
                entity = "Course x"; idExpr = "cast(x.courseId as string)"; order = "x.name";
                if (kw != null) where.append(" and lower(x.name) like :kw");
            }
            case COURSE_SCHEDULE -> {
                entity = "CourseSchedule x"; idExpr = "cast(x.courseScheduleId as string)";
                order = "x.course.name, x.classSchedule.weekday, x.classSchedule.startTime";
                where.append(" and x.status = com.dat.ai_receptionist_web.enums.Core.ScheduleStatus.ACTIVE");
                if (kw != null) where.append(" and lower(x.course.name) like :kw");
                if (branchId != null) { where.append(" and x.classSchedule.branch.branchId = :branchId"); params.put("branchId", branchId); }
                if (courseId != null) { where.append(" and x.course.courseId = :courseId"); params.put("courseId", courseId); }
                if (restricted) { where.append(" and x.courseScheduleId in :restrict"); params.put("restrict", restrictToCourseScheduleIds); }
            }
            case CLASS_SCHEDULE -> {
                entity = "ClassSchedule x"; idExpr = "cast(x.scheduleId as string)";
                order = "x.branch.name, x.weekday, x.startTime";
                if (kw != null) where.append(" and lower(x.branch.name) like :kw");
                if (branchId != null) { where.append(" and x.branch.branchId = :branchId"); params.put("branchId", branchId); }
            }
            case CLASS_SESSION -> {
                entity = "ClassSession x"; idExpr = "cast(x.classSessionId as string)"; order = "x.sessionDate desc, x.startTime";
                where.append(" and x.sessionDate >= :from and x.sessionDate <= :to");
                params.put("from", from == null ? today.minusDays(7) : from);
                params.put("to", to == null ? today.plusDays(30) : to);
                if (kw != null) where.append(" and lower(x.course.name) like :kw");
                if (branchId != null) { where.append(" and x.courseSchedule.classSchedule.branch.branchId = :branchId"); params.put("branchId", branchId); }
                if (courseId != null) { where.append(" and x.course.courseId = :courseId"); params.put("courseId", courseId); }
                if (courseScheduleId != null) { where.append(" and x.courseSchedule.courseScheduleId = :csId"); params.put("csId", courseScheduleId); }
                if (restricted) { where.append(" and x.courseSchedule.courseScheduleId in :restrict"); params.put("restrict", restrictToCourseScheduleIds); }
            }
            case TRAINING_PLAN -> {
                entity = "TrainingPlan x"; idExpr = "cast(x.trainingPlanId as string)"; order = "x.course.name, x.durationMonths";
                where.append(" and x.status = com.dat.ai_receptionist_web.enums.Catalog.TrainingPlanStatus.ACTIVE");
                if (kw != null) where.append(" and lower(x.course.name) like :kw");
                if (courseId != null) { where.append(" and x.course.courseId = :courseId"); params.put("courseId", courseId); }
            }
            case PERSON -> {
                // Không liệt kê toàn bộ người: cần keyword (phạm vi rộng) hoặc giới hạn theo lớp được phân công.
                if (!restricted && kw == null) return new TargetPage(List.of(), 0);
                entity = "Person x"; idExpr = "cast(x.personId as string)"; order = "x.fullName";
                if (kw != null) where.append(" and lower(x.fullName) like :kw");
                if (restricted) {
                    where.append(" " + """
                             and exists (select 1 from StudentEnrollmentSchedule ses join ses.studentEnrollment e
                              where e.studentPerson = x and ses.courseSchedule.courseScheduleId in :restrict
                                and ses.status = com.dat.ai_receptionist_web.enums.Training.EnrollmentScheduleStatus.ACTIVE
                                and (ses.effectiveTo is null or ses.effectiveTo >= :today) and\s""" + VALID_ENROLLMENT_TODAY + ")");
                    params.put("restrict", restrictToCourseScheduleIds);
                    params.put("today", today);
                }
            }
            case ROLE -> {
                if (restricted) return new TargetPage(List.of(), 0);
                entity = "Role x"; idExpr = "x.code"; order = "x.name";
                if (kw != null) where.append(" and lower(x.name) like :kw");
            }
            case USER -> {
                if (restricted || kw == null) return new TargetPage(List.of(), 0);
                entity = "User x"; idExpr = "cast(x.userId as string)"; order = "x.createdAt";
                where.append(" and exists (select 1 from TenantMembership tm where tm.user = x and tm.status = com.dat.ai_receptionist_web.enums.Core.TenantMembershipStatus.ACTIVE)");
                where.append(" and exists (select 1 from UserPerson up where up.user = x and lower(up.person.fullName) like :kw)");
            }
            default -> {
                return new TargetPage(List.of(), 0);
            }
        }
        Query idQuery = em.createQuery("select " + idExpr + " from " + entity + where + " order by " + order, String.class);
        Query countQuery = em.createQuery("select count(x) from " + entity + where, Long.class);
        params.forEach((k, v) -> {
            idQuery.setParameter(k, v);
            countQuery.setParameter(k, v);
        });
        idQuery.setFirstResult(page * size).setMaxResults(size);
        @SuppressWarnings("unchecked") List<String> ids = idQuery.getResultList();
        long total = (Long) countQuery.getSingleResult();
        Map<String, TargetInfo> info = findInfo(type, ids);
        return new TargetPage(ids.stream().map(info::get).filter(Objects::nonNull).toList(), total);
    }

    // ---------- Students (person ids) ----------

    /** Học viên có enrollment hợp lệ thuộc target (BRANCH/COURSE/COURSE_SCHEDULE/CLASS_SCHEDULE/TRAINING_PLAN/TENANT). */
    public Set<UUID> studentPersonIds(AnnouncementTargetType type, String id, LocalDate today) {
        String scheduleBase = """
                select distinct e.studentPerson.personId from StudentEnrollmentSchedule ses join ses.studentEnrollment e
                where ses.status = com.dat.ai_receptionist_web.enums.Training.EnrollmentScheduleStatus.ACTIVE
                  and (ses.effectiveTo is null or ses.effectiveTo >= :today) and\s""" + VALID_ENROLLMENT_TODAY;
        String enrollmentBase = "select distinct e.studentPerson.personId from StudentEnrollment e where " + VALID_ENROLLMENT_TODAY;
        return switch (type) {
            case TENANT -> ids(em.createQuery(enrollmentBase, UUID.class).setParameter("today", today));
            case BRANCH -> ids(em.createQuery(scheduleBase + " and ses.courseSchedule.classSchedule.branch.branchId = :id", UUID.class)
                    .setParameter("today", today).setParameter("id", Long.parseLong(id)));
            case COURSE -> ids(em.createQuery(enrollmentBase + " and e.coursePurchase.trainingPlan.course.courseId = :id", UUID.class)
                    .setParameter("today", today).setParameter("id", UUID.fromString(id)));
            case COURSE_SCHEDULE -> ids(em.createQuery(scheduleBase + " and ses.courseSchedule.courseScheduleId = :id", UUID.class)
                    .setParameter("today", today).setParameter("id", UUID.fromString(id)));
            case CLASS_SCHEDULE -> ids(em.createQuery(scheduleBase + " and ses.courseSchedule.classSchedule.scheduleId = :id", UUID.class)
                    .setParameter("today", today).setParameter("id", UUID.fromString(id)));
            case TRAINING_PLAN -> ids(em.createQuery(enrollmentBase + " and e.coursePurchase.trainingPlan.trainingPlanId = :id", UUID.class)
                    .setParameter("today", today).setParameter("id", UUID.fromString(id)));
            default -> throw new IllegalArgumentException("Unsupported student target " + type);
        };
    }

    public Optional<SessionInfo> findSession(UUID sessionId) {
        List<Object[]> rows = rows("""
                select s.classSessionId, s.courseSchedule.courseScheduleId, s.course.courseId, s.sessionDate, s.status
                from ClassSession s where s.classSessionId = :id""", "id", sessionId);
        return rows.stream().findFirst().map(r -> new SessionInfo((UUID) r[0], (UUID) r[1], (UUID) r[2], (LocalDate) r[3],
                (com.dat.ai_receptionist_web.enums.Training.SessionStatus) r[4]));
    }

    /**
     * Học viên của một buổi học. Buổi chưa hoàn thành: học viên đăng ký lịch cố định tại ngày đó (kể cả booking chưa
     * materialize) trừ booking CANCELLED, cộng booking RESERVED/SETTLED (học bù, bổ sung). Buổi COMPLETED: chỉ booking
     * RESERVED/SETTLED. Không tạo booking mới.
     */
    public Set<UUID> sessionStudentPersonIds(SessionInfo session) {
        Set<UUID> result = new LinkedHashSet<>(ids(em.createQuery("""
                select distinct b.enrollment.studentPerson.personId from StudentSessionBooking b
                where b.classSession.classSessionId = :id
                  and b.status in (com.dat.ai_receptionist_web.enums.Training.BookingStatus.RESERVED,
                                   com.dat.ai_receptionist_web.enums.Training.BookingStatus.SETTLED)""", UUID.class)
                .setParameter("id", session.sessionId())));
        if (session.status() == com.dat.ai_receptionist_web.enums.Training.SessionStatus.COMPLETED) {
            return result;
        }
        result.addAll(ids(em.createQuery("""
                select distinct e.studentPerson.personId from StudentEnrollmentSchedule ses join ses.studentEnrollment e
                where ses.courseSchedule.courseScheduleId = :csId
                  and ses.status = com.dat.ai_receptionist_web.enums.Training.EnrollmentScheduleStatus.ACTIVE
                  and ses.effectiveFrom <= :date and (ses.effectiveTo is null or ses.effectiveTo >= :date)
                  and e.status <> com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus.CANCELLED
                  and e.startDate <= :date and (e.endDate is null or e.endDate >= :date)
                  and not exists (select 1 from StudentSessionBooking cb
                                  where cb.enrollment = e and cb.classSession.classSessionId = :id
                                    and cb.status = com.dat.ai_receptionist_web.enums.Training.BookingStatus.CANCELLED)""",
                UUID.class)
                .setParameter("csId", session.courseScheduleId()).setParameter("date", session.sessionDate())
                .setParameter("id", session.sessionId())));
        return result;
    }

    // ---------- Staff ----------

    /** Person id nhân sự có phân công ACTIVE (trong cửa sổ ngày) liên quan target. */
    public Set<UUID> staffPersonIds(AnnouncementTargetType type, String id, LocalDate date) {
        String base = """
                select distinct a.staffPerson.personId from CourseStaffAssignment a
                where a.assignmentStatus = com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE
                  and a.startDate <= :date and (a.endDate is null or a.endDate >= :date)""";
        return switch (type) {
            case BRANCH -> ids(em.createQuery(base + " and a.courseSchedule.classSchedule.branch.branchId = :id", UUID.class)
                    .setParameter("date", date).setParameter("id", Long.parseLong(id)));
            case COURSE -> ids(em.createQuery(base + " and a.courseSchedule.course.courseId = :id", UUID.class)
                    .setParameter("date", date).setParameter("id", UUID.fromString(id)));
            case TRAINING_PLAN -> ids(em.createQuery(base + " and a.courseSchedule.course.courseId = "
                            + "(select p.course.courseId from TrainingPlan p where p.trainingPlanId = :id)", UUID.class)
                    .setParameter("date", date).setParameter("id", UUID.fromString(id)));
            case COURSE_SCHEDULE, CLASS_SESSION -> ids(em.createQuery(base + " and a.courseSchedule.courseScheduleId = :id", UUID.class)
                    .setParameter("date", date).setParameter("id", UUID.fromString(id)));
            case CLASS_SCHEDULE -> ids(em.createQuery(base + " and a.courseSchedule.classSchedule.scheduleId = :id", UUID.class)
                    .setParameter("date", date).setParameter("id", UUID.fromString(id)));
            default -> Set.of();
        };
    }

    /** User ids có ít nhất một role khác GUARDIAN trong tenant (nhân sự toàn trung tâm). */
    public Set<UUID> nonGuardianRoleUserIds(UUID tenantId) {
        @SuppressWarnings("unchecked")
        List<UUID> rows = em.createNativeQuery("""
                select distinct ur.user_id from security.user_role ur
                where ur.tenant_id = :tenantId and ur.role_id <> 'GUARDIAN'""", UUID.class)
                .setParameter("tenantId", tenantId).getResultList();
        return new LinkedHashSet<>(rows);
    }

    // ---------- Authorization facts ----------

    /** CourseSchedule mà nhân sự đang được phân công ACTIVE tại ngày {@code date}. */
    public Set<UUID> assignedCourseScheduleIds(UUID staffPersonId, LocalDate date) {
        return ids(em.createQuery("""
                select distinct a.courseSchedule.courseScheduleId from CourseStaffAssignment a
                where a.staffPerson.personId = :staff
                  and a.assignmentStatus = com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE
                  and a.startDate <= :date and (a.endDate is null or a.endDate >= :date)""", UUID.class)
                .setParameter("staff", staffPersonId).setParameter("date", date));
    }

    public boolean hasActiveAssignment(UUID staffPersonId, UUID courseScheduleId, LocalDate date) {
        Long count = em.createQuery("""
                select count(a) from CourseStaffAssignment a
                where a.staffPerson.personId = :staff and a.courseSchedule.courseScheduleId = :cs
                  and a.assignmentStatus = com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE
                  and a.startDate <= :date and (a.endDate is null or a.endDate >= :date)""", Long.class)
                .setParameter("staff", staffPersonId).setParameter("cs", courseScheduleId).setParameter("date", date)
                .getSingleResult();
        return count > 0;
    }

    /** Person id học viên đang đăng ký lịch cố định thuộc một trong các courseSchedule cho trước. */
    public Set<UUID> studentPersonIdsInSchedules(Collection<UUID> courseScheduleIds, Collection<UUID> candidatePersonIds,
                                                  LocalDate today) {
        if (courseScheduleIds.isEmpty() || candidatePersonIds.isEmpty()) return Set.of();
        return ids(em.createQuery("""
                select distinct e.studentPerson.personId from StudentEnrollmentSchedule ses join ses.studentEnrollment e
                where ses.courseSchedule.courseScheduleId in :cs and e.studentPerson.personId in :persons
                  and ses.status = com.dat.ai_receptionist_web.enums.Training.EnrollmentScheduleStatus.ACTIVE
                  and (ses.effectiveTo is null or ses.effectiveTo >= :today) and\s""" + VALID_ENROLLMENT_TODAY, UUID.class)
                .setParameter("cs", courseScheduleIds).setParameter("persons", candidatePersonIds)
                .setParameter("today", today));
    }

    // ---------- helpers ----------

    private List<Object[]> rows(String jpql, String param, Object value) {
        Query q = em.createQuery(jpql);
        q.setParameter(param, value);
        @SuppressWarnings("unchecked") List<Object[]> list = q.getResultList();
        return list;
    }

    private Set<UUID> ids(jakarta.persistence.TypedQuery<UUID> query) {
        return new LinkedHashSet<>(query.getResultList());
    }

    private Set<UUID> uuids(Collection<String> ids) {
        Set<UUID> set = new LinkedHashSet<>();
        ids.forEach(id -> set.add(UUID.fromString(id)));
        return set;
    }


    private String slot(Object weekday, Object start, Object end) {
        return weekday + " " + (start instanceof LocalTime s ? s.toString().substring(0, 5) : start)
                + "-" + (end instanceof LocalTime t ? t.toString().substring(0, 5) : end);
    }
}
