package com.dat.ai_receptionist_web.service.Game.v7;

import com.dat.ai_receptionist_web.domain.Game.GameCommanderAxisScore;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7CoachRestOverride;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7RewardClaim;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7StudentStatForm;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionDtos.GetCharacterStatsAndFormResponse;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionStatFormDtos.*;
import com.dat.ai_receptionist_web.repository.Game.GameCommanderAxisScoreRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7CoachRestOverrideRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7RewardClaimRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7StudentStatFormRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

@Service
@RequiredArgsConstructor
public class V7CharacterStatFormService {
    public static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private static final List<StatAxis> ALL_AXES = List.of(
            StatAxis.STR, StatAxis.END, StatAxis.SPD, StatAxis.REF, StatAxis.ACC, StatAxis.INT
    );
    private static final List<StatAxis> PHYSICAL_AXES = List.of(
            StatAxis.STR, StatAxis.END, StatAxis.SPD, StatAxis.REF, StatAxis.ACC
    );

    private final GameV7StudentStatFormRepository statFormRepository;
    private final GameV7CoachRestOverrideRepository restOverrideRepository;
    private final GameV7RewardClaimRepository rewardClaimRepository;
    private final GameCommanderAxisScoreRepository commanderAxisScoreRepository;
    private final V7StatFormProperties properties;

    /**
     * Called inside @be-reward's atomic DB transaction upon verified mission completion.
     * Physical missions grow P_i (monotonically non-decreasing, bounded by dailyStatPointsCap & 100)
     * and restore F_i for qualified axes. Knowledge missions NEVER auto-restore full physical form.
     */
    @Transactional
    public StatFormUpdateResult applyMissionStatAndFormGrowth(
            UUID tenantId,
            UUID studentId,
            Map<String, Double> statWeights,
            String difficulty,
            double qualityFactor,
            boolean isPhysical,
            double advancedMultiplier,
            LocalDate businessDate
    ) {
        LocalDate effectiveDate = businessDate != null ? businessDate : LocalDate.now(VN_ZONE);
        GameV7StudentStatForm entity = loadOrCreateForUpdate(tenantId, studentId);
        List<LocalDate> restDates = loadRestFreezeDates(tenantId, studentId, effectiveDate);
        applyLazyDecayInternal(entity, effectiveDate, restDates);

        resetDailyCapIfNewDay(entity, effectiveDate);

        double clampedQuality = clamp(Double.isFinite(qualityFactor) ? qualityFactor : 0.0, 0.0, 1.0);
        double mult = isPhysical ? Math.max(1.0, advancedMultiplier) : 1.0;

        double rawPoints = (resolveBaseStatPoints(difficulty)
                + Math.floor(resolveQualityBonusMax(difficulty) * clampedQuality)) * mult;

        double remainingDailyCap = Math.max(0.0, properties.getDailyStatPointsCap() - entity.getDailyStatPointsUsed());
        double grantBudget = Math.min(rawPoints, remainingDailyCap);

        Map<StatAxis, Double> normalizedWeights = normalizeWeights(statWeights, isPhysical);
        Map<String, Double> statDeltas = new LinkedHashMap<>();

        double formBefore = computeUnifiedForm(entity);

        if (isPhysical) {
            double totalUsed = 0.0;
            for (StatAxis axis : ALL_AXES) {
                double weight = normalizedWeights.getOrDefault(axis, 0.0);
                if (weight <= 0.0) continue;

                double currentP = getP(entity, axis);
                double share = grantBudget * weight;
                double delta = round2(Math.max(0.0, Math.min(share, 100.0 - currentP)));
                if (delta > 0.0) {
                    setP(entity, axis, clamp(currentP + delta, 0.0, 100.0));
                    statDeltas.put(axis.name(), delta);
                    totalUsed += delta;
                }

                // Physical activity qualifies this capability group and restores F_i
                setLastQualifiedDate(entity, axis, effectiveDate);
                double recovery = resolveFormRecovery(difficulty) + properties.getQualityFormBonusMax() * clampedQuality;
                double currentF = getF(entity, axis);
                setF(entity, axis, clamp(currentF + recovery, properties.getFormFloor(), 100.0));
            }
            entity.setDailyStatPointsUsed(round2(entity.getDailyStatPointsUsed() + totalUsed));
        } else {
            // Knowledge mission: only INT P_i may grow if configured; NEVER auto-restore physical form buckets
            double intWeight = normalizedWeights.getOrDefault(StatAxis.INT, 0.0);
            if (intWeight > 0.0 && grantBudget > 0.0) {
                double currentInt = getP(entity, StatAxis.INT);
                double delta = round2(Math.max(0.0, Math.min(grantBudget * intWeight, 100.0 - currentInt)));
                if (delta > 0.0) {
                    setP(entity, StatAxis.INT, clamp(currentInt + delta, 0.0, 100.0));
                    statDeltas.put(StatAxis.INT.name(), delta);
                    entity.setDailyStatPointsUsed(round2(entity.getDailyStatPointsUsed() + delta));
                }
            }
        }

        entity.setUpdatedAt(Instant.now());
        GameV7StudentStatForm saved = statFormRepository.save(entity);

        double formAfter = computeUnifiedForm(saved);
        double formDelta = round2(formAfter - formBefore);

        return new StatFormUpdateResult(
                statDeltas,
                formDelta,
                toCharacterStatGrowthDto(saved),
                toActiveFormDto(saved, restDates)
        );
    }

