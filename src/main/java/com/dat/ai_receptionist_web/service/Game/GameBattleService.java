package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Game.*;
import com.dat.ai_receptionist_web.repository.Game.*;
import com.dat.ai_receptionist_web.service.Game.engine.GameCombatEngine;
import com.dat.ai_receptionist_web.service.Game.engine.GameCombatModels.*;
import com.dat.ai_receptionist_web.service.Game.engine.GameFormulaMath;
import com.dat.ai_receptionist_web.service.Game.engine.HmacDeterministicRng;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
public class GameBattleService {
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final GameCatalogService catalog;
    private final GameCombatEngine combatEngine;
    private final GameProfileEconomyService economyService;
    private final GamePlayerRepository playerRepo;
    private final GamePlayerStatsRepository statsRepo;
    private final GameInventoryRepository inventoryRepo;
    private final GamePlaySessionRepository sessionRepo;
    private final GamePlayEventRepository eventRepo;
    private final ObjectMapper objectMapper;

    @Transactional
    public Map<String, Object> startBattle(UUID studentId, String mode, String targetId, String difficulty, String idempotencyKey) {
        UUID tenantId = TenantContext.requireTenantId();
        List<GamePlaySession> active = sessionRepo.findByTenantIdAndStudentIdAndSessionTypeAndStatusIn(
                tenantId, studentId, GamePlaySession.TYPE_BATTLE, List.of("PLAN", "PAUSED"));
        if (!active.isEmpty()) {
            GamePlaySession existing = active.getFirst();
            return Map.of("battleId", existing.getId(), "snapshot", readBattleSnapshot(existing), "reused", true);
        }

        GamePlayer player = playerRepo.findByTenantIdAndStudentId(tenantId, studentId).orElseThrow();
        int stCost = "BOSS_EVENT".equals(mode) ? 0 : ("CAMPAIGN".equals(mode) && catalog.getStage(Integer.parseInt(targetId)).get("isChapterBoss").asBoolean() ? 20 : 10);
        if (!economyService.debitStamina(studentId, stCost)) {
            throw new IllegalStateException("INSUFFICIENT_ST");
        }

        List<CombatUnit> units = buildPlayerUnits(tenantId, studentId, player);
        CombatUnit enemy = buildEnemyUnit(mode, targetId, difficulty);
        units.add(enemy);

        List<String> deckCards = resolveActiveDeckCards(player);
        Map<String, Integer> cardLevels = new HashMap<>();
        for (GameInventory oc : inventoryRepo.findByTenantIdAndStudentIdAndItemType(tenantId, studentId, GameInventory.TYPE_CARD)) {
            cardLevels.put(oc.getItemCode(), oc.getLevel());
        }

        byte[] seed = new byte[16];
        SECURE_RANDOM.nextBytes(seed);
        String seedHex = HexFormat.of().formatHex(seed);
        HmacDeterministicRng rng = HmacDeterministicRng.fromHexSeed(seedHex, 0);

        UUID battleId = UUID.randomUUID();
        String aiPattern = resolveAiPattern(mode, targetId);
        BattleSnapshot snap = BattleSnapshot.builder()
                .battleId(battleId.toString())
                .mode(mode)
                .difficulty(difficulty != null ? difficulty : "STANDARD")
                .phase(BattlePhase.CREATED)
                .outcome(BattleOutcome.NONE)
                .round(1)
                .maxRounds("BOSS_EVENT".equals(mode) ? 20 : 15)
                .energyNl(3)
                .roundEnergyMax("WEEKLY".equals(mode) && "W2".equals(targetId) ? 2 : 3)
                .rerollsRemaining(1)
                .shieldHalvedByWeekly("WEEKLY".equals(mode) && "W1".equals(targetId))
                .units(units)
                .deckCardIds(deckCards)
                .cardLevels(cardLevels)
                .cooldowns(new HashMap<>())
                .previousHandCardIds(new ArrayList<>())
                .hand(new ArrayList<>())
                .plan(new ArrayList<>())
                .enemyIntent(EnemyIntent.builder().patternId(aiPattern).build())
                .stateVersion(1)
                .lastSeq(0)
                .rngCursor(0)
                .catalogVersion(catalog.getCatalogVersion())
                .usedCardIds(new HashSet<>())
                .build();

        EngineStepResult startRes = combatEngine.startRound(snap, rng);
        BattleSnapshot startedSnap = startRes.getSnapshot();

        GamePlaySession session = new GamePlaySession();
        session.setId(battleId);
        session.setTenantId(tenantId);
        session.setStudentId(studentId);
        session.setSessionType(GamePlaySession.TYPE_BATTLE);
        session.setMode(mode);
        session.setTargetId(targetId);
        session.setDifficulty(startedSnap.getDifficulty());
        session.setCatalogVersion(catalog.getCatalogVersion());
        session.setStatus(startedSnap.getPhase().name());
        session.setStateVersion(startedSnap.getStateVersion());
        session.setLastSeq(startedSnap.getLastSeq());
        session.setStateJson(writeBattleState(startedSnap.getRound(), seedHex, startedSnap.getRngCursor(), startedSnap, null, stCost, "NONE"));
        session.setStartedAt(Instant.now());
        session.setUpdatedAt(Instant.now());
        sessionRepo.save(session);

        return Map.of("battleId", battleId, "snapshot", startedSnap, "events", startRes.getEvents());
    }

