package com.dat.ai_receptionist_web.service.Game.engine;

import com.dat.ai_receptionist_web.service.Game.GameCatalogService;
import com.dat.ai_receptionist_web.service.Game.engine.GameCombatModels.*;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Pure, deterministic Server-Authoritative Combat Engine (GDD V6.0 Ch.06, Ch.08, Ch.09, Ch.10, Ch.11).
 * Zero DB access; takes snapshot + command + HMAC RNG -> next snapshot + ordered events.
 */
@Component
@RequiredArgsConstructor
public class GameCombatEngine {
    private final GameCatalogService catalog;

    public EngineStepResult startRound(BattleSnapshot snap, HmacDeterministicRng rng) {
        List<BattleEventRecord> events = new ArrayList<>();
        if (snap.getPhase() == BattlePhase.TERMINAL) {
            return reject(snap, "ALREADY_FINISHED", "Battle already ended");
        }

        // 1. Clear expired statuses/shields from previous round
        if (snap.getRound() > 1) {
            for (CombatUnit u : snap.getUnits()) {
                u.getShields().removeIf(s -> s.getExpiresAtRound() < snap.getRound());
                u.getStatuses().removeIf(st -> st.getExpiresAtRound() < snap.getRound());
            }
        }

        // 2. Round-start unit passives & set bonuses (ordered by slot)
        List<CombatUnit> orderedPlayers = snap.getUnits().stream()
                .filter(u -> u.isPlayer() && u.isAlive())
                .sorted(Comparator.comparingInt(CombatUnit::getSlot))
                .toList();

        for (CombatUnit u : orderedPlayers) {
            if ("H05_ROUND_1_4_7_FRONT_SHIELD_8".equals(u.getPassiveKey()) && (snap.getRound() - 1) % 3 == 0) {
                for (CombatUnit ally : orderedPlayers) {
                    if ("FRONT".equals(ally.getRow())) {
                        int sh = (int) Math.floor(ally.getHpMax() * 0.08);
                        addShield(snap, events, u.getSlot(), ally, sh, snap.getRound(), "H05_SHIELD");
                    }
                }
            }
            if ("H09_ROUND_3_5_7_TEAM_SHIELD_5".equals(u.getPassiveKey()) && snap.getRound() >= 3 && (snap.getRound() % 2 == 1)) {
                for (CombatUnit ally : orderedPlayers) {
                    int sh = (int) Math.floor(ally.getHpMax() * 0.05);
                    addShield(snap, events, u.getSlot(), ally, sh, snap.getRound(), "H09_SHIELD");
                }
            }
            if (u.isCommander() && u.getEquippedSetIds() != null) {
                long khCount = u.getEquippedSetIds().stream().filter("KH"::equals).count();
                if (khCount >= 4 && snap.getRound() == 1) {
                    addShield(snap, events, u.getSlot(), u, (int) Math.floor(u.getHpMax() * 0.08), snap.getRound(), "SET_KH_4");
                }
                long msCount = u.getEquippedSetIds().stream().filter("MS"::equals).count();
                if (msCount >= 4 && snap.getRound() % 3 == 0) {
                    int heal = (int) Math.floor(u.getHpMax() * 0.04);
                    applyHeal(snap, events, u.getSlot(), u, heal);
                }
                long tvCount = u.getEquippedSetIds().stream().filter("TV"::equals).count();
                if (tvCount >= 4 && (snap.getRound() - 1) % 3 == 0) {
                    addShield(snap, events, u.getSlot(), u, (int) Math.floor(u.getHpMax() * 0.06), snap.getRound(), "SET_TV_4");
                }
            }
        }

        // 3. Enemy scaling passives (AI L: round 4,7,10... +5% cap 20%; B09: round 4,7,10... +5% cap 25%)
        CombatUnit boss = findEnemy(snap);
        if (boss != null && boss.isAlive() && snap.getRound() >= 4 && (snap.getRound() - 1) % 3 == 0) {
            String pat = snap.getEnemyIntent() != null ? snap.getEnemyIntent().getPatternId() : "A";
            if ("L".equals(pat) && boss.getPassiveAtkStacks() < 4) {
                boss.setPassiveAtkStacks(boss.getPassiveAtkStacks() + 1);
            } else if ("B09".equals(pat) && boss.getPassiveAtkStacks() < 5) {
                boss.setPassiveAtkStacks(boss.getPassiveAtkStacks() + 1);
            }
        }

        // 4. Compute Enemy Intent (one-way phase latch)
        EnemyIntent intent = computeNextEnemyIntent(snap, boss);
        snap.setEnemyIntent(intent);

        // 5. Reset NL and draw hand (3 cards, guaranteed T if available, anti-repeat)
        snap.setEnergyNl(snap.getRoundEnergyMax() > 0 ? snap.getRoundEnergyMax() : 3);
        snap.setPlan(new ArrayList<>());
        List<HandSlot> hand = drawHand(snap, rng, false);
        snap.setHand(hand);
        snap.setPhase(BattlePhase.PLAN);
        snap.setStateVersion(snap.getStateVersion() + 1);
        snap.setRngCursor(rng.getCursor());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("round", snap.getRound());
        payload.put("hand", hand);
        payload.put("intent", intent);
        payload.put("energy", snap.getEnergyNl());
        events.add(emit(snap, "TURN_STARTED", payload));

        return accepted(snap, events);
    }

