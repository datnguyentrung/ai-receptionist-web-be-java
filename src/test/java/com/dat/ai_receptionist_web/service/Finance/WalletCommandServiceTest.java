package com.dat.ai_receptionist_web.service.Finance;
import com.dat.ai_receptionist_web.domain.Catalog.*;
import com.dat.ai_receptionist_web.dto.Finance.WalletCommandDTO;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleRepository;
import com.dat.ai_receptionist_web.service.Catalog.TrainingPlanSchedulePolicy;
import org.junit.jupiter.api.Test;import org.springframework.test.util.ReflectionTestUtils;
import java.time.*;import java.util.*;
import static org.assertj.core.api.Assertions.*;import static org.mockito.Mockito.*;
class WalletCommandServiceTest {
 @Test void purchasesLoadSchedulesInOneBatchAndRetainCourseIdentity(){
 var repository=mock(CourseScheduleRepository.class);var service=mock(WalletCommandService.class,CALLS_REAL_METHODS);ReflectionTestUtils.setField(service,"courseScheduleRepository",repository);ReflectionTestUtils.setField(service,"schedulePolicy",new TrainingPlanSchedulePolicy());
 var course=Course.builder().courseId(UUID.randomUUID()).build();var plan=TrainingPlan.builder().course(course).standardSessionsPerWeek(1).build();
 var template=ClassSchedule.builder().weekday(com.dat.ai_receptionist_web.enums.Core.Weekday.MONDAY).startTime(LocalTime.NOON).endTime(LocalTime.of(13,0)).build();
 var schedule=CourseSchedule.builder().courseScheduleId(UUID.randomUUID()).course(course).classSchedule(template).sessionType(SessionType.STANDARD).status(ScheduleStatus.ACTIVE).startDate(LocalDate.now()).build();
 when(repository.findDetailedForUsage(List.of(schedule.getCourseScheduleId()))).thenReturn(List.of(schedule));
 Set<?> result=ReflectionTestUtils.invokeMethod(service,"resolveTrainingPlanSchedules",plan,List.of(new WalletCommandDTO.RecurringScheduleSelection(schedule.getCourseScheduleId())),LocalDate.now(),LocalDate.now().plusMonths(1));
 assertThat(result).hasSize(1);verify(repository).findDetailedForUsage(List.of(schedule.getCourseScheduleId()));verifyNoMoreInteractions(repository);
 }
}
