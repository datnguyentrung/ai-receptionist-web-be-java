package com.dat.ai_receptionist_web.repository.Game.v7;

import com.dat.ai_receptionist_web.domain.Game.v7.GameV7RunEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface GameV7RunEventRepository extends JpaRepository<GameV7RunEvent, UUID> {
    Optional<GameV7RunEvent> findTopByRunIdOrderBySeqDesc(UUID runId);
    boolean existsByRunIdAndSeq(UUID runId, int seq);
}
