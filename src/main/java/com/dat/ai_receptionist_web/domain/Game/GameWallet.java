package com.dat.ai_receptionist_web.domain.Game;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "game_wallet", schema = "game")
public class GameWallet extends TenantScopedEntity {
    @Id
    @Column(name = "wallet_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "gold_g", nullable = false)
    private int goldG = 500;

    @Column(name = "attendance_j", nullable = false)
    private int attendanceJ = 0;

    @Column(name = "card_fragments", nullable = false)
    private int cardFragments = 0;

    @Column(name = "debt_g", nullable = false)
    private int debtG = 0;

    @Column(name = "debt_j", nullable = false)
    private int debtJ = 0;

    @Column(name = "saved_stamina", nullable = false)
    private int savedStamina = 100;

    @Column(name = "anchor_epoch_sec", nullable = false)
    private long anchorEpochSec = Instant.now().getEpochSecond();

    @Column(name = "daily_potion_date")
    private LocalDate dailyPotionDate;

    @Column(name = "daily_potion_count", nullable = false)
    private int dailyPotionCount = 0;

    @Version
    @Column(name = "version", nullable = false)
    private int version;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
