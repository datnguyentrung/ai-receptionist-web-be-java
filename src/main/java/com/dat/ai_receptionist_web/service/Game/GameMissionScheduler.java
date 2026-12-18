package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.domain.Game.GamePlayer;
import com.dat.ai_receptionist_web.repository.Game.GamePlayerRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;

/**
 * Daily cronjob that pre-generates daily mission slots for active game players
 * at 00:05 Asia/Ho_Chi_Minh so missions are ready before players open /game.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GameMissionScheduler {

    private final GamePlayerRepository playerRepository;
    private final GameMissionAssignmentService assignmentService;

    @Scheduled(cron = "${app.background.game-missions-cron:0 5 0 * * *}", zone = "Asia/Ho_Chi_Minh")
    public void preGenerateDailyMissions() {
        LocalDate today = LocalDate.now(GameMissionSupport.VN_ZONE);
        List<GamePlayer> players = playerRepository.findAll();
        int processed = 0;
        for (GamePlayer player : players) {
            try {
                assignmentService.ensureDailyMissionsForDate(player.getStudentId(), today);
                processed++;
            } catch (Exception ex) {
                log.warn("Failed to pre-generate daily missions for studentId={} date={}: {}",
                        player.getStudentId(), today, ex.getMessage());
            }
        }
        log.info("GameMissionScheduler pre-generated daily missions for {} players on {}", processed, today);
    }
}
