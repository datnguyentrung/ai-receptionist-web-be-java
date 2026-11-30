package com.dat.ai_receptionist_web.controller.Marketing;

import com.dat.ai_receptionist_web.dto.Marketing.MarketingTeamMemberDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.service.Marketing.MarketingTeamMemberService;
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
public class MarketingTeamMemberController {
    private final MarketingTeamMemberService service;

    @GetMapping("/teams/{teamId}/members")
    @PreAuthorize("hasAuthority('MARKETING_TEAM_MEMBER_READ')")
    public PageResponse<MarketingTeamMemberDTO.Response> list(
            @PathVariable UUID teamId,
            Pageable page) {
        return service.list(teamId, null, false, page);
    }

    @GetMapping("/teams/{teamId}/members/brief")
    @PreAuthorize("hasAuthority('MARKETING_TEAM_MEMBER_READ')")
    public PageResponse<MarketingTeamMemberDTO.Response> listBrief(
            @PathVariable UUID teamId,
            Pageable page) {
        return service.list(teamId, null, false, page);
    }

    @PostMapping("/teams/{teamId}/members")
    @PreAuthorize("hasAuthority('MARKETING_TEAM_MEMBER_CREATE')")
    @ResponseStatus(HttpStatus.CREATED)
    public MarketingTeamMemberDTO.Response add(
            @PathVariable UUID teamId,
            @Valid @RequestBody MarketingTeamMemberDTO.CreateRequest request) {
        return service.add(teamId, request);
    }

    @PatchMapping("/teams/{teamId}/members/{memberId}/role")
    @PreAuthorize("hasAuthority('MARKETING_TEAM_MEMBER_UPDATE')")
    public MarketingTeamMemberDTO.Response role(
            @PathVariable UUID teamId,
            @PathVariable UUID memberId,
            @Valid @RequestBody MarketingTeamMemberDTO.RoleRequest request) {
        return service.role(teamId, memberId, request.role());
    }

    @PutMapping("/teams/{teamId}/leader")
    @PreAuthorize("hasAuthority('MARKETING_TEAM_MEMBER_UPDATE')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leader(
            @PathVariable UUID teamId,
            @Valid @RequestBody MarketingTeamMemberDTO.LeaderRequest request) {
        service.leader(teamId, request.userId());
    }

    @DeleteMapping("/teams/{teamId}/members/{memberId}")
    @PreAuthorize("hasAuthority('MARKETING_TEAM_MEMBER_UPDATE')")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leave(
            @PathVariable UUID teamId,
            @PathVariable UUID memberId) {
        service.leave(teamId, memberId);
    }

    @GetMapping("/members/{userId}/teams")
    @PreAuthorize("hasAuthority('MARKETING_TEAM_MEMBER_READ')")
    public PageResponse<MarketingTeamMemberDTO.Response> teams(
            @PathVariable UUID userId,
            Pageable page) {
        return service.list(null, userId, false, page);
    }

    @GetMapping("/members/{userId}/history")
    @PreAuthorize("hasAuthority('MARKETING_TEAM_MEMBER_READ')")
    public PageResponse<MarketingTeamMemberDTO.Response> history(
            @PathVariable UUID userId,
            Pageable page) {
        return service.list(null, userId, true, page);
    }
}
