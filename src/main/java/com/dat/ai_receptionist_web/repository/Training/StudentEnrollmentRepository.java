package com.dat.ai_receptionist_web.repository.Training;

import com.dat.ai_receptionist_web.domain.Training.StudentEnrollment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StudentEnrollmentRepository extends JpaRepository<StudentEnrollment, UUID> {
    @Query("select e.studentPerson.personId from StudentEnrollment e where e.studentEnrollmentId = :id")
    Optional<UUID> findStudentPersonIdById(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        select e from StudentEnrollment e
        join fetch e.coursePurchase p
        left join fetch p.trainingPlan
        where e.studentEnrollmentId = :id
    """)
    Optional<StudentEnrollment> findDetailedByIdForUpdate(@Param("id") UUID id);

    @Query("""
        select distinct e
        from StudentEnrollment e
        join fetch e.studentPerson studentPerson
        left join fetch studentPerson.position
        left join fetch e.schedules link
        left join fetch link.courseSchedule courseSchedule
        where e.studentEnrollmentId = :id
    """)
    Optional<StudentEnrollment> findDetailedForAttendanceById(@Param("id") UUID id);

    @Query("""
        select distinct e
        from StudentEnrollment e
        join fetch e.studentPerson studentPerson
        left join fetch studentPerson.position
        join e.schedules link
        join link.courseSchedule courseSchedule
        where e.studentPerson.personId = :personId
          and courseSchedule.courseScheduleId = :courseScheduleId
          and e.status in (com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus.ACTIVE,
                           com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus.PENDING_START)
          and e.startDate <= :sessionDate
          and e.endDate >= :sessionDate
          and (link.effectiveFrom is null or link.effectiveFrom <= :sessionDate)
          and (link.effectiveTo is null or link.effectiveTo >= :sessionDate)
    """)
    Optional<StudentEnrollment> findDetailedForAttendanceByPersonAndCourseSchedule(
            @Param("personId") UUID personId,
            @Param("courseScheduleId") UUID courseScheduleId,
            @Param("sessionDate") LocalDate sessionDate
    );

    @Query("""
        select count(distinct e) from StudentEnrollment e
        join e.schedules link
        where link.courseSchedule.course.courseId = :courseId
    """)
    long countByCourseScheduleCourseId(@Param("courseId") UUID courseId);

    @Query("""
        select count(distinct e)
        from StudentEnrollment e
        join e.schedules link
        join link.courseSchedule courseSchedule
        join courseSchedule.course course
        where course.courseId = :courseId
          and e.status = com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus.ACTIVE
          and e.startDate <= :currentDate
          and e.endDate >= :currentDate
          and (link.effectiveFrom is null or link.effectiveFrom <= :currentDate)
          and (link.effectiveTo is null or link.effectiveTo >= :currentDate)
    """)
    long countCurrentStudentsByCourseId(
            @Param("courseId") UUID courseId,
            @Param("currentDate") LocalDate currentDate
    );

    @Query("""
        select course.courseId as courseId, count(distinct e) as studentCount
        from StudentEnrollment e
        join e.schedules link
        join link.courseSchedule courseSchedule
        join courseSchedule.course course
        where course.courseId in :courseIds
          and e.status = com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus.ACTIVE
          and e.startDate <= :currentDate
          and e.endDate >= :currentDate
          and (link.effectiveFrom is null or link.effectiveFrom <= :currentDate)
          and (link.effectiveTo is null or link.effectiveTo >= :currentDate)
        group by course.courseId
    """)
    List<CourseStudentCount> countCurrentStudentsByCourseIds(
            @Param("courseIds") List<UUID> courseIds,
            @Param("currentDate") LocalDate currentDate
    );

    interface CourseStudentCount {
        UUID getCourseId();

        long getStudentCount();
    }

    Optional<StudentEnrollment> findByCoursePurchase_CoursePurchaseId(UUID coursePurchaseId);

    @Query("""
        select distinct e
        from StudentEnrollment e
        join e.schedules link
        join link.courseSchedule courseSchedule
        join courseSchedule.course course
        where e.studentPerson.personId = :personId
          and course.courseId = :courseId
          and e.status = com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus.ACTIVE
          and e.startDate <= :sessionDate
          and e.endDate >= :sessionDate
          and (link.effectiveFrom is null or link.effectiveFrom <= :sessionDate)
          and (link.effectiveTo is null or link.effectiveTo >= :sessionDate)
    """)
    Optional<StudentEnrollment> findActiveEnrollmentForCourseOnDate(
            @Param("personId") UUID personId,
            @Param("courseId") UUID courseId,
            @Param("sessionDate") LocalDate sessionDate
    );

    @Query("""
        select distinct e
        from StudentEnrollment e
        join e.schedules link
        join link.courseSchedule courseSchedule
        join courseSchedule.course course
        where course.courseId = :courseId
          and e.status = com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus.ACTIVE
          and e.startDate <= :sessionDate
          and e.endDate >= :sessionDate
          and (link.effectiveFrom is null or link.effectiveFrom <= :sessionDate)
          and (link.effectiveTo is null or link.effectiveTo >= :sessionDate)
    """)
    List<StudentEnrollment> findActiveEnrollmentsForCourseOnDate(
            @Param("courseId") UUID courseId,
            @Param("sessionDate") LocalDate sessionDate
    );

    @Query("""
        select distinct e
        from StudentEnrollment e
        join fetch e.schedules link
        join fetch link.courseSchedule courseSchedule
        join fetch courseSchedule.course course
        where e.studentPerson.personId = :personId
          and course.courseId in :courseIds
          and e.status = com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus.ACTIVE
          and e.startDate <= :toDate
          and e.endDate >= :fromDate
    """)
    List<StudentEnrollment> findActiveEnrollmentsForPersonCoursesBetween(
            @Param("personId") UUID personId,
            @Param("courseIds") java.util.Collection<UUID> courseIds,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate
    );

    @Query("""
        select distinct e
        from StudentEnrollment e
        left join fetch e.coursePurchase p
        left join fetch p.trainingPlan
        join e.schedules enrollmentScheduleLink
        join enrollmentScheduleLink.courseSchedule enrollmentCourseSchedule
        join enrollmentCourseSchedule.course course
        left join fetch e.studentPerson enrollmentStudent
        left join fetch enrollmentStudent.position
        where e.startDate <= :toDate
          and e.endDate >= :fromDate
          and (:courseId is null or course.courseId = :courseId)
          and (enrollmentScheduleLink.effectiveFrom is null or enrollmentScheduleLink.effectiveFrom <= :toDate)
          and (enrollmentScheduleLink.effectiveTo is null or enrollmentScheduleLink.effectiveTo >= :fromDate)
          and (:studentPersonId is null or e.studentPerson.personId = :studentPersonId)
          and (:status is null or e.status = :status)
          and (:search = ''
              or lower(enrollmentStudent.fullName) like lower(concat('%', :search, '%'))
              or lower(coalesce(enrollmentStudent.personCode, '')) like lower(concat('%', :search, '%')))
          and (
              :unrestricted = true
              or (:self = true and e.studentPerson.personId = :activePersonId)
              or (
                  :dependents = true
                  and exists (
                      select 1
                      from UserPerson up
                      where up.user.userId = :userId
                        and up.person.personId = e.studentPerson.personId
                        and up.relationshipType = com.dat.ai_receptionist_web.enums.Security.RelationshipType.GUARDIAN
                        and up.active = true
                  )
              )
              or (
                  :assignedCourses = true
                  and exists (
                      select 1
                      from CourseStaffAssignment csa
                      where csa.staffPerson.personId = :activePersonId
                        and csa.courseSchedule.course.courseId = course.courseId
                        and csa.startDate <= :toDate
                        and (csa.endDate is null or csa.endDate >= :fromDate)
                        and csa.assignmentStatus in (com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE, com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED)
                  )
              )
          )
    """)
    Page<StudentEnrollment> findAccessible(
            @Param("userId") UUID userId,
            @Param("activePersonId") UUID activePersonId,
            @Param("unrestricted") boolean unrestricted,
            @Param("self") boolean self,
            @Param("dependents") boolean dependents,
            @Param("assignedCourses") boolean assignedCourses,
            @Param("fromDate") LocalDate fromDate,
            @Param("toDate") LocalDate toDate,
            @Param("courseId") UUID courseId,
            @Param("studentPersonId") UUID studentPersonId,
            @Param("status") com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus status,
            @Param("search") String search,
            Pageable pageable
    );

    @Query("""
        select e
        from StudentEnrollment e
        left join fetch e.coursePurchase p
        join fetch p.trainingPlan
        left join fetch e.studentPerson enrollmentStudent
        left join fetch enrollmentStudent.position
        left join fetch e.schedules enrollmentScheduleLink
        left join fetch enrollmentScheduleLink.courseSchedule enrollmentCourseSchedule
        left join fetch enrollmentCourseSchedule.branch
        where e.studentEnrollmentId = :id
          and (
              :unrestricted = true
              or (:self = true and e.studentPerson.personId = :activePersonId)
              or (
                  :dependents = true
                  and exists (
                      select 1
                      from UserPerson up
                      where up.user.userId = :userId
                        and up.person.personId = e.studentPerson.personId
                        and up.relationshipType = com.dat.ai_receptionist_web.enums.Security.RelationshipType.GUARDIAN
                        and up.active = true
                  )
              )
              or (
                  :assignedCourses = true
                  and exists (
                      select 1
                      from CourseStaffAssignment csa
                      where csa.staffPerson.personId = :activePersonId
                        and csa.courseSchedule.course.courseId = enrollmentCourseSchedule.course.courseId
                        and csa.startDate <= e.endDate
                        and (csa.endDate is null or csa.endDate >= e.startDate)
                        and csa.assignmentStatus in (com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE, com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED)
                  )
              )
          )
    """)
    Optional<StudentEnrollment> findAccessibleById(
            @Param("id") UUID id,
            @Param("userId") UUID userId,
            @Param("activePersonId") UUID activePersonId,
            @Param("unrestricted") boolean unrestricted,
            @Param("self") boolean self,
            @Param("dependents") boolean dependents,
            @Param("assignedCourses") boolean assignedCourses
    );

    /** Only roster fields; no enrollment, schedule or person entity graph is hydrated. */
    interface CourseStudentBrief {
        UUID getPersonId();
        String getFullName();
        Boolean getGender();
        String getPersonCode();
        com.dat.ai_receptionist_web.enums.Core.Belt getCurrentBelt();
        com.dat.ai_receptionist_web.enums.Core.PersonStatus getStatus();
        String getFaceImagePath();
    }

    @Query("""
        select distinct student.personId as personId, student.fullName as fullName,
            student.gender as gender,
            student.personCode as personCode, student.currentBelt as currentBelt,
            student.status as status, student.faceImagePath as faceImagePath
        from StudentEnrollment e
        join e.studentPerson student
        join e.schedules link
        join link.courseSchedule schedule
        where schedule.course.courseId = :courseId
          and e.status = com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus.ACTIVE
          and e.startDate <= :onDate and e.endDate >= :onDate
          and link.status = com.dat.ai_receptionist_web.enums.Training.EnrollmentScheduleStatus.ACTIVE
          and (link.effectiveFrom is null or link.effectiveFrom <= :onDate)
          and (link.effectiveTo is null or link.effectiveTo >= :onDate)
          and (
              :unrestricted = true
              or (:self = true and student.personId = :activePersonId)
              or (:dependents = true and exists (
                  select 1 from UserPerson up
                  where up.user.userId = :userId and up.person.personId = student.personId
                    and up.relationshipType = com.dat.ai_receptionist_web.enums.Security.RelationshipType.GUARDIAN
                    and up.active = true
              ))
              or (:assignedCourses = true and exists (
                  select 1 from CourseStaffAssignment csa
                  where csa.staffPerson.personId = :activePersonId
                    and csa.courseSchedule.course.courseId = :courseId
                    and csa.startDate <= :onDate
                    and (csa.endDate is null or csa.endDate >= :onDate)
                    and csa.assignmentStatus in (
                        com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ACTIVE,
                        com.dat.ai_receptionist_web.enums.Training.CourseStaffAssignmentStatus.ENDED)
              ))
          )
        order by student.fullName, student.personId
        """)
    List<CourseStudentBrief> findAccessibleStudentPersonsByCourseId(
            @Param("courseId") UUID courseId,
            @Param("onDate") LocalDate onDate,
            @Param("userId") UUID userId,
            @Param("activePersonId") UUID activePersonId,
            @Param("unrestricted") boolean unrestricted,
            @Param("self") boolean self,
            @Param("dependents") boolean dependents,
            @Param("assignedCourses") boolean assignedCourses);

    @Query("""
            select e from StudentEnrollment e
            left join fetch e.studentPerson
            left join fetch e.coursePurchase p
            left join fetch p.trainingPlan plan
            left join fetch plan.course
            where e.tenantId = :tenantId and e.endDate between :start and :end
              and e.status = com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus.ACTIVE
            """)
    List<StudentEnrollment> findRenewalCandidates(@Param("tenantId") UUID tenantId, @Param("start") LocalDate start,
                                                   @Param("end") LocalDate end);

    List<StudentEnrollment> findByTenantIdAndStatus(UUID tenantId, com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus status);
}
