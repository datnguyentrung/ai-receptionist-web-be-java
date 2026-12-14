package com.dat.ai_receptionist_web.service.Game.engine;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.*;

public final class GameCombatModels {
    private GameCombatModels() {}

    public enum BattlePhase {
        CREATED, PLAN, LOCK, RESOLVE_PLAYER, RESOLVE_BOSS, PAUSED, TERMINAL
    }

    public enum BattleOutcome {
        NONE, WIN, LOSS, ABANDON, SERVER_ERROR
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class StatusInstance {
        private String effectId;
        private String key;          // ATK_UP, ATK_DOWN, DEF_UP, DEF_DOWN, SPD_UP, SPD_DOWN, EVADE_UP, CRIT_UP, DR, STUN, BURN, TAUNT, COUNTER, GUARD_LINK
        private int magnitudeBp;
        private int expiresAtRound;  // inclusive: expires at END_ROUND of expiresAtRound
        private int charges;         // e.g. 1 for GUARD_LINK / COUNTER
        private Integer linkedSlot;  // for GUARD_LINK
        private int sequence;        // tie-breaker for latest taunt
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ShieldLayer {
        private String effectId;
        private int amount;
        private int expiresAtRound;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CombatUnit {
        private int slot;            // 0..3 for player team, 99 for enemy/boss
        private String unitId;       // "CH", "H01".."H09", "S01".."S30", "B01".."B12"
        private String visualId;     // "P01", "P02", "H01".., "S01".., "B01"..
        private String name;
        private boolean isPlayer;
        private boolean isCommander;
        private String row;          // "FRONT", "BACK", "ENEMY"
        private int hp;
        private int hpMax;
        private long baseAtkCenti;
        private long baseDefCenti;
        private long baseSpdCenti;
        private int baseCritBp;
        private int baseEvadeBp;
        private int baseDrBp;
        private int cardHealFactorBp; // 10000 default, 12000 for H07, 10800 for MS 2pc
        private boolean alive;
        private String passiveKey;
        private List<String> equippedSetIds;
        @Builder.Default private List<ShieldLayer> shields = new ArrayList<>();
        @Builder.Default private List<StatusInstance> statuses = new ArrayList<>();
        private int nextStunnableRound;
        private int passiveAtkStacks; // for AI L / B09

        public int totalShield() {
            return shields.stream().mapToInt(ShieldLayer::getAmount).sum();
        }
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class HandSlot {
        private String handSlotId;
        private String cardId;
        private int costNl;
        private int level;
        private boolean fallback;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PlanAssignment {
        private String handSlotId;
        private String cardId;
        private int actorSlot;
        private Integer targetSlot;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class EnemyIntent {
        private String patternId;
        private int cycleStep;
        private String actionType;   // SINGLE, AOE, SHIELD, HEAL, CHARGE, BUFF, DEBUFF
        private int multBp;
        private int ratioBp;
        private String targetRule;   // FRONT_LOW, BACK_LOW, ALL, SELF
        private Integer targetSlot;
        private String statusKey;
        private int statusMagBp;
        private int statusDurationRounds;
        private boolean phase2Triggered;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class BattleSnapshot {
        private String battleId;
        private String mode;         // CAMPAIGN, BOSS_EVENT, TOWER, WEEKLY
        private String difficulty;   // STANDARD, FRIENDLY, D1, D2, D3
        private BattlePhase phase;
        private BattleOutcome outcome;
        private int round;
        private int maxRounds;
        private int energyNl;
        private int roundEnergyMax;
        private int rerollsRemaining;
        private boolean shieldHalvedByWeekly; // W1: 0.7x shield
        private List<CombatUnit> units;
        private List<String> deckCardIds;
        private Map<String, Integer> cardLevels;
        private Map<String, Integer> cooldowns; // cardId -> nextEligibleRound
        private List<String> previousHandCardIds;
        private List<HandSlot> hand;
        private List<PlanAssignment> plan;
        private EnemyIntent enemyIntent;
        private int stateVersion;
        private int lastSeq;
        private long rngCursor;
        private String catalogVersion;
        private int stars;
        private boolean commanderSurvived;
        private int companionsKoCount;
        private Set<String> usedCardIds;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class BattleEventRecord {
        private int seq;
        private int stateVersion;
        private int round;
        private String type;
        private Map<String, Object> payload;
    }

    @Data @Builder @NoArgsConstructor @AllArgsConstructor
    public static class EngineStepResult {
        private BattleSnapshot snapshot;
        private List<BattleEventRecord> events;
        private boolean accepted;
        private String errorCode;
        private String errorMessage;
    }
}
