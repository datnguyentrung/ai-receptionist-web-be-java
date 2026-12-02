package com.dat.ai_receptionist_web.mapper.Crm;

import com.dat.ai_receptionist_web.domain.Crm.TrialRegistration;
import com.dat.ai_receptionist_web.dto.Crm.TrialRegistrationDTO;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;

@Mapper(componentModel = "spring")
public interface TrialRegistrationMapper {
    @Mapping(target = "leadId", source = "lead.leadId")
    @Mapping(target = "leadFullName", source = "lead.fullName")
    @Mapping(target = "leadPhoneNumber", source = "lead.phoneNumber")
    @Mapping(target = "classSessionId", source = "classSession.classSessionId")
    @Mapping(target = "sessionDate", source = "classSession.sessionDate")
    @Mapping(target = "startTime", source = "classSession.startTime")
    @Mapping(target = "endTime", source = "classSession.endTime")
    @Mapping(target = "courseId", source = "classSession.course.courseId")
    @Mapping(target = "courseName", source = "classSession.course.name")
    @Mapping(target = "branchId", source = "classSession.scheduleSnapshot.branchId")
    @Mapping(target = "branchName", ignore = true)
    @Mapping(target = "shift", source = "classSession.scheduleSnapshot.sessionType")
    @Mapping(target = "weekday", source = "classSession.scheduleSnapshot.weekday")
    @Mapping(target = "scheduleLevel", source = "classSession.scheduleSnapshot.level")
    @Mapping(target = "location", source = "classSession.scheduleSnapshot.location")
    @Mapping(target = "coachPersonId", source = "coachPerson.personId")
    @Mapping(target = "coachPersonName", source = "coachPerson.fullName")
    TrialRegistrationDTO.Response toResponse(TrialRegistration entity);

    @Mapping(target = "leadId", source = "lead.leadId")
    @Mapping(target = "leadFullName", source = "lead.fullName")
    @Mapping(target = "leadPhoneNumber", source = "lead.phoneNumber")
    @Mapping(target = "classSessionId", source = "classSession.classSessionId")
    @Mapping(target = "sessionDate", source = "classSession.sessionDate")
    @Mapping(target = "startTime", source = "classSession.startTime")
    @Mapping(target = "endTime", source = "classSession.endTime")
    @Mapping(target = "courseId", source = "classSession.course.courseId")
    @Mapping(target = "courseName", source = "classSession.course.name")
    @Mapping(target = "branchId", source = "classSession.scheduleSnapshot.branchId")
    @Mapping(target = "branchName", ignore = true)
    @Mapping(target = "shift", source = "classSession.scheduleSnapshot.sessionType")
    @Mapping(target = "weekday", source = "classSession.scheduleSnapshot.weekday")
    @Mapping(target = "scheduleLevel", source = "classSession.scheduleSnapshot.level")
    @Mapping(target = "location", source = "classSession.scheduleSnapshot.location")
    @Mapping(target = "coachPersonId", source = "coachPerson.personId")
    @Mapping(target = "coachPersonName", source = "coachPerson.fullName")
    TrialRegistrationDTO.SimpleResponse toSimpleResponse(TrialRegistration entity);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "status", source = "status")
    @Mapping(target = "checkedInAt", source = "checkedInAt")
    @Mapping(target = "coachFeedback", source = "coachFeedback")
    @Mapping(target = "outcomeNote", source = "outcomeNote")
    void updateEntity(TrialRegistrationDTO.CreateRequest request, @MappingTarget TrialRegistration entity);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "status", source = "status")
    @Mapping(target = "checkedInAt", source = "checkedInAt")
    @Mapping(target = "coachFeedback", source = "coachFeedback")
    @Mapping(target = "outcomeNote", source = "outcomeNote")
    void updateEntity(TrialRegistrationDTO.UpdateRequest request, @MappingTarget TrialRegistration entity);
}
