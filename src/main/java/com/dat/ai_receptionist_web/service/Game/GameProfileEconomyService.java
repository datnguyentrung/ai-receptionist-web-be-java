package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Game.*;
import com.dat.ai_receptionist_web.repository.Game.*;
import com.dat.ai_receptionist_web.service.Game.engine.GameFormulaMath;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

@Service
@RequiredArgsConstructor
public class GameProfileEconomyService {
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final int STAMINA_CAP = 100;
    private static final int STAMINA_REGEN_SEC = 360;

    private final GameCatalogService catalog;
    private final GamePlayerRepository playerRepo;
    private final GamePlayerStatsRepository statsRepo;
    private final GameWalletRepository walletRepo;
    private final GameInventoryRepository inventoryRepo;
    private final GameRewardLedgerRepository ledgerRepo;
    private final GameParentPolicyRepository policyRepo;
    private final ObjectMapper objectMapper;

    @Transactional
    public GamePlayer getOrCreatePlayer(UUID tenantId, UUID studentId, String visualId) {
        return playerRepo.findByTenantIdAndStudentId(tenantId, studentId).orElseGet(() -> {
            GamePlayer p = new GamePlayer();
            p.setId(UUID.randomUUID());
            p.setTenantId(tenantId);
            p.setStudentId(studentId);
            p.setVisualId("P02".equals(visualId) ? "P02" : "P01");
            p.setActiveCatalogVersion(catalog.getCatalogVersion());
            p.setDecks(buildStarterDecksJson(p));
            p.setFormation(buildDefaultFormationJson());
            return playerRepo.save(p);
        });
    }

    @Transactional
    public GameWallet getOrCreateWallet(UUID tenantId, UUID studentId) {
        return walletRepo.findByTenantIdAndStudentId(tenantId, studentId).orElseGet(() -> {
            GameWallet w = new GameWallet();
            w.setId(UUID.randomUUID());
            w.setTenantId(tenantId);
            w.setStudentId(studentId);
            w.setGoldG(500);
            w.setAttendanceJ(0);
            w.setCardFragments(0);
            w.setSavedStamina(STAMINA_CAP);
            w.setAnchorEpochSec(Instant.now().getEpochSecond());
            return walletRepo.save(w);
        });
    }

    @Transactional
    public Map<String, Object> bootstrapOrGetProfile(UUID studentId, String visualId) {
        UUID tenantId = TenantContext.requireTenantId();
        GamePlayer player = getOrCreatePlayer(tenantId, studentId, visualId);
        GameWallet wallet = getOrCreateWallet(tenantId, studentId);

        int prevSt = wallet.getSavedStamina();
        long prevAnchor = wallet.getAnchorEpochSec();
        int currentSt = recomputeLazyStamina(wallet, Instant.now().getEpochSecond());
        if (currentSt != prevSt || (prevSt < STAMINA_CAP && wallet.getAnchorEpochSec() != prevAnchor)) {
            walletRepo.save(wallet);
        }

        GameParentPolicy policy = policyRepo.findByTenantIdAndStudentId(tenantId, studentId).orElseGet(() -> {
            GameParentPolicy pol = new GameParentPolicy();
            pol.setId(UUID.randomUUID());
            pol.setTenantId(tenantId);
            pol.setStudentId(studentId);
            return policyRepo.save(pol);
        });

        ensureStarterInventory(tenantId, studentId);

        GamePlayerStats stats = statsRepo.findByTenantIdAndStudentId(tenantId, studentId).orElseGet(() -> {
            GamePlayerStats s = new GamePlayerStats();
            s.setId(UUID.randomUUID());
            s.setTenantId(tenantId);
            s.setStudentId(studentId);
            return statsRepo.save(s);
        });

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("profile", player);
        res.put("player", player);
        res.put("wallet", wallet);
        res.put("stamina", currentSt);
        res.put("staminaAnchorEpochSec", wallet.getAnchorEpochSec());
        res.put("stats", stats);
        res.put("parentPolicy", policy);
        res.put("catalogVersion", catalog.getCatalogVersion());
        res.put("catalogHash", catalog.getCatalogHash());
        return res;
    }

