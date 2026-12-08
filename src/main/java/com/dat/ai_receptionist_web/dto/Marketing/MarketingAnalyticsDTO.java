package com.dat.ai_receptionist_web.dto.Marketing;

import java.time.*;
import java.util.*;
import com.dat.ai_receptionist_web.enums.Marketing.*;
import com.dat.ai_receptionist_web.enums.Crm.*;
public final class MarketingAnalyticsDTO {
    private MarketingAnalyticsDTO() {
    }
    public record Filter(LocalDate fromDate,LocalDate toDate,UUID teamId,UUID userId,UUID branchId,MarketingPlatform platform,
    LeadAcquisitionSource acquisitionSource,String granularity,Boolean comparePreviousPeriod,LeadIntakeChannel intakeChannel,Boolean tbotAssisted) {
        public Filter(LocalDate fromDate,LocalDate toDate,UUID teamId,UUID userId,UUID branchId,MarketingPlatform platform,
            LeadAcquisitionSource acquisitionSource,String granularity,Boolean comparePreviousPeriod) {
            this(fromDate,toDate,teamId,userId,branchId,platform,acquisitionSource,granularity,comparePreviousPeriod,null,null);
        }
    }
    public record Recruitment(long leadCount,long contactedCount,long trialBookedCount,long trialAttendedCount,long twoTrialsCount,
    long registeredCount,long paidEnrollmentCount,long unassignedCount,long overdueCount) {
    }
    public record Content(long contentCount,Long viewCount,Long likeCount,Long commentCount,Long shareCount) {
    }
    public record Referral(long visits,long distinctVisitors,long newVisitors,long chatStarted,long convertedJourneys,
    long leadCount,Double visitToChatPercentage,Double visitToLeadPercentage,long paidEnrollmentCount,Double chatToLeadPercentage,
    Double leadToPaidPercentage) {
    }
    public record Overview(LocalDate fromDate,LocalDate toDate,Recruitment recruitment,Content content,Referral referral,
    Recruitment previousPeriod, Content previousContent, Referral previousReferral, List<Progress> kpi, Double recruitmentConversionPercentage,
    Long recruitmentTarget,Double recruitmentTargetCompletionPercentage,long personnelBehindKpi,String paidEnrollmentRule) {
    }
    public record Bucket(String key,Recruitment recruitment,Double conversionPercentage) {
    }
    public record PlatformContent(String platform,Content metrics) {
    }
    public record Progress(MarketingTargetDTO.Response target,Long actualValue,Double completionPercentage,Long remainingValue,
    String status) {
    }
    public record Alert(String type,Long count,String status) {
    }
    public record Performance(UUID subjectId,String subjectName,long leadGenerated,long trialAttended,long paidEnrollment,long contentPrimary,
    long contentParticipated,long contentPublished,Long primaryViews,long referralVisits,long referralConversions,Double referralConversionPercentage,
    Long activeMemberCount,Double kpiCompletionPercentage,String kpiStatus) {
        public Performance(UUID subjectId,long leadGenerated,long trialAttended,long paidEnrollment,long contentPrimary,
        long contentParticipated,long contentPublished,Long primaryViews,long referralVisits,long referralConversions,Double referralConversionPercentage,
        Long activeMemberCount,Double kpiCompletionPercentage,String kpiStatus) {
            this(subjectId,null,leadGenerated,trialAttended,paidEnrollment,contentPrimary,contentParticipated,contentPublished,primaryViews,
            referralVisits,referralConversions,referralConversionPercentage,activeMemberCount,kpiCompletionPercentage,kpiStatus);
        }
        public Performance withSubjectName(String name) {
            return new Performance(subjectId,name,leadGenerated,trialAttended,paidEnrollment,contentPrimary,contentParticipated,contentPublished,
            primaryViews,referralVisits,referralConversions,referralConversionPercentage,activeMemberCount,kpiCompletionPercentage,kpiStatus);
        }
    }
    public record Summary(Overview overview,Overview weeklyOverview,List<Bucket> sources,List<Alert> alerts,List<Performance> topPerformance) {
    }
    public record ReferralBucket(LocalDateTime period,Referral metrics) {
    }
    public record ContentPerformance(Content metrics,List<PlatformContent> platforms,List<MarketingContentDTO.Response> topContent) {
    }
    public record TargetStatistics(long assigned,long completed,long inProgress,long requiresUser) {
    }
    public record UserPerformance(Overview overview,List<Progress> kpi,Long recruitmentRewardEligible,String rewardStatus) {
    }
}
