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
    private final GameProfileRepository profileRepo;
    private final GameBattleRepository battleRepo;
    private final GameBattleCommandReceiptRepository receiptRepo;
    private final GameOwnedHeroRepository heroRepo;
    private final GameOwnedCardRepository cardRepo;
    private final GameOwnedEquipmentRepository equipRepo;
    private final GameDeckRepository deckRepo;
    private final GameFormationRepository formationRepo;
    private final GameCommanderAxisScoreRepository axisRepo;
    private final GameStageFirstClearRepository firstClearRepo;
    private final ObjectMapper objectMapper;

    @Transactional
    public Map<String, Object> startBattle(UUID studentId, String mode, String targetId, String difficulty, String idempotencyKey) {
        UUID tenantId = TenantContext.requireTenantId();
        List<GameBattle> active = battleRepo.findByTenantIdAndStudentIdAndStatusIn(tenantId, studentId, List.of("PLAN", "PAUSED"));
        if (!active.isEmpty()) {
            GameBattle existing = active.getFirst();
            return Map.of("battleId", existing.getId(), "snapshot", readSnapshot(existing.getSnapshotJson()), "reused", true);
        }

        GameProfile profile = profileRepo.findByTenantIdAndStudentId(tenantId, studentId).orElseThrow();
        int stCost = "BOSS_EVENT".equals(mode) ? 0 : ("CAMPAIGN".equals(mode) && catalog.getStage(Integer.parseInt(targetId)).get("isChapterBoss").asBoolean() ? 20 : 10);
        if (!economyService.debitStamina(studentId, stCost)) {
            throw new IllegalStateException("INSUFFICIENT_ST");
        }

        // Build combat units from Commander radar, equipment, companions, formation
        List<CombatUnit> units = buildPlayerUnits(tenantId, studentId, profile);
        CombatUnit enemy = buildEnemyUnit(mode, targetId, difficulty);
        units.add(enemy);

        List<String> deckCards = resolveActiveDeckCards(tenantId, studentId, profile);
        Map<String, Integer> cardLevels = new HashMap<>();
        for (GameOwnedCard oc : cardRepo.findByTenantIdAndStudentId(tenantId, studentId)) {
            cardLevels.put(oc.getCardId(), oc.getLevel());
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

        GameBattle entity = new GameBattle();
        entity.setId(battleId);
        entity.setTenantId(tenantId);
        entity.setStudentId(studentId);
        entity.setMode(mode);
        entity.setTargetId(targetId);
        entity.setDifficulty(snap.getDifficulty());
        entity.setStatus(startRes.getSnapshot().getPhase().name());
        entity.setCurrentRound(startRes.getSnapshot().getRound());
        entity.setStateVersion(startRes.getSnapshot().getStateVersion());
        entity.setLastSeq(startRes.getSnapshot().getLastSeq());
        entity.setRngSeedEnc(seedHex);
        entity.setRngCursor(startRes.getSnapshot().getRngCursor());
        entity.setCatalogVersion(catalog.getCatalogVersion());
        entity.setStSpent(stCost);
        entity.setSnapshotJson(writeSnapshot(startRes.getSnapshot()));
        battleRepo.save(entity);

        return Map.of("battleId", battleId, "snapshot", startRes.getSnapshot(), "events", startRes.getEvents());
    }

    @Transactional
    public EngineStepResult handleCommand(UUID studentId, UUID battleId, UUID actionId, String commandType, int expectedVersion, Map<String, Object> payload) {
        UUID tenantId = TenantContext.requireTenantId();
        GameBattle battle = battleRepo.findByIdAndTenantIdAndStudentId(battleId, tenantId, studentId).orElseThrow();

        Optional<GameBattleCommandReceipt> dup = receiptRepo.findByBattleIdAndActionId(battleId, actionId);
        if (dup.isPresent()) {
            return EngineStepResult.builder().snapshot(readSnapshot(battle.getSnapshotJson())).events(List.of()).accepted(true).build();
        }
        if (battle.getStateVersion() != expectedVersion && !"PAUSE".equals(commandType)) {
            return EngineStepResult.builder().snapshot(readSnapshot(battle.getSnapshotJson())).events(List.of()).accepted(false).errorCode("STALE_VERSION").errorMessage("Version mismatch").build();
        }

        BattleSnapshot snap = readSnapshot(battle.getSnapshotJson());
        HmacDeterministicRng rng = HmacDeterministicRng.fromHexSeed(battle.getRngSeedEnc(), battle.getRngCursor());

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
            battle.setStatus(next.getPhase().name());
            battle.setCurrentRound(next.getRound());
            battle.setStateVersion(next.getStateVersion());
            battle.setLastSeq(next.getLastSeq());
            battle.setRngCursor(next.getRngCursor());
            battle.setSnapshotJson(writeSnapshot(next));
            battle.setUpdatedAt(Instant.now());

            if (next.getPhase() == BattlePhase.TERMINAL && "NONE".equals(battle.getRewardStatus())) {
                grantTerminalRewardsAtomic(tenantId, studentId, battle, next);
            }
            battleRepo.save(battle);

            GameBattleCommandReceipt rec = new GameBattleCommandReceipt();
            rec.setId(UUID.randomUUID());
            rec.setTenantId(tenantId);
            rec.setBattleId(battleId);
            rec.setActionId(actionId);
            rec.setCommandType(commandType);
            rec.setAcceptedVersion(next.getStateVersion());
            receiptRepo.save(rec);
        }
        return res;
    }

    private void grantTerminalRewardsAtomic(UUID tenantId, UUID studentId, GameBattle battle, BattleSnapshot snap) {
        if (snap.getOutcome() == BattleOutcome.LOSS && battle.getStSpent() > 0) {
            economyService.creditStaminaRefund(studentId, (int) Math.floor(battle.getStSpent() * 0.5));
            battle.setRewardStatus("REFUNDED");
            return;
        }
        if (snap.getOutcome() == BattleOutcome.WIN && "CAMPAIGN".equals(battle.getMode())) {
            int stageNum = Integer.parseInt(battle.getTargetId());
            JsonNode stage = catalog.getStage(stageNum);
            Optional<GameStageFirstClear> fc = firstClearRepo.findByTenantIdAndStudentIdAndStageNumber(tenantId, studentId, stageNum);
            if (fc.isEmpty()) {
                GameStageFirstClear newFc = new GameStageFirstClear();
                newFc.setId(UUID.randomUUID());
                newFc.setTenantId(tenantId);
                newFc.setStudentId(studentId);
                newFc.setStageNumber(stageNum);
                newFc.setBestStandardStars("STANDARD".equals(snap.getDifficulty()) ? snap.getStars() : 0);
                firstClearRepo.save(newFc);

                economyService.applyLedgerMutation(studentId, "G", stage.get("firstClearG").asInt(), "STAGE_FIRST_CLEAR", "S" + stageNum);
                int firstClearXp = stage != null && stage.has("firstClearXp") ? stage.get("firstClearXp").asInt(10) : 10;
                GameProfile prof = economyService.grantAccountXp(studentId, firstClearXp);
                prof.setHighestStageCleared(Math.max(prof.getHighestStageCleared(), stageNum));
                profileRepo.save(prof);
                battle.setRewardStatus("GRANTED");
            } else {
                if ("STANDARD".equals(snap.getDifficulty()) && snap.getStars() > fc.get().getBestStandardStars()) {
                    fc.get().setBestStandardStars(snap.getStars());
                    firstClearRepo.save(fc.get());
                }
                int replayG = (int) Math.floor(stage.get("firstClearG").asInt() * 0.10);
                economyService.applyLedgerMutation(studentId, "G", replayG, "STAGE_REPLAY", battle.getId().toString());
                battle.setRewardStatus("GRANTED");
            }
        }
    }

    private List<CombatUnit> buildPlayerUnits(UUID tenantId, UUID studentId, GameProfile profile) {
        Map<String, Integer> scores = new HashMap<>();
        for (GameCommanderAxisScore as : axisRepo.findByTenantIdAndStudentId(tenantId, studentId)) {
            if (as.getConfirmedScoreB() != null) scores.put(as.getAxis(), as.getConfirmedScoreB());
        }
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
        for (GameOwnedEquipment eq : equipRepo.findByTenantIdAndStudentIdAndEquippedSlotIsNotNull(tenantId, studentId)) {
            JsonNode eqCat = catalog.getEquipment(eq.getEquipmentId());
            if (eqCat == null) continue;
            equippedSets.add(eqCat.get("setId").asText());
            int wbp = eqCat.get("weightBp").asInt();
            switch (eqCat.get("statKey").asText()) {
                case "HP" -> hpBonusCenti += GameFormulaMath.equipmentBonusCenti(cmdBaseHp * 100L, eq.getRarityRank(), eq.getLevel(), wbp);
                case "ATK" -> atkBonusCenti += GameFormulaMath.equipmentBonusCenti(cmdBaseAtk, eq.getRarityRank(), eq.getLevel(), wbp);
                case "DEF" -> defBonusCenti += GameFormulaMath.equipmentBonusCenti(cmdBaseDef, eq.getRarityRank(), eq.getLevel(), wbp);
                case "SPD" -> spdBonusCenti += GameFormulaMath.equipmentBonusCenti(cmdBaseSpd, eq.getRarityRank(), eq.getLevel(), wbp);
            }
        }
        int cmdHp = (int) Math.floor((cmdBaseHp * 100L + hpBonusCenti) / 100.0);

        Map<String, Integer> heroLevels = new HashMap<>();
        for (GameOwnedHero h : heroRepo.findByTenantIdAndStudentId(tenantId, studentId)) heroLevels.put(h.getHeroId(), h.getLevel());

        List<CombatUnit> units = new ArrayList<>();
        try {
            String slotsJson = formationRepo.findByTenantIdAndStudentId(tenantId, studentId).map(GameFormation::getSlotsJson)
                    .orElse(objectMapper.writeValueAsString(catalog.getCompanionsCatalog().get("defaultFormation")));
            List<Map<String, Object>> slots = objectMapper.readValue(slotsJson, new TypeReference<>() {});
            for (Map<String, Object> sl : slots) {
                int slot = ((Number) sl.get("slot")).intValue();
                String row = String.valueOf(sl.get("row"));
                String uid = String.valueOf(sl.get("unitId"));
                if ("CH".equals(uid)) {
                    units.add(CombatUnit.builder()
                            .slot(slot).unitId("CH").visualId(profile.getVisualId()).name("Chỉ huy")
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

    private List<String> resolveActiveDeckCards(UUID tenantId, UUID studentId, GameProfile profile) {
        try {
            List<GameDeck> decks = deckRepo.findByTenantIdAndStudentId(tenantId, studentId);
            if (!decks.isEmpty()) {
                return objectMapper.readValue(decks.getFirst().getCardIdsJson(), new TypeReference<>() {});
            }
        } catch (Exception ignored) {}
        List<String> starter = new ArrayList<>();
        for (int i = 1; i <= 12; i++) starter.add(String.format("C%02d", i));
        return starter;
    }

    public BattleSnapshot getSnapshot(UUID studentId, UUID battleId) {
        UUID tenantId = TenantContext.requireTenantId();
        GameBattle b = battleRepo.findByIdAndTenantIdAndStudentId(battleId, tenantId, studentId).orElseThrow();
        return readSnapshot(b.getSnapshotJson());
    }

    private BattleSnapshot readSnapshot(String json) {
        try { return objectMapper.readValue(json, BattleSnapshot.class); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }

    private String writeSnapshot(BattleSnapshot snap) {
        try { return objectMapper.writeValueAsString(snap); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }
}