    @Transactional(readOnly = true)
    public List<GameInventory> getInventory(UUID studentId, String itemType) {
        UUID tenantId = TenantContext.requireTenantId();
        if (itemType != null && !itemType.isBlank()) {
            return inventoryRepo.findByTenantIdAndStudentIdAndItemType(
                    tenantId, studentId, itemType.trim().toUpperCase(Locale.ROOT));
        }
        return inventoryRepo.findByTenantIdAndStudentId(tenantId, studentId);
    }

    @Transactional(readOnly = true)
    public List<GameRewardLedger> getRecentLedger(UUID studentId, String entryType) {
        UUID tenantId = TenantContext.requireTenantId();
        if (entryType != null && !entryType.isBlank()) {
            return ledgerRepo.findTop20ByTenantIdAndStudentIdAndEntryTypeOrderByCreatedAtDesc(
                    tenantId, studentId, entryType.trim().toUpperCase(Locale.ROOT));
        }
        return ledgerRepo.findTop20ByTenantIdAndStudentIdOrderByCreatedAtDesc(tenantId, studentId);
    }

    public int recomputeLazyStamina(GameWallet wallet, long nowEpochSec) {
        if (wallet.getSavedStamina() >= STAMINA_CAP) {
            wallet.setSavedStamina(STAMINA_CAP);
            wallet.setAnchorEpochSec(nowEpochSec);
            return STAMINA_CAP;
        }
        long elapsed = Math.max(0, nowEpochSec - wallet.getAnchorEpochSec());
        int gained = (int) (elapsed / STAMINA_REGEN_SEC);
        if (gained > 0) {
            int next = Math.min(STAMINA_CAP, wallet.getSavedStamina() + gained);
            wallet.setSavedStamina(next);
            if (next >= STAMINA_CAP) {
                wallet.setAnchorEpochSec(nowEpochSec);
            } else {
                wallet.setAnchorEpochSec(wallet.getAnchorEpochSec() + (long) gained * STAMINA_REGEN_SEC);
            }
        }
        return wallet.getSavedStamina();
    }

    @Transactional
    public boolean debitStamina(UUID studentId, int cost) {
        if (cost <= 0) return true;
        UUID tenantId = TenantContext.requireTenantId();
        GameWallet wallet = walletRepo.findByTenantIdAndStudentIdForUpdate(tenantId, studentId).orElseThrow();
        long now = Instant.now().getEpochSecond();
        int cur = recomputeLazyStamina(wallet, now);
        if (cur < cost) return false;
        if (cur == STAMINA_CAP) {
            wallet.setAnchorEpochSec(now);
        }
        wallet.setSavedStamina(cur - cost);
        wallet.setUpdatedAt(Instant.now());
        walletRepo.save(wallet);
        return true;
    }

    @Transactional
    public int creditStaminaRefund(UUID studentId, int amount) {
        if (amount <= 0) return 0;
        UUID tenantId = TenantContext.requireTenantId();
        GameWallet wallet = walletRepo.findByTenantIdAndStudentIdForUpdate(tenantId, studentId).orElseThrow();
        long now = Instant.now().getEpochSecond();
        int cur = recomputeLazyStamina(wallet, now);
        int next = Math.min(STAMINA_CAP, cur + amount);
        wallet.setSavedStamina(next);
        if (next >= STAMINA_CAP) wallet.setAnchorEpochSec(now);
        wallet.setUpdatedAt(Instant.now());
        walletRepo.save(wallet);
        return next - cur;
    }

