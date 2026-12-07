package com.dat.ai_receptionist_web.controller.Marketing;

import com.dat.ai_receptionist_web.dto.Marketing.MarketingSocialAccountDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingPlatform;
import com.dat.ai_receptionist_web.service.Marketing.MarketingSocialAccountService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/marketing")
@RequiredArgsConstructor
public class MarketingSocialAccountController {
    private final MarketingSocialAccountService service;

    @GetMapping("/social-accounts")
    @PreAuthorize("hasAuthority('MARKETING_SOCIAL_ACCOUNT_READ')")
    public PageResponse<MarketingSocialAccountDTO.Response> list(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) MarketingPlatform platform,
            @RequestParam(required = false) UUID teamId,
            @RequestParam(required = false) Boolean active,
            Pageable page) {
        return service.list(keyword, platform, teamId, active, page);
    }

    @GetMapping("/social-accounts/brief")
    @PreAuthorize("hasAuthority('MARKETING_SOCIAL_ACCOUNT_READ')")
    public PageResponse<MarketingSocialAccountDTO.Response> listBrief(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) MarketingPlatform platform,
            @RequestParam(required = false) UUID teamId,
            @RequestParam(required = false) Boolean active,
            Pageable page) {
        return service.list(keyword, platform, teamId, active, page);
    }

    @GetMapping("/social-accounts/{id}")
    @PreAuthorize("hasAuthority('MARKETING_SOCIAL_ACCOUNT_READ')")
    public MarketingSocialAccountDTO.Response get(@PathVariable UUID id) {
        return service.get(id);
    }

    @PostMapping("/social-accounts")
    @PreAuthorize("hasAuthority('MARKETING_SOCIAL_ACCOUNT_CREATE')")
    @ResponseStatus(HttpStatus.CREATED)
    public MarketingSocialAccountDTO.Response create(@Valid @RequestBody MarketingSocialAccountDTO.CreateRequest request) {
        return service.create(request);
    }

    @PutMapping("/social-accounts/{id}")
    @PreAuthorize("hasAuthority('MARKETING_SOCIAL_ACCOUNT_UPDATE')")
    public MarketingSocialAccountDTO.Response update(
            @PathVariable UUID id,
            @Valid @RequestBody MarketingSocialAccountDTO.CreateRequest request) {
        return service.update(id, request);
    }

    @PatchMapping("/social-accounts/{id}/status")
    @PreAuthorize("hasAuthority('MARKETING_SOCIAL_ACCOUNT_UPDATE')")
    public MarketingSocialAccountDTO.Response status(
            @PathVariable UUID id,
            @Valid @RequestBody MarketingSocialAccountDTO.StatusRequest request) {
        return service.status(id, request.active());
    }

    @PostMapping("/social-accounts/verify-token")
    @PreAuthorize("hasAuthority('MARKETING_SOCIAL_ACCOUNT_CREATE') or hasAuthority('MARKETING_SOCIAL_ACCOUNT_UPDATE')")
    public MarketingSocialAccountDTO.InspectTokenResponse verifyToken(
            @Valid @RequestBody MarketingSocialAccountDTO.InspectTokenRequest request) {
        return service.verifyToken(request);
    }

    @PostMapping("/social-accounts/{id}/verify")
    @PreAuthorize("hasAuthority('MARKETING_SOCIAL_ACCOUNT_UPDATE')")
    public MarketingSocialAccountDTO.Verification verify(@PathVariable UUID id) {
        return service.verify(id);
    }
    @PutMapping("/social-accounts/{id}/token")
    @PreAuthorize("hasAuthority('MARKETING_SOCIAL_ACCOUNT_UPDATE')")
    public MarketingSocialAccountDTO.Response token(@PathVariable UUID id,@Valid @RequestBody MarketingSocialAccountDTO.TokenRequest request) {
        return service.token(id,request.accessToken());
    }
    @DeleteMapping("/social-accounts/{id}/token")
    @PreAuthorize("hasAuthority('MARKETING_SOCIAL_ACCOUNT_UPDATE')")
    public MarketingSocialAccountDTO.Response deleteToken(@PathVariable UUID id) {return service.token(id,null);}
    @PostMapping("/social-accounts/{id}/posts/resolve")
    @PreAuthorize("hasAuthority('MARKETING_CONTENT_CREATE') and hasAuthority('MARKETING_SOCIAL_ACCOUNT_READ')")
    public com.dat.ai_receptionist_web.service.Marketing.MarketingMetricProvider.ResolvedPost resolve(
        @PathVariable UUID id,@Valid @RequestBody MarketingSocialAccountDTO.ResolveRequest request) {return service.resolve(id,request);}
}