    public EngineStepResult selectCard(BattleSnapshot snap, String handSlotId, int actorSlot, Integer targetSlot) {
        if (snap.getPhase() != BattlePhase.PLAN) {
            return reject(snap, "BATTLE_LOCKED", "Cannot select card outside PLAN phase");
        }
        HandSlot hs = snap.getHand().stream().filter(h -> h.getHandSlotId().equals(handSlotId)).findFirst().orElse(null);
        if (hs == null) {
            return reject(snap, "INVALID_CARD", "Hand slot not found");
        }
        if (snap.getPlan().stream().anyMatch(p -> p.getHandSlotId().equals(handSlotId))) {
            return reject(snap, "INVALID_CARD", "Hand slot already assigned");
        }
        if (snap.getPlan().stream().anyMatch(p -> p.getActorSlot() == actorSlot)) {
            return reject(snap, "INVALID_CARD", "Actor already has an assigned card");
        }
        CombatUnit actor = findUnitBySlot(snap, actorSlot);
        if (actor == null || !actor.isPlayer() || !actor.isAlive()) {
            return reject(snap, "TARGET_INVALID", "Actor unavailable");
        }
        if (!hs.isFallback()) {
            JsonNode cardNode = catalog.getCard(hs.getCardId());
            if (cardNode != null && cardNode.path("commanderOnly").asBoolean(false) && !actor.isCommander()) {
                return reject(snap, "INVALID_CARD", "Commander-exclusive card");
            }
        }
        int spent = snap.getPlan().stream()
                .mapToInt(p -> snap.getHand().stream().filter(h -> h.getHandSlotId().equals(p.getHandSlotId())).findFirst().map(HandSlot::getCostNl).orElse(0))
                .sum();
        if (spent + hs.getCostNl() > snap.getEnergyNl()) {
            return reject(snap, "NL_INSUFFICIENT", "Not enough energy (NL)");
        }
        String targetType = hs.isFallback() ? "ENEMY" : catalog.getCard(hs.getCardId()).get("targetType").asText();
        Integer resolvedTarget = validateAndResolveTarget(snap, actorSlot, targetType, targetSlot);
        if (resolvedTarget == null && ("ALLY".equals(targetType) || "ENEMY".equals(targetType))) {
            return reject(snap, "TARGET_INVALID", "Invalid target for card");
        }

        snap.getPlan().add(PlanAssignment.builder()
                .handSlotId(handSlotId)
                .cardId(hs.getCardId())
                .actorSlot(actorSlot)
                .targetSlot(resolvedTarget)
                .build());
        snap.setStateVersion(snap.getStateVersion() + 1);

        List<BattleEventRecord> events = new ArrayList<>();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("plan", snap.getPlan());
        payload.put("energyRemaining", snap.getEnergyNl() - (spent + hs.getCostNl()));
        events.add(emit(snap, "PLAN_UPDATED", payload));
        return accepted(snap, events);
    }

    public EngineStepResult unselectCard(BattleSnapshot snap, String handSlotId) {
        if (snap.getPhase() != BattlePhase.PLAN) {
            return reject(snap, "BATTLE_LOCKED", "Cannot unselect outside PLAN phase");
        }
        boolean removed = snap.getPlan().removeIf(p -> p.getHandSlotId().equals(handSlotId));
        if (!removed) {
            return reject(snap, "INVALID_CARD", "Card not in plan");
        }
        int spent = snap.getPlan().stream()
                .mapToInt(p -> snap.getHand().stream().filter(h -> h.getHandSlotId().equals(p.getHandSlotId())).findFirst().map(HandSlot::getCostNl).orElse(0))
                .sum();
        snap.setStateVersion(snap.getStateVersion() + 1);
        List<BattleEventRecord> events = new ArrayList<>();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("plan", snap.getPlan());
        payload.put("energyRemaining", snap.getEnergyNl() - spent);
        events.add(emit(snap, "PLAN_UPDATED", payload));
        return accepted(snap, events);
    }

    public EngineStepResult rerollAll(BattleSnapshot snap, HmacDeterministicRng rng) {
        if (snap.getPhase() != BattlePhase.PLAN) {
            return reject(snap, "BATTLE_LOCKED", "Cannot reroll outside PLAN");
        }
        if (snap.getRerollsRemaining() <= 0) {
            return reject(snap, "REROLL_EXHAUSTED", "No rerolls remaining");
        }
        if (!snap.getPlan().isEmpty()) {
            return reject(snap, "PLAN_NOT_EMPTY", "Unselect cards before reroll");
        }
        List<String> pool = eligiblePool(snap);
        if (pool.size() < 4) {
            return reject(snap, "POOL_TOO_SMALL", "Need at least 4 eligible cards to reroll");
        }
        List<HandSlot> newHand = drawHand(snap, rng, true);
        Set<String> oldIds = snap.getHand().stream().map(HandSlot::getCardId).collect(Collectors.toSet());
        Set<String> newIds = newHand.stream().map(HandSlot::getCardId).collect(Collectors.toSet());
        if (oldIds.equals(newIds)) {
            return reject(snap, "NO_ALTERNATIVE_HAND", "No alternative hand available");
        }
        snap.setHand(newHand);
        snap.setRerollsRemaining(snap.getRerollsRemaining() - 1);
        snap.setStateVersion(snap.getStateVersion() + 1);
        snap.setRngCursor(rng.getCursor());
        List<BattleEventRecord> events = new ArrayList<>();
        events.add(emit(snap, "HAND_REROLLED", Map.of("hand", newHand, "rerollsRemaining", snap.getRerollsRemaining())));
        return accepted(snap, events);
    }