    @Transactional
    public int useStaminaPotion(UUID studentId, int potionAmount) {
        UUID tenantId = TenantContext.requireTenantId();
        GameWallet wallet = walletRepo.findByTenantIdAndStudentIdForUpdate(tenantId, studentId).orElseThrow();
        LocalDate today = LocalDate.now(VN_ZONE);
        if (!today.equals(wallet.getDailyPotionDate())) {
            wallet.setDailyPotionDate(today);
            wallet.setDailyPotionCount(0);
        }
        if (wallet.getDailyPotionCount() >= 2) {
            throw new IllegalStateException("POTION_DAILY_CAP_REACHED");
        }
        long now = Instant.now().getEpochSecond();
        int cur = recomputeLazyStamina(wallet, now);
        if (cur + potionAmount > STAMINA_CAP) {
            throw new IllegalStateException("STAMINA_OVERFLOW_REJECTED");
        }
        wallet.setSavedStamina(cur + potionAmount);
        wallet.setDailyPotionCount(wallet.getDailyPotionCount() + 1);
        if (wallet.getSavedStamina() >= STAMINA_CAP) wallet.setAnchorEpochSec(now);
        wallet.setUpdatedAt(Instant.now());
        walletRepo.save(wallet);
        return wallet.getSavedStamina();
    }

    @Transactional
    public GameWallet applyLedgerMutation(UUID studentId, String currency, int delta, String reason, String refId) {
        return applyLedgerMutation(studentId, currency, delta, reason, refId, null);
    }

    @Transactional
    public GameWallet applyLedgerMutation(UUID studentId, String currency, int delta, String reason, String refId, UUID sessionId) {
        UUID tenantId = TenantContext.requireTenantId();
        GameWallet wallet = getOrCreateWallet(tenantId, studentId);
        int balanceAfter = switch (currency) {
            case "G" -> wallet.getGoldG() + delta;
            case "J" -> wallet.getAttendanceJ() + delta;
            case "FRAGMENTS" -> Math.min(999, wallet.getCardFragments() + delta);
            default -> throw new IllegalArgumentException("Unknown currency: " + currency);
        };
        if (balanceAfter < 0) {
            throw new IllegalStateException("INSUFFICIENT_" + currency);
        }
        String operationKey = "WALLET:" + reason + ":" + (refId != null ? refId : UUID.randomUUID()) + ":" + currency;
        int inserted = ledgerRepo.insertIgnore(
                UUID.randomUUID(),
                tenantId,
                studentId,
                GameRewardLedger.ENTRY_WALLET_TX,
                operationKey,
                currency,
                delta,
                balanceAfter,
                0,
                reason,
                refId,
                sessionId,
                "{}",
                Instant.now()
        );
        if (inserted == 0) {
            return wallet; // idempotent replay via ON CONFLICT DO NOTHING
        }
        switch (currency) {
            case "G" -> wallet.setGoldG(balanceAfter);
            case "J" -> wallet.setAttendanceJ(balanceAfter);
            case "FRAGMENTS" -> wallet.setCardFragments(balanceAfter);
        }
        wallet.setUpdatedAt(Instant.now());
        return walletRepo.save(wallet);
    }

    public record RewardClaimItem(String claimKey, String rewardType, int coins, int exp) {}
    public record BatchRewardResult(int awardedCoins, int awardedExp, boolean anyAwarded) {}

