package com.dat.ai_receptionist_web.service.Sparring;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalPracticeVideoStorageServiceTest {
    @TempDir
    Path tempDir;

    @Test
    void saveAndLoadIfAuthorizedWorksAndDeletesCleanly() throws IOException {
        LocalPracticeVideoStorageService storage = new LocalPracticeVideoStorageService(tempDir);
        byte[] payload = new byte[]{1, 2, 3, 4, 5, 6};

        LocalPracticeVideoStorageService.StoredVideo stored = storage.save(
                "6465",
                new ByteArrayInputStream(payload),
                1024L
        );

        assertThat(stored.objectPath()).isEqualTo("practice/6465/video.mp4");
        assertThat(stored.token()).isNotBlank();
        assertThat(Files.exists(tempDir.resolve("6465.mp4"))).isTrue();
        assertThat(Files.exists(tempDir.resolve("6465.mp4.tmp"))).isFalse();

        FileSystemResource resource = storage.loadIfAuthorized("6465", stored.token());
        assertThat(resource.contentLength()).isEqualTo(payload.length);

        assertThatThrownBy(() -> storage.loadIfAuthorized("6465", "wrong-token"))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        storage.deleteByObjectPath(stored.objectPath());
        assertThat(Files.exists(tempDir.resolve("6465.mp4"))).isFalse();
        assertThatThrownBy(() -> storage.loadIfAuthorized("6465", stored.token()))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void saveRejectsOversizedOrEmptyVideoWithoutLeavingTempFile() {
        LocalPracticeVideoStorageService storage = new LocalPracticeVideoStorageService(tempDir);

        assertThatThrownBy(() -> storage.save("1234", new ByteArrayInputStream(new byte[10]), 5))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        assertThat(Files.exists(tempDir.resolve("1234.mp4.tmp"))).isFalse();

        assertThatThrownBy(() -> storage.save("1234", new ByteArrayInputStream(new byte[0]), 100))
                .isInstanceOf(ResponseStatusException.class)
                .extracting(ex -> ((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }
}