    @Transactional
    public EngineStepResult handleCommand(UUID studentId, UUID battleId, UUID actionId, String commandType, int expectedVersion, Map<String, Object> payload) {
        UUID tenantId = TenantContext.requireTenantId();
        GamePlaySession session = sessionRepo.findByIdAndTenantIdAndStudentIdAndSessionType(
                battleId, tenantId, studentId, GamePlaySession.TYPE_BATTLE).orElseThrow();

        Optional<GamePlayEvent> dup = eventRepo.findBySessionIdAndEventKindAndActionId(
                battleId, GamePlayEvent.KIND_COMMAND_RECEIPT, actionId);
        if (dup.isPresent()) {
            return EngineStepResult.builder().snapshot(readBattleSnapshot(session)).events(List.of()).accepted(true).build();
        }
        if (session.getStateVersion() != expectedVersion && !"PAUSE".equals(commandType)) {
            return EngineStepResult.builder().snapshot(readBattleSnapshot(session)).events(List.of()).accepted(false).errorCode("STALE_VERSION").errorMessage("Version mismatch").build();
        }

        ObjectNode state = readStateNode(session);
        BattleSnapshot snap = readBattleSnapshotFromState(state);
        String rngSeedEnc = state.path("rngSeedEnc").asText("");
        long rngCursor = state.path("rngCursor").asLong(0L);
        HmacDeterministicRng rng = HmacDeterministicRng.fromHexSeed(rngSeedEnc, rngCursor);

        EngineStepResult res = switch (commandType) {
            case "SELECT_CARD" -> combatEngine.selectCard(
                    snap,
                    String.valueOf(payload.get("handSlotId")),
                    ((Number) payload.get("actorSlot")).intValue(),
                    payload.get("targetSlot") != null ? ((Number) payload.get("targetSlot")).intValue() : null
            );
            case "UNSELECT_CARD" -> combatEngine.unselectCard(snap, String.valueOf(payload.get("handSlotId")));
            case "REROLL_ALL" -> combatEngine.rerollAll(snap, rng);
            case "END_TURN" -> combatEngine.lockAndResolveRound(snap, rng);
            case "PAUSE" -> {
                snap.setPhase(BattlePhase.PAUSED);
                snap.setStateVersion(snap.getStateVersion() + 1);
                yield EngineStepResult.builder().snapshot(snap).events(List.of()).accepted(true).build();
            }
            case "ABANDON" -> {
                snap.setPhase(BattlePhase.TERMINAL);
                snap.setOutcome(BattleOutcome.ABANDON);
                snap.setStateVersion(snap.getStateVersion() + 1);
                yield EngineStepResult.builder().snapshot(snap).events(List.of()).accepted(true).build();
            }
            default -> EngineStepResult.builder().snapshot(snap).events(List.of()).accepted(false).errorCode("UNKNOWN_COMMAND").build();
        };

        if (res.isAccepted()) {
            BattleSnapshot next = res.getSnapshot();
            session.setStatus(next.getPhase().name());
            session.setStateVersion(next.getStateVersion());
            session.setLastSeq(next.getLastSeq());
            if (next.getPhase() == BattlePhase.TERMINAL) {
                session.setOutcome(next.getOutcome() != null ? next.getOutcome().name() : null);
                session.setEndedAt(Instant.now());
            }
            session.setUpdatedAt(Instant.now());

            int stSpent = state.path("stSpent").asInt(0);
            String rewardStatus = state.path("rewardStatus").asText("NONE");
            String writerLeaseId = state.hasNonNull("writerLeaseId") ? state.get("writerLeaseId").asText() : null;

            if (next.getPhase() == BattlePhase.TERMINAL && "NONE".equals(rewardStatus)) {
                rewardStatus = grantTerminalRewardsAtomic(tenantId, studentId, session, stSpent, next);
            }

            session.setStateJson(writeBattleState(next.getRound(), rngSeedEnc, next.getRngCursor(), next, writerLeaseId, stSpent, rewardStatus));
            sessionRepo.save(session);

            GamePlayEvent rec = new GamePlayEvent();
            rec.setId(UUID.randomUUID());
            rec.setTenantId(tenantId);
            rec.setSessionId(battleId);
            rec.setStudentId(studentId);
            rec.setEventKind(GamePlayEvent.KIND_COMMAND_RECEIPT);
            rec.setActionId(actionId);
            rec.setEventType(commandType);
            rec.setAcceptedVersion(next.getStateVersion());
            rec.setPayloadJson("{}");
            rec.setCreatedAt(Instant.now());
            eventRepo.save(rec);
        }
        return res;
    }

