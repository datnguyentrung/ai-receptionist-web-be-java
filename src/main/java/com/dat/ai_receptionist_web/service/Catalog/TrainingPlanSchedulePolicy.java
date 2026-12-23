package com.dat.ai_receptionist_web.service.Catalog;

import com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule;
import com.dat.ai_receptionist_web.domain.Catalog.CourseScheduleLink;
import com.dat.ai_receptionist_web.domain.Catalog.TrainingPlan;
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
        return applies(plan, schedule, null, from, to);
    }

    public boolean applies(
            TrainingPlan plan,
            CourseSchedule schedule,
            CourseScheduleLink link,
            LocalDate from,
            LocalDate to) {
        if (plan == null || schedule == null || schedule.getStatus() != ScheduleStatus.ACTIVE) {
            return false;
        }
        if (schedule.getStartDate().isAfter(from)
                || (schedule.getEndDate() != null && schedule.getEndDate().isBefore(to))) {
            return false;
        }
        UUID planCourseId = plan.getCourse().getCourseId();
        if (planCourseId.equals(schedule.getCourse().getCourseId())) {
            return true;
        }
        return link != null
                && planCourseId.equals(link.getCourse().getCourseId())
                && schedule.getCourseScheduleId().equals(link.getCourseSchedule().getCourseScheduleId())
                && link.coversPeriod(from, to);
    }

    public SessionType effectiveSessionType(CourseSchedule schedule, CourseScheduleLink link) {
        return link != null ? link.getSessionType() : schedule.getSessionType();
    }

    public void validateSelections(TrainingPlan plan, List<CourseSchedule> schedules, LocalDate from, LocalDate to) {
        validateSelections(plan, schedules, Map.of(), from, to);
    }

    public void validateSelections(
            TrainingPlan plan,
            List<CourseSchedule> schedules,
            Map<UUID, CourseScheduleLink> linksByScheduleId,
            LocalDate from,
            LocalDate to) {
        Set<UUID> ids = new HashSet<>();
        for (var s : schedules) {
            CourseScheduleLink link = linksByScheduleId == null ? null : linksByScheduleId.get(s.getCourseScheduleId());
            if (!ids.add(s.getCourseScheduleId()) || !applies(plan, s, link, from, to)) {
                fail();
            }
        }
        for (var type : SessionType.values()) {
            long count = schedules.stream()
                    .filter(s -> {
                        CourseScheduleLink link = linksByScheduleId == null ? null : linksByScheduleId.get(s.getCourseScheduleId());
                        return effectiveSessionType(s, link) == type;
                    })
                    .count();
            if (count != quota(plan, type)) {
                fail();
            }
        }
    }

    private void fail() {
        throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT, "Schedules do not meet plan quotas");
    }
}
