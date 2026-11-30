package com.dat.ai_receptionist_web.controller.Marketing;

import com.dat.ai_receptionist_web.dto.Marketing.MarketingAnalyticsDTO.Progress;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingAnalyticsDTO.TargetStatistics;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingTargetDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.service.Marketing.MarketingTargetService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/marketing")
@RequiredArgsConstructor
public class MarketingTargetController {
    private final MarketingTargetService service;

    @GetMapping("/targets")
    @PreAuthorize("hasAuthority('MARKETING_TARGET_READ')")
    public PageResponse<MarketingTargetDTO.Response> list(Pageable page) {
        return service.list(page);
    }

    @GetMapping("/targets/{id}")
    @PreAuthorize("hasAuthority('MARKETING_TARGET_READ')")
    public MarketingTargetDTO.Response get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping("/targets")
    @PreAuthorize("hasAuthority('MARKETING_TARGET_CREATE')")
    @ResponseStatus(HttpStatus.CREATED)
    public MarketingTargetDTO.Response create(@Valid @RequestBody MarketingTargetDTO.CreateRequest request) {
        return service.create(request);
    }

    @PutMapping("/targets/{id}")
    @PreAuthorize("hasAuthority('MARKETING_TARGET_UPDATE')")
    public MarketingTargetDTO.Response update(
            @PathVariable UUID id,
            @Valid @RequestBody MarketingTargetDTO.CreateRequest request) {
        return service.update(id, request);
    }

    @DeleteMapping("/targets/{id}")
    @PreAuthorize("hasAuthority('MARKETING_TARGET_DELETE')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }

    @GetMapping("/targets/progress")
    @PreAuthorize("hasAuthority('MARKETING_TARGET_READ')")
    public PageResponse<Progress> progress(Pageable page) {
        return service.progress(null, page);
    }

    @GetMapping("/targets/statistics")
    @PreAuthorize("hasAuthority('MARKETING_TARGET_READ')")
    public TargetStatistics statistics() {
        return service.statistics();
    }

    @GetMapping("/targets/teams/{teamId}/progress")
    @PreAuthorize("hasAuthority('MARKETING_TARGET_READ')")
    public PageResponse<Progress> teamProgress(
            @PathVariable UUID teamId,
            Pageable page) {
        return service.progress(teamId, page);
    }

    @GetMapping("/targets/users/{userId}/effective")
    @PreAuthorize("hasAuthority('MARKETING_TARGET_READ')")
    public List<MarketingTargetDTO.Response> effective(
            @PathVariable UUID userId,
            @RequestParam(required = false) LocalDate date) {
        return service.effective(userId, date);
    }

    @GetMapping("/targets/users/{userId}/progress")
    @PreAuthorize("hasAuthority('MARKETING_TARGET_READ')")
    public List<Progress> userProgress(
            @PathVariable UUID userId,
            @RequestParam(required = false) LocalDate date) {
        return service.userProgress(userId, date);
    }
}
