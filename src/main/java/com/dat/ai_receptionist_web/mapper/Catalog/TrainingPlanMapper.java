package com.dat.ai_receptionist_web.mapper.Catalog;

import com.dat.ai_receptionist_web.domain.Catalog.TrainingPlan;
import com.dat.ai_receptionist_web.dto.Catalog.TrainingPlanDTO;
import org.mapstruct.*;

@Mapper(componentModel = "spring", uses = CourseMapper.class)
public interface TrainingPlanMapper {
    TrainingPlanDTO.BriefResponse toBriefResponse(TrainingPlan entity);
    @Mapping(target = "configurationLocked", ignore = true)
    @Mapping(target = "capabilities", ignore = true)
    TrainingPlanDTO.SimpleResponse toSimpleResponse(TrainingPlan entity);
    @Mapping(target = "addons", ignore = true)
    TrainingPlanDTO.Response toResponse(TrainingPlan entity);
    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "requiredSessionsPerWeek", source = "requiredSessionsPerWeek") @Mapping(target = "standardSessionsPerWeek", source = "standardSessionsPerWeek") @Mapping(target = "durationMonths", source = "durationMonths")
    @Mapping(target = "includedSessionCount", source = "includedSessionCount") @Mapping(target = "basePrice", source = "basePrice") @Mapping(target = "finalPrice", source = "finalPrice") @Mapping(target = "status", source = "status")
    void updateEntity(TrainingPlanDTO.CreateRequest request, @MappingTarget TrainingPlan entity);
    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "requiredSessionsPerWeek", source = "requiredSessionsPerWeek") @Mapping(target = "standardSessionsPerWeek", source = "standardSessionsPerWeek") @Mapping(target = "durationMonths", source = "durationMonths")
    @Mapping(target = "includedSessionCount", source = "includedSessionCount") @Mapping(target = "basePrice", source = "basePrice") @Mapping(target = "finalPrice", source = "finalPrice") @Mapping(target = "status", source = "status")
    void updateEntity(TrainingPlanDTO.UpdateRequest request, @MappingTarget TrainingPlan entity);
}
