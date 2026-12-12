package com.dat.ai_receptionist_web.controller.Chat;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.service.Chat.ChatIdentityTokenService;
import com.dat.ai_receptionist_web.service.Core.TenantPathService;
import com.dat.ai_receptionist_web.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Issues signed chat identity capability tokens for guests and authenticated users.
 * Java does not read or write the Python-owned chat.* schema.
 */
@RestController
@RequiredArgsConstructor
public class ChatIdentityController {

    private final ChatIdentityTokenService chatIdentityTokenService;
    private final TenantPathService tenantPathService;

    public record GuestSessionResponse(UUID tenantId, UUID guestId, String guestToken, Instant expiresAt) {}

    public record UserChatSessionResponse(UUID tenantId, UUID userId, String chatToken, Instant expiresAt) {}

    @PostMapping("/api/v1/public/tenants/{tenantPath}/chat/guest-session")
    public ResponseEntity<GuestSessionResponse> issueOrRefreshGuestSession(
            @PathVariable String tenantPath,
            @RequestBody(required = false) Map<String, String> body
    ) {
        UUID tenantId = tenantPathService.lookupActiveByPath(tenantPath).tenantId();
        String existingToken = body != null ? body.get("guestToken") : null;
        UUID guestId = chatIdentityTokenService.verifyGuestToken(existingToken)
                .filter(principal -> principal.tenantId().equals(tenantId))
                .map(ChatIdentityTokenService.GuestPrincipal::guestId)
                .orElseGet(UUID::randomUUID);

        var issued = chatIdentityTokenService.issueGuestToken(tenantId, guestId);
        return ResponseEntity.ok(new GuestSessionResponse(
                issued.tenantId(),
                issued.guestId(),
                issued.guestToken(),
                issued.expiresAt()
        ));
    }

    @PostMapping("/api/v1/chat/session-token")
    public ResponseEntity<UserChatSessionResponse> issueUserChatToken() {
        UUID tenantId = TenantContext.requireTenantId();
        UUID userId = SecurityUtil.getCurrentUserId()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication is required"));
        var issued = chatIdentityTokenService.issueUserToken(tenantId, userId);
        return ResponseEntity.ok(new UserChatSessionResponse(
                issued.tenantId(),
                issued.userId(),
                issued.chatToken(),
                issued.expiresAt()
        ));
    }
}