    private String grantTerminalRewardsAtomic(UUID tenantId, UUID studentId, GamePlaySession session, int stSpent, BattleSnapshot snap) {
        if (snap.getOutcome() == BattleOutcome.LOSS && stSpent > 0) {
            economyService.creditStaminaRefund(studentId, (int) Math.floor(stSpent * 0.5));
            return "REFUNDED";
        }
        if (snap.getOutcome() == BattleOutcome.WIN && "CAMPAIGN".equals(session.getMode())) {
            int stageNum = Integer.parseInt(session.getTargetId());
            JsonNode stage = catalog.getStage(stageNum);
            GamePlayer player = playerRepo.findByTenantIdAndStudentId(tenantId, studentId).orElseThrow();
            Map<String, Integer> stageClears = readStageClears(player.getStageClears());
            String stageKey = String.valueOf(stageNum);
            Integer existingStars = stageClears.get(stageKey);

            if (existingStars == null) {
                stageClears.put(stageKey, "STANDARD".equals(snap.getDifficulty()) ? snap.getStars() : 0);
                player.setStageClears(writeJson(stageClears));
                player.setHighestStageCleared(Math.max(player.getHighestStageCleared(), stageNum));
                player.setUpdatedAt(Instant.now());
                playerRepo.save(player);

                economyService.applyLedgerMutation(studentId, "G", stage.get("firstClearG").asInt(), "STAGE_FIRST_CLEAR", "S" + stageNum, session.getId());
                int firstClearXp = stage != null && stage.has("firstClearXp") ? stage.get("firstClearXp").asInt(10) : 10;
                economyService.grantAccountXp(studentId, firstClearXp);
                return "GRANTED";
            } else {
                if ("STANDARD".equals(snap.getDifficulty()) && snap.getStars() > existingStars) {
                    stageClears.put(stageKey, snap.getStars());
                    player.setStageClears(writeJson(stageClears));
                    player.setUpdatedAt(Instant.now());
                    playerRepo.save(player);
                }
                int replayG = (int) Math.floor(stage.get("firstClearG").asInt() * 0.10);
                economyService.applyLedgerMutation(studentId, "G", replayG, "STAGE_REPLAY", session.getId().toString(), session.getId());
                return "GRANTED";
            }
        }
        return "NONE";
    }

