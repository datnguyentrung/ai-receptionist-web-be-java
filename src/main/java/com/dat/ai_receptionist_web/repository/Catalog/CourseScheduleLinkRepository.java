package com.dat.ai_receptionist_web.repository.Catalog;

import com.dat.ai_receptionist_web.domain.Catalog.CourseScheduleLink;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CourseScheduleLinkRepository extends JpaRepository<CourseScheduleLink, UUID> {
    @Query("""
        select l from CourseScheduleLink l
        join fetch l.course
        join fetch l.courseSchedule cs
        join fetch cs.course
        join fetch cs.branch
        where l.course.courseId = :courseId
        order by cs.weekday, cs.startTime, l.courseScheduleLinkId
    """)
    List<CourseScheduleLink> findDetailedByCourseId(@Param("courseId") UUID courseId);

    @Query("""
        select l from CourseScheduleLink l
        join fetch l.course
        join fetch l.courseSchedule cs
        join fetch cs.course
        join fetch cs.branch
        where l.course.courseId = :courseId
          and l.courseScheduleLinkId = :linkId
    """)
    Optional<CourseScheduleLink> findDetailedByCourseIdAndId(
            @Param("courseId") UUID courseId,
            @Param("linkId") UUID linkId);

    @Query("""
        select l from CourseScheduleLink l
        join fetch l.course
        join fetch l.courseSchedule cs
        join fetch cs.course
        join fetch cs.branch
        where l.course.courseId = :courseId
          and l.courseSchedule.courseScheduleId = :scheduleId
          and l.status = com.dat.ai_receptionist_web.enums.Core.ScheduleStatus.ACTIVE
    """)
    Optional<CourseScheduleLink> findActiveByCourseIdAndScheduleId(
            @Param("courseId") UUID courseId,
            @Param("scheduleId") UUID scheduleId);

    @Query("""
        select l from CourseScheduleLink l
        join fetch l.course
        join fetch l.courseSchedule cs
        join fetch cs.course
        join fetch cs.branch
        where l.course.courseId = :courseId
          and l.courseSchedule.courseScheduleId in :scheduleIds
          and l.status = com.dat.ai_receptionist_web.enums.Core.ScheduleStatus.ACTIVE
    """)
    List<CourseScheduleLink> findActiveByCourseIdAndScheduleIds(
            @Param("courseId") UUID courseId,
            @Param("scheduleIds") Collection<UUID> scheduleIds);

    @Query("""
        select l from CourseScheduleLink l
        join fetch l.course c
        join fetch l.courseSchedule cs
        join fetch cs.course sc
        join fetch cs.branch
        where c.courseId = :courseId
          and l.status = :status
          and cs.status = :status
          and cs.startDate <= :endDate and (cs.endDate is null or cs.endDate >= :startDate)
          and (l.startDate is null or l.startDate <= :endDate)
          and (l.endDate is null or l.endDate >= :startDate)
        order by sc.name, cs.weekday, cs.startTime
    """)
    List<CourseScheduleLink> findActiveOverlappingByCourseId(
            @Param("courseId") UUID courseId,
            @Param("status") ScheduleStatus status,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate);

    boolean existsByCourseSchedule_CourseScheduleId(UUID courseScheduleId);

    boolean existsByCourse_CourseIdAndCourseSchedule_CourseScheduleId(UUID courseId, UUID courseScheduleId);

    @Query("""
        select l.courseSchedule.courseScheduleId from CourseScheduleLink l
        where l.course.courseId = :courseId
          and l.courseSchedule.courseScheduleId in :scheduleIds
    """)
    List<UUID> findLinkedScheduleIdsByCourseIdAndScheduleIds(
            @Param("courseId") UUID courseId,
            @Param("scheduleIds") Collection<UUID> scheduleIds);

    @Query("""
        select l from CourseScheduleLink l
        where l.course.courseId = :courseId
          and l.courseScheduleLinkId in :linkIds
    """)
    List<CourseScheduleLink> findAllByCourseIdAndIds(
            @Param("courseId") UUID courseId,
            @Param("linkIds") Collection<UUID> linkIds);
}