    public EngineStepResult lockAndResolveRound(BattleSnapshot snap, HmacDeterministicRng rng) {
        if (snap.getPhase() != BattlePhase.PLAN) {
            return reject(snap, "BATTLE_LOCKED", "Battle not in PLAN phase");
        }
        int spent = snap.getPlan().stream()
                .mapToInt(p -> snap.getHand().stream().filter(h -> h.getHandSlotId().equals(p.getHandSlotId())).findFirst().map(HandSlot::getCostNl).orElse(0))
                .sum();
        if (spent > snap.getEnergyNl()) {
            return reject(snap, "NL_INSUFFICIENT", "Energy exceeded");
        }

        List<BattleEventRecord> events = new ArrayList<>();
        snap.setPhase(BattlePhase.LOCK);

        // Commit cooldowns immediately at LOCK
        for (PlanAssignment pa : snap.getPlan()) {
            if (!pa.getCardId().startsWith("BASIC_SLOT_")) {
                JsonNode cardNode = catalog.getCard(pa.getCardId());
                if (cardNode != null) {
                    int cd = cardNode.get("cooldown").asInt();
                    if (cd > 0) {
                        snap.getCooldowns().put(pa.getCardId(), snap.getRound() + cd + 1);
                    }
                    if (snap.getUsedCardIds() != null) snap.getUsedCardIds().add(pa.getCardId());
                }
            }
        }

        // Compute SPD action order at LOCK (descending effective SPD, tie-break ascending slot)
        List<CombatUnit> playerOrder = snap.getUnits().stream()
                .filter(u -> u.isPlayer() && u.isAlive())
                .sorted(Comparator
                        .comparingLong((CombatUnit u) -> -effectiveSpdCenti(u))
                        .thenComparingInt(CombatUnit::getSlot))
                .toList();

        snap.setStateVersion(snap.getStateVersion() + 1);
        events.add(emit(snap, "ROUND_LOCKED", Map.of(
                "round", snap.getRound(),
                "order", playerOrder.stream().map(CombatUnit::getSlot).toList(),
                "energySpent", spent
        )));
        events.add(emit(snap, "ROUND_RESOLUTION_STARTED", Map.of("round", snap.getRound(), "firstSeq", snap.getLastSeq() + 1)));

        // Phase TACTICAL: apply TACTICAL cards before actions in slot order
        List<PlanAssignment> tacticals = snap.getPlan().stream()
                .filter(pa -> {
                    if (pa.getCardId().startsWith("BASIC_SLOT_")) return false;
                    JsonNode cn = catalog.getCard(pa.getCardId());
                    return cn != null && "TACTICAL".equals(cn.get("actionType").asText());
                })
                .sorted(Comparator.comparingInt(PlanAssignment::getActorSlot))
                .toList();

        for (PlanAssignment ta : tacticals) {
            CombatUnit actor = findUnitBySlot(snap, ta.getActorSlot());
            if (actor != null && actor.isAlive() && !hasStatus(actor, "STUN")) {
                executeCardProgram(snap, events, actor, ta, rng);
            }
        }

        // Phase RESOLVE_PLAYER
        snap.setPhase(BattlePhase.RESOLVE_PLAYER);
        for (CombatUnit actor : playerOrder) {
            if (checkTerminalAfterBatch(snap, events)) break;
            if (!actor.isAlive() || hasStatus(actor, "STUN")) continue;

            PlanAssignment pa = snap.getPlan().stream().filter(p -> p.getActorSlot() == actor.getSlot()).findFirst().orElse(null);
            boolean useBasic = (pa == null);
            if (pa != null && !pa.getCardId().startsWith("BASIC_SLOT_")) {
                JsonNode cn = catalog.getCard(pa.getCardId());
                if (cn != null && "TACTICAL".equals(cn.get("actionType").asText())) {
                    useBasic = true; // TACTICAL still performs basic attack
                }
            }
            if (useBasic) {
                executeBasicAttack(snap, events, actor, rng);
            } else {
                executeCardProgram(snap, events, actor, pa, rng);
            }
            if (checkTerminalAfterBatch(snap, events)) break;
        }

        // Phase RESOLVE_BOSS
        if (snap.getPhase() != BattlePhase.TERMINAL) {
            snap.setPhase(BattlePhase.RESOLVE_BOSS);
            CombatUnit boss = findEnemy(snap);
            if (boss != null && boss.isAlive() && !hasStatus(boss, "STUN")) {
                executeBossIntent(snap, events, boss, rng);
                checkTerminalAfterBatch(snap, events);
            }
        }

        // Phase END_ROUND
        if (snap.getPhase() != BattlePhase.TERMINAL) {
            // H03 end-of-round 4% HPmax heal to lowest HP% alive ally
            for (CombatUnit u : snap.getUnits().stream().filter(x -> x.isPlayer() && x.isAlive()).sorted(Comparator.comparingInt(CombatUnit::getSlot)).toList()) {
                if ("H03_END_ROUND_HEAL_4".equals(u.getPassiveKey())) {
                    CombatUnit lowest = findLowestHpPctAlly(snap);
                    if (lowest != null) {
                        int heal = (int) Math.floor(lowest.getHpMax() * 0.04);
                        applyHeal(snap, events, u.getSlot(), lowest, heal);
                    }
                }
            }
            // Tick BURN on units
            for (CombatUnit u : snap.getUnits()) {
                if (!u.isAlive()) continue;
                if (hasStatus(u, "BURN")) {
                    int burnDmg = Math.max(1, (int) Math.floor(u.getHpMax() * 0.03));
                    applyDirectDamage(snap, events, 99, u, burnDmg, false, 0);
                }
            }
            checkTerminalAfterBatch(snap, events);
        }

        // Check max rounds timeout
        if (snap.getPhase() != BattlePhase.TERMINAL) {
            if (snap.getRound() >= snap.getMaxRounds()) {
                snap.setOutcome(BattleOutcome.LOSS);
                snap.setPhase(BattlePhase.TERMINAL);
                events.add(emit(snap, "BATTLE_FINISHED", Map.of("outcome", "LOSS", "stars", 0, "reason", "MAX_ROUNDS")));
            } else {
                snap.setPreviousHandCardIds(snap.getHand().stream().map(HandSlot::getCardId).toList());
                snap.setRound(snap.getRound() + 1);
                events.add(emit(snap, "ROUND_RESOLUTION_FINISHED", Map.of("round", snap.getRound() - 1, "lastSeq", snap.getLastSeq(), "terminal", false)));
                EngineStepResult next = startRound(snap, rng);
                events.addAll(next.getEvents());
            }
        } else {
            events.add(emit(snap, "ROUND_RESOLUTION_FINISHED", Map.of("round", snap.getRound(), "lastSeq", snap.getLastSeq(), "terminal", true)));
        }

        snap.setRngCursor(rng.getCursor());
        return accepted(snap, events);
    }

    private void executeBasicAttack(BattleSnapshot snap, List<BattleEventRecord> events, CombatUnit actor, HmacDeterministicRng rng) {
        CombatUnit boss = findEnemy(snap);
        if (boss == null || !boss.isAlive()) return;
        int multBp = 10000;
        int extraCritBp = 0;
        if ("H01_BASIC_DMG_15".equals(actor.getPassiveKey())) multBp = 11500;
        if ("H04_BASIC_CRIT_12".equals(actor.getPassiveKey())) extraCritBp = 1200;
        if ("H06_BASIC_EXECUTE_35_DMG_20".equals(actor.getPassiveKey()) && boss.getHp() * 100 < boss.getHpMax() * 35) multBp = 12000;
        if (actor.isCommander() && actor.getEquippedSetIds() != null) {
            long hlCount = actor.getEquippedSetIds().stream().filter("HL"::equals).count();
            if (hlCount >= 4 && boss.getHp() * 100 < boss.getHpMax() * 35) multBp = (multBp * 11000) / 10000;
            long phCount = actor.getEquippedSetIds().stream().filter("PH"::equals).count();
            if (phCount >= 4 && (snap.getRound() - 1) % 3 == 0) multBp += 800;
        }
        events.add(emit(snap, "ACTION_RESOLVED", Map.of("actorSlot", actor.getSlot(), "cardId", "BASIC", "actionKind", "BASIC", "targetSlots", List.of(boss.getSlot()), "vfxId", "IMPACT", "hitCount", 1)));
        boolean hitLanded = resolveHit(snap, events, actor, boss, multBp, 0, extraCritBp, 1, rng);
        if (hitLanded && boss.isAlive()) {
            if ("H08_BASIC_ATK_DOWN_8".equals(actor.getPassiveKey())) {
                addStatus(snap, events, boss, "ATK_DOWN", 800, snap.getRound(), 0, null);
            }
        }
        // H02 Guard Link on basic attack if in FRONT row
        if ("H02_FRONT_DR15_GUARD_LINK".equals(actor.getPassiveKey()) && "FRONT".equals(actor.getRow())) {
            CombatUnit linkTarget = snap.getUnits().stream()
                    .filter(u -> u.isPlayer() && u.isAlive() && u.getSlot() != actor.getSlot())
                    .min(Comparator.comparingDouble((CombatUnit u) -> (double) u.getHp() / u.getHpMax()).thenComparingInt(CombatUnit::getSlot))
                    .orElse(null);
            if (linkTarget != null) {
                addStatus(snap, events, linkTarget, "GUARD_LINK", 3000, snap.getRound(), 1, actor.getSlot());
            }
        }
    }

