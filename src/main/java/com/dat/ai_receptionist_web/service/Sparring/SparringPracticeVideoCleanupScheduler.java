package com.dat.ai_receptionist_web.service.Sparring;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/** Fallback cho host quên đóng buổi: video tạm trên disk và state chỉ sống tối đa 24 giờ. */
@Slf4j
@Component
@RequiredArgsConstructor
public class SparringPracticeVideoCleanupScheduler {
    private final SparringPracticeRoomRegistry rooms;
    private final LocalPracticeVideoStorageService localVideoStorage;

    @Scheduled(cron = "${app.background.sparring-video-cleanup-cron:0 15 3 * * *}", zone = "Asia/Ho_Chi_Minh")
    public void cleanupAbandonedRooms() {
        long threshold = Instant.now().minus(Duration.ofHours(24)).toEpochMilli();
        for (String objectPath : rooms.removeAbandonedVideoPaths(threshold)) {
            try { localVideoStorage.deleteByObjectPath(objectPath); }
            catch (RuntimeException error) { log.warn("Could not clean abandoned sparring-practice video: {}", objectPath, error); }
        }
    }
}
