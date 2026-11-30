package com.dat.ai_receptionist_web.controller.Marketing;

import com.dat.ai_receptionist_web.dto.Marketing.*;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingAnalyticsDTO.*;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.service.Marketing.*;
import com.dat.ai_receptionist_web.enums.Marketing.*;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import java.time.*;
@RestController
@RequestMapping("/api/v1/marketing")
@RequiredArgsConstructor
public class MarketingContentContributorController {
    private final MarketingContentContributorService service;
    @GetMapping("/contents/{id}/contributors")
    @PreAuthorize("hasAuthority('MARKETING_CONTENT_READ')")
    public List<MarketingContentContributorDTO.Response> list(@PathVariable UUID id) {
        return service.list(id);
    }
    @PostMapping("/contents/{id}/contributors")
    @PreAuthorize("hasAuthority('MARKETING_CONTENT_UPDATE')")
    public List<MarketingContentContributorDTO.Response> add(@PathVariable UUID id, @Valid @RequestBody MarketingContentContributorDTO.UsersRequest request) {
        return service.add(id,request.userIds());
    }
    @PutMapping("/contents/{id}/contributors")
    @PreAuthorize("hasAuthority('MARKETING_CONTENT_UPDATE')")
    public List<MarketingContentContributorDTO.Response> replace(@PathVariable UUID id, @Valid @RequestBody MarketingContentContributorDTO.UsersRequest request) {
        return service.replace(id,request.userIds());
    }
    @DeleteMapping("/contents/{id}/contributors/{userId}")
    @PreAuthorize("hasAuthority('MARKETING_CONTENT_UPDATE')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable UUID id, @PathVariable UUID userId) {
        service.remove(id,userId);
    }
}
