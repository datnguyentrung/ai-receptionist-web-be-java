package com.dat.ai_receptionist_web.service.Catalog;
import com.dat.ai_receptionist_web.domain.Catalog.*;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CatalogErrorCode;
import org.springframework.stereotype.Component;
import java.time.LocalDate;
import java.util.*;
@Component
public class TrainingPlanSchedulePolicy {
 public int quota(TrainingPlan plan, SessionType type) {
  return type == SessionType.REQUIRED ? plan.getRequiredSessionsPerWeek() : plan.getStandardSessionsPerWeek();
 }
 public boolean applies(TrainingPlan plan, CourseSchedule schedule, LocalDate from, LocalDate to) {
  return plan != null && plan.getCourse().getCourseId().equals(schedule.getCourse().getCourseId())
   && schedule.getStatus() == ScheduleStatus.ACTIVE && !schedule.getStartDate().isAfter(from)
   && (schedule.getEndDate()==null || !schedule.getEndDate().isBefore(to));
 }
 public void validateSelections(TrainingPlan plan, List<CourseSchedule> schedules, LocalDate from, LocalDate to) {
  Set<UUID> ids=new HashSet<>();
  for(var s:schedules) if(!ids.add(s.getCourseScheduleId()) || !applies(plan,s,from,to)) fail();
  for(var type:SessionType.values()) if(schedules.stream().filter(s->s.getSessionType()==type).count()!=quota(plan,type)) fail();
 }
 private void fail(){throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT,"Schedules do not meet plan quotas");}
}
