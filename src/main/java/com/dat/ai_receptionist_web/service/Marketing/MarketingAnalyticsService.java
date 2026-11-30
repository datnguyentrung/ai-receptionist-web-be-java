package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.dto.Marketing.MarketingAnalyticsDTO.*;
import com.dat.ai_receptionist_web.repository.Marketing.MarketingAnalyticsRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
@Service
@RequiredArgsConstructor
@Transactional(readOnly=true)
public class MarketingAnalyticsService {
    private final MarketingAnalyticsRepository repository;
    private final MarketingAccessService access;
    private final MarketingTargetService targets;
    private final MarketingContentService contents;
    @org.springframework.beans.factory.annotation.Value("${marketing.alerts.accept-minutes:30}")
    private int acceptMinutes;
    @org.springframework.beans.factory.annotation.Value("${marketing.alerts.follow-up-hours:24}")
    private int followUpHours;
    @org.springframework.beans.factory.annotation.Value("${marketing.alerts.reassign-hours:48}")
    private int reassignHours;
    @org.springframework.beans.factory.annotation.Value("${marketing.alerts.trial-follow-up-hours:24}")
    private int trialHours;
    @org.springframework.beans.factory.annotation.Value("${marketing.alerts.decline-percentage:30}")
    private int declinePercentage;
    @org.springframework.beans.factory.annotation.Value("${marketing.alerts.minimum-comparison-sample:10}")
    private int minimumComparisonSample;
    public Filter normalize(Filter f) {
        LocalDate from=f.fromDate()==null?LocalDate.now().withDayOfMonth(1):f.fromDate();
        LocalDate to=f.toDate()==null?LocalDate.now().plusDays(1):f.toDate();
        if(!to.isAfter(from)||ChronoUnit.DAYS.between(from,to)>366)throw MarketingAccessService.invalid("Use a half-open date range of at most 366 days");
        if(f.branchId()!=null)throw MarketingAccessService.invalid("Branch attribution is unavailable for Marketing metrics");
        access.requireAnalyticsScope(f.teamId(),f.userId());
        if(f.teamId()!=null)access.team(f.teamId(),false);
        if(f.userId()!=null)access.historicalUser(f.userId());
        if(f.granularity()!=null&&!Set.of("DAILY","WEEKLY","MONTHLY").contains(f.granularity()))throw MarketingAccessService.invalid("Unsupported granularity");
        return new Filter(from,to,f.teamId(),f.userId(),null,f.platform(),f.acquisitionSource(),f.registrationChannel(),
        f.granularity(),f.comparePreviousPeriod());
    }
    public Overview overview(Filter request) {
        var f=normalize(request);
        var p=repository.params(access.tenant(),f.fromDate(),f.toDate(),f);
        Recruitment previous=null;
        Content previousContent=null;
        Referral previousReferral=null;
        if(Boolean.TRUE.equals(f.comparePreviousPeriod())) {
            long days=ChronoUnit.DAYS.between(f.fromDate(),f.toDate());
            var old=repository.params(access.tenant(),f.fromDate().minusDays(days),f.fromDate(),f);
            previous=repository.recruitment(old);
            previousContent=repository.content(old);
            previousReferral=repository.referral(old);
        }
        var recruitment=repository.recruitment(p);
        var anchor=(LocalDate)p.getValue("anchor");
        var kpi=targets.applicable(anchor,f.teamId(),f.userId());
        var recruitmentKpi=kpi.stream().filter(progress->progress.target().targetType()==com.dat.ai_receptionist_web.enums.Marketing.MarketingTargetType.PAID_ENROLLMENT&&progress.target().periodType()==com.dat.ai_receptionist_web.enums.Marketing.MarketingTargetPeriod.MONTHLY).findFirst().orElse(null);
        return new Overview(f.fromDate(),f.toDate(),recruitment,repository.content(p),repository.referral(p),previous,previousContent,
        previousReferral,kpi,recruitment.leadCount()==0?null:100.0*recruitment.paidEnrollmentCount()/recruitment.leadCount(),
        recruitmentKpi==null?null:(long)recruitmentKpi.target().targetValue(),recruitmentKpi==null?null:recruitmentKpi.completionPercentage(),
        repository.personnelBehindKpi(p), "FIRST_LIFETIME_APPROVED_TRAINING_PLAN_PURCHASE_WITH_VALID_ENROLLMENT_EXCLUDING_REFUNDS_AND_REACTIVATIONS");
    }
    public Recruitment recruitment(Filter request) {
        var f=normalize(request);
        return repository.recruitment(repository.params(access.tenant(),f.fromDate(),f.toDate(),f));
    }
    public List<Bucket> trends(Filter request,boolean sources) {
        var f=normalize(request);
        String group=sources?"source":"WEEKLY".equals(f.granularity())?"week":"MONTHLY".equals(f.granularity())?"month":"day";
        return repository.recruitmentBuckets(repository.params(access.tenant(),f.fromDate(),f.toDate(),f),group);
    }
    public List<PlatformContent> platforms(Filter request) {
        var f=normalize(request);
        return repository.platforms(repository.params(access.tenant(),f.fromDate(),f.toDate(),f));
    }
    public Referral referral(Filter request) {
        var f=normalize(request);
        return repository.referral(repository.params(access.tenant(),f.fromDate(),f.toDate(),f));
    }
    public List<Alert> alerts(Filter request) {
        var f=normalize(request);
        var params=repository.params(access.tenant(),f.fromDate(),f.toDate(),f);
        var result=repository.alerts(params,acceptMinutes,followUpHours,reassignHours,trialHours);
        long days=ChronoUnit.DAYS.between(f.fromDate(),f.toDate());
        var previous=repository.recruitment(repository.params(access.tenant(),f.fromDate().minusDays(days),f.fromDate(),
        f));
        var current=repository.recruitment(params);
        result.add(decline("LEAD_DECLINE",current.leadCount(),previous.leadCount()));
        result.add(decline("PAID_ENROLLMENT_DECLINE",current.paidEnrollmentCount(),previous.paidEnrollmentCount()));
        var kpi=targets.applicable((LocalDate)params.getValue("anchor"),f.teamId(),f.userId());
        long atRisk=kpi.stream().filter(progress-> {
            var t=progress.target();
            if(progress.actualValue()==null)return false;
            if(t.periodStart().isAfter(LocalDate.now())||!t.periodEnd().isAfter(LocalDate.now()))return false;
            double elapsed=(double)ChronoUnit.DAYS.between(t.periodStart(),LocalDate.now())/ChronoUnit.DAYS.between(t.periodStart(),
            t.periodEnd());
            return progress.actualValue()<t.targetValue()*elapsed;
        }).count();
        result.add(new Alert("KPI_AT_RISK",atRisk,"AVAILABLE"));
        result.add(new Alert("PERSONNEL_BEHIND_KPI",repository.personnelBehindKpi(params),"AVAILABLE"));
        return List.copyOf(result);
    }
    private Alert decline(String type,long current,long previous) {
        if(previous<minimumComparisonSample)return new Alert(type,null,"INSUFFICIENT_DATA");
        return new Alert(type,current*100.0<previous*(100.0-declinePercentage)?1L:0L,"AVAILABLE");
    }
    public com.dat.ai_receptionist_web.dto.PageResponse<Performance> performance(Filter request,boolean teams,String metric,
    org.springframework.data.domain.Pageable pageable) {
        return performance(request,teams,metric,com.dat.ai_receptionist_web.enums.Marketing.MarketingTargetType.PAID_ENROLLMENT,
        com.dat.ai_receptionist_web.enums.Marketing.MarketingTargetPeriod.MONTHLY,pageable);
    }
    public com.dat.ai_receptionist_web.dto.PageResponse<Performance> performance(Filter request,boolean teams,String metric,
    com.dat.ai_receptionist_web.enums.Marketing.MarketingTargetType kpiType,com.dat.ai_receptionist_web.enums.Marketing.MarketingTargetPeriod kpiPeriod,
    org.springframework.data.domain.Pageable pageable) {
        var f=normalize(request);
        if(teams&&f.teamId()==null&&!access.administrator())throw new org.springframework.security.access.AccessDeniedException("Choose an authorized team for comparison");
        var page=access.page(pageable,Set.of());
        return com.dat.ai_receptionist_web.dto.PageResponse.of(repository.performance(repository.params(access.tenant(),
        f.fromDate(),f.toDate(),f),teams,metric,kpiType.name(),kpiPeriod.name(),page));
    }
    public Overview user(UUID id,Filter request) {
        return overview(withUser(request,id));
    }
    public Filter withUser(Filter f,UUID id) {
        return new Filter(f.fromDate(),f.toDate(),f.teamId(),id,f.branchId(),f.platform(),f.acquisitionSource(),f.registrationChannel(),
        f.granularity(),f.comparePreviousPeriod());
    }
    public Filter withTeam(Filter f,UUID id) {
        return new Filter(f.fromDate(),f.toDate(),id,f.userId(),f.branchId(),f.platform(),f.acquisitionSource(),f.registrationChannel(),
        f.granularity(),f.comparePreviousPeriod());
    }
    public List<ReferralBucket> referralTrends(Filter request) {
        var f=normalize(request);
        return repository.referralTrends(repository.params(access.tenant(),f.fromDate(),f.toDate(),f),f.granularity());
    }
    public ContentPerformance contentPerformance(Filter request) {
        var f=normalize(request);
        var p=repository.params(access.tenant(),f.fromDate(),f.toDate(),f);
        var filter=new com.dat.ai_receptionist_web.dto.Marketing.MarketingContentFilter(null,f.platform(),null,null,null,
        f.teamId(),f.userId(),null,null,f.fromDate().atStartOfDay(),f.toDate().atStartOfDay());
        return new ContentPerformance(repository.content(p),repository.platforms(p),contents.ranking(filter,org.springframework.data.domain.PageRequest.of(0,
        5)).getContent());
    }
    public UserPerformance userDetail(UUID id,Filter f) {
        var result=user(id,f);
        return new UserPerformance(result,targets.userProgress(id,result.fromDate()),result.recruitment().paidEnrollmentCount(),
        "FINANCIAL_AND_FIRST_PURCHASE_RULE_APPLIED_NO_MONETARY_REWARD_CALCULATED");
    }
}
