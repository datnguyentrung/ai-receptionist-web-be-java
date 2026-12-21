package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.cache.CachedLoader;
import com.dat.ai_receptionist_web.cache.TenantCacheEpoch;
import com.dat.ai_receptionist_web.domain.Marketing.*;
import com.dat.ai_receptionist_web.dto.Marketing.*;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingAnalyticsDTO.*;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.mapper.Marketing.MarketingTargetMapper;
import com.dat.ai_receptionist_web.repository.Marketing.*;
import com.dat.ai_receptionist_web.enums.Marketing.*;
import com.dat.ai_receptionist_web.util.CacheKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;
import static com.dat.ai_receptionist_web.service.Marketing.MarketingAccessService.*;
@Service
@Slf4j
@RequiredArgsConstructor
public class MarketingTargetService {
    private static final String CACHE_NAME = "marketingAnalytics";
    private static final String[] CACHE_FLAGS = {"marketing"};
    private final MarketingTargetRepository repository;
    private final MarketingTargetMapper mapper;
    private final MarketingAnalyticsRepository analytics;
    private final MarketingAccessService access;
    @Autowired(required = false)
    private com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine notificationEngine;
    @Autowired(required = false)
    private CachedLoader cachedLoader;
    @Autowired(required = false)
    private TenantCacheEpoch cacheEpoch;
    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;
    public PageResponse<MarketingTargetDTO.Response> list(Pageable page) {
        return PageResponse.of(repository.findAll(access.scoped(),access.page(page,Set.of("periodStart","periodEnd","targetType",
        "scope"))),mapper::toResponse);
    }
    public TargetStatistics statistics() {
        String scope = viewerScopeHash();
        return cached("targetStats", scope, () -> analytics.targetStatistics(access.tenant(), access.administrator() ? null : access.actor()), TargetStatistics.class);
    }
    public MarketingTargetDTO.Response get(UUID id) {
        return mapper.toResponse(find(id));
    }
    @Transactional
    public MarketingTargetDTO.Response create(MarketingTargetDTO.CreateRequest r) {
        lock();
        var e=new MarketingTarget();
        apply(e,r);
        MarketingTarget saved = repository.save(e);
        bumpMarketingEpoch();
        publishTargetNotification(saved, com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode.MARKETING_TARGET_ASSIGNED, "MK01:" + saved.getMarketingTargetId());
        return mapper.toResponse(saved);
    }
    @Transactional
    public MarketingTargetDTO.Response update(UUID id,MarketingTargetDTO.CreateRequest r) {
        lock();
        var e=find(id);
        if(!e.getPeriodStart().isAfter(LocalDate.now()))throw conflict("Started KPI is immutable");
        int oldVal = e.getTargetValue();
        MarketingTargetType oldType = e.getTargetType();
        LocalDate oldStart = e.getPeriodStart();
        LocalDate oldEnd = e.getPeriodEnd();
        apply(e,r);
        bumpMarketingEpoch();
        if (oldVal != e.getTargetValue() || oldType != e.getTargetType() || !Objects.equals(oldStart, e.getPeriodStart()) || !Objects.equals(oldEnd, e.getPeriodEnd())) {
            publishTargetNotification(e, com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode.MARKETING_TARGET_CHANGED, "MK02:" + e.getMarketingTargetId() + ":" + System.currentTimeMillis());
        }
        return mapper.toResponse(e);
    }

    private void publishTargetNotification(
            MarketingTarget target,
            com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode eventCode,
            String occKey) {
        if (notificationEngine == null || target.getMarketingTargetId() == null) {
            return;
        }
        com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients recipients = target.getUser() != null
                ? com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients.user(target.getUser().getUserId())
                : com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients.permissions("MARKETING_TARGET_READ");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("marketingTargetId", target.getMarketingTargetId());
        if (target.getMarketingTeam() != null) {
            payload.put("marketingTeamId", target.getMarketingTeam().getMarketingTeamId());
        }
        String periodLabel = com.dat.ai_receptionist_web.service.Notification.engine.NotificationFormatters.formatDate(target.getPeriodStart())
                + " - " + com.dat.ai_receptionist_web.service.Notification.engine.NotificationFormatters.formatDate(target.getPeriodEnd());
        notificationEngine.publish(new com.dat.ai_receptionist_web.service.Notification.engine.GenericNotificationCommand(
                eventCode,
                null,
                target.getMarketingTargetId().toString(),
                occKey,
                recipients,
                Map.of(
                        "targetTypeLabel", target.getTargetType().name(),
                        "periodLabel", periodLabel,
                        "targetValue", target.getTargetValue()),
                payload,
                null));
    }
    @Transactional
    public void delete(UUID id) {
        access.requireAdministrator();
        lock();
        var e=find(id);
        if(!e.getPeriodStart().isAfter(LocalDate.now()))throw conflict("Started KPI must be retained");
        repository.delete(e);
        bumpMarketingEpoch();
    }
    public List<MarketingTargetDTO.Response> effective(UUID userId,LocalDate date) {
        access.requireAnalyticsScope(null,userId);
        access.historicalUser(userId);
        return effectiveEntities(userId,date).stream().map(mapper::toResponse).toList();
    }
    public List<Progress> userProgress(UUID userId,LocalDate date) {
        access.requireAnalyticsScope(null,userId);
        access.historicalUser(userId);
        return progressRows(effectiveEntities(userId,date),userId);
    }

