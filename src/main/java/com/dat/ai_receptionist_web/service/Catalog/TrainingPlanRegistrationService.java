package com.dat.ai_receptionist_web.service.Catalog;
import com.dat.ai_receptionist_web.dto.Catalog.TrainingPlanRegistrationDTO;
import com.dat.ai_receptionist_web.enums.Catalog.*;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import com.dat.ai_receptionist_web.repository.Catalog.*;
import com.dat.ai_receptionist_web.mapper.Catalog.CourseMapper;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CatalogErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;import java.util.*;
@Service @RequiredArgsConstructor
public class TrainingPlanRegistrationService {
 private final TrainingPlanRepository planRepository;
 private final CourseScheduleRepository courseScheduleRepository;
 private final CourseMapper courseMapper;
 private final TrainingPlanSchedulePolicy policy;
 @Transactional(readOnly=true)
 public List<TrainingPlanRegistrationDTO.CatalogItem> catalog(){
  return planRepository.findByStatusOrderByDurationMonthsAsc(TrainingPlanStatus.ACTIVE).stream().map(p->
   new TrainingPlanRegistrationDTO.CatalogItem(p.getTrainingPlanId(),p.getDurationMonths()+" tháng",p.getLevel(),p.getDurationMonths(),p.getIncludedSessionCount(),p.getBasePrice(),p.getFinalPrice(),courseMapper.toBriefResponse(p.getCourse()),p.getRequiredSessionsPerWeek(),p.getStandardSessionsPerWeek())).toList();
 }
 @Transactional(readOnly=true)
 public TrainingPlanRegistrationDTO.RegistrationOptions options(UUID id,LocalDate start){
  var plan=planRepository.findByTrainingPlanIdAndStatus(id,TrainingPlanStatus.ACTIVE).orElseThrow(()->new ApiException(CatalogErrorCode.TRAINING_PLAN_NOT_FOUND));
  var end=start.plusMonths(plan.getDurationMonths());
  var schedules=courseScheduleRepository.findActiveOverlappingByCourseIds(List.of(plan.getCourse().getCourseId()),ScheduleStatus.ACTIVE,start,end)
   .stream().filter(s -> policy.applies(plan,s,start,end)).toList();
  var groups=Arrays.stream(SessionType.values()).filter(t->policy.quota(plan,t)>0).map(type->
   new TrainingPlanRegistrationDTO.ScheduleGroup(type.name()+" · "+policy.quota(plan,type)+" buổi/tuần",type,policy.quota(plan,type),schedules.stream().filter(s->s.getSessionType()==type).map(s->{var c=s.getClassSchedule();return new TrainingPlanRegistrationDTO.ScheduleOption(s.getCourseScheduleId(),s.getCourse().getCourseId(),s.getCourse().getName(),c.getBranch().getName(),c.getWeekday().name(),c.getStartTime(),c.getEndTime(),type);}).toList())).toList();
  return new TrainingPlanRegistrationDTO.RegistrationOptions(id,start,end,groups);
 }
}
