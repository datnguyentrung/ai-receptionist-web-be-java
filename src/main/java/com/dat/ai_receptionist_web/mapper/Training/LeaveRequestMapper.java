package com.dat.ai_receptionist_web.mapper.Training;

import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.domain.Training.LeaveRequest;
import com.dat.ai_receptionist_web.dto.Training.LeaveRequestDTO;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.mapper.Core.PersonMapper;
import com.dat.ai_receptionist_web.mapper.Security.UserMapper;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring", uses = {PersonMapper.class, ClassSessionMapper.class, UserMapper.class})
public interface LeaveRequestMapper {
    @Mapping(target = "studentEnrollmentId", source = "studentEnrollment.studentEnrollmentId")
    @Mapping(target = "trainingPlanLabel", expression = "java(resolveTrainingPlanLabel(entity))")
    @Mapping(target = "leaveLocationName", expression = "java(resolveLocationName(entity.getClassSession()))")
    @Mapping(target = "leaveSessionType", expression = "java(resolveSessionType(entity.getClassSession()))")
    @Mapping(target = "makeupLocationName", expression = "java(resolveLocationName(entity.getMakeupClassSession()))")
    @Mapping(target = "makeupSessionType", expression = "java(resolveSessionType(entity.getMakeupClassSession()))")
    @Mapping(target = "capabilities", ignore = true)
    LeaveRequestDTO.Response toResponse(LeaveRequest entity);

    @Mapping(target = "capabilities", ignore = true)
    LeaveRequestDTO.SimpleResponse toSimpleResponse(LeaveRequest entity);

    default String resolveLocationName(ClassSession session) {
        if (session == null || session.getScheduleSnapshot() == null || session.getScheduleSnapshot().getLocation() == null) {
            return null;
        }
        return session.getScheduleSnapshot().getLocation().name();
    }

    default SessionType resolveSessionType(ClassSession session) {
        if (session == null || session.getScheduleSnapshot() == null) {
            return null;
        }
        return session.getScheduleSnapshot().getSessionType();
    }

    default String resolveTrainingPlanLabel(LeaveRequest entity) {
        if (entity == null || entity.getStudentEnrollment() == null) return null;
        var purchase = entity.getStudentEnrollment().getCoursePurchase();
        if (purchase == null || purchase.getTrainingPlan() == null) return null;
        var plan = purchase.getTrainingPlan();
        var courseName = plan.getCourse() != null ? plan.getCourse().getName() : null;
        if (courseName == null) return plan.getDurationMonths() + " tháng";
        return courseName + " · " + plan.getDurationMonths() + " tháng";
    }
}