    private void executeCardProgram(BattleSnapshot snap, List<BattleEventRecord> events, CombatUnit actor, PlanAssignment pa, HmacDeterministicRng rng) {
        if (pa.getCardId().startsWith("BASIC_SLOT_")) {
            CombatUnit boss = findEnemy(snap);
            if (boss == null || !boss.isAlive()) return;
            events.add(emit(snap, "ACTION_RESOLVED", Map.of("actorSlot", actor.getSlot(), "cardId", pa.getCardId(), "actionKind", "ATTACK", "targetSlots", List.of(boss.getSlot()), "vfxId", "IMPACT", "hitCount", 1)));
            resolveHit(snap, events, actor, boss, 12000, 0, 0, 1, rng);
            return;
        }
        JsonNode card = catalog.getCard(pa.getCardId());
        if (card == null) return;
        int cardLevel = snap.getCardLevels().getOrDefault(pa.getCardId(), 1);
        int levelFactorBp = GameFormulaMath.cardLevelFactorBp(cardLevel);
        String targetType = card.get("targetType").asText();
        List<CombatUnit> targets = resolveTargets(snap, actor, targetType, pa.getTargetSlot());
        if (targets.isEmpty()) return;

        int hitCount = 0;
        for (JsonNode op : card.get("program")) {
            if ("HIT".equals(op.get("op").asText())) hitCount++;
        }
        events.add(emit(snap, "ACTION_RESOLVED", Map.of(
                "actorSlot", actor.getSlot(),
                "cardId", pa.getCardId(),
                "actionKind", card.get("actionType").asText(),
                "targetSlots", targets.stream().map(CombatUnit::getSlot).toList(),
                "vfxId", card.get("vfxId").asText(),
                "hitCount", Math.max(1, hitCount)
        )));

        int hitIdx = 0;
        for (JsonNode opNode : card.get("program")) {
            String op = opNode.get("op").asText();
            switch (op) {
                case "BREAK" -> {
                    for (CombatUnit t : targets) {
                        if (t.isAlive() && !t.getShields().isEmpty()) {
                            t.getShields().clear();
                            events.add(emit(snap, "SHIELD", Map.of("actor", actor.getSlot(), "target", t.getSlot(), "actual", 0, "shieldAfter", 0, "broken", true)));
                        }
                    }
                }
                case "HIT" -> {
                    hitIdx++;
                    int baseMultBp = (int) Math.round(opNode.get("mult").asDouble() * 10000);
                    int scaledMultBp = (baseMultBp * levelFactorBp) / 10000;
                    int penBp = (int) Math.round(opNode.path("pen").asDouble(0.0) * 10000);
                    for (CombatUnit t : targets) {
                        if (!actor.isAlive() || !t.isAlive()) break;
                        if (opNode.has("penIfShield") && t.totalShield() > 0) {
                            penBp = (int) Math.round(opNode.get("penIfShield").asDouble() * 10000);
                        }
                        boolean hitLanded = resolveHit(snap, events, actor, t, scaledMultBp, penBp, 0, hitIdx, rng);
                        if (hitLanded && t.isAlive() && opNode.has("onHit")) {
                            JsonNode oh = opNode.get("onHit");
                            addStatus(snap, events, t, oh.get("key").asText(), (int) Math.round(oh.get("magnitude").asDouble() * 10000), snap.getRound() + oh.path("duration").asInt(0), 0, null);
                        }
                    }
                }
                case "SHIELD" -> {
                    int ratioBp = (int) Math.round(opNode.get("ratio").asDouble() * 10000);
                    for (CombatUnit t : targets) {
                        if (!t.isAlive()) continue;
                        int amt = GameFormulaMath.computeShield(t.getHpMax(), ratioBp, cardLevel);
                        addShield(snap, events, actor.getSlot(), t, amt, snap.getRound(), pa.getCardId());
                    }
                }
                case "HEAL" -> {
                    int ratioBp = (int) Math.round(opNode.get("ratio").asDouble() * 10000);
                    int healFactor = actor.getCardHealFactorBp() > 0 ? actor.getCardHealFactorBp() : 10000;
                    for (CombatUnit t : targets) {
                        if (!t.isAlive()) continue;
                        int amt = GameFormulaMath.computeHeal(t.getHpMax(), ratioBp, cardLevel, healFactor);
                        applyHeal(snap, events, actor.getSlot(), t, amt);
                    }
                }
                case "CLEANSE" -> {
                    for (CombatUnit t : targets) {
                        if (t.isAlive()) cleanseOneDebuff(snap, events, t);
                    }
                }
                case "STUN" -> {
                    for (CombatUnit t : targets) {
                        if (!t.isAlive()) continue;
                        if (snap.getRound() < t.getNextStunnableRound()) {
                            events.add(emit(snap, "STATUS_CHANGED", Map.of("key", "STUN", "target", t.getSlot(), "op", "IMMUNE")));
                        } else {
                            addStatus(snap, events, t, "STUN", 10000, snap.getRound(), 0, null);
                            if (!t.isPlayer()) {
                                t.setNextStunnableRound(snap.getRound() + 3); // immune next 2 rounds
                            }
                        }
                    }
                }
                case "COUNTER" -> {
                    int multBp = (int) Math.round(opNode.get("mult").asDouble() * 10000);
                    for (CombatUnit t : targets) {
                        if (t.isAlive()) addStatus(snap, events, t, "COUNTER", multBp, snap.getRound(), 1, null);
                    }
                }
                case "TAUNT" -> {
                    for (CombatUnit t : targets) {
                        if (t.isAlive() && "FRONT".equals(t.getRow())) {
                            addStatus(snap, events, t, "TAUNT", 10000, snap.getRound(), 0, null);
                        }
                    }
                }
                default -> {
                    // ATK_UP, ATK_DOWN, DEF_UP, DEF_DOWN, SPD_UP, SPD_DOWN, EVADE, CRIT_UP, DR
                    String key = op.equals("EVADE") ? "EVADE_UP" : (op.equals("CRIT") ? "CRIT_UP" : op);
                    int magBp = (int) Math.round(opNode.path("magnitude").asDouble(0.0) * 10000);
                    int dur = opNode.path("duration").asInt(0);
                    int exp = "SPD_UP".equals(key) || "SPD_DOWN".equals(key) ? snap.getRound() + Math.max(1, dur) : snap.getRound() + dur;
                    for (CombatUnit t : targets) {
                        if (t.isAlive()) addStatus(snap, events, t, key, magBp, exp, 0, null);
                    }
                }
            }
        }
    }

