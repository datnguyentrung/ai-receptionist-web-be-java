package com.dat.ai_receptionist_web.repository.Game;

import com.dat.ai_receptionist_web.domain.Game.GamePlayEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface GamePlayEventRepository extends JpaRepository<GamePlayEvent, UUID> {
    Optional<GamePlayEvent> findTopBySessionIdAndEventKindOrderBySeqDesc(UUID sessionId, String eventKind);

    boolean existsBySessionIdAndEventKindAndSeq(UUID sessionId, String eventKind, int seq);

    Optional<GamePlayEvent> findBySessionIdAndEventKindAndActionId(UUID sessionId, String eventKind, UUID actionId);
}
