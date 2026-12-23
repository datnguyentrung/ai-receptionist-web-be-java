package com.dat.ai_receptionist_web.service.Catalog;

import com.dat.ai_receptionist_web.domain.Catalog.CourseSchedule;
import com.dat.ai_receptionist_web.domain.Catalog.CourseScheduleLink;
import com.dat.ai_receptionist_web.dto.Catalog.TrainingPlanRegistrationDTO;
import com.dat.ai_receptionist_web.enums.Catalog.SessionType;
import com.dat.ai_receptionist_web.enums.Catalog.TrainingPlanStatus;
import com.dat.ai_receptionist_web.enums.Core.ScheduleStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CatalogErrorCode;
import com.dat.ai_receptionist_web.mapper.Catalog.CourseMapper;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleLinkRepository;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleRepository;
import com.dat.ai_receptionist_web.repository.Catalog.TrainingPlanRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;

@Service
@RequiredArgsConstructor
public class TrainingPlanRegistrationService {
    private final TrainingPlanRepository planRepository;
    private final CourseScheduleRepository courseScheduleRepository;
    private final CourseScheduleLinkRepository courseScheduleLinkRepository;
    private final CourseMapper courseMapper;
    private final TrainingPlanSchedulePolicy policy;

    @Transactional(readOnly = true)
    @Cacheable(
            value = "trainingPlanCatalog",
            condition = "@cacheFeatureFlags.isEnabled('reference')",
            key = "@cacheEpoch.compositeEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).PLAN, T(com.dat.ai_receptionist_web.cache.CacheDomain).COURSE, T(com.dat.ai_receptionist_web.cache.CacheDomain).SCHEDULE) + ':' + T(com.dat.ai_receptionist_web.util.CacheKeys).tenantPrefix() + ':catalog'",
            cacheManager = "redisCacheManager")
    public List<TrainingPlanRegistrationDTO.CatalogItem> catalog() {
        return planRepository.findByStatusOrderByDurationMonthsAsc(TrainingPlanStatus.ACTIVE).stream().map(p ->
                new TrainingPlanRegistrationDTO.CatalogItem(
                        p.getTrainingPlanId(),
                        p.getDurationMonths() + " tháng",
                        p.getLevel(),
                        p.getDurationMonths(),
                        p.getIncludedSessionCount(),
                        p.getBasePrice(),
                        p.getFinalPrice(),
                        courseMapper.toBriefResponse(p.getCourse()),
                        p.getRequiredSessionsPerWeek(),
                        p.getStandardSessionsPerWeek()
                )).toList();
    }

    @Transactional(readOnly = true)
    @Cacheable(
            value = "trainingPlanOptions",
            condition = "@cacheFeatureFlags.isEnabled('reference')",
            key = "@cacheEpoch.compositeEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).PLAN, T(com.dat.ai_receptionist_web.cache.CacheDomain).COURSE, T(com.dat.ai_receptionist_web.cache.CacheDomain).SCHEDULE) + ':' + T(com.dat.ai_receptionist_web.util.CacheKeys).hash(T(com.dat.ai_receptionist_web.context.TenantContext).requireTenantId(), #id, #start)",
            cacheManager = "redisCacheManager")
    public TrainingPlanRegistrationDTO.RegistrationOptions options(UUID id, LocalDate start) {
        var plan = planRepository.findByTrainingPlanIdAndStatus(id, TrainingPlanStatus.ACTIVE)
                .orElseThrow(() -> new ApiException(CatalogErrorCode.TRAINING_PLAN_NOT_FOUND));
        var end = start.plusMonths(plan.getDurationMonths());
        UUID courseId = plan.getCourse().getCourseId();

        record Candidate(CourseSchedule schedule, SessionType effectiveType) {}
        List<Candidate> candidates = new ArrayList<>();
        Set<UUID> seen = new HashSet<>();

        for (CourseSchedule s : courseScheduleRepository.findActiveOverlappingByCourseIds(
                List.of(courseId), ScheduleStatus.ACTIVE, start, end)) {
            if (policy.applies(plan, s, start, end) && seen.add(s.getCourseScheduleId())) {
                candidates.add(new Candidate(s, s.getSessionType()));
            }
        }
        for (CourseScheduleLink link : courseScheduleLinkRepository.findActiveOverlappingByCourseId(
                courseId, ScheduleStatus.ACTIVE, start, end)) {
            CourseSchedule s = link.getCourseSchedule();
            if (policy.applies(plan, s, link, start, end) && seen.add(s.getCourseScheduleId())) {
                candidates.add(new Candidate(s, policy.effectiveSessionType(s, link)));
            }
        }

        var groups = Arrays.stream(SessionType.values())
                .filter(t -> policy.quota(plan, t) > 0)
                .map(type -> new TrainingPlanRegistrationDTO.ScheduleGroup(
                        type.name() + " · " + policy.quota(plan, type) + " buổi/tuần",
                        type,
                        policy.quota(plan, type),
                        candidates.stream()
                                .filter(c -> c.effectiveType() == type)
                                .map(c -> new TrainingPlanRegistrationDTO.ScheduleOption(
                                        c.schedule().getCourseScheduleId(),
                                        c.schedule().getCourse().getCourseId(),
                                        c.schedule().getCourse().getName(),
                                        c.schedule().getBranch().getName(),
                                        c.schedule().getWeekday().name(),
                                        c.schedule().getStartTime(),
                                        c.schedule().getEndTime(),
                                        type
                                )).toList()
                )).toList();

        return new TrainingPlanRegistrationDTO.RegistrationOptions(id, start, end, groups);
    }
}
