package com.dat.ai_receptionist_web.service.Catalog;
import com.dat.ai_receptionist_web.domain.Catalog.*;
import com.dat.ai_receptionist_web.enums.Catalog.*;
import com.dat.ai_receptionist_web.enums.Core.*;
import com.dat.ai_receptionist_web.repository.Catalog.*;
import com.dat.ai_receptionist_web.mapper.Catalog.CourseMapper;
import com.dat.ai_receptionist_web.error.ApiException;
import org.junit.jupiter.api.Test;
import java.time.*;import java.util.*;
import static org.assertj.core.api.Assertions.*;import static org.mockito.Mockito.*;
class CourseOwnedPlanTest {
 final TrainingPlanSchedulePolicy policy=new TrainingPlanSchedulePolicy();
 final Course course=Course.builder().courseId(UUID.randomUUID()).level(ScheduleLevel.EXPERT).build();
 final TrainingPlan plan=TrainingPlan.builder().course(course).requiredSessionsPerWeek(1).standardSessionsPerWeek(1).durationMonths(1).trainingPlanId(UUID.randomUUID()).build();
 final LocalDate date=LocalDate.now();
 CourseSchedule schedule(SessionType type){return CourseSchedule.builder().courseScheduleId(UUID.randomUUID()).course(course).sessionType(type).status(ScheduleStatus.ACTIVE).startDate(date.minusDays(1)).build();}
 @Test void acceptsExactQuotasAndDerivesLevelFromCourse(){policy.validateSelections(plan,List.of(schedule(SessionType.REQUIRED),schedule(SessionType.STANDARD)),date,date.plusMonths(1));assertThat(plan.getLevel()).isEqualTo(ScheduleLevel.EXPERT);}
 @Test void rejectsMissingRequired(){assertThatThrownBy(()->policy.validateSelections(plan,List.of(schedule(SessionType.STANDARD)),date,date.plusMonths(1))).isInstanceOf(ApiException.class);}
 @Test void rejectsExcessStandard(){assertThatThrownBy(()->policy.validateSelections(plan,List.of(schedule(SessionType.REQUIRED),schedule(SessionType.STANDARD),schedule(SessionType.STANDARD)),date,date.plusMonths(1))).isInstanceOf(ApiException.class);}
 @Test void rejectsDuplicateSchedule(){var s=schedule(SessionType.STANDARD);assertThatThrownBy(()->policy.validateSelections(plan,List.of(s,s),date,date.plusMonths(1))).isInstanceOf(ApiException.class);}
 @Test void rejectsOtherCourse(){var s=schedule(SessionType.REQUIRED);s.setCourse(Course.builder().courseId(UUID.randomUUID()).build());assertThat(policy.applies(plan,s,date,date.plusMonths(1))).isFalse();}
 @Test void rejectsInactiveAndExpired(){var s=schedule(SessionType.REQUIRED);s.setStatus(ScheduleStatus.INACTIVE);assertThat(policy.applies(plan,s,date,date.plusMonths(1))).isFalse();s.setStatus(ScheduleStatus.ACTIVE);s.setEndDate(date.minusDays(1));assertThat(policy.applies(plan,s,date,date.plusMonths(1))).isFalse();}
 @Test void supportsZeroRequiredQuota(){plan.setRequiredSessionsPerWeek(0);policy.validateSelections(plan,List.of(schedule(SessionType.STANDARD)),date,date.plusMonths(1));}
 @Test void rejectsScheduleVersionsThatCoverOnlyPartOfThePurchasePeriod(){
  var s=schedule(SessionType.STANDARD); s.setEndDate(date.plusDays(5));
  assertThat(policy.applies(plan,s,date,date.plusMonths(1))).isFalse();
  s.setEndDate(null); s.setStartDate(date.plusDays(1));
  assertThat(policy.applies(plan,s,date,date.plusMonths(1))).isFalse();
 }
 @Test void registrationReturnsEmptyGroupInsteadOfHidingMissingRequiredSchedules(){
 var plans=mock(TrainingPlanRepository.class);var schedules=mock(CourseScheduleRepository.class);
 var service=new TrainingPlanRegistrationService(plans,schedules,mock(CourseScheduleLinkRepository.class),mock(CourseMapper.class),policy);
 when(plans.findByTrainingPlanIdAndStatus(plan.getTrainingPlanId(),TrainingPlanStatus.ACTIVE)).thenReturn(Optional.of(plan));
 var groups=service.options(plan.getTrainingPlanId(),date).scheduleGroups();
 assertThat(groups).hasSize(2);assertThat(groups).allSatisfy(g->assertThat(g.options()).isEmpty());
 verify(schedules).findActiveOverlappingByCourseIds(List.of(course.getCourseId()),ScheduleStatus.ACTIVE,date,date.plusMonths(1));
 }
}
