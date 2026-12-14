package com.dat.ai_receptionist_web.service.Sparring;

import com.dat.ai_receptionist_web.dto.Sparring.SparringPracticeCreateRequest;
import com.dat.ai_receptionist_web.dto.Sparring.SparringPracticeRoomResponse;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SparringPracticeRoomRegistryTest {
    @Test
    void timelineVersionChangesOnlyForTimelineControls() throws Exception {
        var clock = new java.util.concurrent.atomic.AtomicLong(10000);
        var registry = new SparringPracticeRoomRegistry(500, clock::get);
        String code = registry.create(new SparringPracticeCreateRequest(1, 1)).roomCode();
        UUID judge = UUID.randomUUID(), host = UUID.randomUUID();
        registry.connected(code, judge, false);
        registry.videoUploaded(code, "video.mp4", "https://example.org/video.mp4");
        registry.command(code, judge, false, "ready", null, null);
        long initial = registry.get(code).snapshot().timelineVersion();
        registry.command(code, judge, false, "heartbeat", null, null);
        assertEquals(initial, registry.get(code).snapshot().timelineVersion());
        registry.command(code, host, true, "start", null, null);
        long countdown = registry.get(code).snapshot().timelineVersion();
        assertTrue(countdown > initial);
        clock.addAndGet(3000);
        var tick = SparringPracticeRoomRegistry.class.getDeclaredMethod("tickAll");
        tick.setAccessible(true);
        tick.invoke(registry);
        long running = registry.get(code).snapshot().timelineVersion();
        assertTrue(running > countdown);
        registry.command(code, judge, false, "judgeScore", "red", 2);
        assertEquals(running, registry.get(code).snapshot().timelineVersion());
        registry.command(code, host, true, "seek", null, null, 10400L);
        long seek = registry.get(code).snapshot().timelineVersion();
        assertTrue(seek > running);
        assertEquals(10400, registry.get(code).snapshot().mediaOffsetMs());
        registry.command(code, host, true, "pause", null, null, 10500L);
        long pause = registry.get(code).snapshot().timelineVersion();
        assertTrue(pause > seek);
        assertEquals(10500, registry.get(code).snapshot().mediaOffsetMs());
        registry.command(code, host, true, "resume", null, null);
        assertTrue(registry.get(code).snapshot().timelineVersion() > pause);
    }

    @Test
    void queuesRepeatedVotesAndExpiresUsingConfiguredWindow() throws Exception {
        for (long window : new long[]{500, 2000, 3000}) {
            var clock = new java.util.concurrent.atomic.AtomicLong(10000);
            var registry = new SparringPracticeRoomRegistry(window, clock::get);
            String code = registry.create(new SparringPracticeCreateRequest(3, 2)).roomCode();
            UUID a = UUID.randomUUID(), b = UUID.randomUUID(), host = UUID.randomUUID();
            registry.connected(code, a, false);
            registry.connected(code, b, false);
            registry.videoUploaded(code, "video.mp4", "https://example.org/video.mp4");
            registry.command(code, a, false, "ready", null, null);
            registry.command(code, b, false, "ready", null, null);
            registry.command(code, host, true, "start", null, null);
            clock.addAndGet(3000);
            var tick = SparringPracticeRoomRegistry.class.getDeclaredMethod("tickAll");
            tick.setAccessible(true);
            tick.invoke(registry);
            assertEquals(window / 1000.0, registry.get(code).snapshot().scoringWindowSeconds());
            registry.command(code, a, false, "judgeScore", "blue", 2);
            registry.command(code, a, false, "judgeScore", "blue", 2);
            assertEquals(0, registry.get(code).snapshot().blueScore());
            registry.command(code, b, false, "judgeScore", "blue", 2);
            registry.command(code, b, false, "judgeScore", "blue", 2);
            assertEquals(4, registry.get(code).snapshot().blueScore());
            registry.command(code, a, false, "judgeScore", "red", 1);
            clock.addAndGet(window);
            registry.command(code, b, false, "judgeScore", "red", 1);
            assertEquals(0, registry.get(code).snapshot().redScore());
        }
        assertThrows(IllegalArgumentException.class, () -> new SparringPracticeRoomRegistry(0));
    }

    @Test
    void startsWithConsensusReadyJudgesWithoutFillingAllSlots() {
        SparringPracticeRoomRegistry registry = new SparringPracticeRoomRegistry(500);
        String code = registry.create(new SparringPracticeCreateRequest(3, 2)).roomCode();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID host = UUID.randomUUID();
        registry.connected(code, first, false);
        registry.connected(code, second, false);
        assertFalse(registry.get(code).snapshot().canStart());
        registry.videoUploaded(code, "practice/" + code + "/video.mp4", "https://signed.example/video.mp4");
        registry.command(code, first, false, "ready", null, null);
        assertFalse(registry.get(code).snapshot().canStart());
        assertThrows(RuntimeException.class, () -> registry.command(code, host, true, "start", null, null));
        registry.command(code, second, false, "ready", null, null);
        assertTrue(registry.get(code).snapshot().canStart());
        registry.command(code, host, true, "start", null, null);
        assertEquals("COUNTDOWN", registry.get(code).snapshot().status());

        UUID third = UUID.randomUUID();
        registry.connected(code, third, false);
        assertTrue(registry.get(code).snapshot().canStart());
        registry.disconnected(code, third, false);
        assertTrue(registry.get(code).snapshot().canStart());
        registry.command(code, host, true, "resume", null, null);
        assertEquals("COUNTDOWN", registry.get(code).snapshot().status());

        registry.disconnected(code, second, false);
        assertFalse(registry.get(code).snapshot().canStart());
        assertThrows(RuntimeException.class, () -> registry.command(code, host, true, "resume", null, null));
    }

    @Test
    void startsOnlyWhenEveryJudgeReadyAndCountsMatchingVotesOnce() throws Exception {
        SparringPracticeRoomRegistry registry = new SparringPracticeRoomRegistry(500);
        SparringPracticeRoomResponse room = registry.create(new SparringPracticeCreateRequest(2, 2));
        UUID judgeOne = UUID.randomUUID(); UUID judgeTwo = UUID.randomUUID(); UUID host = UUID.randomUUID();

        registry.connected(room.roomCode(), judgeOne, false);
        registry.connected(room.roomCode(), judgeTwo, false);
        registry.videoUploaded(room.roomCode(), "practice/" + room.roomCode() + "/video.mp4", "https://signed.example/video.mp4");
        registry.command(room.roomCode(), judgeOne, false, "ready", null, null);
        registry.command(room.roomCode(), judgeTwo, false, "ready", null, null);
        assertTrue(registry.get(room.roomCode()).snapshot().canStart());

        registry.command(room.roomCode(), host, true, "start", null, null);
        Thread.sleep(3_200);
        registry.command(room.roomCode(), judgeOne, false, "judgeScore", "red", 3);
        registry.command(room.roomCode(), judgeTwo, false, "judgeScore", "red", 3);
        assertEquals(3, registry.get(room.roomCode()).snapshot().redScore());

        registry.command(room.roomCode(), judgeOne, false, "judgeScore", "red", 3);
        assertEquals(3, registry.get(room.roomCode()).snapshot().redScore());
        registry.command(room.roomCode(), judgeTwo, false, "judgeScore", "red", 3);
        assertEquals(6, registry.get(room.roomCode()).snapshot().redScore());
    }

    @Test
    void disconnectPausesRunningPracticeImmediately() throws Exception {
        SparringPracticeRoomRegistry registry = new SparringPracticeRoomRegistry(500);
        SparringPracticeRoomResponse room = registry.create(new SparringPracticeCreateRequest(1, 1));
        UUID judge = UUID.randomUUID();
        registry.connected(room.roomCode(), judge, false);
        registry.videoUploaded(room.roomCode(), "practice/" + room.roomCode() + "/video.mp4", "https://signed.example/video.mp4");
        registry.command(room.roomCode(), judge, false, "ready", null, null);
        registry.command(room.roomCode(), UUID.randomUUID(), true, "start", null, null);
        Thread.sleep(3_200);
        registry.disconnected(room.roomCode(), judge, false);
        assertEquals("PAUSED", registry.get(room.roomCode()).snapshot().status());
    }

    @Test
    void operatorPauseAndSeekKeepTheSharedMediaPosition() throws Exception {
        SparringPracticeRoomRegistry registry = new SparringPracticeRoomRegistry(500);
        SparringPracticeRoomResponse room = registry.create(new SparringPracticeCreateRequest(1, 1));
        UUID judge = UUID.randomUUID(); UUID host = UUID.randomUUID();
        registry.connected(room.roomCode(), judge, false);
        registry.videoUploaded(room.roomCode(), "practice/" + room.roomCode() + "/video.mp4", "https://signed.example/video.mp4");
        registry.command(room.roomCode(), judge, false, "ready", null, null);
        registry.command(room.roomCode(), host, true, "start", null, null);
        Thread.sleep(3_200);
        assertEquals("RUNNING", registry.get(room.roomCode()).snapshot().status());

        // Chỉ operator được điều khiển timeline.
        assertThrows(RuntimeException.class, () -> registry.command(room.roomCode(), judge, false, "seek", null, null, 5_000L));
        assertThrows(RuntimeException.class, () -> registry.command(room.roomCode(), judge, false, "pause", null, null, null));
        // Vị trí thiếu hoặc âm bị từ chối.
        assertThrows(RuntimeException.class, () -> registry.command(room.roomCode(), host, true, "seek", null, null, null));
        assertThrows(RuntimeException.class, () -> registry.command(room.roomCode(), host, true, "seek", null, null, -1L));

        // Tua khi đang chạy: vẫn RUNNING và đồng hồ tiếp tục từ vị trí mới.
        SparringPracticeRoomResponse.Snapshot seeked = registry.command(room.roomCode(), host, true, "seek", null, null, 10_000L).snapshot();
        assertEquals("RUNNING", seeked.status());
        assertTrue(seeked.mediaOffsetMs() >= 10_000 && seeked.mediaOffsetMs() < 10_500);

        // Dừng: chốt đúng vị trí operator đang xem.
        SparringPracticeRoomResponse.Snapshot paused = registry.command(room.roomCode(), host, true, "pause", null, null, 12_345L).snapshot();
        assertEquals("PAUSED", paused.status());
        assertEquals(12_345L, paused.mediaOffsetMs());

        // Tua lùi khi đang dừng: vị trí đúng bằng giá trị gửi lên và không tự chạy.
        SparringPracticeRoomResponse.Snapshot back = registry.command(room.roomCode(), host, true, "seek", null, null, 2_000L).snapshot();
        assertEquals("PAUSED", back.status());
        assertEquals(2_000L, back.mediaOffsetMs());
    }

    @Test
    void allowsReplacingVideoWhenNotRunningAndResetsTimeline() {
        SparringPracticeRoomRegistry registry = new SparringPracticeRoomRegistry();
        String code = registry.create(new SparringPracticeCreateRequest(1, 1)).roomCode();
        UUID judge = UUID.randomUUID(), host = UUID.randomUUID();
        registry.connected(code, judge, false);

        registry.videoUploaded(code, "practice/" + code + "/video.mp4", "/api/v1/sparring/practice-rooms/" + code + "/video?token=first");
        registry.command(code, judge, false, "ready", null, null);
        registry.command(code, host, true, "seek", null, null, 5_000L);

        long beforeVersion = registry.get(code).snapshot().timelineVersion();
        SparringPracticeRoomResponse.Snapshot replaced = registry.videoUploaded(
                code,
                "practice/" + code + "/video.mp4",
                "/api/v1/sparring/practice-rooms/" + code + "/video?token=second"
        ).snapshot();

        assertEquals("WAITING", replaced.status());
        assertEquals(0L, replaced.mediaOffsetMs());
        assertEquals(0, replaced.redScore());
        assertEquals(0, replaced.blueScore());
        assertTrue(replaced.timelineVersion() > beforeVersion);
        assertEquals("/api/v1/sparring/practice-rooms/" + code + "/video?token=second", replaced.videoUrl());

        // Đang COUNTDOWN thì không cho đổi video.
        registry.command(code, host, true, "start", null, null);
        assertThrows(RuntimeException.class, () -> registry.videoUploaded(
                code,
                "practice/" + code + "/video.mp4",
                "/api/v1/sparring/practice-rooms/" + code + "/video?token=third"
        ));
    }
}