    private List<CombatUnit> buildPlayerUnits(UUID tenantId, UUID studentId, GamePlayer player) {
        Map<String, Integer> scores = readConfirmedAxisScores(tenantId, studentId);
        int s = GameFormulaMath.effectiveScore(scores.get("STRENGTH"));
        int v = GameFormulaMath.effectiveScore(scores.get("SPEED"));
        int f = GameFormulaMath.effectiveScore(scores.get("FLEXIBILITY"));
        int e = GameFormulaMath.effectiveScore(scores.get("ENDURANCE"));
        int t = GameFormulaMath.effectiveScore(scores.get("TECHNIQUE"));
        int k = GameFormulaMath.effectiveScore(scores.get("DISCIPLINE"));

        long cmdBaseHp = GameFormulaMath.commanderBaseHp(e);
        long cmdBaseAtk = GameFormulaMath.commanderBaseAtkCenti(s);
        long cmdBaseDef = GameFormulaMath.commanderBaseDefCenti(k);
        long cmdBaseSpd = GameFormulaMath.commanderBaseSpdCenti(v);
        int cmdCrit = GameFormulaMath.commanderBaseCritBp(t);
        int cmdEvade = GameFormulaMath.commanderBaseEvadeBp(f);

        List<String> equippedSets = new ArrayList<>();
        long hpBonusCenti = 0, atkBonusCenti = 0, defBonusCenti = 0, spdBonusCenti = 0;
        for (GameInventory eq : inventoryRepo.findByTenantIdAndStudentIdAndItemType(tenantId, studentId, GameInventory.TYPE_EQUIPMENT)) {
            if (eq.getEquippedSlot() == null || eq.getEquippedSlot().isBlank()) continue;
            JsonNode eqCat = catalog.getEquipment(eq.getItemCode());
            if (eqCat == null) continue;
            equippedSets.add(eqCat.get("setId").asText());
            int wbp = eqCat.get("weightBp").asInt();
            int rarityRank = eq.getRarityRank() != null ? eq.getRarityRank() : 1;
            switch (eqCat.get("statKey").asText()) {
                case "HP" -> hpBonusCenti += GameFormulaMath.equipmentBonusCenti(cmdBaseHp * 100L, rarityRank, eq.getLevel(), wbp);
                case "ATK" -> atkBonusCenti += GameFormulaMath.equipmentBonusCenti(cmdBaseAtk, rarityRank, eq.getLevel(), wbp);
                case "DEF" -> defBonusCenti += GameFormulaMath.equipmentBonusCenti(cmdBaseDef, rarityRank, eq.getLevel(), wbp);
                case "SPD" -> spdBonusCenti += GameFormulaMath.equipmentBonusCenti(cmdBaseSpd, rarityRank, eq.getLevel(), wbp);
            }
        }
        int cmdHp = (int) Math.floor((cmdBaseHp * 100L + hpBonusCenti) / 100.0);

        Map<String, Integer> heroLevels = new HashMap<>();
        for (GameInventory h : inventoryRepo.findByTenantIdAndStudentIdAndItemType(tenantId, studentId, GameInventory.TYPE_HERO)) {
            heroLevels.put(h.getItemCode(), h.getLevel());
        }

        List<CombatUnit> units = new ArrayList<>();
        try {
            String slotsJson = player.getFormation();
            if (slotsJson == null || slotsJson.isBlank() || "[]".equals(slotsJson.trim())) {
                slotsJson = objectMapper.writeValueAsString(catalog.getCompanionsCatalog().get("defaultFormation"));
            }
            List<Map<String, Object>> slots = objectMapper.readValue(slotsJson, new TypeReference<>() {});
            for (Map<String, Object> sl : slots) {
                int slot = ((Number) sl.get("slot")).intValue();
                String row = String.valueOf(sl.get("row"));
                String uid = String.valueOf(sl.get("unitId"));
                if ("CH".equals(uid)) {
                    units.add(CombatUnit.builder()
                            .slot(slot).unitId("CH").visualId(player.getVisualId()).name("Chỉ huy")
                            .isPlayer(true).isCommander(true).row(row).hp(cmdHp).hpMax(cmdHp)
                            .baseAtkCenti(cmdBaseAtk + atkBonusCenti).baseDefCenti(cmdBaseDef + defBonusCenti).baseSpdCenti(cmdBaseSpd + spdBonusCenti)
                            .baseCritBp(cmdCrit).baseEvadeBp(cmdEvade).cardHealFactorBp(10000).alive(true).equippedSetIds(equippedSets)
                            .build());
                } else {
                    JsonNode hc = catalog.getCompanion(uid);
                    int lv = heroLevels.getOrDefault(uid, 1);
                    int hp = hc.get("baseHp").asInt() + 18 * (lv - 1);
                    long atk = GameFormulaMath.companionAtkCenti(cmdBaseAtk, hc.get("atkWeight").asInt(), lv);
                    long def = (hc.get("baseDef").asInt() + (lv - 1)) * 100L;
                    long spd = (hc.get("baseSpd").asInt() + (lv - 1)) * 100L;
                    units.add(CombatUnit.builder()
                            .slot(slot).unitId(uid).visualId(uid).name(hc.get("name").asText())
                            .isPlayer(true).isCommander(false).row(row).hp(hp).hpMax(hp)
                            .baseAtkCenti(atk).baseDefCenti(def).baseSpdCenti(spd)
                            .baseCritBp(500).baseEvadeBp(200)
                            .cardHealFactorBp("H07_CARD_HEAL_MULT_20".equals(hc.get("passiveKey").asText()) ? 12000 : 10000)
                            .alive(true).passiveKey(hc.get("passiveKey").asText())
                            .build());
                }
            }
        } catch (Exception e1) {
            throw new IllegalStateException(e1);
        }
        return units;
    }