    @Transactional
    public BatchRewardResult applyRewardClaimsBatch(
            UUID tenantId,
            UUID studentId,
            GamePlayer player,
            GameWallet wallet,
            UUID sessionId,
            List<RewardClaimItem> items,
            boolean savePlayer
    ) {
        if (items == null || items.isEmpty()) {
            return new BatchRewardResult(0, 0, false);
        }
        List<String> keys = items.stream().map(RewardClaimItem::claimKey).distinct().toList();
        Set<String> existingKeys = new HashSet<>(ledgerRepo.findExistingOperationKeys(tenantId, studentId, keys));

        int runningGold = wallet.getGoldG();
        int totalCoins = 0;
        int totalExp = 0;
        boolean anyAwarded = false;
        Instant now = Instant.now();

        for (RewardClaimItem item : items) {
            if (item == null || existingKeys.contains(item.claimKey())) {
                continue;
            }
            existingKeys.add(item.claimKey());
            int nextBalance = runningGold + item.coins();
            int inserted = ledgerRepo.insertIgnore(
                    UUID.randomUUID(),
                    tenantId,
                    studentId,
                    GameRewardLedger.ENTRY_REWARD_CLAIM,
                    item.claimKey(),
                    "G",
                    item.coins(),
                    nextBalance,
                    item.exp(),
                    item.rewardType(),
                    item.claimKey(),
                    sessionId,
                    "{}",
                    now
            );
            if (inserted > 0) {
                anyAwarded = true;
                runningGold = nextBalance;
                totalCoins += item.coins();
                totalExp += item.exp();
            }
        }

        if (totalCoins > 0) {
            wallet.setGoldG(runningGold);
            wallet.setUpdatedAt(now);
            walletRepo.save(wallet);
        }
        if (totalExp > 0) {
            int nextXp = player.getAccountXp() + totalExp;
            player.setAccountXp(nextXp);
            player.setAccountLevel(GameAccountProgression.levelForTotalXp(nextXp));
            player.setUpdatedAt(now);
            if (savePlayer) {
                playerRepo.save(player);
            }
        }
        return new BatchRewardResult(totalCoins, totalExp, anyAwarded);
    }

    @Transactional
    public GamePlayer grantAccountXp(UUID studentId, int deltaXp) {
        UUID tenantId = TenantContext.requireTenantId();
        GamePlayer player = getOrCreatePlayer(tenantId, studentId, "P01");
        if (deltaXp <= 0) {
            return player;
        }
        int nextXp = player.getAccountXp() + deltaXp;
        player.setAccountXp(nextXp);
        player.setAccountLevel(GameAccountProgression.levelForTotalXp(nextXp));
        player.setUpdatedAt(Instant.now());
        return playerRepo.save(player);
    }

    @Transactional
    public GameInventory upgradeHero(UUID studentId, String heroId, String idempotencyKey) {
        UUID tenantId = TenantContext.requireTenantId();
        GamePlayer player = playerRepo.findByTenantIdAndStudentId(tenantId, studentId).orElseThrow();
        GameInventory hero = inventoryRepo
                .findByTenantIdAndStudentIdAndItemTypeAndItemCode(tenantId, studentId, GameInventory.TYPE_HERO, heroId)
                .orElseThrow();
        int cap = 3;
        for (JsonNode tier : catalog.getCompanionsCatalog().get("levelCapsByStage")) {
            if (player.getHighestStageCleared() >= tier.get("minStageCleared").asInt()) {
                cap = tier.get("maxLevel").asInt();
            }
        }
        if (hero.getLevel() >= cap) throw new IllegalStateException("HERO_LEVEL_CAP_REACHED");
        int costG = GameFormulaMath.companionUpgradeCostG(hero.getLevel());
        applyLedgerMutation(studentId, "G", -costG, "HERO_UPGRADE_" + heroId, idempotencyKey);
        hero.setLevel(hero.getLevel() + 1);
        hero.setUpdatedAt(Instant.now());
        return inventoryRepo.save(hero);
    }