    // The staff detail service has already checked the user and tenant scope.
    List<StaffKpiItem> staffProgressForAuthorizedUser(UUID userId, LocalDate date) {
        var rows = effectiveEntities(userId, date);
        var actuals = userTargetActuals(rows, userId);
        return rows.stream().map(target -> {
            var id = target.getMarketingTargetId();
            Long actual = actuals.get(id);
            return new StaffKpiItem(id, target.getTargetType(), target.getPeriodType(), target.getScope(),
                    target.getPeriodStart(), target.getPeriodEnd(), target.getTargetValue(), actual,
                    actual == null ? null : 100.0 * actual / target.getTargetValue());
        }).toList();
    }
    @SuppressWarnings("unchecked")
    public PageResponse<Progress> progress(UUID teamId,Pageable page) {
        if(teamId!=null)access.team(teamId,false);
        var normalizedPage=access.page(page,Set.of("periodStart","periodEnd","targetType","scope"));
        String argsHash=CacheKeys.hash(viewerScopeHash(),teamId,CacheKeys.pageable(normalizedPage));
        return cached("targetProgress",argsHash,()-> {
            Specification<MarketingTarget> s=access.scoped();
            if(teamId!=null)s=s.and((r,q,b)->b.equal(r.get("marketingTeam").get("marketingTeamId"),teamId));
            var rows=repository.findAll(s,normalizedPage);
            return PageResponse.of(new org.springframework.data.domain.PageImpl<>(progressRows(rows.getContent(),null),rows.getPageable(),
            rows.getTotalElements()));
        },PageResponse.class);
    }
    @SuppressWarnings("unchecked")
    public List<Progress> applicable(LocalDate date,UUID teamId,UUID userId) {
        if(userId!=null)return userProgress(userId,date);
        if(teamId!=null) {
            access.team(teamId,false);
        }
        String argsHash=CacheKeys.hash(viewerScopeHash(),date,teamId);
        return cached("targetApplicable",argsHash,()-> {
            Specification<MarketingTarget> s=access.<MarketingTarget>scoped().and((r,q,b)->b.and(b.lessThanOrEqualTo(r.get("periodStart"),
            date),b.greaterThan(r.get("periodEnd"),date),b.equal(r.get("scope"),teamId==null?MarketingTargetScope.TENANT:MarketingTargetScope.TEAM)));
            if(teamId!=null) {
                s=s.and((r,q,b)->b.equal(r.get("marketingTeam").get("marketingTeamId"),teamId));
            }
            return progressRows(repository.findAll(s,PageRequest.of(0,100)).getContent(),null);
        },List.class);
    }
    private List<MarketingTarget> effectiveEntities(UUID userId,LocalDate date) {
        var d=date==null?LocalDate.now():date;
        Specification<MarketingTarget> s=access.<MarketingTarget>scoped().and((r,q,b)->b.and(b.lessThanOrEqualTo(r.get("periodStart"),
        d),b.greaterThan(r.get("periodEnd"),d),b.or(b.equal(r.get("scope"),MarketingTargetScope.USER_DEFAULT),b.and(b.equal(r.get("scope"),
        MarketingTargetScope.USER),b.equal(r.get("user").get("userId"),userId)))));
        var rows=repository.findAll(s);
        boolean eligible=rows.stream().anyMatch(e -> e.getScope() == MarketingTargetScope.USER_DEFAULT)
                && analytics.participant(access.tenant(),userId);
        return rows.stream().filter(e->e.getScope()==MarketingTargetScope.USER||(eligible&&rows.stream().noneMatch(o->o.getScope()==MarketingTargetScope.USER&&o.getTargetType()==e.getTargetType()&&o.getPeriodType()==e.getPeriodType()&&o.getPeriodStart().equals(e.getPeriodStart())&&o.getPeriodEnd().equals(e.getPeriodEnd())))).toList();
    }
    private List<Progress> progressRows(List<MarketingTarget> rows,UUID effectiveUser) {
        var actuals=userTargetActuals(rows,effectiveUser);
        return rows.stream().map(e-> {
            if(e.getScope()==MarketingTargetScope.USER_DEFAULT&&effectiveUser==null)return new Progress(mapper.toResponse(e),
            null,null,null,"REQUIRES_USER");
            Long actual=actuals.get(e.getMarketingTargetId());
            if(actual==null)return new Progress(mapper.toResponse(e),null,null,null,"UNAVAILABLE");
            return new Progress(mapper.toResponse(e),actual,100.0*actual/e.getTargetValue(),Math.max(0,e.getTargetValue()-actual),
            actual>=e.getTargetValue()?"COMPLETED":"IN_PROGRESS");
        }).toList();
    }

