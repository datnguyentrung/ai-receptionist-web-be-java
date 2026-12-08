package com.dat.ai_receptionist_web.controller.Marketing;

import com.dat.ai_receptionist_web.dto.Marketing.MarketingContentContributorDTO;
import com.dat.ai_receptionist_web.service.Marketing.MarketingContentContributorService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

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
    public List<MarketingContentContributorDTO.Response> add(
            @PathVariable UUID id,
            @Valid @RequestBody MarketingContentContributorDTO.UsersRequest request) {
        return service.add(id, request.contributors());
    }

    @PutMapping("/contents/{id}/contributors")
    @PreAuthorize("hasAuthority('MARKETING_CONTENT_UPDATE')")
    public List<MarketingContentContributorDTO.Response> replace(
            @PathVariable UUID id,
            @Valid @RequestBody MarketingContentContributorDTO.UsersRequest request) {
        return service.replace(id, request.contributors());
    }

    @DeleteMapping("/contents/{id}/contributors/{userId}")
    @PreAuthorize("hasAuthority('MARKETING_CONTENT_UPDATE')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable UUID id,
                       @PathVariable UUID userId) {
        service.remove(id, userId);
    }
}
