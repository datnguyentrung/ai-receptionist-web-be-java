package com.dat.ai_receptionist_web.service.Finance;
import com.dat.ai_receptionist_web.domain.Catalog.*;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Finance.Wallet;
import com.dat.ai_receptionist_web.dto.Finance.WalletCommandDTO;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Catalog.TrainingPlanStatus;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import com.dat.ai_receptionist_web.enums.Finance.WalletStatus;
import com.dat.ai_receptionist_web.enums.Finance.WalletTransactionType;
import com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.mapper.Finance.WalletCommandMapper;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleRepository;
import com.dat.ai_receptionist_web.repository.Catalog.TrainingPlanRepository;
import com.dat.ai_receptionist_web.repository.Finance.CoursePurchaseRepository;
import com.dat.ai_receptionist_web.repository.Finance.WalletRepository;
import com.dat.ai_receptionist_web.repository.Finance.WalletTransactionRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentRepository;
import com.dat.ai_receptionist_web.service.Catalog.TrainingPlanSchedulePolicy;
import com.dat.ai_receptionist_web.service.Core.PersonCodePolicy;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.service.Training.CourseParticipationRoleGuard;
import org.junit.jupiter.api.Test;import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;import java.time.*;import java.util.*;
import static org.assertj.core.api.Assertions.*;import static org.mockito.Mockito.*;
class WalletCommandServiceTest {
 @Test void purchasesLoadSchedulesInOneBatchAndRetainCourseIdentity(){
 var repository=mock(CourseScheduleRepository.class);var service=mock(WalletCommandService.class,CALLS_REAL_METHODS);ReflectionTestUtils.setField(service,"courseScheduleRepository",repository);ReflectionTestUtils.setField(service,"schedulePolicy",new TrainingPlanSchedulePolicy());
 var course=Course.builder().courseId(UUID.randomUUID()).build();var plan=TrainingPlan.builder().course(course).standardSessionsPerWeek(1).build();
 var schedule=CourseSchedule.builder().courseScheduleId(UUID.randomUUID()).course(course).weekday(com.dat.ai_receptionist_web.enums.Core.Weekday.MONDAY).startTime(LocalTime.NOON).endTime(LocalTime.of(13,0)).sessionType(SessionType.STANDARD).status(ScheduleStatus.ACTIVE).startDate(LocalDate.now()).build();
 when(repository.findDetailedForUsage(List.of(schedule.getCourseScheduleId()))).thenReturn(List.of(schedule));
 Set<?> result=ReflectionTestUtils.invokeMethod(service,"resolveTrainingPlanSchedules",plan,List.of(new WalletCommandDTO.RecurringScheduleSelection(schedule.getCourseScheduleId())),LocalDate.now(),LocalDate.now().plusMonths(1));
 assertThat(result).hasSize(1);verify(repository).findDetailedForUsage(List.of(schedule.getCourseScheduleId()));verifyNoMoreInteractions(repository);
 }

 @Test void purchaseTrainingPlanLocksPersonBeforeWalletAndLeavesZeroWritesOnRoleConflict(){
  var walletRepo=mock(WalletRepository.class);
  var txRepo=mock(WalletTransactionRepository.class);
  var purchaseRepo=mock(CoursePurchaseRepository.class);
  var planRepo=mock(TrainingPlanRepository.class);
  var scheduleRepo=mock(CourseScheduleRepository.class);
  var enrollmentRepo=mock(StudentEnrollmentRepository.class);
  var accessResolver=mock(CurrentAccessContextResolver.class);
  var userRepo=mock(UserRepository.class);
  var personCodePolicy=mock(PersonCodePolicy.class);
  var mapper=mock(WalletCommandMapper.class);
  var roleGuard=mock(CourseParticipationRoleGuard.class);
  var service=new WalletCommandService(walletRepo,txRepo,purchaseRepo,planRepo,scheduleRepo,
          new TrainingPlanSchedulePolicy(),enrollmentRepo,accessResolver,userRepo,personCodePolicy,mapper,roleGuard);

  UUID personId=UUID.randomUUID();
  UUID planId=UUID.randomUUID();
  UUID courseId=UUID.randomUUID();
  UUID scheduleId=UUID.randomUUID();
  LocalDate start=LocalDate.now().plusDays(1);
  LocalDate end=start.plusMonths(1);
  Person student=Person.builder().personId(personId).fullName("Student").build();
  Wallet wallet=Wallet.builder().walletId(UUID.randomUUID()).person(student)
          .balance(BigDecimal.valueOf(500_000)).status(WalletStatus.ACTIVE).build();
  Course course=Course.builder().courseId(courseId).build();
  TrainingPlan plan=TrainingPlan.builder().trainingPlanId(planId).course(course)
          .durationMonths(1).standardSessionsPerWeek(1).finalPrice(BigDecimal.valueOf(100_000))
          .status(TrainingPlanStatus.ACTIVE).build();
  CourseSchedule schedule=CourseSchedule.builder().courseScheduleId(scheduleId).course(course)
          .weekday(com.dat.ai_receptionist_web.enums.Core.Weekday.MONDAY)
          .startTime(LocalTime.NOON).endTime(LocalTime.of(13,0))
          .sessionType(SessionType.STANDARD).status(ScheduleStatus.ACTIVE).startDate(start.minusDays(5)).build();

  when(accessResolver.current()).thenReturn(new AccessContext(UUID.randomUUID(),null,personId,null,Set.of("SUPER_ADMIN"),Set.of()));
  when(walletRepo.findByPersonIdForUpdate(personId)).thenReturn(Optional.of(wallet));
  when(txRepo.findByTypeAndExternalReference(WalletTransactionType.TRAINING_PLAN_PURCHASE,"ref-1")).thenReturn(Optional.empty());
  when(planRepo.findWithLockByTrainingPlanIdAndStatus(planId,TrainingPlanStatus.ACTIVE)).thenReturn(Optional.of(plan));
  when(scheduleRepo.findDetailedForUsage(List.of(scheduleId))).thenReturn(List.of(schedule));
  doThrow(new ApiException(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT))
          .when(roleGuard).checkNoStaffConflictForStudent(personId,List.of(courseId),start,end,StudentEnrollmentStatus.PENDING_START);

  var req=new WalletCommandDTO.TrainingPlanPurchaseRequest(
          personId,planId,start,List.of(new WalletCommandDTO.RecurringScheduleSelection(scheduleId)),"ref-1",null);

  assertThatThrownBy(()->service.purchaseTrainingPlan(req,UUID.randomUUID()))
          .isInstanceOfSatisfying(ApiException.class,ex->
                  assertThat(ex.getErrorCode()).isEqualTo(TrainingErrorCode.COURSE_PARTICIPATION_ROLE_CONFLICT));

  var order=inOrder(roleGuard,walletRepo,planRepo);
  order.verify(roleGuard).lockPerson(personId);
  order.verify(walletRepo).findByPersonIdForUpdate(personId);
  order.verify(planRepo).findWithLockByTrainingPlanIdAndStatus(planId,TrainingPlanStatus.ACTIVE);
  order.verify(roleGuard).checkNoStaffConflictForStudent(personId,List.of(courseId),start,end,StudentEnrollmentStatus.PENDING_START);

  assertThat(wallet.getBalance()).isEqualByComparingTo(BigDecimal.valueOf(500_000));
  verify(txRepo,never()).save(any());
  verify(purchaseRepo,never()).save(any());
  verify(enrollmentRepo,never()).save(any());
 }
}
