package com.dat.ai_receptionist_web.controller.Marketing;

import com.dat.ai_receptionist_web.dto.Marketing.MarketingContentDTO;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingContentMetricSnapshotDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.service.Marketing.MarketingContentMetricSnapshotService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/marketing")
@RequiredArgsConstructor
public class MarketingContentMetricSnapshotController {
    private final MarketingContentMetricSnapshotService service;

    @GetMapping("/contents/{id}/metrics/latest")
    @PreAuthorize("hasAuthority('MARKETING_CONTENT_READ')")
    public MarketingContentDTO.Response latest(@PathVariable UUID id) {
        return service.latest(id);
    }

    @GetMapping("/contents/{id}/metrics/history")
    @PreAuthorize("hasAuthority('MARKETING_CONTENT_READ')")
    public PageResponse<MarketingContentMetricSnapshotDTO.Response> history(
            @PathVariable UUID id,
            @RequestParam(required = false) LocalDateTime fromDate,
            @RequestParam(required = false) LocalDateTime toDate,
            @RequestParam(defaultValue = "RAW") String granularity,
            Pageable page) {
        return service.history(id, fromDate, toDate, granularity, page);
    }

    @GetMapping("/contents/{id}/metrics/growth")
    @PreAuthorize("hasAuthority('MARKETING_CONTENT_READ')")
    public MarketingContentMetricSnapshotService.Growth growth(
            @PathVariable UUID id,
            @RequestParam(required = false) LocalDateTime fromDate,
            @RequestParam(required = false) LocalDateTime toDate) {
        return service.growth(id, fromDate, toDate);
    }

    @GetMapping("/social-accounts/{id}/metrics/trend")
    @PreAuthorize("hasAuthority('MARKETING_SOCIAL_ACCOUNT_READ') or hasAuthority('MARKETING_CONTENT_READ')")
    public java.util.List<MarketingContentMetricSnapshotService.ChannelTrendPoint> channelViewsTrend(
            @PathVariable UUID id,
            @RequestParam(required = false) LocalDateTime fromDate,
            @RequestParam(required = false) LocalDateTime toDate) {
        return service.channelViewsTrend(id, fromDate, toDate);
    }
}