    private boolean resolveHit(BattleSnapshot snap, List<BattleEventRecord> events, CombatUnit actor, CombatUnit target, int multBp, int penBp, int extraCritBp, int hitIndex, HmacDeterministicRng rng) {
        if (!actor.isAlive() || !target.isAlive()) return false;
        int evadeBp = effectiveEvadeBp(target);
        boolean evaded = rng.rollBasisPoints(evadeBp);
        if (evaded) {
            events.add(emit(snap, "DAMAGE", Map.of("actor", actor.getSlot(), "target", target.getSlot(), "amount", 0, "shieldUsed", 0, "hpAfter", target.getHp(), "crit", false, "evaded", true, "hitIndex", hitIndex)));
            return false;
        }
        int critBp = Math.min(GameFormulaMath.CRIT_CAP_BP, effectiveCritBp(actor) + extraCritBp);
        boolean crit = rng.rollBasisPoints(critBp);
        int raw = GameFormulaMath.computeDamage(effectiveAtkCenti(actor), multBp, effectiveDefCenti(target), penBp, crit, effectiveDrBp(target));

        // Check GUARD_LINK on target (only single-hit from enemy)
        if (!actor.isPlayer()) {
            StatusInstance gl = target.getStatuses().stream().filter(s -> "GUARD_LINK".equals(s.getKey()) && s.getCharges() > 0).findFirst().orElse(null);
            if (gl != null && gl.getLinkedSlot() != null) {
                CombatUnit guardian = findUnitBySlot(snap, gl.getLinkedSlot());
                if (guardian != null && guardian.isAlive()) {
                    gl.setCharges(gl.getCharges() - 1);
                    int transferred = (int) Math.floor(raw * 0.30);
                    raw -= transferred;
                    applyDirectDamage(snap, events, actor.getSlot(), guardian, transferred, false, hitIndex);
                }
            }
        }

        applyDirectDamage(snap, events, actor.getSlot(), target, raw, crit, hitIndex);

        // Counter reaction (C08: 1/round, non-evaded hit, both alive, non-cascading)
        if (actor.isAlive() && target.isAlive()) {
            StatusInstance ctr = target.getStatuses().stream().filter(s -> "COUNTER".equals(s.getKey()) && s.getCharges() > 0).findFirst().orElse(null);
            if (ctr != null) {
                ctr.setCharges(ctr.getCharges() - 1);
                int cDmg = GameFormulaMath.computeDamage(effectiveAtkCenti(target), ctr.getMagnitudeBp(), effectiveDefCenti(actor), 0, false, effectiveDrBp(actor));
                applyDirectDamage(snap, events, target.getSlot(), actor, cDmg, false, 1);
            }
        }
        return true;
    }

    private void applyDirectDamage(BattleSnapshot snap, List<BattleEventRecord> events, int actorSlot, CombatUnit target, int raw, boolean crit, int hitIndex) {
        int remaining = raw;
        int shieldUsed = 0;
        target.getShields().sort(Comparator.comparingInt(ShieldLayer::getExpiresAtRound).thenComparing(ShieldLayer::getEffectId));
        Iterator<ShieldLayer> it = target.getShields().iterator();
        while (it.hasNext() && remaining > 0) {
            ShieldLayer sl = it.next();
            int absorb = Math.min(sl.getAmount(), remaining);
            sl.setAmount(sl.getAmount() - absorb);
            remaining -= absorb;
            shieldUsed += absorb;
            if (sl.getAmount() <= 0) it.remove();
        }
        int hpAfter = Math.max(0, target.getHp() - remaining);
        target.setHp(hpAfter);
        events.add(emit(snap, "DAMAGE", Map.of("actor", actorSlot, "target", target.getSlot(), "amount", raw, "shieldUsed", shieldUsed, "hpAfter", hpAfter, "crit", crit, "evaded", false, "hitIndex", hitIndex)));
        if (hpAfter <= 0 && target.isAlive()) {
            target.setAlive(false);
            if (target.isPlayer() && !target.isCommander()) {
                snap.setCompanionsKoCount(snap.getCompanionsKoCount() + 1);
            }
            events.add(emit(snap, "UNIT_KO", Map.of("slot", target.getSlot(), "source", actorSlot, "reason", "HP_ZERO")));
        }
    }

