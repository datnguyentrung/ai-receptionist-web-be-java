package com.dat.ai_receptionist_web.controller.Marketing;

import com.dat.ai_receptionist_web.dto.Marketing.MarketingAnalyticsDTO.*;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingTeamDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingTargetPeriod;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingTargetType;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingTeamStatus;
import com.dat.ai_receptionist_web.service.Marketing.MarketingAnalyticsService;
import com.dat.ai_receptionist_web.service.Marketing.MarketingTeamService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/marketing")
@RequiredArgsConstructor
public class MarketingTeamController {
    private final MarketingTeamService service;
    private final MarketingAnalyticsService analytics;

    @GetMapping("/teams")
    @PreAuthorize("hasAuthority('MARKETING_TEAM_READ')")
    public PageResponse<MarketingTeamDTO.Response> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) MarketingTeamStatus status,
            Pageable page) {
        return service.list(keyword, status, page);
    }

    @GetMapping("/teams/brief")
    @PreAuthorize("hasAuthority('MARKETING_TEAM_READ')")
    public PageResponse<MarketingTeamDTO.Response> brief(Pageable page) {
        return service.list(null, MarketingTeamStatus.ACTIVE, page);
    }

    @GetMapping("/teams/{id}")
    @PreAuthorize("hasAuthority('MARKETING_TEAM_READ')")
    public MarketingTeamDTO.Response get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping("/teams")
    @PreAuthorize("hasAuthority('MARKETING_TEAM_CREATE')")
    @ResponseStatus(HttpStatus.CREATED)
    public MarketingTeamDTO.Response create(@Valid @RequestBody MarketingTeamDTO.CreateRequest request) {
        return service.create(request);
    }

    @PutMapping("/teams/{id}")
    @PreAuthorize("hasAuthority('MARKETING_TEAM_UPDATE')")
    public MarketingTeamDTO.Response update(
            @PathVariable UUID id,
            @Valid @RequestBody MarketingTeamDTO.CreateRequest request) {
        return service.update(id, request);
    }

    @PatchMapping("/teams/{id}/status")
    @PreAuthorize("hasAuthority('MARKETING_TEAM_UPDATE')")
    public MarketingTeamDTO.Response status(
            @PathVariable UUID id,
            @Valid @RequestBody MarketingTeamDTO.StatusRequest request) {
        return service.status(id, request);
    }

    @GetMapping("/dashboard/overview")
    @PreAuthorize("hasAuthority('MARKETING_DASHBOARD_READ')")
    public Overview overview(@ModelAttribute Filter filter) {
        return analytics.overview(filter);
    }

    @GetMapping("/dashboard/summary")
    @PreAuthorize("hasAuthority('MARKETING_DASHBOARD_READ')")
    public Summary summary(@ModelAttribute Filter filter) {
        return analytics.summary(filter);
    }

    @GetMapping("/dashboard/recruitment-trends")
    @PreAuthorize("hasAuthority('MARKETING_DASHBOARD_READ')")
    public List<Bucket> recruitment_trends(@ModelAttribute Filter filter) {
        return analytics.trends(filter, false);
    }

    @GetMapping("/dashboard/recruitment-funnel")
    @PreAuthorize("hasAuthority('MARKETING_DASHBOARD_READ')")
    public Recruitment recruitment_funnel(@ModelAttribute Filter filter) {
        return analytics.recruitment(filter);
    }

    @GetMapping("/dashboard/acquisition-sources")
    @PreAuthorize("hasAuthority('MARKETING_DASHBOARD_READ')")
    public List<Bucket> acquisition_sources(@ModelAttribute Filter filter) {
        return analytics.trends(filter, true);
    }

    @GetMapping("/dashboard/intake-channels")
    @PreAuthorize("hasAuthority('MARKETING_DASHBOARD_READ')")
    public List<Bucket> intakeChannels(@ModelAttribute Filter filter) {
        return analytics.intakeChannels(filter);
    }

    @GetMapping("/dashboard/tbot-assistance")
    @PreAuthorize("hasAuthority('MARKETING_DASHBOARD_READ')")
    public List<Bucket> tbotAssistance(@ModelAttribute Filter filter) {
        return analytics.tbotAssistance(filter);
    }

    @GetMapping("/dashboard/content-performance")
    @PreAuthorize("hasAuthority('MARKETING_DASHBOARD_READ')")
    public ContentPerformance content_performance(@ModelAttribute Filter filter) {
        return analytics.contentPerformance(filter);
    }

    @GetMapping("/dashboard/alerts")
    @PreAuthorize("hasAuthority('MARKETING_DASHBOARD_READ')")
    public List<Alert> alerts(@ModelAttribute Filter filter) {
        return analytics.alerts(filter);
    }

    @GetMapping({
            "/teams/performance", "/dashboard/team-performance"
    })
    @PreAuthorize("hasAuthority('MARKETING_PERFORMANCE_READ')")
    public PageResponse<Performance> teams(
            @ModelAttribute Filter filter,
            @RequestParam(defaultValue = "PAID_ENROLLMENT") String metric,
            @RequestParam(defaultValue = "PAID_ENROLLMENT") MarketingTargetType kpiType,
            @RequestParam(defaultValue = "MONTHLY") MarketingTargetPeriod kpiPeriod,
            Pageable page) {
        return analytics.performance(filter, true, metric, kpiType, kpiPeriod, page);
    }

    @GetMapping("/teams/{id}/performance")
    @PreAuthorize("hasAuthority('MARKETING_PERFORMANCE_READ')")
    public Overview teamPerformance(
            @PathVariable UUID id,
            @ModelAttribute Filter filter) {
        return analytics.overview(analytics.withTeam(filter, id));
    }

    @GetMapping("/performance/users")
    @PreAuthorize("hasAuthority('MARKETING_PERFORMANCE_READ')")
    public PageResponse<Performance> users(
            @ModelAttribute Filter filter,
            @RequestParam(defaultValue = "PAID_ENROLLMENT") String metric,
            @RequestParam(defaultValue = "PAID_ENROLLMENT") MarketingTargetType kpiType,
            @RequestParam(defaultValue = "MONTHLY") MarketingTargetPeriod kpiPeriod,
            Pageable page) {
        return analytics.performance(filter, false, metric, kpiType, kpiPeriod, page);
    }

    @GetMapping(value = "/performance/users/{id}", params = "!view")
    @PreAuthorize("hasAuthority('MARKETING_PERFORMANCE_READ')")
    public UserPerformance userPerformance(
            @PathVariable UUID id,
            @ModelAttribute Filter filter) {
        return analytics.userDetail(id, filter);
    }

    @GetMapping(value = "/performance/users/{id}", params = "view=staff-current")
    @PreAuthorize("(hasAuthority('MARKETING_PERFORMANCE_READ') and hasAuthority('MARKETING_DASHBOARD_READ')) or "
            + "(hasAuthority('MARKETING_TEAM_READ') and hasAuthority('MARKETING_TEAM_MEMBER_READ'))")
    public StaffCurrent staffCurrent(@PathVariable UUID id, Authentication authentication) {
        var authorities = authentication.getAuthorities().stream()
                .map(org.springframework.security.core.GrantedAuthority::getAuthority)
                .collect(java.util.stream.Collectors.toSet());
        return analytics.staffCurrent(id,
                authorities.containsAll(List.of("MARKETING_PERFORMANCE_READ", "MARKETING_DASHBOARD_READ")),
                authorities.containsAll(List.of("MARKETING_TEAM_READ", "MARKETING_TEAM_MEMBER_READ")));
    }

    @GetMapping(value = "/performance/users/{id}", params = "view=staff-report")
    @PreAuthorize("hasAuthority('MARKETING_PERFORMANCE_READ') and hasAuthority('MARKETING_DASHBOARD_READ')")
    public StaffReport staffReport(@PathVariable UUID id,
                                   @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
                                   @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate) {
        return analytics.staffReport(id, fromDate, toDate);
    }
}