    /**
     * Called inside @be-reward's attendance confirmation transaction.
     */
    @Transactional
    public AttendanceFormOutcome applyAttendanceFormBoost(
            UUID tenantId,
            UUID studentId,
            LocalDate businessDate
    ) {
        LocalDate effectiveDate = businessDate != null ? businessDate : LocalDate.now(VN_ZONE);
        GameV7StudentStatForm entity = loadOrCreateForUpdate(tenantId, studentId);
        List<LocalDate> restDates = loadRestFreezeDates(tenantId, studentId, effectiveDate);
        applyLazyDecayInternal(entity, effectiveDate, restDates);

        double formBefore = computeUnifiedForm(entity);
        double boost = Math.max(0.0, properties.getAttendanceFormBoost());
        for (StatAxis axis : ALL_AXES) {
            double currentF = getF(entity, axis);
            setF(entity, axis, clamp(currentF + boost, properties.getFormFloor(), 100.0));
            setLastQualifiedDate(entity, axis, effectiveDate);
        }

        entity.setUpdatedAt(Instant.now());
        GameV7StudentStatForm saved = statFormRepository.save(entity);

        double formAfter = computeUnifiedForm(saved);
        return new AttendanceFormOutcome(round2(formAfter - formBefore), toActiveFormDto(saved, restDates));
    }

    /**
     * Idempotently applies multi-day decay up to businessDate and returns ActiveFormDto.
     */
    @Transactional
    public ActiveFormDto getActiveForm(UUID tenantId, UUID studentId, LocalDate businessDate) {
        LocalDate effectiveDate = businessDate != null ? businessDate : LocalDate.now(VN_ZONE);
        GameV7StudentStatForm entity = loadOrCreateForUpdate(tenantId, studentId);
        List<LocalDate> restDates = loadRestFreezeDates(tenantId, studentId, effectiveDate);
        boolean changed = applyLazyDecayInternal(entity, effectiveDate, restDates);
        if (changed) {
            entity.setUpdatedAt(Instant.now());
            entity = statFormRepository.save(entity);
        }
        return toActiveFormDto(entity, restDates);
    }

    /**
     * Powers GET /api/v1/game/v7/missions/profile/stats.
     */
    @Transactional
    public GetCharacterStatsAndFormResponse getCharacterStatsAndForm(UUID tenantId, UUID studentId) {
        LocalDate today = LocalDate.now(VN_ZONE);
        GameV7StudentStatForm entity = loadOrCreateForUpdate(tenantId, studentId);
        List<LocalDate> restDates = loadRestFreezeDates(tenantId, studentId, today);
        boolean changed = applyLazyDecayInternal(entity, today, restDates);
        if (changed) {
            entity.setUpdatedAt(Instant.now());
            entity = statFormRepository.save(entity);
        }
        resetDailyCapIfNewDay(entity, today);

        List<RewardClaimDto> recentClaims = rewardClaimRepository
                .findTop20ByTenantIdAndStudentIdOrderByCreatedAtDesc(tenantId, studentId)
                .stream()
                .map(this::toRewardClaimDto)
                .toList();

        return new GetCharacterStatsAndFormResponse(
                toCharacterStatGrowthDto(entity),
                toActiveFormDto(entity, restDates),
                recentClaims
        );
    }

    private GameV7StudentStatForm loadOrCreateForUpdate(UUID tenantId, UUID studentId) {
        Optional<GameV7StudentStatForm> existing = statFormRepository.findForUpdateByTenantIdAndStudentId(tenantId, studentId);
        if (existing.isPresent()) {
            return existing.get();
        }
        GameV7StudentStatForm created = buildInitialFromLegacy(tenantId, studentId);
        try {
            return statFormRepository.saveAndFlush(created);
        } catch (DataIntegrityViolationException ex) {
            return statFormRepository.findForUpdateByTenantIdAndStudentId(tenantId, studentId)
                    .orElseThrow(() -> ex);
        }
    }

