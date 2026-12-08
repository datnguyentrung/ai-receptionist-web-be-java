package com.dat.ai_receptionist_web.controller.Marketing;

import com.dat.ai_receptionist_web.dto.Marketing.MarketingAnalyticsDTO.Filter;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingAnalyticsDTO.PlatformContent;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingContentDTO;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingContentFilter;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.service.Marketing.MarketingAnalyticsService;
import com.dat.ai_receptionist_web.service.Marketing.MarketingContentService;
import com.dat.ai_receptionist_web.service.Marketing.MarketingContentSyncService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/marketing")
@RequiredArgsConstructor
public class MarketingContentController {
    private final MarketingContentService service;
    private final MarketingContentSyncService sync;
    private final MarketingAnalyticsService analytics;

    @GetMapping("/contents")
    @PreAuthorize("hasAuthority('MARKETING_CONTENT_READ')")
    public PageResponse<MarketingContentDTO.Response> list(
            @ModelAttribute MarketingContentFilter filter,
            Pageable page) {
        return service.list(filter, page);
    }

    @GetMapping("/contents/{id}")
    @PreAuthorize("hasAuthority('MARKETING_CONTENT_READ')")
    public MarketingContentDTO.Response get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping("/contents")
    @PreAuthorize("hasAuthority('MARKETING_CONTENT_CREATE')")
    @ResponseStatus(HttpStatus.CREATED)
    public MarketingContentDTO.Response create(@Valid @RequestBody MarketingContentDTO.CreateRequest request) {
        return service.create(request);
    }

    @PutMapping("/contents/{id}")
    @PreAuthorize("hasAuthority('MARKETING_CONTENT_UPDATE')")
    public MarketingContentDTO.Response update(@PathVariable UUID id,
                                               @Valid @RequestBody MarketingContentDTO.CreateRequest request) {
        return service.update(id, request);
    }

    @PatchMapping("/contents/{id}")
    @PreAuthorize("hasAuthority('MARKETING_CONTENT_UPDATE')")
    public MarketingContentDTO.Response patch(@PathVariable UUID id,
                                              @Valid @RequestBody MarketingContentDTO.PatchRequest request) {
        return service.patch(id, request);
    }

    @DeleteMapping("/contents/{id}")
    @PreAuthorize("hasAuthority('MARKETING_CONTENT_UPDATE')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }

    @PatchMapping("/contents/{id}/status")
    @PreAuthorize("hasAuthority('MARKETING_CONTENT_UPDATE')")
    public MarketingContentDTO.Response status(@PathVariable UUID id,
                                               @Valid @RequestBody MarketingContentDTO.StatusRequest request) {
        return service.status(id, request);
    }

    @PostMapping("/contents/{id}/sync")
    @PreAuthorize("hasAuthority('MARKETING_CONTENT_SYNC_UPDATE')")
    public org.springframework.http.ResponseEntity<MarketingContentSyncService.Accepted> sync(@PathVariable UUID id) {
        var result = sync.request(id);
        if("ACCEPTED".equals(result.status())) sync.triggerAsync(id);
        var response=org.springframework.http.ResponseEntity.status("ACCEPTED".equals(result.status()) ? HttpStatus.ACCEPTED : HttpStatus.CONFLICT);
        if("COOLDOWN".equals(result.status())) response.header("Retry-After",Long.toString(Math.max(0,
            (java.time.Duration.between(result.serverTime(),result.nextManualSyncAt()).toMillis()+999)/1000)));
        return response.body(result);
    }

    @GetMapping("/contents/statistics")
    @PreAuthorize("hasAuthority('MARKETING_CONTENT_READ')")
    public List<PlatformContent> statistics(@ModelAttribute Filter filter) {
        return analytics.platforms(filter);
    }

    @GetMapping("/contents/platform-statistics")
    @PreAuthorize("hasAuthority('MARKETING_CONTENT_READ')")
    public List<PlatformContent> platform_statistics(@ModelAttribute Filter filter) {
        return analytics.platforms(filter);
    }

    @GetMapping("/contents/ranking")
    @PreAuthorize("hasAuthority('MARKETING_CONTENT_READ')")
    public PageResponse<MarketingContentDTO.Response> ranking(@ModelAttribute MarketingContentFilter filter,
                                                              Pageable page) {
        return service.ranking(filter, page);
    }
}