    private Map<UUID, Long> userTargetActuals(List<MarketingTarget> rows, UUID effectiveUser) {
        return analytics.targetActuals(access.tenant(),
                rows.stream().map(MarketingTarget::getMarketingTargetId).toList(), effectiveUser);
    }
    private MarketingTarget find(UUID id) {
        return repository.findOne(access.<MarketingTarget>scoped().and((r,q,b)->b.equal(r.get("marketingTargetId"),id))).orElseThrow(MarketingAccessService::missing);
    }
    private void lock() {
        repository.acquireAdvisoryLock(access.tenant()+":marketing-target");
    }
    private void apply(MarketingTarget e,MarketingTargetDTO.CreateRequest r) {
        access.requireAdministrator();
        if(!r.periodEnd().isAfter(r.periodStart()))throw invalid("Invalid KPI period");
        boolean team=r.scope()==MarketingTargetScope.TEAM,user=r.scope()==MarketingTargetScope.USER;
        if(team!=(r.marketingTeamId()!=null)||user!=(r.userId()!=null))throw invalid("KPI scope and subject differ");
        LocalDate expected=switch(r.periodType()) {
            case WEEKLY-> {
                if(r.periodStart().getDayOfWeek()!=DayOfWeek.MONDAY)throw invalid("Weekly KPI starts on Monday");
                yield r.periodStart().plusWeeks(1);
            }
            case MONTHLY-> {
                if(r.periodStart().getDayOfMonth()!=1)throw invalid("Monthly KPI starts on day one");
                yield r.periodStart().plusMonths(1);
            }
            case QUARTERLY-> {
                if(r.periodStart().getDayOfMonth()!=1||(r.periodStart().getMonthValue()-1)%3!=0)throw invalid("Invalid quarter start");
                yield r.periodStart().plusMonths(3);
            }
            case CUSTOM->r.periodEnd();
        };
        if(!expected.equals(r.periodEnd()))throw invalid("KPI period does not match calendar boundaries");
        Specification<MarketingTarget> s=access.<MarketingTarget>scoped().and((root,q,b)-> {
            var p=new ArrayList<jakarta.persistence.criteria.Predicate>();
            p.add(b.equal(root.get("scope"),r.scope()));
            p.add(b.equal(root.get("targetType"),r.targetType()));
            p.add(b.equal(root.get("periodType"),r.periodType()));
            p.add(b.lessThan(root.get("periodStart"),r.periodEnd()));
            p.add(b.greaterThan(root.get("periodEnd"),r.periodStart()));
            if(e.getMarketingTargetId()!=null)p.add(b.notEqual(root.get("marketingTargetId"),e.getMarketingTargetId()));
            if(team)p.add(b.equal(root.get("marketingTeam").get("marketingTeamId"),r.marketingTeamId()));
            if(user)p.add(b.equal(root.get("user").get("userId"),r.userId()));
            return b.and(p.toArray(jakarta.persistence.criteria.Predicate[]::new));
        });
        if(repository.exists(s))throw conflict("Overlapping KPI period");
        e.setScope(r.scope());
        e.setMarketingTeam(access.team(r.marketingTeamId(),true));
        e.setUser(user?access.user(r.userId()):null);
        e.setTargetType(r.targetType());
        e.setPeriodType(r.periodType());
        e.setPeriodStart(r.periodStart());
        e.setPeriodEnd(r.periodEnd());
        e.setTargetValue(r.targetValue());
    }

    private void bumpMarketingEpoch() {
        if (cacheInvalidator != null) {
            cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.MARKETING);
        }
    }

    private String viewerScopeHash() {
        return CacheKeys.hash(access.administrator() ? "ADMIN" : access.actor());
    }

    private <T> T cached(String op, String argsHash, Supplier<T> loader, Class<T> type) {
        if (cachedLoader == null) {
            return loader.get();
        }
        UUID tenantId = access.tenant();
        String baseKey = "tenant:%s:%s:%s:%s".formatted(tenantId, CacheDomain.MARKETING.key(), op, argsHash);
        Supplier<String> epochSupplier = cacheEpoch == null
                ? () -> TenantCacheEpoch.UNAVAILABLE_TOKEN
                : () -> cacheEpoch.compositeEpoch(tenantId, CacheDomain.MARKETING);
        return cachedLoader.load(CACHE_FLAGS, CACHE_NAME, epochSupplier, baseKey, loader, type);
    }
}
