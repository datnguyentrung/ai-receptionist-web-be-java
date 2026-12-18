package com.dat.ai_receptionist_web.repository.Notification;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AnnouncementLikeTest {
    @Test
    void wildcardsAndEscapeCharacterInKeywordAreEscaped() {
        assertThat(AnnouncementLike.contains("  100%_Off! ")).isEqualTo("%100!%!_off!!%");
        assertThat(AnnouncementLike.contains("Lớp A")).isEqualTo("%lớp a%");
    }
}