    @Transactional
    public GameInventory upgradeEquipment(UUID studentId, String equipId, String idempotencyKey) {
        UUID tenantId = TenantContext.requireTenantId();
        GameInventory eq = inventoryRepo
                .findByTenantIdAndStudentIdAndItemTypeAndItemCode(tenantId, studentId, GameInventory.TYPE_EQUIPMENT, equipId)
                .orElseThrow();
        if (eq.getLevel() >= 10) throw new IllegalStateException("EQUIP_BREAKTHROUGH_REQUIRED");
        int rarity = eq.getRarityRank() != null ? eq.getRarityRank() : 1;
        int costG = GameFormulaMath.equipmentUpgradeCostG(eq.getLevel(), rarity);
        applyLedgerMutation(studentId, "G", -costG, "EQUIP_UPGRADE_" + equipId, idempotencyKey);
        eq.setLevel(eq.getLevel() + 1);
        eq.setUpdatedAt(Instant.now());
        return inventoryRepo.save(eq);
    }

    @Transactional
    public GameInventory breakthroughEquipment(UUID studentId, String equipId, String idempotencyKey) {
        UUID tenantId = TenantContext.requireTenantId();
        GameInventory eq = inventoryRepo
                .findByTenantIdAndStudentIdAndItemTypeAndItemCode(tenantId, studentId, GameInventory.TYPE_EQUIPMENT, equipId)
                .orElseThrow();
        int rarity = eq.getRarityRank() != null ? eq.getRarityRank() : 1;
        if (eq.getLevel() != 10 || rarity >= 7) {
            throw new IllegalStateException("EQUIP_BREAKTHROUGH_INVALID");
        }
        int costG = GameFormulaMath.equipmentBreakthroughCostG(rarity);
        int costJ = GameFormulaMath.equipmentBreakthroughCostJ(rarity);
        applyLedgerMutation(studentId, "G", -costG, "EQUIP_BT_G_" + equipId, idempotencyKey);
        applyLedgerMutation(studentId, "J", -costJ, "EQUIP_BT_J_" + equipId, idempotencyKey);
        eq.setRarityRank(rarity + 1);
        eq.setLevel(1);
        eq.setUpdatedAt(Instant.now());
        return inventoryRepo.save(eq);
    }

    private void ensureStarterInventory(UUID tenantId, UUID studentId) {
        List<GameInventory> toCreate = new ArrayList<>();
        if (!inventoryRepo.existsByTenantIdAndStudentIdAndItemType(tenantId, studentId, GameInventory.TYPE_HERO)) {
            for (String hid : List.of("H01", "H02", "H03")) {
                GameInventory h = new GameInventory();
                h.setId(UUID.randomUUID());
                h.setTenantId(tenantId);
                h.setStudentId(studentId);
                h.setItemType(GameInventory.TYPE_HERO);
                h.setItemCode(hid);
                toCreate.add(h);
            }
        }
        if (!inventoryRepo.existsByTenantIdAndStudentIdAndItemType(tenantId, studentId, GameInventory.TYPE_CARD)) {
            for (int i = 1; i <= 12; i++) {
                GameInventory c = new GameInventory();
                c.setId(UUID.randomUUID());
                c.setTenantId(tenantId);
                c.setStudentId(studentId);
                c.setItemType(GameInventory.TYPE_CARD);
                c.setItemCode(String.format("C%02d", i));
                toCreate.add(c);
            }
        }
        if (!toCreate.isEmpty()) {
            inventoryRepo.saveAll(toCreate);
        }
    }

    private String buildStarterDecksJson(GamePlayer player) {
        try {
            List<String> starterCards = new ArrayList<>();
            for (int i = 1; i <= 12; i++) starterCards.add(String.format("C%02d", i));
            UUID deckId = UUID.randomUUID();
            player.setActiveDeckId(deckId);
            Map<String, Object> deck = new LinkedHashMap<>();
            deck.put("deckId", deckId.toString());
            deck.put("presetIndex", 1);
            deck.put("name", "Tân thủ");
            deck.put("cardIds", starterCards);
            return objectMapper.writeValueAsString(List.of(deck));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String buildDefaultFormationJson() {
        try {
            JsonNode defaultFormation = catalog.getCompanionsCatalog().get("defaultFormation");
            return defaultFormation != null ? objectMapper.writeValueAsString(defaultFormation) : "[]";
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
