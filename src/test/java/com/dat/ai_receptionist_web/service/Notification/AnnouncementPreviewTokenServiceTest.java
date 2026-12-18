package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.config.AnnouncementProperties;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.AnnouncementErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AnnouncementPreviewTokenServiceTest {
    /** Giá trị GIẢ chỉ dùng cho test; production lấy từ biến môi trường. */
    private static final String FAKE_TEST_SECRET = "unit-test-only-fake-secret-0123456789abcdef";

    private final AnnouncementProperties properties = new AnnouncementProperties();
    private final UUID tenant = UUID.randomUUID();
    private final UUID user = UUID.randomUUID();
    private final UUID person = UUID.randomUUID();
    private static final UUID CRID = UUID.randomUUID();
    private MutableClock clock;
    private AnnouncementPreviewTokenService service;

    static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-12-18T03:00:00Z");

        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    @BeforeEach
    void setUp() {
        properties.setPreviewTokenSecret(FAKE_TEST_SECRET);
        clock = new MutableClock();
        service = new AnnouncementPreviewTokenService(properties, new ObjectMapper(), clock);
    }

    private String issue() {
        return service.issue(tenant, user, person, CRID, "fp-1", "rh-1").orElseThrow().token();
    }

    private void assertCode(Runnable r, AnnouncementErrorCode code) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    @Test
    void signAndVerifyRoundTripExposesRecipientHashAndExpiry() {
        var issued = service.issue(tenant, user, person, CRID, "fp-1", "rh-1").orElseThrow();
        var claims = service.verify(issued.token(), tenant, user, person, CRID, "fp-1");
        assertThat(claims.recipientSetHash()).isEqualTo("rh-1");
        assertThat(claims.expiresAtEpochSecond() - claims.issuedAtEpochSecond()).isEqualTo(600);
        assertThat(issued.expiresAt()).isNotNull();
        assertThat(issued.token()).contains(".").doesNotContain("rh-1").hasSizeLessThan(2048);
    }

    @Test
    void tokenExpiresAfterTtl() {
        String token = issue();
        clock.now = clock.now.plus(Duration.ofSeconds(599));
        service.verify(token, tenant, user, person, CRID, "fp-1");
        clock.now = clock.now.plusSeconds(1);
        assertCode(() -> service.verify(token, tenant, user, person, CRID, "fp-1"), AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_EXPIRED);
    }

    @Test
    void ttlComesFromConfiguration() {
        properties.setPreviewTokenTtlSeconds(60);
        String token = issue();
        clock.now = clock.now.plusSeconds(60);
        assertCode(() -> service.verify(token, tenant, user, person, CRID, "fp-1"), AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_EXPIRED);
    }

    @Test
    void tamperedPayloadOrSignatureIsInvalid() {
        String token = issue();
        String[] parts = token.split("\\.");
        // payload khác (đổi exp xa hơn) nhưng giữ chữ ký cũ
        String forged = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8)
                .replaceFirst("\"exp\":\\d+", "\"exp\":9999999999");
        String forgedToken = Base64.getUrlEncoder().withoutPadding().encodeToString(forged.getBytes(StandardCharsets.UTF_8)) + "." + parts[1];
        assertCode(() -> service.verify(forgedToken, tenant, user, person, CRID, "fp-1"), AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_INVALID);
        // chữ ký bị sửa một ký tự
        String badSig = parts[0] + "." + (parts[1].charAt(0) == 'A' ? "B" : "A") + parts[1].substring(1);
        assertCode(() -> service.verify(badSig, tenant, user, person, CRID, "fp-1"), AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_INVALID);
    }

    @Test
    void malformedTokensAreInvalid() {
        for (String bad : new String[]{"", "   ", "abc", "a.b", "a.b.c", ".", "..", "%%%.%%%", issue() + ".extra"}) {
            assertCode(() -> service.verify(bad, tenant, user, person, CRID, "fp-1"), AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_INVALID);
        }
        assertCode(() -> service.verify(null, tenant, user, person, CRID, "fp-1"), AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_INVALID);
    }

    @Test
    void tokenIsBoundToTenantSenderPersonAndRequestFingerprint() {
        String token = issue();
        assertCode(() -> service.verify(token, UUID.randomUUID(), user, person, CRID, "fp-1"), AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_INVALID);
        assertCode(() -> service.verify(token, tenant, UUID.randomUUID(), person, CRID, "fp-1"), AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_INVALID);
        assertCode(() -> service.verify(token, tenant, user, UUID.randomUUID(), CRID, "fp-1"), AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_INVALID);
        assertCode(() -> service.verify(token, tenant, user, null, CRID, "fp-1"), AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_INVALID);
        assertCode(() -> service.verify(token, tenant, user, person, CRID, "fp-edited"), AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_INVALID);
    }

    @Test
    void tokenSignedWithAnotherSecretIsRejected() {
        String foreign = issue();
        properties.setPreviewTokenSecret("a-completely-different-fake-secret-9876543210");
        assertCode(() -> service.verify(foreign, tenant, user, person, CRID, "fp-1"), AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_INVALID);
    }

    @Test
    void missingOrShortSecretDisablesTheFeatureSafely() {
        for (String weak : new String[]{"", null, "too-short"}) {
            properties.setPreviewTokenSecret(weak);
            assertThat(service.enabled()).isFalse();
            assertThat(service.issue(tenant, user, person, CRID, "fp-1", "rh-1")).isEmpty();
            assertCode(() -> service.verify("a.b", tenant, user, person, CRID, "fp-1"), AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_INVALID);
        }
    }

    @Test
    void requireFlagWithoutSecretFailsFastAtStartup() {
        AnnouncementProperties p = new AnnouncementProperties();
        p.setRequirePreviewToken(true);
        assertThatThrownBy(() -> org.springframework.test.util.ReflectionTestUtils.invokeMethod(p, "validateWorkerConfiguration"))
                .hasMessageContaining("preview-token-secret");
        p.setPreviewTokenSecret(FAKE_TEST_SECRET);
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(p, "validateWorkerConfiguration"); // không ném
        AnnouncementProperties lenient = new AnnouncementProperties();
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(lenient, "validateWorkerConfiguration"); // chỉ cảnh báo
        assertThat(lenient.isPreviewTokenEnabled()).isFalse();
    }
}