    /**
     * Bridges existing 4-axis game_commander_axis_score into 6-axis GameV7StudentStatForm without data loss.
     */
    private GameV7StudentStatForm buildInitialFromLegacy(UUID tenantId, UUID studentId) {
        GameV7StudentStatForm entity = new GameV7StudentStatForm();
        entity.setId(UUID.randomUUID());
        entity.setTenantId(tenantId);
        entity.setStudentId(studentId);
        entity.setCreatedAt(Instant.now());
        entity.setUpdatedAt(Instant.now());

        List<GameCommanderAxisScore> legacyScores = commanderAxisScoreRepository.findByTenantIdAndStudentId(tenantId, studentId);
        if (legacyScores != null) {
            Double agilityFallback = null;
            boolean hasExplicitAcc = false;
            for (GameCommanderAxisScore s : legacyScores) {
                Integer val = s.getConfirmedScoreB() != null ? s.getConfirmedScoreB() : s.getProvisionalScoreA();
                if (val == null || s.getAxis() == null) continue;
                double clamped = clamp(val.doubleValue(), 0.0, 100.0);
                switch (s.getAxis().trim().toUpperCase(Locale.ROOT)) {
                    case "STRENGTH", "STR" -> entity.setPStr(clamped);
                    case "ENDURANCE", "END" -> entity.setPEnd(clamped);
                    case "SPEED", "SPD" -> entity.setPSpd(clamped);
                    case "FLEXIBILITY", "AGILITY" -> {
                        entity.setPRef(clamped);
                        agilityFallback = clamped;
                    }
                    case "REF" -> entity.setPRef(clamped);
                    case "ACC" -> {
                        entity.setPAcc(clamped);
                        hasExplicitAcc = true;
                    }
                    case "INT" -> entity.setPInt(clamped);
                    default -> {}
                }
            }
            if (!hasExplicitAcc && agilityFallback != null) {
                entity.setPAcc(agilityFallback);
            }
        }
        return entity;
    }

    private List<LocalDate> loadRestFreezeDates(UUID tenantId, UUID studentId, LocalDate upToDate) {
        if (!properties.isCoachRestOverrideEnabled()) {
            return List.of();
        }
        LocalDate fromDate = upToDate.minusDays(90);
        return restOverrideRepository
                .findByTenantIdAndStudentIdAndRestDateBetweenOrderByRestDateAsc(tenantId, studentId, fromDate, upToDate)
                .stream()
                .map(GameV7CoachRestOverride::getRestDate)
                .distinct()
                .toList();
    }

    /**
     * Idempotent per-group decay:
     * - 2 consecutive non-rest inactive days = grace period
     * - Decay starts on day 3+, accelerating (-2, -4, -6, ...), floored at properties.formFloor (50.0)
     * - Rest/sick/injury override dates do not count as inactive days and do not trigger decay
     * - P_i is NEVER reduced
     */
    boolean applyLazyDecayInternal(GameV7StudentStatForm entity, LocalDate businessDate, List<LocalDate> restDates) {
        Set<LocalDate> restSet = restDates == null || restDates.isEmpty() ? Set.of() : new HashSet<>(restDates);
        boolean changed = false;

        for (StatAxis axis : ALL_AXES) {
            LocalDate lastQualified = getLastQualifiedDate(entity, axis);
            if (lastQualified == null || !businessDate.isAfter(lastQualified)) {
                continue;
            }
            LocalDate lastDecay = getLastDecayDate(entity, axis);
            if (lastDecay != null && !businessDate.isAfter(lastDecay)) {
                continue; // Already processed up to businessDate (idempotent)
            }

            double currentF = getF(entity, axis);
            double floor = properties.getFormFloor();
            int grace = properties.getGraceDays();
            double baseStep = properties.getDecayBaseStep();

            int inactiveNonRestDays = 0;
            LocalDate cursor = lastQualified.plusDays(1);
            while (!cursor.isAfter(businessDate)) {
                if (!restSet.contains(cursor)) {
                    inactiveNonRestDays++;
                    if (lastDecay == null || cursor.isAfter(lastDecay)) {
                        if (inactiveNonRestDays > grace && currentF > floor) {
                            int decayDayIndex = inactiveNonRestDays - grace;
                            double decayAmount = baseStep * decayDayIndex;
                            currentF = Math.max(floor, currentF - decayAmount);
                        }
                    }
                }
                if (currentF <= floor) {
                    break;
                }
                cursor = cursor.plusDays(1);
            }

            double roundedF = round2(currentF);
            if (Double.compare(roundedF, getF(entity, axis)) != 0) {
                setF(entity, axis, roundedF);
                changed = true;
            }
            setLastDecayDate(entity, axis, businessDate);
            changed = true;
        }
        return changed;
    }

