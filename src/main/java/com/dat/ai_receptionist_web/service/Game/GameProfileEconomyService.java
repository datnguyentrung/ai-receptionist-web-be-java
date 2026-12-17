package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.domain.Game.*;
import com.dat.ai_receptionist_web.repository.Game.*;
import com.dat.ai_receptionist_web.service.Game.engine.GameFormulaMath;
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
    private final GameWalletRepository walletRepo;
    private final GameRewardLedgerRepository ledgerRepo;

    @Transactional
    public GamePlayer getOrCreatePlayer(UUID studentId, String visualId) {
        return playerRepo.findByStudentId(studentId).orElseGet(() -> {
            GamePlayer p = new GamePlayer();
            p.setId(UUID.randomUUID());
            p.setStudentId(studentId);
            p.setVisualId("P02".equals(visualId) ? "P02" : "P01");
            p.setActiveCatalogVersion(catalog.getCatalogVersion());
            return playerRepo.save(p);
        });
    }

    @Transactional
    public GameWallet getOrCreateWallet(UUID studentId) {
        return walletRepo.findByStudentId(studentId).orElseGet(() -> {
            GameWallet w = new GameWallet();
            w.setId(UUID.randomUUID());
            w.setStudentId(studentId);
            w.setGoldG(500);
            w.setAttendanceJ(0);
            w.setCardFragments(0);
            w.setSavedStamina(STAMINA_CAP);
            w.setAnchorEpochSec(Instant.now().getEpochSecond());
            return walletRepo.save(w);
        });
    }

    @Transactional(readOnly = true)
    public List<GameRewardLedger> getRecentLedger(UUID studentId, String entryType) {
        if (entryType != null && !entryType.isBlank()) {
            return ledgerRepo.findTop20ByStudentIdAndEntryTypeOrderByCreatedAtDesc(
                    studentId, entryType.trim().toUpperCase(Locale.ROOT));
        }
        return ledgerRepo.findTop20ByStudentIdOrderByCreatedAtDesc(studentId);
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
        GameWallet wallet = walletRepo.findByStudentIdForUpdate(studentId).orElseThrow();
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
        GameWallet wallet = walletRepo.findByStudentIdForUpdate(studentId).orElseThrow();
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
        GameWallet wallet = walletRepo.findByStudentIdForUpdate(studentId).orElseThrow();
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
        GameWallet wallet = getOrCreateWallet(studentId);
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
        Set<String> existingKeys = new HashSet<>(ledgerRepo.findExistingOperationKeys(studentId, keys));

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
        GamePlayer player = getOrCreatePlayer(studentId, "P01");
        if (deltaXp <= 0) {
            return player;
        }
        int nextXp = player.getAccountXp() + deltaXp;
        player.setAccountXp(nextXp);
        player.setAccountLevel(GameAccountProgression.levelForTotalXp(nextXp));
        player.setUpdatedAt(Instant.now());
        return playerRepo.save(player);
    }

}