    private void executeBossIntent(BattleSnapshot snap, List<BattleEventRecord> events, CombatUnit boss, HmacDeterministicRng rng) {
        EnemyIntent intent = snap.getEnemyIntent();
        if (intent == null) return;
        String at = intent.getActionType();
        if ("CHARGE".equals(at)) {
            events.add(emit(snap, "ACTION_RESOLVED", Map.of("actorSlot", boss.getSlot(), "actionKind", "CHARGE", "targetSlots", List.of(boss.getSlot()), "vfxId", "CHARGE", "hitCount", 0)));
            return;
        }
        if ("SHIELD".equals(at)) {
            int amt = (int) Math.floor(boss.getHpMax() * (intent.getRatioBp() / 10000.0));
            addShield(snap, events, boss.getSlot(), boss, amt, snap.getRound() + 1, "BOSS_SHIELD");
            return;
        }
        if ("HEAL".equals(at)) {
            int amt = (int) Math.floor(boss.getHpMax() * (intent.getRatioBp() / 10000.0));
            applyHeal(snap, events, boss.getSlot(), boss, amt);
            return;
        }
        if ("BUFF".equals(at) || "DEBUFF".equals(at)) {
            if ("ALL".equals(intent.getTargetRule())) {
                for (CombatUnit p : snap.getUnits().stream().filter(u -> u.isPlayer() && u.isAlive()).toList()) {
                    addStatus(snap, events, p, intent.getStatusKey(), intent.getStatusMagBp(), snap.getRound() + intent.getStatusDurationRounds(), 0, null);
                }
            } else {
                addStatus(snap, events, boss, intent.getStatusKey(), intent.getStatusMagBp(), snap.getRound() + intent.getStatusDurationRounds(), 0, null);
            }
            return;
        }

        // SINGLE or AOE attack
        List<CombatUnit> targets = new ArrayList<>();
        if ("AOE".equals(at)) {
            targets.addAll(snap.getUnits().stream().filter(u -> u.isPlayer() && u.isAlive()).sorted(Comparator.comparingInt(CombatUnit::getSlot)).toList());
        } else {
            CombatUnit t = resolveSingleEnemyTarget(snap, intent);
            if (t != null) targets.add(t);
        }
        if (targets.isEmpty()) return;
        events.add(emit(snap, "ACTION_RESOLVED", Map.of(
                "actorSlot", boss.getSlot(), "actionKind", at,
                "targetSlots", targets.stream().map(CombatUnit::getSlot).toList(),
                "vfxId", "AOE".equals(at) ? "FIRE" : "IMPACT", "hitCount", 1
        )));
        for (CombatUnit t : targets) {
            boolean hit = resolveHit(snap, events, boss, t, intent.getMultBp(), 0, 0, 1, rng);
            if (hit && t.isAlive() && intent.getStatusKey() != null) {
                addStatus(snap, events, t, intent.getStatusKey(), intent.getStatusMagBp(), snap.getRound() + intent.getStatusDurationRounds(), 0, null);
            }
        }
    }

    private CombatUnit resolveSingleEnemyTarget(BattleSnapshot snap, EnemyIntent intent) {
        // Taunt redirect (latest TAUNT in FRONT row)
        Optional<CombatUnit> taunter = snap.getUnits().stream()
                .filter(u -> u.isPlayer() && u.isAlive() && "FRONT".equals(u.getRow()) && hasStatus(u, "TAUNT"))
                .max(Comparator.comparingInt(u -> u.getStatuses().stream().filter(s -> "TAUNT".equals(s.getKey())).mapToInt(StatusInstance::getSequence).max().orElse(0)));
        if (taunter.isPresent()) return taunter.get();

        if (intent.getTargetSlot() != null) {
            CombatUnit preset = findUnitBySlot(snap, intent.getTargetSlot());
            if (preset != null && preset.isAlive()) return preset;
        }
        String rule = intent.getTargetRule() != null ? intent.getTargetRule() : "FRONT_LOW";
        String preferredRow = "BACK_LOW".equals(rule) ? "BACK" : "FRONT";
        List<CombatUnit> rowUnits = snap.getUnits().stream().filter(u -> u.isPlayer() && u.isAlive() && preferredRow.equals(u.getRow())).toList();
        if (rowUnits.isEmpty()) {
            rowUnits = snap.getUnits().stream().filter(u -> u.isPlayer() && u.isAlive()).toList();
        }
        return rowUnits.stream()
                .min(Comparator.comparingDouble((CombatUnit u) -> (double) u.getHp() / u.getHpMax()).thenComparingInt(CombatUnit::getSlot))
                .orElse(null);
    }

    private EnemyIntent computeNextEnemyIntent(BattleSnapshot snap, CombatUnit boss) {
        String pat = snap.getEnemyIntent() != null ? snap.getEnemyIntent().getPatternId() : "A";
        boolean p2 = snap.getEnemyIntent() != null && snap.getEnemyIntent().isPhase2Triggered();
        if (boss != null && boss.getHp() * 100 <= boss.getHpMax() * 50) p2 = true;

        int r = snap.getRound();
        EnemyIntent.EnemyIntentBuilder b = EnemyIntent.builder().patternId(pat).phase2Triggered(p2);
        switch (pat) {
            case "B" -> {
                if (r % 2 == 1) b.actionType("SINGLE").multBp(11500).targetRule("FRONT_LOW");
                else b.actionType("AOE").multBp(4500).targetRule("ALL");
            }
            case "C" -> {
                int step = (r - 1) % 3;
                if (step == 0) b.actionType("SINGLE").multBp(10000).targetRule("FRONT_LOW");
                else if (step == 1) b.actionType("SHIELD").ratioBp(1000).targetRule("SELF");
                else b.actionType("AOE").multBp(6500).targetRule("ALL");
            }
            case "D" -> {
                int step = (r - 1) % 3;
                if (step == 0) b.actionType("CHARGE").targetRule("SELF");
                else if (step == 1) b.actionType("SINGLE").multBp(20000).targetRule("FRONT_LOW");
                else b.actionType("SINGLE").multBp(8000).targetRule("FRONT_LOW");
            }
            case "B1" -> {
                int step = (r - 1) % 3;
                if (step == 0) b.actionType("SINGLE").multBp(12000).targetRule("FRONT_LOW");
                else if (step == 1) b.actionType("SHIELD").ratioBp(1200).targetRule("SELF");
                else b.actionType("AOE").multBp(p2 ? 8500 : 7500).targetRule("ALL");
            }
            case "B2" -> {
                int step = (r - 1) % 3;
                if (step == 0) b.actionType("SHIELD").ratioBp(p2 ? 1600 : 1200).targetRule("SELF");
                else if (step == 1) b.actionType("SINGLE").multBp(p2 ? 16000 : 15000).targetRule("FRONT_LOW");
                else b.actionType("AOE").multBp(6500).targetRule("ALL");
            }
            case "B3" -> {
                int step = (r - 1) % 3;
                if (step == 0) b.actionType("AOE").multBp(5500).targetRule("ALL");
                else if (step == 1) b.actionType("SINGLE").multBp(14000).targetRule("FRONT_LOW");
                else b.actionType("AOE").multBp(p2 ? 9500 : 8000).targetRule("ALL").statusKey("BURN").statusMagBp(300).statusDurationRounds(1);
            }
            default -> b.actionType("SINGLE").multBp(10000).targetRule("FRONT_LOW");
        }
        EnemyIntent intent = b.build();
        if ("SINGLE".equals(intent.getActionType())) {
            CombatUnit tgt = resolveSingleEnemyTarget(snap, intent);
            if (tgt != null) intent.setTargetSlot(tgt.getSlot());
        }
        return intent;
    }