    private void resetDailyCapIfNewDay(GameV7StudentStatForm entity, LocalDate businessDate) {
        if (entity.getDailyStatBusinessDate() == null || !entity.getDailyStatBusinessDate().equals(businessDate)) {
            entity.setDailyStatBusinessDate(businessDate);
            entity.setDailyStatPointsUsed(0.0);
        }
    }

    private Map<StatAxis, Double> normalizeWeights(Map<String, Double> rawWeights, boolean isPhysical) {
        Map<StatAxis, Double> result = new EnumMap<>(StatAxis.class);
        double sum = 0.0;
        if (rawWeights != null) {
            for (Map.Entry<String, Double> entry : rawWeights.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null || entry.getValue() <= 0.0) continue;
                try {
                    StatAxis axis = StatAxis.valueOf(entry.getKey().trim().toUpperCase(Locale.ROOT));
                    result.put(axis, entry.getValue());
                    sum += entry.getValue();
                } catch (IllegalArgumentException ignored) {
                    // Never allow a 7th axis
                }
            }
        }
        if (sum <= 0.0) {
            if (isPhysical) {
                for (StatAxis axis : PHYSICAL_AXES) {
                    result.put(axis, 1.0 / PHYSICAL_AXES.size());
                }
            } else {
                result.put(StatAxis.INT, 1.0);
            }
            return result;
        }
        for (Map.Entry<StatAxis, Double> entry : result.entrySet()) {
            entry.setValue(entry.getValue() / sum);
        }
        return result;
    }

    private double resolveBaseStatPoints(String difficulty) {
        if (difficulty == null) return properties.getBaseStatPointsEasy();
        return switch (difficulty.trim().toUpperCase(Locale.ROOT)) {
            case "HARD" -> properties.getBaseStatPointsHard();
            case "MEDIUM" -> properties.getBaseStatPointsMedium();
            default -> properties.getBaseStatPointsEasy();
        };
    }

    private double resolveQualityBonusMax(String difficulty) {
        if (difficulty == null) return properties.getQualityBonusMaxEasy();
        return switch (difficulty.trim().toUpperCase(Locale.ROOT)) {
            case "HARD" -> properties.getQualityBonusMaxHard();
            case "MEDIUM" -> properties.getQualityBonusMaxMedium();
            default -> properties.getQualityBonusMaxEasy();
        };
    }

    private double resolveFormRecovery(String difficulty) {
        if (difficulty == null) return properties.getFormRecoveryEasy();
        return switch (difficulty.trim().toUpperCase(Locale.ROOT)) {
            case "HARD" -> properties.getFormRecoveryHard();
            case "MEDIUM" -> properties.getFormRecoveryMedium();
            default -> properties.getFormRecoveryEasy();
        };
    }

    private CharacterStatGrowthDto toCharacterStatGrowthDto(GameV7StudentStatForm e) {
        Map<String, Double> axes = new LinkedHashMap<>();
        for (StatAxis axis : ALL_AXES) {
            axes.put(axis.name(), round2(getP(e, axis)));
        }
        return new CharacterStatGrowthDto(
                e.getStudentId(),
                axes,
                round2(e.getDailyStatPointsUsed()),
                properties.getDailyStatPointsCap(),
                e.getRevision(),
                (e.getUpdatedAt() != null ? e.getUpdatedAt() : Instant.now()).toString()
        );
    }

    private ActiveFormDto toActiveFormDto(GameV7StudentStatForm e, List<LocalDate> restDates) {
        Map<String, FormBucketDto> buckets = new LinkedHashMap<>();
        Map<String, Double> multipliers = new LinkedHashMap<>();
        for (StatAxis axis : ALL_AXES) {
            double f = round2(getF(e, axis));
            double p = round2(getP(e, axis));
            LocalDate lq = getLastQualifiedDate(e, axis);
            LocalDate ld = getLastDecayDate(e, axis);
            buckets.put(axis.name(), new FormBucketDto(
                    axis.name(),
                    f,
                    lq != null ? lq.toString() : null,
                    ld != null ? ld.toString() : null
            ));
            // Bounded total combat boost <= +50% over baseline ([CHỐT])
            double effectiveFactor = properties.getFormWeightBaseline() + properties.getFormWeightActive() * (f / 100.0);
            double mult = clamp(1.0 + 0.5 * (p / 100.0) * effectiveFactor, 1.0, 1.5);
            multipliers.put(axis.name(), round4(mult));
        }

        List<String> freezeDateStrs = restDates.stream().map(LocalDate::toString).toList();
        return new ActiveFormDto(
                e.getStudentId(),
                buckets,
                computeUnifiedForm(e),
                freezeDateStrs,
                multipliers
        );
    }

    private RewardClaimDto toRewardClaimDto(GameV7RewardClaim claim) {
        return new RewardClaimDto(
                claim.getId(),
                claim.getClaimKey(),
                claim.getRewardType(),
                claim.getCoinsAmount(),
                claim.getExpAmount(),
                Map.of(),
                0.0,
                (claim.getCreatedAt() != null ? claim.getCreatedAt() : Instant.now()).toString()
        );
    }

    private double computeUnifiedForm(GameV7StudentStatForm e) {
        double sum = 0.0;
        for (StatAxis axis : ALL_AXES) {
            sum += getF(e, axis);
        }
        return round2(clamp(sum / ALL_AXES.size(), properties.getFormFloor(), 100.0));
    }

    private static double getP(GameV7StudentStatForm e, StatAxis axis) {
        return switch (axis) {
            case STR -> e.getPStr();
            case END -> e.getPEnd();
            case SPD -> e.getPSpd();
            case REF -> e.getPRef();
            case ACC -> e.getPAcc();
            case INT -> e.getPInt();
        };
    }

    private static void setP(GameV7StudentStatForm e, StatAxis axis, double v) {
        switch (axis) {
            case STR -> e.setPStr(v);
            case END -> e.setPEnd(v);
            case SPD -> e.setPSpd(v);
            case REF -> e.setPRef(v);
            case ACC -> e.setPAcc(v);
            case INT -> e.setPInt(v);
        }
    }

    private static double getF(GameV7StudentStatForm e, StatAxis axis) {
        return switch (axis) {
            case STR -> e.getFStr();
            case END -> e.getFEnd();
            case SPD -> e.getFSpd();
            case REF -> e.getFRef();
            case ACC -> e.getFAcc();
            case INT -> e.getFInt();
        };
    }

    private static void setF(GameV7StudentStatForm e, StatAxis axis, double v) {
        switch (axis) {
            case STR -> e.setFStr(v);
            case END -> e.setFEnd(v);
            case SPD -> e.setFSpd(v);
            case REF -> e.setFRef(v);
            case ACC -> e.setFAcc(v);
            case INT -> e.setFInt(v);
        }
    }

    private static LocalDate getLastQualifiedDate(GameV7StudentStatForm e, StatAxis axis) {
        return switch (axis) {
            case STR -> e.getLastQualifiedStr();
            case END -> e.getLastQualifiedEnd();
            case SPD -> e.getLastQualifiedSpd();
            case REF -> e.getLastQualifiedRef();
            case ACC -> e.getLastQualifiedAcc();
            case INT -> e.getLastQualifiedInt();
        };
    }

    private static void setLastQualifiedDate(GameV7StudentStatForm e, StatAxis axis, LocalDate d) {
        switch (axis) {
            case STR -> e.setLastQualifiedStr(d);
            case END -> e.setLastQualifiedEnd(d);
            case SPD -> e.setLastQualifiedSpd(d);
            case REF -> e.setLastQualifiedRef(d);
            case ACC -> e.setLastQualifiedAcc(d);
            case INT -> e.setLastQualifiedInt(d);
        }
    }

    private static LocalDate getLastDecayDate(GameV7StudentStatForm e, StatAxis axis) {
        return switch (axis) {
            case STR -> e.getLastDecayStr();
            case END -> e.getLastDecayEnd();
            case SPD -> e.getLastDecaySpd();
            case REF -> e.getLastDecayRef();
            case ACC -> e.getLastDecayAcc();
            case INT -> e.getLastDecayInt();
        };
    }

    private static void setLastDecayDate(GameV7StudentStatForm e, StatAxis axis, LocalDate d) {
        switch (axis) {
            case STR -> e.setLastDecayStr(d);
            case END -> e.setLastDecayEnd(d);
            case SPD -> e.setLastDecaySpd(d);
            case REF -> e.setLastDecayRef(d);
            case ACC -> e.setLastDecayAcc(d);
            case INT -> e.setLastDecayInt(d);
        }
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }
}
