package com.dat.ai_receptionist_web.mapper.Training;

import com.dat.ai_receptionist_web.domain.Training.LeaveRequest;
import com.dat.ai_receptionist_web.dto.Training.LeaveRequestDTO;
import com.dat.ai_receptionist_web.mapper.Core.PersonMapper;
import com.dat.ai_receptionist_web.mapper.Security.UserMapper;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring", uses = {PersonMapper.class, ClassSessionMapper.class, UserMapper.class})
public interface LeaveRequestMapper {
    @Mapping(target = "studentEnrollmentId", source = "studentEnrollment.studentEnrollmentId")
    @Mapping(target = "trainingPlanLabel", expression = "java(resolveTrainingPlanLabel(entity))")
    LeaveRequestDTO.Response toResponse(LeaveRequest entity);

    LeaveRequestDTO.SimpleResponse toSimpleResponse(LeaveRequest entity);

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
