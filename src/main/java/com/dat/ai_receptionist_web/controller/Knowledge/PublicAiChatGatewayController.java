package com.dat.ai_receptionist_web.controller.Knowledge;

import com.dat.ai_receptionist_web.client.PythonAiGatewayClient;
import com.dat.ai_receptionist_web.domain.Core.Tenant;
import com.dat.ai_receptionist_web.enums.Core.TenantStatus;
import com.dat.ai_receptionist_web.repository.Core.TenantRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.NOT_FOUND;

/** Public, tenant-scoped text chat. Python remains reachable only through this gateway. */
@RestController
@RequestMapping("/api/v1/public/tenants")
@RequiredArgsConstructor
public class PublicAiChatGatewayController {

    private final PythonAiGatewayClient gatewayClient;
    private final TenantRepository tenantRepository;

    @PostMapping(value = "/{tenantId}/ai/chat", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> guestChat(
            @PathVariable UUID tenantId, @RequestBody Map<String, Object> body
    ) {
        Tenant tenant = requireActiveTenant(tenantId);
        String message = validateMessage(body);
        String sessionId = normalizeGuestSessionId(
                tenantId, body.containsKey("sessionId") ? body.get("sessionId") : body.get("session_id")
        );
        String guestUserId = "guest-" + sessionId;
        Map<String, Object> sanitized = new LinkedHashMap<>();
        sanitized.put("message", message);
        sanitized.put("sessionId", sessionId);
        sanitized.put("conversationId", body.getOrDefault("conversationId", sessionId));
        sanitized.put("requestId", body.get("requestId"));
        sanitized.put("clientMessageId", body.get("clientMessageId"));
        sanitized.put("capabilities", body.getOrDefault("capabilities", Map.of()));
        return gatewayClient.forwardGuestJson(
                HttpMethod.POST, "/api/v1/agent/chat", sanitized, tenant.getTenantId(), guestUserId
        );
    }

    @PostMapping(value = "/{tenantId}/ai/chat/actions", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> guestAction(
            @PathVariable UUID tenantId, @RequestBody Map<String, Object> body
    ) {
        Tenant tenant = requireActiveTenant(tenantId);
        String sessionId = normalizeGuestSessionId(
                tenantId, body.containsKey("sessionId") ? body.get("sessionId") : body.get("session_id")
        );
        Map<String, Object> sanitized = new LinkedHashMap<>(body);
        sanitized.put("sessionId", sessionId);
        return gatewayClient.forwardGuestJson(
                HttpMethod.POST, "/api/v1/agent/actions", sanitized,
                tenant.getTenantId(), "guest-" + sessionId
        );
    }

    @PostMapping(value = "/{tenantId}/ai/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<StreamingResponseBody> streamGuestChat(
            @PathVariable UUID tenantId,
            @RequestBody Map<String, Object> body
    ) {
        Tenant tenant = requireActiveTenant(tenantId);
        String message = validateMessage(body);

        String guestSessionId = normalizeGuestSessionId(tenantId, body.get("session_id"));
        Map<String, Object> sanitizedBody = new LinkedHashMap<>();
        sanitizedBody.put("message", message);
        sanitizedBody.put("session_id", guestSessionId);
        sanitizedBody.put("attachments", java.util.List.of());
        sanitizedBody.put("stream_tokens", false);
        String guestUserId = "guest-" + guestSessionId;

        StreamingResponseBody stream = out -> gatewayClient.streamGuestJsonSse(
                "/api/v1/agent/chat/stream", sanitizedBody, tenant.getTenantId(), guestUserId, out
        );
        return ResponseEntity.ok().contentType(MediaType.TEXT_EVENT_STREAM).body(stream);
    }

    private Tenant requireActiveTenant(UUID tenantId) {
        return tenantRepository.findById(tenantId)
                .filter(value -> value.getStatus() == TenantStatus.ACTIVE)
                .orElseThrow(() -> new ResponseStatusException(
                        NOT_FOUND, "Trung tâm không tồn tại hoặc đã ngưng hoạt động."
                ));
    }

    private static String validateMessage(Map<String, Object> body) {
        String message = String.valueOf(body.getOrDefault("message", "")).trim();
        if (message.isEmpty() || message.length() > 1_000) {
            throw new ResponseStatusException(BAD_REQUEST, "Nội dung chat phải có từ 1 đến 1000 ký tự.");
        }
        return message;
    }

    private static String normalizeGuestSessionId(UUID tenantId, Object rawSessionId) {
        String value = rawSessionId == null ? "" : String.valueOf(rawSessionId).trim();
        String prefix = tenantId + ":";
        if (value.startsWith(prefix)) value = value.substring(prefix.length());
        if (value.isBlank()) return UUID.randomUUID().toString();
        try {
            return UUID.fromString(value).toString();
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(BAD_REQUEST, "Mã phiên khách không hợp lệ.");
        }
    }
}
