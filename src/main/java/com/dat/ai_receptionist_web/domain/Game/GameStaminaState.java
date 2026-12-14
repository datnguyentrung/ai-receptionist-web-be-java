package com.dat.ai_receptionist_web.domain.Game;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.util.UUID;

@Getter @Setter
@Entity
@Table(name = "game_stamina_state", schema = "game")
public class GameStaminaState extends TenantScopedEntity {
    @Id
    @Column(name = "stamina_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "saved_stamina", nullable = false)
    private int savedStamina = 100;

    @Column(name = "anchor_epoch_sec", nullable = false)
    private long anchorEpochSec;

    @Column(name = "daily_potion_date")
    private LocalDate dailyPotionDate;

    @Column(name = "daily_potion_count", nullable = false)
    private int dailyPotionCount = 0;

    @Version
    private int version;
}
