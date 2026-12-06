package com.dat.ai_receptionist_web.service.Training;
import com.dat.ai_receptionist_web.domain.Catalog.*;import com.dat.ai_receptionist_web.domain.Finance.*;import com.dat.ai_receptionist_web.domain.Training.*;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;import com.dat.ai_receptionist_web.repository.Finance.EnrollmentAddonPurchaseRepository;import com.dat.ai_receptionist_web.repository.Training.StudentSessionBookingRepository;
import org.junit.jupiter.api.Test;import java.time.*;import java.util.*;import static org.assertj.core.api.Assertions.*;import static org.mockito.Mockito.*;
class CourseOwnedQuotaTest {
 @Test void addonsIncreaseOnlyStandardQuota(){
 var addons=mock(EnrollmentAddonPurchaseRepository.class);var service=new EnrollmentQuotaService(addons,mock(StudentSessionBookingRepository.class));
 var plan=TrainingPlan.builder().requiredSessionsPerWeek(1).standardSessionsPerWeek(2).build();var enrollment=StudentEnrollment.builder().studentEnrollmentId(UUID.randomUUID()).coursePurchase(CoursePurchase.builder().trainingPlan(plan).build()).build();
 when(addons.findEffectiveForWeek(any(),any(),any())).thenReturn(List.of(EnrollmentAddonPurchase.builder().addon(TrainingPlanAddon.builder().extraSessionsPerWeek(3).build()).build()));
 assertThat(service.weeklyQuota(enrollment,LocalDate.now(),SessionType.REQUIRED)).isEqualTo(1);
 verifyNoInteractions(addons);
 assertThat(service.weeklyQuota(enrollment,LocalDate.now(),SessionType.STANDARD)).isEqualTo(5);
 }
}