    private boolean checkTerminalAfterBatch(BattleSnapshot snap, List<BattleEventRecord> events) {
        if (snap.getPhase() == BattlePhase.TERMINAL) return true;
        CombatUnit boss = findEnemy(snap);
        CombatUnit cmd = snap.getUnits().stream().filter(CombatUnit::isCommander).findFirst().orElse(null);
        boolean bossDead = boss == null || !boss.isAlive();
        boolean cmdDead = cmd == null || !cmd.isAlive();

        if (bossDead) {
            // Even if Commander also died in same batch, PvE simultaneous KO = WIN
            snap.setOutcome(BattleOutcome.WIN);
            snap.setPhase(BattlePhase.TERMINAL);
            snap.setCommanderSurvived(cmd != null && cmd.isAlive());
            int stars = 1;
            if (snap.getCompanionsKoCount() == 0 && snap.isCommanderSurvived()) stars++;
            int starRoundLimit = snap.getMaxRounds() >= 20 ? 10 : 8;
            if (snap.getRound() <= starRoundLimit) stars++;
            snap.setStars(stars);
            events.add(emit(snap, "BATTLE_FINISHED", Map.of("outcome", "WIN", "stars", stars, "round", snap.getRound())));
            return true;
        }
        if (cmdDead) {
            snap.setOutcome(BattleOutcome.LOSS);
            snap.setPhase(BattlePhase.TERMINAL);
            snap.setCommanderSurvived(false);
            snap.setStars(0);
            events.add(emit(snap, "BATTLE_FINISHED", Map.of("outcome", "LOSS", "stars", 0, "reason", "COMMANDER_KO")));
            return true;
        }
        return false;
    }

    private List<String> eligiblePool(BattleSnapshot snap) {
        return snap.getDeckCardIds().stream()
                .filter(cid -> snap.getCooldowns().getOrDefault(cid, 0) <= snap.getRound())
                .sorted()
                .toList();
    }

