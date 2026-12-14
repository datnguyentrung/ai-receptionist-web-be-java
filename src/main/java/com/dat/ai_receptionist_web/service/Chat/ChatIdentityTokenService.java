package com.dat.ai_receptionist_web.service.Chat;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Issues and verifies HMAC-SHA256 capability tokens for Chat Persistence (Guest and User).
 * Shared secret matches Python's INTERNAL_GATEWAY_TOKEN so Python can verify tokens locally.
 */
@Service
public class ChatIdentityTokenService {

    private static final String GUEST_PREFIX = "chat-guest-v1";
    private static final String USER_PREFIX = "chat-user-v1";
    private static final Duration GUEST_TTL = Duration.ofDays(30);
    private static final Duration USER_TTL = Duration.ofHours(1);

    private final byte[] signingKey;

    public ChatIdentityTokenService(
            @Value("${python-backend.internal-token:${PYTHON_INTERNAL_AUTH_TOKEN:${HUGGING_FACE_TOKEN:}}}") String signingSecret
    ) {
        this.signingKey = signingSecret == null ? new byte[0] : signingSecret.trim().getBytes(StandardCharsets.UTF_8);
    }

    public record IssuedGuestToken(UUID tenantId, UUID guestId, String guestToken, Instant expiresAt) {}

    public record IssuedUserToken(UUID tenantId, UUID userId, String chatToken, Instant expiresAt) {}

    public record GuestPrincipal(UUID tenantId, UUID guestId, Instant expiresAt) {}

    public IssuedGuestToken issueGuestToken(UUID tenantId, UUID guestId) {
        Instant expiresAt = Instant.now().plus(GUEST_TTL);
        String body = GUEST_PREFIX + "|" + tenantId + "|" + guestId + "|" + expiresAt.getEpochSecond();
        return new IssuedGuestToken(tenantId, guestId, sign(body), expiresAt);
    }

    public IssuedUserToken issueUserToken(UUID tenantId, UUID userId) {
        Instant expiresAt = Instant.now().plus(USER_TTL);
        String body = USER_PREFIX + "|" + tenantId + "|" + userId + "|" + expiresAt.getEpochSecond();
        return new IssuedUserToken(tenantId, userId, sign(body), expiresAt);
    }

    public Optional<GuestPrincipal> verifyGuestToken(String token) {
        if (token == null || token.isBlank() || token.length() > 2048 || signingKey.length == 0) {
            return Optional.empty();
        }
        try {
            String[] parts = token.split(Pattern.quote("."));
            if (parts.length != 2) {
                return Optional.empty();
            }
            byte[] providedSig = Base64.getUrlDecoder().decode(parts[1]);
            if (!MessageDigest.isEqual(mac(parts[0]), providedSig)) {
                return Optional.empty();
            }
            String decoded = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
            String[] fields = decoded.split(Pattern.quote("|"));
            if (fields.length != 4 || !GUEST_PREFIX.equals(fields[0])) {
                return Optional.empty();
            }
            UUID tenantId = UUID.fromString(fields[1]);
            UUID guestId = UUID.fromString(fields[2]);
            long expiresEpoch = Long.parseLong(fields[3]);
            if (expiresEpoch <= Instant.now().getEpochSecond()) {
                return Optional.empty();
            }
            return Optional.of(new GuestPrincipal(tenantId, guestId, Instant.ofEpochSecond(expiresEpoch)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private String sign(String body) {
        if (signingKey.length == 0) {
            throw new IllegalStateException("Chat identity signing secret is not configured");
        }
        String payload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(body.getBytes(StandardCharsets.UTF_8));
        String signature = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mac(payload));
        return payload + "." + signature;
    }

    private byte[] mac(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(signingKey, "HmacSHA256"));
            return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256", e);
        }
    }
}
