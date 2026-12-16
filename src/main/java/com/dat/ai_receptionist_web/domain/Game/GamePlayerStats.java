package com.dat.ai_receptionist_web.domain.Game;

import com.dat.ai_receptionist_web.domain.Base.TenantScopedEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "game_player_stats", schema = "game")
public class GamePlayerStats extends TenantScopedEntity {
    @Id
    @Column(name = "stat_id")
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "p_str", nullable = false)
    private double pStr = 0.0;

    @Column(name = "p_end", nullable = false)
    private double pEnd = 0.0;

    @Column(name = "p_spd", nullable = false)
    private double pSpd = 0.0;

    @Column(name = "p_ref", nullable = false)
    private double pRef = 0.0;

    @Column(name = "p_acc", nullable = false)
    private double pAcc = 0.0;

    @Column(name = "p_int", nullable = false)
    private double pInt = 0.0;

    @Column(name = "f_str", nullable = false)
    private double fStr = 100.0;

    @Column(name = "f_end", nullable = false)
    private double fEnd = 100.0;

    @Column(name = "f_spd", nullable = false)
    private double fSpd = 100.0;

    @Column(name = "f_ref", nullable = false)
    private double fRef = 100.0;

    @Column(name = "f_acc", nullable = false)
    private double fAcc = 100.0;

    @Column(name = "f_int", nullable = false)
    private double fInt = 100.0;

    @Column(name = "last_qualified_str")
    private LocalDate lastQualifiedStr;

    @Column(name = "last_qualified_end")
    private LocalDate lastQualifiedEnd;

    @Column(name = "last_qualified_spd")
    private LocalDate lastQualifiedSpd;

    @Column(name = "last_qualified_ref")
    private LocalDate lastQualifiedRef;

    @Column(name = "last_qualified_acc")
    private LocalDate lastQualifiedAcc;

    @Column(name = "last_qualified_int")
    private LocalDate lastQualifiedInt;

    @Column(name = "last_decay_str")
    private LocalDate lastDecayStr;

    @Column(name = "last_decay_end")
    private LocalDate lastDecayEnd;

    @Column(name = "last_decay_spd")
    private LocalDate lastDecaySpd;

    @Column(name = "last_decay_ref")
    private LocalDate lastDecayRef;

    @Column(name = "last_decay_acc")
    private LocalDate lastDecayAcc;

    @Column(name = "last_decay_int")
    private LocalDate lastDecayInt;

    @Column(name = "daily_stat_points_used", nullable = false)
    private double dailyStatPointsUsed = 0.0;

    @Column(name = "daily_stat_business_date")
    private LocalDate dailyStatBusinessDate;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "axis_scores", nullable = false, columnDefinition = "jsonb")
    private String axisScores = "{}";

    @Version
    @Column(name = "version", nullable = false)
    private int version = 1;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