    private List<HandSlot> drawHand(BattleSnapshot snap, HmacDeterministicRng rng, boolean isReroll) {
        List<String> pool = new ArrayList<>(eligiblePool(snap));
        if (isReroll && snap.getHand() != null) {
            Set<String> oldSet = snap.getHand().stream().map(HandSlot::getCardId).collect(Collectors.toSet());
            List<String> unseen = pool.stream().filter(c -> !oldSet.contains(c)).collect(Collectors.toList());
            List<String> seen = pool.stream().filter(oldSet::contains).collect(Collectors.toList());
            shuffle(unseen, rng);
            shuffle(seen, rng);
            pool = new ArrayList<>(unseen);
            pool.addAll(seen);
        } else {
            shuffle(pool, rng);
        }

        List<String> chosen = new ArrayList<>(pool.subList(0, Math.min(3, pool.size())));
        boolean hasT = chosen.stream().anyMatch(this::isAttackCard);
        if (!hasT) {
            Optional<String> poolT = pool.stream().filter(this::isAttackCard).findFirst();
            if (poolT.isPresent() && !chosen.isEmpty()) {
                chosen.set(chosen.size() - 1, poolT.get());
            }
        }
        // Anti-repeat check
        if (!isReroll && snap.getPreviousHandCardIds() != null && snap.getPreviousHandCardIds().size() == 3 && new HashSet<>(chosen).equals(new HashSet<>(snap.getPreviousHandCardIds()))) {
            List<String> replacements = pool.stream().filter(c -> !chosen.contains(c)).toList();
            if (!replacements.isEmpty()) {
                chosen.set(2, replacements.get(rng.nextInt(replacements.size())));
            }
        }

        List<HandSlot> slots = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            if (i < chosen.size()) {
                String cid = chosen.get(i);
                JsonNode cn = catalog.getCard(cid);
                slots.add(HandSlot.builder()
                        .handSlotId("HS_" + snap.getRound() + "_" + i)
                        .cardId(cid)
                        .costNl(cn.get("costNl").asInt())
                        .level(snap.getCardLevels().getOrDefault(cid, 1))
                        .fallback(false)
                        .build());
            } else {
                slots.add(HandSlot.builder()
                        .handSlotId("HS_" + snap.getRound() + "_" + i)
                        .cardId("BASIC_SLOT_" + i)
                        .costNl(1)
                        .level(1)
                        .fallback(true)
                        .build());
            }
        }
        return slots;
    }

    private void shuffle(List<String> list, HmacDeterministicRng rng) {
        for (int i = list.size() - 1; i > 0; i--) {
            int j = rng.nextInt(i + 1);
            Collections.swap(list, i, j);
        }
    }

    private boolean isAttackCard(String cardId) {
        JsonNode cn = catalog.getCard(cardId);
        return cn != null && "T".equals(cn.get("category").asText());
    }

    private void addShield(BattleSnapshot snap, List<BattleEventRecord> events, int actorSlot, CombatUnit target, int amount, int expiresAt, String effectId) {
        if (snap.isShieldHalvedByWeekly()) amount = (int) Math.floor(amount * 0.7);
        int cap = (int) Math.floor(target.getHpMax() * 0.50);
        int room = Math.max(0, cap - target.totalShield());
        int actual = Math.min(amount, room);
        if (actual > 0) {
            target.getShields().add(ShieldLayer.builder().effectId(effectId).amount(actual).expiresAtRound(expiresAt).build());
        }
        events.add(emit(snap, "SHIELD", Map.of("actor", actorSlot, "target", target.getSlot(), "actual", actual, "shieldAfter", target.totalShield())));
    }

    private void applyHeal(BattleSnapshot snap, List<BattleEventRecord> events, int actorSlot, CombatUnit target, int amount) {
        int actual = Math.min(amount, Math.max(0, target.getHpMax() - target.getHp()));
        target.setHp(target.getHp() + actual);
        events.add(emit(snap, "HEAL", Map.of("actor", actorSlot, "target", target.getSlot(), "actual", actual, "hpAfter", target.getHp())));
    }

    private void addStatus(BattleSnapshot snap, List<BattleEventRecord> events, CombatUnit target, String key, int magBp, int expiresAt, int charges, Integer linkedSlot) {
        String id = key + "_" + snap.getLastSeq();
        target.getStatuses().add(StatusInstance.builder()
                .effectId(id).key(key).magnitudeBp(magBp).expiresAtRound(expiresAt).charges(charges).linkedSlot(linkedSlot).sequence(snap.getLastSeq())
                .build());
        events.add(emit(snap, "STATUS_CHANGED", Map.of("key", key, "target", target.getSlot(), "magnitude", magBp, "expiresAt", expiresAt, "op", "ADD")));
    }

    private void cleanseOneDebuff(BattleSnapshot snap, List<BattleEventRecord> events, CombatUnit target) {
        List<String> priority = List.of("STUN", "ATK_DOWN", "DEF_DOWN", "SPD_DOWN", "BURN");
        for (String k : priority) {
            Optional<StatusInstance> match = target.getStatuses().stream().filter(s -> k.equals(s.getKey())).findFirst();
            if (match.isPresent()) {
                target.getStatuses().remove(match.get());
                events.add(emit(snap, "STATUS_CHANGED", Map.of("key", k, "target", target.getSlot(), "op", "REMOVE")));
                return;
            }
        }
    }

    private long effectiveAtkCenti(CombatUnit u) {
        int up = maxStatusMag(u, "ATK_UP");
        int down = maxStatusMag(u, "ATK_DOWN");
        int stackUp = u.getPassiveAtkStacks() * 500;
        return GameFormulaMath.applyStatModifiersCenti(u.getBaseAtkCenti(), up + stackUp, down);
    }

    private long effectiveDefCenti(CombatUnit u) {
        return GameFormulaMath.applyStatModifiersCenti(u.getBaseDefCenti(), maxStatusMag(u, "DEF_UP"), maxStatusMag(u, "DEF_DOWN"));
    }

    private long effectiveSpdCenti(CombatUnit u) {
        return GameFormulaMath.applyStatModifiersCenti(u.getBaseSpdCenti(), maxStatusMag(u, "SPD_UP"), maxStatusMag(u, "SPD_DOWN"));
    }

    private int effectiveCritBp(CombatUnit u) {
        return Math.min(GameFormulaMath.CRIT_CAP_BP, u.getBaseCritBp() + maxStatusMag(u, "CRIT_UP"));
    }

    private int effectiveEvadeBp(CombatUnit u) {
        return Math.min(GameFormulaMath.EVADE_CAP_BP, u.getBaseEvadeBp() + maxStatusMag(u, "EVADE_UP"));
    }

    private int effectiveDrBp(CombatUnit u) {
        int dr = u.getBaseDrBp() + sumDistinctStatusMag(u, "DR");
        if ("H02_FRONT_DR15_GUARD_LINK".equals(u.getPassiveKey()) && "FRONT".equals(u.getRow())) dr += 1500;
        if (u.isCommander() && u.getEquippedSetIds() != null) {
            long bv = u.getEquippedSetIds().stream().filter("BV"::equals).count();
            if (bv >= 2) dr += 300;
            if (bv >= 4 && u.getHp() * 100 < u.getHpMax() * 50) dr += 300;
            long tv = u.getEquippedSetIds().stream().filter("TV"::equals).count();
            if (tv >= 2) dr += 400;
        }
        return Math.min(GameFormulaMath.DR_CAP_BP, dr);
    }

    private int maxStatusMag(CombatUnit u, String key) {
        return u.getStatuses().stream().filter(s -> key.equals(s.getKey())).mapToInt(StatusInstance::getMagnitudeBp).max().orElse(0);
    }

    private int sumDistinctStatusMag(CombatUnit u, String key) {
        return u.getStatuses().stream().filter(s -> key.equals(s.getKey())).mapToInt(StatusInstance::getMagnitudeBp).sum();
    }

    private boolean hasStatus(CombatUnit u, String key) {
        return u.getStatuses().stream().anyMatch(s -> key.equals(s.getKey()));
    }

    private Integer validateAndResolveTarget(BattleSnapshot snap, int actorSlot, String targetType, Integer requestedSlot) {
        return switch (targetType) {
            case "SELF", "TEAM" -> actorSlot;
            case "ENEMY" -> {
                CombatUnit boss = findEnemy(snap);
                yield (boss != null && boss.isAlive()) ? boss.getSlot() : null;
            }
            case "ALLY" -> {
                if (requestedSlot != null) {
                    CombatUnit ally = findUnitBySlot(snap, requestedSlot);
                    if (ally != null && ally.isPlayer() && ally.isAlive()) yield ally.getSlot();
                }
                CombatUnit low = findLowestHpPctAlly(snap);
                yield low != null ? low.getSlot() : null;
            }
            default -> null;
        };
    }

    private List<CombatUnit> resolveTargets(BattleSnapshot snap, CombatUnit actor, String targetType, Integer targetSlot) {
        return switch (targetType) {
            case "SELF" -> actor.isAlive() ? List.of(actor) : List.of();
            case "TEAM" -> snap.getUnits().stream().filter(u -> u.isPlayer() && u.isAlive()).sorted(Comparator.comparingInt(CombatUnit::getSlot)).toList();
            case "ENEMY" -> {
                CombatUnit boss = findEnemy(snap);
                yield (boss != null && boss.isAlive()) ? List.of(boss) : List.of();
            }
            case "ALLY" -> {
                CombatUnit chosen = targetSlot != null ? findUnitBySlot(snap, targetSlot) : null;
                if (chosen == null || !chosen.isAlive()) chosen = findLowestHpPctAlly(snap);
                yield chosen != null ? List.of(chosen) : List.of();
            }
            default -> List.of();
        };
    }

    private CombatUnit findEnemy(BattleSnapshot snap) {
        return snap.getUnits().stream().filter(u -> !u.isPlayer()).findFirst().orElse(null);
    }

    private CombatUnit findUnitBySlot(BattleSnapshot snap, int slot) {
        return snap.getUnits().stream().filter(u -> u.getSlot() == slot).findFirst().orElse(null);
    }

    private CombatUnit findLowestHpPctAlly(BattleSnapshot snap) {
        return snap.getUnits().stream()
                .filter(u -> u.isPlayer() && u.isAlive())
                .min(Comparator.comparingDouble((CombatUnit u) -> (double) u.getHp() / u.getHpMax()).thenComparingInt(CombatUnit::getSlot))
                .orElse(null);
    }

    private BattleEventRecord emit(BattleSnapshot snap, String type, Map<String, Object> payload) {
        int nextSeq = snap.getLastSeq() + 1;
        snap.setLastSeq(nextSeq);
        return BattleEventRecord.builder()
                .seq(nextSeq)
                .stateVersion(snap.getStateVersion())
                .round(snap.getRound())
                .type(type)
                .payload(payload)
                .build();
    }

    private EngineStepResult accepted(BattleSnapshot snap, List<BattleEventRecord> events) {
        return EngineStepResult.builder().snapshot(snap).events(events).accepted(true).build();
    }

    private EngineStepResult reject(BattleSnapshot snap, String code, String msg) {
        return EngineStepResult.builder().snapshot(snap).events(List.of()).accepted(false).errorCode(code).errorMessage(msg).build();
    }
}
