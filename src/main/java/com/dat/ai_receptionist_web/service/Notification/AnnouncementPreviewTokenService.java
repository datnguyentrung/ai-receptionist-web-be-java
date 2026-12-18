package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.config.AnnouncementProperties;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.AnnouncementErrorCode;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Preview token STATELESS: {@code base64url(payload) "." base64url(HMAC-SHA256(secret, base64url(payload)))}.
 * Payload buộc tenant, người gửi, active person, request fingerprint (đã gồm title/body/urgent/targets/audiences),
 * recipientSetHash và hạn dùng. Token KHÔNG nằm trong idempotency fingerprint và không bao giờ được log.
 * Secret lấy từ cấu hình/env; không có secret đủ mạnh ⇒ {@link #enabled()} = false (không phát hành token).
 */
@Service
public class AnnouncementPreviewTokenService {
    static final int VERSION = 1;
    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64D = Base64.getUrlDecoder();

    public record Issued(String token, LocalDateTime expiresAt) {
    }

    public record Claims(UUID tenantId, UUID userId, UUID personId, String requestFingerprint, String recipientSetHash,
                         long issuedAtEpochSecond, long expiresAtEpochSecond) {
    }

    private final AnnouncementProperties properties;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Autowired
    public AnnouncementPreviewTokenService(AnnouncementProperties properties, ObjectMapper objectMapper) {
        this(properties, objectMapper, Clock.system(AnnouncementService.ZONE));
    }

    AnnouncementPreviewTokenService(AnnouncementProperties properties, ObjectMapper objectMapper, Clock clock) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    public boolean enabled() {
        return properties.isPreviewTokenEnabled();
    }

    /** @return empty khi tính năng bị tắt (thiếu/ngắn secret). */
    public Optional<Issued> issue(UUID tenantId, UUID userId, UUID personId, UUID clientRequestId, String requestFingerprint,
                                  String recipientSetHash) {
        if (!enabled() || clientRequestId == null) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        Instant exp = now.plusSeconds(properties.getPreviewTokenTtlSeconds());
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("v", VERSION);
        payload.put("tid", tenantId.toString());
        payload.put("uid", userId.toString());
        if (personId != null) payload.put("pid", personId.toString());
        payload.put("crid", clientRequestId.toString());
        payload.put("rf", requestFingerprint);
        payload.put("rh", recipientSetHash);
        payload.put("iat", now.getEpochSecond());
        payload.put("exp", exp.getEpochSecond());
        try {
            String body = B64.encodeToString(objectMapper.writeValueAsBytes(payload));
            String token = body + "." + B64.encodeToString(hmac(body));
            return Optional.of(new Issued(token, LocalDateTime.ofInstant(exp, AnnouncementService.ZONE)));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize preview token", e);
        }
    }

    /**
     * Kiểm tra chữ ký → hạn dùng → ràng buộc (tenant, người gửi, active person, request fingerprint).
     *
     * @throws ApiException ANNOUNCEMENT_PREVIEW_INVALID (sai định dạng/chữ ký/ràng buộc, hoặc tính năng tắt) hoặc
     *                      ANNOUNCEMENT_PREVIEW_EXPIRED
     */
    public Claims verify(String token, UUID tenantId, UUID userId, UUID personId, UUID clientRequestId, String requestFingerprint) {
        if (!enabled() || token == null) {
            throw invalid();
        }
        String[] parts = token.split("\\.", -1);
        if (parts.length != 2 || parts[0].isEmpty() || parts[1].isEmpty()) {
            throw invalid();
        }
        byte[] givenSignature;
        JsonNode payload;
        try {
            givenSignature = B64D.decode(parts[1]);
            if (!MessageDigest.isEqual(hmac(parts[0]), givenSignature)) {
                throw invalid();
            }
            payload = objectMapper.readTree(B64D.decode(parts[0]));
        } catch (IllegalArgumentException | java.io.IOException e) {
            throw invalid();
        }
        if (payload == null || payload.path("v").asInt(-1) != VERSION || !payload.hasNonNull("exp")
                || !payload.hasNonNull("rh") || !payload.hasNonNull("rf")) {
            throw invalid();
        }
        long exp = payload.path("exp").asLong();
        if (clock.instant().getEpochSecond() >= exp) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_EXPIRED);
        }
        UUID tokenPerson = payload.hasNonNull("pid") ? parseUuid(payload.path("pid").asText()) : null;
        if (!Objects.equals(parseUuid(payload.path("tid").asText()), tenantId)
                || !Objects.equals(parseUuid(payload.path("uid").asText()), userId)
                || !Objects.equals(tokenPerson, personId)
                || clientRequestId == null
                || !Objects.equals(payload.hasNonNull("crid") ? parseUuid(payload.path("crid").asText()) : null, clientRequestId)
                || !constantTimeEquals(payload.path("rf").asText(), requestFingerprint)) {
            throw invalid();
        }
        return new Claims(tenantId, userId, tokenPerson, payload.path("rf").asText(), payload.path("rh").asText(),
                payload.path("iat").asLong(), exp);
    }

    private static UUID parseUuid(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b == null ? new byte[0] : b.getBytes(StandardCharsets.UTF_8));
    }

    private static ApiException invalid() {
        return new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_INVALID);
    }

    private byte[] hmac(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(properties.getPreviewTokenSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", e);
        }
    }
}
