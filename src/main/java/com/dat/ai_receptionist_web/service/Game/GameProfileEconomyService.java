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
    private final GameProfileRepository profileRepo;
    private final GameWalletRepository walletRepo;
    private final GameWalletLedgerRepository ledgerRepo;
    private final GameStaminaStateRepository staminaRepo;
    private final GameParentPolicyRepository policyRepo;
    private final GameOwnedHeroRepository heroRepo;
    private final GameOwnedCardRepository cardRepo;
    private final GameOwnedEquipmentRepository equipRepo;
    private final GameDeckRepository deckRepo;
    private final GameFormationRepository formationRepo;
    private final ObjectMapper objectMapper;

    @Transactional
    public Map<String, Object> bootstrapOrGetProfile(UUID studentId, String visualId) {
        UUID tenantId = TenantContext.requireTenantId();
        GameProfile profile = profileRepo.findByTenantIdAndStudentId(tenantId, studentId).orElseGet(() -> {
            GameProfile p = new GameProfile();
            p.setId(UUID.randomUUID());
            p.setTenantId(tenantId);
            p.setStudentId(studentId);
            p.setVisualId("P02".equals(visualId) ? "P02" : "P01");
            p.setActiveCatalogVersion(catalog.getCatalogVersion());
            return profileRepo.save(p);
        });

        GameWallet wallet = walletRepo.findByTenantIdAndStudentId(tenantId, studentId).orElseGet(() -> {
            GameWallet w = new GameWallet();
            w.setId(UUID.randomUUID());
            w.setTenantId(tenantId);
            w.setStudentId(studentId);
            w.setGoldG(500);
            w.setAttendanceJ(0);
            w.setCardFragments(0);
            return walletRepo.save(w);
        });

        GameStaminaState stamina = staminaRepo.findByTenantIdAndStudentId(tenantId, studentId).orElseGet(() -> {
            GameStaminaState s = new GameStaminaState();
            s.setId(UUID.randomUUID());
            s.setTenantId(tenantId);
            s.setStudentId(studentId);
            s.setSavedStamina(STAMINA_CAP);
            s.setAnchorEpochSec(Instant.now().getEpochSecond());
            return staminaRepo.save(s);
        });
        int currentSt = recomputeLazyStamina(stamina, Instant.now().getEpochSecond());
        staminaRepo.save(stamina);

        policyRepo.findByTenantIdAndStudentId(tenantId, studentId).orElseGet(() -> {
            GameParentPolicy pol = new GameParentPolicy();
            pol.setId(UUID.randomUUID());
            pol.setTenantId(tenantId);
            pol.setStudentId(studentId);
            return policyRepo.save(pol);
        });

        if (heroRepo.findByTenantIdAndStudentId(tenantId, studentId).isEmpty()) {
            for (String hid : List.of("H01", "H02", "H03")) {
                GameOwnedHero h = new GameOwnedHero();
                h.setId(UUID.randomUUID());
                h.setTenantId(tenantId);
                h.setStudentId(studentId);
                h.setHeroId(hid);
                heroRepo.save(h);
            }
        }
        if (cardRepo.findByTenantIdAndStudentId(tenantId, studentId).isEmpty()) {
            for (int i = 1; i <= 12; i++) {
                GameOwnedCard c = new GameOwnedCard();
                c.setId(UUID.randomUUID());
                c.setTenantId(tenantId);
                c.setStudentId(studentId);
                c.setCardId(String.format("C%02d", i));
                cardRepo.save(c);
            }
        }
        if (deckRepo.findByTenantIdAndStudentId(tenantId, studentId).isEmpty()) {
            try {
                List<String> starter = new ArrayList<>();
                for (int i = 1; i <= 12; i++) starter.add(String.format("C%02d", i));
                GameDeck d = new GameDeck();
                d.setId(UUID.randomUUID());
                d.setTenantId(tenantId);
                d.setStudentId(studentId);
                d.setPresetIndex(1);
                d.setName("Tân thủ");
                d.setCardIdsJson(objectMapper.writeValueAsString(starter));
                deckRepo.save(d);
                profile.setActiveDeckId(d.getId());
                profileRepo.save(profile);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
        if (formationRepo.findByTenantIdAndStudentId(tenantId, studentId).isEmpty()) {
            try {
                GameFormation f = new GameFormation();
                f.setId(UUID.randomUUID());
                f.setTenantId(tenantId);
                f.setStudentId(studentId);
                f.setSlotsJson(objectMapper.writeValueAsString(catalog.getCompanionsCatalog().get("defaultFormation")));
                formationRepo.save(f);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("profile", profile);
        res.put("wallet", wallet);
        res.put("stamina", currentSt);
        res.put("staminaAnchorEpochSec", stamina.getAnchorEpochSec());
        return res;
    }

    public int recomputeLazyStamina(GameStaminaState st, long nowEpochSec) {
        if (st.getSavedStamina() >= STAMINA_CAP) {
            st.setSavedStamina(STAMINA_CAP);
            st.setAnchorEpochSec(nowEpochSec);
            return STAMINA_CAP;
        }
        long elapsed = Math.max(0, nowEpochSec - st.getAnchorEpochSec());
        int gained = (int) (elapsed / STAMINA_REGEN_SEC);
        if (gained > 0) {
            int next = Math.min(STAMINA_CAP, st.getSavedStamina() + gained);
            st.setSavedStamina(next);
            if (next >= STAMINA_CAP) {
                st.setAnchorEpochSec(nowEpochSec);
            } else {
                st.setAnchorEpochSec(st.getAnchorEpochSec() + (long) gained * STAMINA_REGEN_SEC);
            }
        }
        return st.getSavedStamina();
    }

    @Transactional
    public boolean debitStamina(UUID studentId, int cost) {
        if (cost <= 0) return true;
        UUID tenantId = TenantContext.requireTenantId();
        GameStaminaState st = staminaRepo.findByTenantIdAndStudentId(tenantId, studentId).orElseThrow();
        long now = Instant.now().getEpochSecond();
        int cur = recomputeLazyStamina(st, now);
        if (cur < cost) return false;
        if (cur == STAMINA_CAP) {
            st.setAnchorEpochSec(now);
        }
        st.setSavedStamina(cur - cost);
        staminaRepo.save(st);
        return true;
    }

    @Transactional
    public int creditStaminaRefund(UUID studentId, int amount) {
        if (amount <= 0) return 0;
        UUID tenantId = TenantContext.requireTenantId();
        GameStaminaState st = staminaRepo.findByTenantIdAndStudentId(tenantId, studentId).orElseThrow();
        long now = Instant.now().getEpochSecond();
        int cur = recomputeLazyStamina(st, now);
        int next = Math.min(STAMINA_CAP, cur + amount);
        st.setSavedStamina(next);
        if (next >= STAMINA_CAP) st.setAnchorEpochSec(now);
        staminaRepo.save(st);
        return next - cur;
    }

    @Transactional
    public int useStaminaPotion(UUID studentId, int potionAmount) {
        UUID tenantId = TenantContext.requireTenantId();
        GameStaminaState st = staminaRepo.findByTenantIdAndStudentId(tenantId, studentId).orElseThrow();
        LocalDate today = LocalDate.now(VN_ZONE);
        if (!today.equals(st.getDailyPotionDate())) {
            st.setDailyPotionDate(today);
            st.setDailyPotionCount(0);
        }
        if (st.getDailyPotionCount() >= 2) {
            throw new IllegalStateException("POTION_DAILY_CAP_REACHED");
        }
        long now = Instant.now().getEpochSecond();
        int cur = recomputeLazyStamina(st, now);
        if (cur + potionAmount > STAMINA_CAP) {
            throw new IllegalStateException("STAMINA_OVERFLOW_REJECTED");
        }
        st.setSavedStamina(cur + potionAmount);
        st.setDailyPotionCount(st.getDailyPotionCount() + 1);
        if (st.getSavedStamina() >= STAMINA_CAP) st.setAnchorEpochSec(now);
        staminaRepo.save(st);
        return st.getSavedStamina();
    }

    @Transactional
    public GameWallet applyLedgerMutation(UUID studentId, String currency, int delta, String reason, String refId) {
        UUID tenantId = TenantContext.requireTenantId();
        GameWallet wallet = walletRepo.findByTenantIdAndStudentId(tenantId, studentId).orElseGet(() -> {
            GameWallet w = new GameWallet();
            w.setId(UUID.randomUUID());
            w.setTenantId(tenantId);
            w.setStudentId(studentId);
            w.setGoldG(500);
            w.setAttendanceJ(0);
            w.setCardFragments(0);
            return walletRepo.save(w);
        });
        int balanceAfter = switch (currency) {
            case "G" -> wallet.getGoldG() + delta;
            case "J" -> wallet.getAttendanceJ() + delta;
            case "FRAGMENTS" -> Math.min(999, wallet.getCardFragments() + delta);
            default -> throw new IllegalArgumentException("Unknown currency: " + currency);
        };
        if (balanceAfter < 0) {
            throw new IllegalStateException("INSUFFICIENT_" + currency);
        }
        int inserted = ledgerRepo.insertIgnore(
                UUID.randomUUID(),
                tenantId,
                studentId,
                currency,
                delta,
                balanceAfter,
                reason,
                refId,
                null,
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

    @Transactional
    public GameProfile grantAccountXp(UUID studentId, int deltaXp) {
        UUID tenantId = TenantContext.requireTenantId();
        GameProfile profile = profileRepo.findByTenantIdAndStudentId(tenantId, studentId).orElseGet(() -> {
            GameProfile p = new GameProfile();
            p.setId(UUID.randomUUID());
            p.setTenantId(tenantId);
            p.setStudentId(studentId);
            p.setVisualId("P01");
            p.setActiveCatalogVersion(catalog.getCatalogVersion());
            return profileRepo.save(p);
        });
        if (deltaXp <= 0) {
            return profile;
        }
        int nextXp = profile.getAccountXp() + deltaXp;
        profile.setAccountXp(nextXp);
        profile.setAccountLevel(GameAccountProgression.levelForTotalXp(nextXp));
        profile.setUpdatedAt(Instant.now());
        return profileRepo.save(profile);
    }

    @Transactional
    public GameOwnedHero upgradeHero(UUID studentId, String heroId, String idempotencyKey) {
        UUID tenantId = TenantContext.requireTenantId();
        GameProfile profile = profileRepo.findByTenantIdAndStudentId(tenantId, studentId).orElseThrow();
        GameOwnedHero hero = heroRepo.findByTenantIdAndStudentIdAndHeroId(tenantId, studentId, heroId).orElseThrow();
        int cap = 3;
        for (JsonNode tier : catalog.getCompanionsCatalog().get("levelCapsByStage")) {
            if (profile.getHighestStageCleared() >= tier.get("minStageCleared").asInt()) {
                cap = tier.get("maxLevel").asInt();
            }
        }
        if (hero.getLevel() >= cap) throw new IllegalStateException("HERO_LEVEL_CAP_REACHED");
        int costG = GameFormulaMath.companionUpgradeCostG(hero.getLevel());
        applyLedgerMutation(studentId, "G", -costG, "HERO_UPGRADE_" + heroId, idempotencyKey);
        hero.setLevel(hero.getLevel() + 1);
        return heroRepo.save(hero);
    }

    @Transactional
    public GameOwnedEquipment upgradeEquipment(UUID studentId, String equipId, String idempotencyKey) {
        UUID tenantId = TenantContext.requireTenantId();
        GameOwnedEquipment eq = equipRepo.findByTenantIdAndStudentIdAndEquipmentId(tenantId, studentId, equipId).orElseThrow();
        if (eq.getLevel() >= 10) throw new IllegalStateException("EQUIP_BREAKTHROUGH_REQUIRED");
        int costG = GameFormulaMath.equipmentUpgradeCostG(eq.getLevel(), eq.getRarityRank());
        applyLedgerMutation(studentId, "G", -costG, "EQUIP_UPGRADE_" + equipId, idempotencyKey);
        eq.setLevel(eq.getLevel() + 1);
        return equipRepo.save(eq);
    }

    @Transactional
    public GameOwnedEquipment breakthroughEquipment(UUID studentId, String equipId, String idempotencyKey) {
        UUID tenantId = TenantContext.requireTenantId();
        GameOwnedEquipment eq = equipRepo.findByTenantIdAndStudentIdAndEquipmentId(tenantId, studentId, equipId).orElseThrow();
        if (eq.getLevel() != 10 || eq.getRarityRank() >= 7) {
            throw new IllegalStateException("EQUIP_BREAKTHROUGH_INVALID");
        }
        int costG = GameFormulaMath.equipmentBreakthroughCostG(eq.getRarityRank());
        int costJ = GameFormulaMath.equipmentBreakthroughCostJ(eq.getRarityRank());
        applyLedgerMutation(studentId, "G", -costG, "EQUIP_BT_G_" + equipId, idempotencyKey);
        applyLedgerMutation(studentId, "J", -costJ, "EQUIP_BT_J_" + equipId, idempotencyKey);
        eq.setRarityRank(eq.getRarityRank() + 1);
        eq.setLevel(1);
        return equipRepo.save(eq);
    }
}
