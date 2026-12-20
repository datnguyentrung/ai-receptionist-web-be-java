package com.dat.ai_receptionist_web.service.Catalog;

import com.dat.ai_receptionist_web.domain.Catalog.*;
import com.dat.ai_receptionist_web.dto.*;
import com.dat.ai_receptionist_web.dto.Catalog.*;
import com.dat.ai_receptionist_web.enums.Catalog.*;
import com.dat.ai_receptionist_web.enums.Core.ScheduleLevel;
import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import com.dat.ai_receptionist_web.error.*;
import com.dat.ai_receptionist_web.error.code.CatalogErrorCode;
import com.dat.ai_receptionist_web.mapper.Catalog.*;
import com.dat.ai_receptionist_web.repository.Catalog.*;
import com.dat.ai_receptionist_web.repository.Finance.CoursePurchaseRepository;
import com.dat.ai_receptionist_web.repository.Finance.EnrollmentAddonPurchaseRepository;
import com.dat.ai_receptionist_web.repository.Training.*;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@RequiredArgsConstructor
public class TrainingPlanService {
    private final TrainingPlanRepository plans;
    private final CourseRepository courses;
    private final TrainingPlanAddonRepository addons;
    private final CoursePurchaseRepository purchases;
    private final EnrollmentAddonPurchaseRepository addonPurchases;
    private final StudentEnrollmentScheduleRepository enrollmentSchedules;
    private final StudentSessionBookingRepository bookings;
    private final TrainingPlanMapper mapper;
    private final TrainingPlanAddonMapper addonMapper;
    @Autowired(required = false)
    private CurrentAccessContextResolver accessContextResolver;

    @Transactional(readOnly = true)
    public PageResponse<TrainingPlanDTO.SimpleResponse> list(
            TrainingPlanStatus status,
            ScheduleLevel level,
            UUID courseId,
            Pageable pageable
    ) {
        return PageResponse.of(
                plans.findAllFiltered(
                        status,
                        level,
                        courseId,
                        pageable
                ),
                mapper::toSimpleResponse
        );
    }

    @Transactional(readOnly = true)
    public TrainingPlanDTO.SimpleResponse get(UUID id) {
        TrainingPlanDTO.SimpleResponse base = mapper.toSimpleResponse(find(id));
        if (base == null) {
            return null;
        }
        boolean locked = sold(id);
        if (accessContextResolver == null || SecurityUtil.getJwt().isEmpty()) {
            return base.withCapabilities(locked, null);
        }
        AccessContext context = accessContextResolver.current();
        boolean hasAddonPurchases = !locked && addons.findByTrainingPlan_TrainingPlanId(id).stream()
                .anyMatch(a -> addonPurchases.existsByAddon_TrainingPlanAddonId(a.getTrainingPlanAddonId()));
        boolean canUpdate = context.hasPermission(PermissionDefinition.TRAINING_PLAN_UPDATE.getCode());
        boolean canEditStructure = canUpdate && !locked;
        boolean canDelete = context.hasPermission(PermissionDefinition.TRAINING_PLAN_DELETE.getCode())
                && !locked && !hasAddonPurchases;
        return base.withCapabilities(locked, new TrainingPlanDTO.Capabilities(canUpdate, canEditStructure, canDelete));
    }

    @Transactional
    public TrainingPlanDTO.Response create(TrainingPlanDTO.CreateRequest request) {
        validateQuota(request.requiredSessionsPerWeek(), request.standardSessionsPerWeek());
        TrainingPlan entity = new TrainingPlan();
        entity.setCourse(course(request.courseId()));
        mapper.updateEntity(
                request,
                entity
        );
        return detail(plans.save(entity));
    }

    @Transactional
    public TrainingPlanDTO.Response update(
            UUID id,
            TrainingPlanDTO.UpdateRequest request
    ) {
        validateQuota(request.requiredSessionsPerWeek(), request.standardSessionsPerWeek());
        TrainingPlan entity = find(id);
        if (sold(id) && structuralChanged(
                entity,
                request
        )) throw new ApiException(CatalogErrorCode.TRAINING_PLAN_CONFIGURATION_LOCKED);
        entity.setCourse(course(request.courseId()));
        mapper.updateEntity(request, entity);
        return detail(entity);
    }

    @Transactional
    public void delete(UUID id) {
        TrainingPlan plan = find(id);
        if (sold(id)) throw new ApiException(CatalogErrorCode.TRAINING_PLAN_IN_USE);
        var as = addons.findByTrainingPlan_TrainingPlanId(id);
        if (as.stream().anyMatch(a -> addonPurchases.existsByAddon_TrainingPlanAddonId(a.getTrainingPlanAddonId())))
            throw new ApiException(CatalogErrorCode.TRAINING_PLAN_IN_USE);
        addons.deleteAll(as);
        plans.delete(plan);
    }

    TrainingPlan find(UUID id) {
        return plans.findById(id).orElseThrow(() -> new ApiException(CatalogErrorCode.TRAINING_PLAN_NOT_FOUND));
    }

    boolean sold(UUID planId) {
        return purchases.existsByTrainingPlan_TrainingPlanId(planId);
    }

    private TrainingPlanDTO.Response detail(TrainingPlan p) {
        var b = mapper.toResponse(p);
        return new TrainingPlanDTO.Response(
                b.trainingPlanId(),
                b.course(), b.requiredSessionsPerWeek(), b.standardSessionsPerWeek(),
                b.level(),
                b.durationMonths(),
                b.includedSessionCount(),
                b.basePrice(),
                b.finalPrice(),
                b.status(),
                b.createdAt(),
                b.updatedAt(),
                addons.findByTrainingPlan_TrainingPlanId(p.getTrainingPlanId()).stream().map(addonMapper::toSimpleResponse).toList()
        );
    }

    private boolean structuralChanged(
            TrainingPlan p,
            TrainingPlanDTO.UpdateRequest r
    ) {
        return !p.getCourse().getCourseId().equals(r.courseId()) || p.getRequiredSessionsPerWeek() != r.requiredSessionsPerWeek() || p.getStandardSessionsPerWeek() != r.standardSessionsPerWeek() || p.getDurationMonths() != r.durationMonths() ||
                p.getIncludedSessionCount() != r.includedSessionCount() ||
                p.getBasePrice().compareTo(r.basePrice()) != 0 || p.getFinalPrice().compareTo(r.finalPrice()) != 0;
    }
    private Course course(UUID id) { return courses.findById(id).orElseThrow(() -> new ApiException(CatalogErrorCode.COURSE_NOT_FOUND)); }
    private void validateQuota(int required, int standard) {
        if (required < 0 || standard < 0 || (long) required + standard <= 0)
            throw new ApiException(CatalogErrorCode.COURSE_SCHEDULE_CHANGE_CONFLICT, "Weekly quota must be positive");
    }
}
