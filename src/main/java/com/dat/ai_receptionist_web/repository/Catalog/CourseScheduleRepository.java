package com.dat.ai_receptionist_web.repository.Catalog;

import com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface CourseScheduleRepository extends JpaRepository<CourseSchedule, UUID> {
    interface TypeChangeUsage {
        boolean getHasEnrollments();
        boolean getHasBookings();
    }

    @Query(value = """
        select exists(select 1 from training.student_enrollment_schedule where course_schedule_id = :id) as "hasEnrollments",
               exists(select 1 from training.student_session_booking b
                      join training.class_session s on s.class_session_id = b.class_session_id
                      left join training.leave_request r on r.leave_request_id = b.leave_request_id
                      left join training.class_session source on source.class_session_id = r.class_session_id
                      where s.course_schedule_id = :id or source.course_schedule_id = :id) as "hasBookings"
        """, nativeQuery = true)
    TypeChangeUsage findTypeChangeUsage(@Param("id") UUID id);
    @Query("""
        select new com.dat.ai_receptionist_web.dto.Catalog.CourseScheduleResponseRow(
            cs.courseScheduleId, cs.course.courseId, cs.startDate, cs.endDate, cs.status, cs.sessionType,
            cs.createdAt, cs.updatedAt, cs.successorScheduleId,
            cs.weekday, cs.startTime, cs.endTime,
            b.branchId, b.name, b.address, b.hotline, b.openedDate, b.branchLocation, b.status, b.createdAt, b.updatedAt,
            a.courseStaffAssignmentId, a.assignmentType, p.personId, p.fullName, p.gender, p.personCode, p.currentBelt, p.status, p.faceImagePath)
        from CourseSchedule cs join cs.branch b
        left join CourseStaffAssignment a on a.courseSchedule = cs
            and a.startDate <= :effectiveDate and (a.endDate is null or a.endDate >= :effectiveDate)
            and a.assignmentStatus in (com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE,
                                      com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED)
        left join a.staffPerson p
        where cs.courseScheduleId = :id
        """)
    List<com.dat.ai_receptionist_web.dto.Catalog.CourseScheduleResponseRow> findMutationResponse(
            @Param("id") UUID id, @Param("effectiveDate") LocalDate effectiveDate);
    @Query("select s.course.courseId from CourseSchedule s where s.courseScheduleId = :id")
    java.util.Optional<UUID> findCourseIdByScheduleId(@Param("id") UUID id);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_READ)
    @Query("select s from CourseSchedule s join fetch s.course join fetch s.branch where s.courseScheduleId in :ids order by s.courseScheduleId")
    List<CourseSchedule> findDetailedForUsage(@Param("ids") java.util.Collection<UUID> ids);
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from CourseSchedule s where s.courseScheduleId = :id")
    java.util.Optional<CourseSchedule> findByIdForUpdate(@Param("id") UUID id);
    long countByCourse_CourseId(UUID courseId);
    boolean existsBySuccessorScheduleId(UUID id);
    @Query("""
        select cs from CourseSchedule cs join fetch cs.branch
        where cs.course.courseId = :courseId order by cs.startDate, cs.courseScheduleId
    """)
    List<CourseSchedule> findDetailedByCourseId(@Param("courseId") UUID courseId);

    @Query(value = """
        select cs from CourseSchedule cs
        join fetch cs.course
        join fetch cs.branch
    """, countQuery = "select count(cs) from CourseSchedule cs")
    Page<CourseSchedule> findAllDetailed(Pageable pageable);

    @Query("""
        select cs from CourseSchedule cs
        join fetch cs.course
        join fetch cs.branch
        where cs.courseScheduleId = :id
    """)
    java.util.Optional<CourseSchedule> findDetailedById(@Param("id") UUID id);

    /**
     * Loads the schedules for a page of courses in one query.  This must be
     * used after the course page has been selected, rather than fetch-joining
     * Course.courseSchedules in the paginated query.
     */
    @Query("""
        select cs from CourseSchedule cs
        join fetch cs.course c
        join fetch cs.branch
        where c.courseId in :courseIds
        order by c.courseId, cs.startDate, cs.courseScheduleId
    """)
    List<CourseSchedule> findDetailedByCourseIds(@Param("courseIds") List<UUID> courseIds);

    @Query("""
        select cs from CourseSchedule cs
        join fetch cs.course
        join fetch cs.branch
        where cs.courseScheduleId in :scheduleIds
    """)
    List<CourseSchedule> findDetailedByIds(@Param("scheduleIds") java.util.Collection<UUID> scheduleIds);

    @Query("""
        select cs from CourseSchedule cs
        join fetch cs.branch
        where cs.course.courseId = :courseId
          and cs.courseScheduleId = :courseScheduleId
    """)
    java.util.Optional<CourseSchedule> findDetailedByCourseIdAndCourseScheduleId(
            @Param("courseId") UUID courseId,
            @Param("courseScheduleId") UUID courseScheduleId);

    @Query("""
        select cs from CourseSchedule cs join fetch cs.course c
        where c.courseId = :courseId and cs.status = :status
          and cs.startDate <= :date and (cs.endDate is null or cs.endDate >= :date)
    """)
    List<CourseSchedule> findEffectiveByCourseIdAndDate(UUID courseId, ScheduleStatus status, LocalDate date);

    @Query("""
        select cs from CourseSchedule cs
        join fetch cs.course c
        join fetch cs.branch
        where c.courseId in :courseIds and cs.status = :status
          and cs.startDate <= :endDate and (cs.endDate is null or cs.endDate >= :startDate)
        order by c.name, cs.weekday, cs.startTime
    """)
    List<CourseSchedule> findActiveOverlappingByCourseIds(
            @Param("courseIds") java.util.Collection<UUID> courseIds,
            @Param("status") ScheduleStatus status,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate);

    @Query("""
        select new com.dat.ai_receptionist_web.dto.Catalog.CourseScheduleDTO$ScheduleByBranch(
            cs.courseScheduleId,
            cs.weekday, cs.startTime, cs.endTime,
            cs.startDate, cs.endDate, cs.status, cs.sessionType)
        from CourseSchedule cs
        where cs.branch.branchId = :branchId
        order by cs.weekday, cs.startTime
    """)
    List<com.dat.ai_receptionist_web.dto.Catalog.CourseScheduleDTO.ScheduleByBranch> findSchedulesByBranchId(
            @Param("branchId") Long branchId);
}