    private Map<String, Integer> readConfirmedAxisScores(UUID tenantId, UUID studentId) {
        Map<String, Integer> scores = new HashMap<>();
        Optional<GamePlayerStats> statsOpt = statsRepo.findByTenantIdAndStudentId(tenantId, studentId);
        if (statsOpt.isEmpty() || statsOpt.get().getAxisScores() == null || statsOpt.get().getAxisScores().isBlank()) {
            return scores;
        }
        try {
            JsonNode root = objectMapper.readTree(statsOpt.get().getAxisScores());
            if (root.isObject()) {
                Iterator<Map.Entry<String, JsonNode>> fields = root.fields();
                while (fields.hasNext()) {
                    Map.Entry<String, JsonNode> entry = fields.next();
                    JsonNode val = entry.getValue();
                    if (val.isObject() && val.hasNonNull("confirmedScoreB")) {
                        scores.put(entry.getKey(), val.get("confirmedScoreB").asInt());
                    } else if (val.isNumber()) {
                        scores.put(entry.getKey(), val.asInt());
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return scores;
    }

    private CombatUnit buildEnemyUnit(String mode, String targetId, String difficulty) {
        if ("BOSS_EVENT".equals(mode)) {
            JsonNode b = catalog.getBoss(targetId);
            JsonNode d = catalog.getMonthlyBossesCatalog().get("difficulties").get(difficulty != null ? difficulty : "D1");
            int hp = (int) Math.floor(d.get("hp").asInt() * b.get("hpMult").asDouble());
            long atk = (long) Math.floor(d.get("atk").asInt() * b.get("atkMult").asDouble()) * 100L;
            long def = d.get("def").asInt() * 100L;
            return CombatUnit.builder().slot(99).unitId(targetId).visualId(targetId).name(b.get("name").asText())
                    .isPlayer(false).isCommander(false).row("ENEMY").hp(hp).hpMax(hp)
                    .baseAtkCenti(atk).baseDefCenti(def).baseSpdCenti(0).baseCritBp(500).baseEvadeBp(0).alive(true).build();
        }
        int stageNum = Integer.parseInt(targetId);
        JsonNode st = catalog.getStage(stageNum);
        boolean friendly = "FRIENDLY".equals(difficulty);
        int hp = friendly ? (int) Math.floor(st.get("hp").asInt() * 0.82) : st.get("hp").asInt();
        long atk = (friendly ? (long) Math.floor(st.get("atk").asInt() * 0.85) : st.get("atk").asInt()) * 100L;
        long def = (friendly ? (long) Math.floor(st.get("def").asInt() * 0.90) : st.get("def").asInt()) * 100L;
        String eid = st.get("enemyId").asText();
        return CombatUnit.builder().slot(99).unitId(eid).visualId(eid).name(st.get("enemyName").asText())
                .isPlayer(false).isCommander(false).row("ENEMY").hp(hp).hpMax(hp)
                .baseAtkCenti(atk).baseDefCenti(def).baseSpdCenti(0).baseCritBp(500).baseEvadeBp(0).alive(true).build();
    }

    private String resolveAiPattern(String mode, String targetId) {
        if ("BOSS_EVENT".equals(mode)) return targetId;
        return catalog.getStage(Integer.parseInt(targetId)).get("aiPattern").asText();
    }

    private List<String> resolveActiveDeckCards(GamePlayer player) {
        try {
            if (player.getDecks() != null && !player.getDecks().isBlank()) {
                JsonNode decks = objectMapper.readTree(player.getDecks());
                if (decks.isArray() && !decks.isEmpty()) {
                    JsonNode first = decks.get(0);
                    if (first.has("cardIds") && first.get("cardIds").isArray()) {
                        return objectMapper.convertValue(first.get("cardIds"), new TypeReference<>() {});
                    }
                }
            }
        } catch (Exception ignored) {}
        List<String> starter = new ArrayList<>();
        for (int i = 1; i <= 12; i++) starter.add(String.format("C%02d", i));
        return starter;
    }

    public BattleSnapshot getSnapshot(UUID studentId, UUID battleId) {
        UUID tenantId = TenantContext.requireTenantId();
        GamePlaySession session = sessionRepo.findByIdAndTenantIdAndStudentIdAndSessionType(
                battleId, tenantId, studentId, GamePlaySession.TYPE_BATTLE).orElseThrow();
        return readBattleSnapshot(session);
    }

    private ObjectNode readStateNode(GamePlaySession session) {
        try {
            JsonNode node = objectMapper.readTree(session.getStateJson() != null ? session.getStateJson() : "{}");
            return node.isObject() ? (ObjectNode) node : objectMapper.createObjectNode();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private BattleSnapshot readBattleSnapshot(GamePlaySession session) {
        return readBattleSnapshotFromState(readStateNode(session));
    }

    private BattleSnapshot readBattleSnapshotFromState(ObjectNode state) {
        try {
            JsonNode snapNode = state.get("snapshot");
            return objectMapper.treeToValue(snapNode, BattleSnapshot.class);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String writeBattleState(
            int currentRound,
            String rngSeedEnc,
            long rngCursor,
            BattleSnapshot snap,
            String writerLeaseId,
            int stSpent,
            String rewardStatus
    ) {
        try {
            ObjectNode node = objectMapper.createObjectNode();
            node.put("currentRound", currentRound);
            node.put("rngSeedEnc", rngSeedEnc);
            node.put("rngCursor", rngCursor);
            node.set("snapshot", objectMapper.valueToTree(snap));
            if (writerLeaseId != null) node.put("writerLeaseId", writerLeaseId);
            else node.putNull("writerLeaseId");
            node.put("stSpent", stSpent);
            node.put("rewardStatus", rewardStatus);
            return objectMapper.writeValueAsString(node);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private Map<String, Integer> readStageClears(String json) {
        Map<String, Integer> map = new LinkedHashMap<>();
        if (json == null || json.isBlank()) return map;
        try {
            JsonNode root = objectMapper.readTree(json);
            if (root.isObject()) {
                Iterator<Map.Entry<String, JsonNode>> fields = root.fields();
                while (fields.hasNext()) {
                    Map.Entry<String, JsonNode> e = fields.next();
                    if (e.getValue().isNumber()) {
                        map.put(e.getKey(), e.getValue().asInt());
                    } else if (e.getValue().isObject() && e.getValue().has("bestStandardStars")) {
                        map.put(e.getKey(), e.getValue().get("bestStandardStars").asInt());
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return map;
    }

    private String writeJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
