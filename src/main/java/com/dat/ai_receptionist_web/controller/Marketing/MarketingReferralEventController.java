package com.dat.ai_receptionist_web.controller.Marketing;

import com.dat.ai_receptionist_web.dto.Marketing.MarketingAnalyticsDTO.Filter;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingAnalyticsDTO.Performance;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingAnalyticsDTO.Referral;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingAnalyticsDTO.ReferralBucket;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingReferralDTO;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingReferralEventDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.service.Marketing.MarketingAnalyticsService;
import com.dat.ai_receptionist_web.service.Marketing.MarketingReferralEventService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class MarketingReferralEventController {
    private final MarketingReferralEventService service;
    private final MarketingAnalyticsService analytics;
    private final com.dat.ai_receptionist_web.config.RateLimitProperties rateLimits;

    @GetMapping("/api/v1/marketing/referrals/events")
    @PreAuthorize("hasAuthority('MARKETING_REFERRAL_READ')")
    public PageResponse<MarketingReferralEventDTO.Response> events(Pageable page) {
        return service.events(page);
    }

    @GetMapping("/api/v1/marketing/referrals/users/{userId}/link")
    @PreAuthorize("hasAuthority('MARKETING_REFERRAL_READ')")
    public MarketingReferralDTO.LinkResponse link(@PathVariable UUID userId) {
        return service.link(userId);
    }

    @GetMapping("/api/v1/marketing/referrals/statistics")
    @PreAuthorize("hasAuthority('MARKETING_REFERRAL_READ')")
    public Referral statistics(@ModelAttribute Filter filter) {
        return analytics.referral(filter);
    }

    @GetMapping("/api/v1/marketing/referrals/funnel")
    @PreAuthorize("hasAuthority('MARKETING_REFERRAL_READ')")
    public Referral funnel(@ModelAttribute Filter filter) {
        return analytics.referral(filter);
    }

    @GetMapping("/api/v1/marketing/referrals/trends")
    @PreAuthorize("hasAuthority('MARKETING_REFERRAL_READ')")
    public List<ReferralBucket> trends(@ModelAttribute Filter filter) {
        return analytics.referralTrends(filter);
    }

    @PostMapping("/api/v1/public/tenants/{tenantPath}/marketing/referrals/visits")
    public MarketingReferralDTO.JourneyResponse visit(@PathVariable String tenantPath,
                                                      @Valid @RequestBody MarketingReferralDTO.VisitRequest request,
                                                      jakarta.servlet.http.HttpServletRequest http) {
        return service.visit(tenantPath, request, clientAddress(http));
    }

    @PostMapping("/api/v1/public/tenants/{tenantPath}/marketing/referrals/chat-started")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void chat(@PathVariable String tenantPath,
                     @Valid @RequestBody MarketingReferralDTO.JourneyRequest request,
                     @RequestHeader(value = "X-Internal-Service-Token", required = false) String credential) {
        service.chatStarted(tenantPath, request.journeyToken(), credential);
    }

    @GetMapping("/api/v1/marketing/referrals/users/{userId}/statistics")
    @PreAuthorize("hasAuthority('MARKETING_REFERRAL_READ')")
    public Referral userStatistics(@PathVariable UUID userId,
                                   @ModelAttribute Filter filter) {
        return analytics.referral(analytics.withUser(filter, userId));
    }

    @GetMapping("/api/v1/marketing/referrals/ranking")
    @PreAuthorize("hasAuthority('MARKETING_REFERRAL_READ')")
    public PageResponse<Performance> ranking(@ModelAttribute Filter filter,
                                             Pageable page) {
        return analytics.performance(filter, false, "REFERRAL_CONVERSION", page);
    }

    @PostMapping("/api/v1/public/tenants/{tenantPath}/marketing/referrals/journeys")
    public MarketingReferralDTO.JourneyResponse bootstrap(@PathVariable String tenantPath,
                                                          @Valid @RequestBody MarketingReferralDTO.VisitRequest request,
                                                          jakarta.servlet.http.HttpServletRequest http) {
        return service.bootstrap(tenantPath, request, clientAddress(http));
    }

    private String clientAddress(jakarta.servlet.http.HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        return rateLimits.isTrustForwardedHeaders() && forwarded != null && !forwarded.isBlank() ? forwarded.split(",", 2)[0].trim() : request.getRemoteAddr();
    }
}
