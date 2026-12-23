package com.dat.ai_receptionist_web.service.Training;
import com.dat.ai_receptionist_web.domain.Catalog.*;import com.dat.ai_receptionist_web.domain.Finance.*;import com.dat.ai_receptionist_web.domain.Training.*;
import com.dat.ai_receptionist_web.enums.Catalog.*;import com.dat.ai_receptionist_web.enums.Core.*;
import com.dat.ai_receptionist_web.repository.Training.*;import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleRepository;import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.service.Training.access.StudentEnrollmentAccessPolicy;
import com.dat.ai_receptionist_web.dto.Training.StudentSessionBookingDTO;
import org.junit.jupiter.api.Test;import org.springframework.test.util.ReflectionTestUtils;import java.time.*;import java.util.*;
import static org.assertj.core.api.Assertions.*;import static org.mockito.Mockito.*;
class CourseOwnedBookingTest {
 @Test void makeupPreservesHistoricalTypeAndRejectsOtherCourse(){
 var service=new StudentSessionBookingService(mock(StudentEnrollmentRepository.class),mock(ClassSessionRepository.class),mock(StudentSessionBookingRepository.class),mock(EnrollmentQuotaService.class),mock(CurrentAccessContextResolver.class),mock(StudentEnrollmentAccessPolicy.class));
 var course=Course.builder().courseId(UUID.randomUUID()).capacity(10).build();
 var enrollment=StudentEnrollment.builder().coursePurchase(CoursePurchase.builder().trainingPlan(TrainingPlan.builder().course(course).build()).build()).build();
 var source=StudentSessionBooking.builder().classSession(ClassSession.builder().sessionDate(LocalDate.now()).startTime(LocalTime.NOON).scheduleSnapshot(ClassSessionScheduleSnapshot.builder().sessionType(SessionType.REQUIRED).build()).build()).build();
 var target=ClassSession.builder().classSessionId(UUID.randomUUID()).course(course).sessionDate(LocalDate.now().plusDays(1)).startTime(LocalTime.NOON).endTime(LocalTime.of(13,0)).scheduleSnapshot(ClassSessionScheduleSnapshot.builder().sessionType(SessionType.REQUIRED).build()).build();
 StudentSessionBookingDTO.SessionOption yes=ReflectionTestUtils.invokeMethod(service,"makeupOption",enrollment,source,target,List.of(),0L);assertThat(yes.bookable()).isTrue();
 target.setScheduleSnapshot(ClassSessionScheduleSnapshot.builder().sessionType(SessionType.STANDARD).build());
 StudentSessionBookingDTO.SessionOption no=ReflectionTestUtils.invokeMethod(service,"makeupOption",enrollment,source,target,List.of(),0L);assertThat(no.bookable()).isFalse();
 target.setScheduleSnapshot(ClassSessionScheduleSnapshot.builder().sessionType(SessionType.REQUIRED).build());target.setCourse(Course.builder().courseId(UUID.randomUUID()).capacity(10).build());
 StudentSessionBookingDTO.SessionOption other=ReflectionTestUtils.invokeMethod(service,"makeupOption",enrollment,source,target,List.of(),0L);assertThat(other.bookable()).isFalse();
 }
 @Test void scheduleChangeStaysInCourseAndSessionType(){
 var service=new EnrollmentScheduleChangeRequestService(mock(EnrollmentScheduleChangeRequestRepository.class),mock(StudentEnrollmentScheduleRepository.class),mock(CourseScheduleRepository.class),mock(com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleLinkRepository.class),mock(UserRepository.class),mock(CurrentAccessContextResolver.class),mock(CourseParticipationRoleGuard.class));
 var course=Course.builder().courseId(UUID.randomUUID()).capacity(10).build();
 var enrollment=StudentEnrollment.builder().startDate(LocalDate.now()).endDate(LocalDate.now().plusMonths(1)).coursePurchase(CoursePurchase.builder().trainingPlan(TrainingPlan.builder().course(course).build()).build()).build();
 var current=StudentEnrollmentSchedule.builder().studentEnrollmentScheduleId(UUID.randomUUID()).studentEnrollment(enrollment).courseSchedule(CourseSchedule.builder().courseScheduleId(UUID.randomUUID()).sessionType(SessionType.REQUIRED).build()).build();
 var target=CourseSchedule.builder().courseScheduleId(UUID.randomUUID()).course(course).sessionType(SessionType.REQUIRED).status(ScheduleStatus.ACTIVE).startDate(LocalDate.now()).build();
 Boolean yes=ReflectionTestUtils.invokeMethod(service,"isEligible",current,target,LocalDate.now(),List.of(),0L);assertThat(yes).isTrue();
 target.setSessionType(SessionType.STANDARD);Boolean no=ReflectionTestUtils.invokeMethod(service,"isEligible",current,target,LocalDate.now(),List.of(),0L);assertThat(no).isFalse();
 }
}
