package com.dat.ai_receptionist_web.repository.Training;

import com.dat.ai_receptionist_web.domain.Training.CourseStaffAssignment;
import com.dat.ai_receptionist_web.enums.Training.AssignmentType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CourseStaffAssignmentRepository extends JpaRepository<CourseStaffAssignment, UUID> {
    @Query("select a.staffPerson.personId from CourseStaffAssignment a where a.courseStaffAssignmentId = :id")
    Optional<UUID> findStaffPersonIdById(@Param("id") UUID id);

    List<CourseStaffAssignment> findByCourseSchedule_CourseScheduleId(UUID id);

    @Query("""
            select a from CourseStaffAssignment a left join fetch a.staffPerson
            where a.courseSchedule.courseScheduleId in :scheduleIds
              and a.assignmentStatus = com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE
            """)
    List<CourseStaffAssignment> findActiveForReminderSchedules(@Param("scheduleIds") Collection<UUID> scheduleIds);
    boolean existsByCourseSchedule_CourseScheduleId(UUID courseScheduleId);

    @Query("""
        select a
        from CourseStaffAssignment a
        join fetch a.staffPerson staffPerson
        left join fetch staffPerson.position
        join fetch a.courseSchedule courseSchedule
        where a.courseStaffAssignmentId = :id
    """)
    Optional<CourseStaffAssignment> findDetailedForAttendanceById(@Param("id") UUID id);

    @Query("""
        select a
        from CourseStaffAssignment a
        join fetch a.staffPerson staffPerson
        join fetch a.courseSchedule courseSchedule
        where courseSchedule.courseScheduleId in :courseScheduleIds
          and a.startDate <= :effectiveDate
          and (a.endDate is null or a.endDate >= :effectiveDate)
          and a.assignmentStatus in (
              com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE,
              com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED
          )
        order by courseSchedule.courseScheduleId, a.assignmentType, staffPerson.fullName, a.courseStaffAssignmentId
    """)
    List<CourseStaffAssignment> findEffectiveByCourseScheduleIdsAndDate(
            @Param("courseScheduleIds") Collection<UUID> courseScheduleIds,
            @Param("effectiveDate") LocalDate effectiveDate
    );

    @Query("""
        select a
        from CourseStaffAssignment a
        join fetch a.staffPerson staffPerson
        left join fetch staffPerson.position
        where a.courseSchedule.course.courseId in :courseIds
          and a.assignmentType in :assignmentTypes
          and a.startDate <= :effectiveDate
          and (a.endDate is null or a.endDate >= :effectiveDate)
          and a.assignmentStatus in (
              com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE,
              com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED
          )
        order by a.courseSchedule.course.courseId, a.assignmentType, a.startDate desc, a.courseStaffAssignmentId
    """)
    List<CourseStaffAssignment> findEffectiveStaffByCourseIdsAndDate(
            @Param("courseIds") Collection<UUID> courseIds,
            @Param("assignmentTypes") Collection<AssignmentType> assignmentTypes,
            @Param("effectiveDate") LocalDate effectiveDate
    );

    @Query("""
        select a
        from CourseStaffAssignment a
        join fetch a.staffPerson staffPerson
        left join fetch staffPerson.position
        join fetch a.courseSchedule courseSchedule
        join fetch courseSchedule.course course
        where course.courseId in :courseIds
          and a.assignmentType = com.dat.ai_receptionist_web.enums.Training.AssignmentType.PRIMARY_COACH
          and a.startDate <= :toDate
          and (a.endDate is null or a.endDate >= :fromDate)
          and a.assignmentStatus in (
              com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE,
              com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED
          )
        order by course.courseId, a.startDate desc, a.courseStaffAssignmentId
    """)
    List<CourseStaffAssignment> findEffectivePrimaryCoachAssignmentsForCourseIdsBetween(
            @Param("courseIds") Collection<UUID> courseIds,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate
    );

    @Query("""
        select a
        from CourseStaffAssignment a
        where a.staffPerson.personId = :staffPersonId
          and a.courseSchedule.course.courseId = :courseId
          and a.startDate <= :sessionDate
          and (a.endDate is null or a.endDate >= :sessionDate)
          and a.assignmentStatus in (
              com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE,
              com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED
          )
        order by a.startDate desc, a.courseStaffAssignmentId
    """)
    List<CourseStaffAssignment> findEffectiveAssignmentsForStaffCourseOnDate(
            @Param("staffPersonId") UUID staffPersonId,
            @Param("courseId") UUID courseId,
            @Param("sessionDate") LocalDate sessionDate
    );

    @Query("""
        select a
        from CourseStaffAssignment a
        join fetch a.courseSchedule courseSchedule
        join fetch courseSchedule.course course
        where a.staffPerson.personId = :staffPersonId
          and course.courseId in :courseIds
          and a.startDate <= :toDate
          and (a.endDate is null or a.endDate >= :fromDate)
          and a.assignmentStatus in (
              com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE,
              com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED
          )
    """)
    List<CourseStaffAssignment> findEffectiveAssignmentsForStaffCoursesBetween(
            @Param("staffPersonId") UUID staffPersonId,
            @Param("courseIds") Collection<UUID> courseIds,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate
    );

    @Query("""
        select a
        from CourseStaffAssignment a
        where a.staffPerson.personId = :staffPersonId
          and a.courseSchedule.course.courseId = :courseId
          and a.assignmentType = :assignmentType
          and a.startDate <= :sessionDate
          and (a.endDate is null or a.endDate >= :sessionDate)
          and a.assignmentStatus in (
              com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE,
              com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED
          )
        order by a.startDate desc, a.courseStaffAssignmentId
    """)
    List<CourseStaffAssignment> findEffectiveAssignmentsForStaffCourseTypeOnDate(
            @Param("staffPersonId") UUID staffPersonId,
            @Param("courseId") UUID courseId,
            @Param("assignmentType") com.dat.ai_receptionist_web.enums.Training.AssignmentType assignmentType,
            @Param("sessionDate") LocalDate sessionDate
    );

    @Query("""
        select a from CourseStaffAssignment a
        where a.staffPerson.personId = :staffPersonId
          and a.courseSchedule.courseScheduleId = :courseScheduleId
          and a.assignmentType = :assignmentType
          and a.startDate <= :sessionDate
          and (a.endDate is null or a.endDate >= :sessionDate)
          and a.assignmentStatus in (
              com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE,
              com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED
          )
        order by a.startDate desc, a.courseStaffAssignmentId
    """)
    List<CourseStaffAssignment> findEffectiveAssignmentsForStaffCourseScheduleTypeOnDate(
            @Param("staffPersonId") UUID staffPersonId,
            @Param("courseScheduleId") UUID courseScheduleId,
            @Param("assignmentType") AssignmentType assignmentType,
            @Param("sessionDate") LocalDate sessionDate
    );

    @Query("""
        select a
        from CourseStaffAssignment a
        where a.courseSchedule.course.courseId = :courseId
          and a.assignmentType = com.dat.ai_receptionist_web.enums.Training.AssignmentType.ASSISTANT_COACH
          and a.startDate <= :sessionDate
          and (a.endDate is null or a.endDate >= :sessionDate)
          and a.assignmentStatus in (
              com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE,
              com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED
          )
        order by a.staffPerson.personId, a.startDate desc, a.courseStaffAssignmentId
    """)
    List<CourseStaffAssignment> findEffectiveAssistantAssignmentsForCourseOnDate(
            @Param("courseId") UUID courseId,
            @Param("sessionDate") LocalDate sessionDate
    );

    @Query("""
        select count(a) > 0
        from CourseStaffAssignment a
        where a.staffPerson.personId = :staffPersonId
          and a.courseSchedule.course.courseId = :courseId
          and a.startDate <= :toDate
          and (a.endDate is null or a.endDate >= :fromDate)
          and a.assignmentStatus in (
              com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE,
              com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED
          )
    """)
    boolean existsEffectiveAssignmentForStaffCoursePeriod(
            @Param("staffPersonId") UUID staffPersonId,
            @Param("courseId") UUID courseId,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate
    );

    @Query("""
        select count(a) > 0
        from CourseStaffAssignment a
        where a.staffPerson.personId = :staffPersonId
          and a.courseSchedule.course.courseId = :courseId
          and a.assignmentType = com.dat.ai_receptionist_web.enums.Training.AssignmentType.MANAGER
          and a.startDate <= :startDate
          and (:endDate is null and a.endDate is null
               or :endDate is not null and (a.endDate is null or a.endDate >= :endDate))
          and a.assignmentStatus in (
              com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE,
              com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED
          )
    """)
    boolean existsManagerAssignmentCoveringPeriod(
            @Param("staffPersonId") UUID staffPersonId,
            @Param("courseId") UUID courseId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate
    );

    @Query("""
        select a
        from CourseStaffAssignment a
        left join fetch a.staffPerson staffPerson
        left join fetch a.courseSchedule courseSchedule
        left join fetch courseSchedule.course course
        left join fetch courseSchedule.branch
        where (:courseId is null or course.courseId = :courseId)
          and (:courseScheduleId is null or courseSchedule.courseScheduleId = :courseScheduleId)
          and (:staffPersonId is null or staffPerson.personId = :staffPersonId)
          and a.assignmentType in :assignmentTypes
          and (:filterEffectiveOn = false or (
              a.startDate <= :effectiveOn
              and (a.endDate is null or a.endDate >= :effectiveOn)
              and a.assignmentStatus in (
                  com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE,
                  com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED
              )
          ))
          and (:search = ''
              or lower(staffPerson.fullName) like lower(concat('%', :search, '%'))
              or lower(coalesce(staffPerson.personCode, '')) like lower(concat('%', :search, '%')))
          and (
              :unrestricted = true
           or (:self = true and a.staffPerson.personId = :activePersonId)
           or (
               :managedCourses = true
               and exists (
                   select 1
                   from CourseStaffAssignment managerAssignment
                   where managerAssignment.staffPerson.personId = :activePersonId
                     and managerAssignment.courseSchedule.course.courseId = a.courseSchedule.course.courseId
                     and managerAssignment.assignmentType = com.dat.ai_receptionist_web.enums.Training.AssignmentType.MANAGER
                     and (a.endDate is null or managerAssignment.startDate <= a.endDate)
                     and (managerAssignment.endDate is null or managerAssignment.endDate >= a.startDate)
                     and managerAssignment.assignmentStatus in (
                         com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE,
                         com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED
                     )
               )
           ))
    """)
    Page<CourseStaffAssignment> findAccessible(
            @Param("activePersonId") UUID activePersonId,
            @Param("unrestricted") boolean unrestricted,
            @Param("self") boolean self,
            @Param("managedCourses") boolean managedCourses,
            @Param("courseId") UUID courseId,
            @Param("courseScheduleId") UUID courseScheduleId,
            @Param("staffPersonId") UUID staffPersonId,
            @Param("assignmentTypes") Collection<AssignmentType> assignmentTypes,
            @Param("filterEffectiveOn") boolean filterEffectiveOn,
            @Param("effectiveOn") LocalDate effectiveOn,
            @Param("search") String search,
            Pageable pageable
    );

    @Query("""
        select count(a) > 0
        from CourseStaffAssignment a
        where a.courseSchedule.courseScheduleId = :courseScheduleId
          and a.assignmentType = com.dat.ai_receptionist_web.enums.Training.AssignmentType.PRIMARY_COACH
          and (:excludeId is null or a.courseStaffAssignmentId <> :excludeId)
          and a.startDate <= coalesce(:endDate, a.startDate)
          and (a.endDate is null or a.endDate >= :startDate)
          and a.assignmentStatus in (
              com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE,
              com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED
          )
    """)
    boolean existsOverlappingPrimaryAssignment(
            @Param("courseScheduleId") UUID courseScheduleId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate,
            @Param("excludeId") UUID excludeId
    );

    @Query("""
        select a
        from CourseStaffAssignment a
        left join fetch a.staffPerson staffPerson
        left join fetch staffPerson.position
        left join fetch a.courseSchedule courseSchedule
        left join fetch courseSchedule.course course
        left join fetch courseSchedule.branch
        where a.courseStaffAssignmentId = :id
          and (
              :unrestricted = true
              or (:self = true and a.staffPerson.personId = :activePersonId)
              or (
                  :managedCourses = true
                  and exists (
                      select 1
                      from CourseStaffAssignment managerAssignment
                      where managerAssignment.staffPerson.personId = :activePersonId
                        and managerAssignment.courseSchedule.course.courseId = a.courseSchedule.course.courseId
                        and managerAssignment.assignmentType = com.dat.ai_receptionist_web.enums.Training.AssignmentType.MANAGER
                        and (a.endDate is null or managerAssignment.startDate <= a.endDate)
                        and (managerAssignment.endDate is null or managerAssignment.endDate >= a.startDate)
                        and managerAssignment.assignmentStatus in (
                            com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE,
                            com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED
                        )
                  )
              )
          )
    """)
    Optional<CourseStaffAssignment> findAccessibleById(
            @Param("id") UUID id,
            @Param("activePersonId") UUID activePersonId,
            @Param("unrestricted") boolean unrestricted,
            @Param("self") boolean self,
            @Param("managedCourses") boolean managedCourses
    );

    @Query("select a from CourseStaffAssignment a join fetch a.staffPerson join fetch a.courseSchedule cs join fetch cs.course where a.tenantId = :tenantId and a.startDate = :startDate and a.assignmentStatus = :status")
    List<CourseStaffAssignment> findByStartDateAndAssignmentStatus(
            @Param("tenantId") UUID tenantId,
            @Param("startDate") LocalDate startDate,
            @Param("status") com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus status);
}
