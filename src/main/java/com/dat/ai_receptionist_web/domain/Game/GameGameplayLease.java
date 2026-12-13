package com.dat.ai_receptionist_web.domain.Game;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Getter @Setter
@Entity
@Table(name = "game_gameplay_lease", schema = "game")
public class GameGameplayLease extends TenantScopedEntity {
    @Id @Column(name = "lease_id") private UUID id;
    @Column(name = "student_id", nullable = false) private UUID studentId;
    @Column(name = "local_date", nullable = false) private LocalDate localDate;
    @Column(name = "active_session_token") private String activeSessionToken;
    @Column(name = "gameplay_used_sec", nullable = false) private int gameplayUsedSec = 0;
    @Column(name = "screen_used_sec", nullable = false) private int screenUsedSec = 0;
    @Column(name = "last_heartbeat_at") private Instant lastHeartbeatAt;
    @Version private int version;
}
