package com.dat.ai_receptionist_web.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AnnouncementPropertiesSecretPolicyTest {
    private static AnnouncementProperties props(String secret, String... profiles) {
        AnnouncementProperties p = new AnnouncementProperties();
        p.setPreviewTokenSecret(secret);
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(profiles);
        p.setEnvironmentForTest(env);
        return p;
    }

    @Test
    void prodProfileFailsFastWithoutAStrongSecret() {
        assertThatThrownBy(() -> props("", "prod").validateWorkerConfiguration()).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> props("short", "production").validateWorkerConfiguration()).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void prodWithSecretAndNonProdWithoutSecretBothStart() {
        assertThatCode(() -> props("x".repeat(40), "prod").validateWorkerConfiguration()).doesNotThrowAnyException();
        assertThatCode(() -> props("", "dev").validateWorkerConfiguration()).doesNotThrowAnyException();
        assertThatCode(() -> props("").validateWorkerConfiguration()).doesNotThrowAnyException();
    }

    @Test
    void requirePreviewTokenStaysOffByDefault() {
        org.assertj.core.api.Assertions.assertThat(new AnnouncementProperties().isRequirePreviewToken()).isFalse();
    }
}
