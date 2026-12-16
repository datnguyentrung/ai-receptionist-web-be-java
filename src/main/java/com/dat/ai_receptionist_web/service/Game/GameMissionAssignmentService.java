package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.domain.Game.GameContentCatalog;
import com.dat.ai_receptionist_web.domain.Game.GameMissionDay;
import com.dat.ai_receptionist_web.domain.Game.GamePlayer;
import com.dat.ai_receptionist_web.dto.Game.GameMissionDtos.*;
import com.dat.ai_receptionist_web.dto.Game.GameMissionStatFormDtos.ActiveFormDto;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.GameErrorCode;
import com.dat.ai_receptionist_web.repository.Game.GameContentCatalogRepository;
import com.dat.ai_receptionist_web.repository.Game.GameMissionDayRepository;
import com.dat.ai_receptionist_web.repository.Game.GamePlayerRepository;
import com.dat.ai_receptionist_web.service.Game.GameMissionSupport.EmbeddedEntitlement;
import com.dat.ai_receptionist_web.service.Game.GameMissionSupport.EmbeddedSlot;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

@Service
@RequiredArgsConstructor
public class GameMissionAssignmentService {

    private final GameMissionDayRepository missionDayRepo;
    private final GameContentCatalogRepository catalogRepo;
    private final GamePlayerRepository playerRepo;
    private final GameMissionSupport support;
    private final GameCharacterStatFormService statFormService;
    private final GameExperimentalFeatureFlagsService flagsService;
    private final ObjectMapper objectMapper;
    private final GameQuizBankService quizBank;
    private Clock clock = Clock.system(GameMissionSupport.VN_ZONE);

    public void setClockForTest(Clock clock) {
        this.clock = Objects.requireNonNull(clock);
    }

    @Transactional
    public GetDailyMissionsResponse getDailyMissions(UUID tenantId, UUID studentId) {
        LocalDate today = LocalDate.now(clock.withZone(GameMissionSupport.VN_ZONE));
        support.sweepExpiredAttempts(tenantId, studentId, clock.instant());

        GameMissionDay day = missionDayRepo
                .findByTenantIdAndStudentIdAndBusinessDateAndMissionGroup(
                        tenantId, studentId, today, GameMissionSupport.DAILY_MISSION_GROUP)
                .orElseGet(() -> createDailyMissionDay(tenantId, studentId, today));

        List<EmbeddedSlot> slots = support.readSlots(day);
        if (slots.isEmpty()) {
            slots = initializeSlotsAndEntitlements(tenantId, studentId, today, day);
        }

        int dailyCapSec = flagsService.getDailyDurationCapSec();
        List<DailyMissionSlotDto> slotDtos = new ArrayList<>();
        Map<String, PracticeQuotaDto> quotasBySlot = new LinkedHashMap<>();

        for (EmbeddedSlot slot : slots) {
            slotDtos.add(support.toSlotDto(day.getId(), slot));
            if ("STD_PHYSICAL".equals(slot.getSlotType()) || "ADV_PHYSICAL".equals(slot.getSlotType())) {
                quotasBySlot.put(slot.getSlotId(), support.buildPracticeQuota(day, slot, dailyCapSec));
            }
        }

        DailyMissionAssignmentDto assignmentDto = toAssignmentDto(day, slotDtos);
        ActiveFormDto activeForm = statFormService.getActiveForm(tenantId, studentId, today);
        ExperimentalFeatureFlags flags = flagsService.getFlags(tenantId);

        return new GetDailyMissionsResponse(assignmentDto, quotasBySlot, activeForm, flags);
    }

    @Transactional
    public SwapDailySlotResponse swapDailySlot(UUID tenantId, UUID studentId, SwapDailySlotRequest request) {
        if (request.dailyAssignmentId() == null || request.slotId() == null || request.slotId().isBlank()) {
            throw new ApiException(GameErrorCode.MISSION_SLOT_NOT_FOUND, "dailyAssignmentId and slotId are required.");
        }
        LocalDate today = LocalDate.now(GameMissionSupport.VN_ZONE);

        GameMissionDay day = missionDayRepo.findById(request.dailyAssignmentId())
                .filter(d -> tenantId.equals(d.getTenantId()) && studentId.equals(d.getStudentId()))
                .orElseThrow(() -> new ApiException(GameErrorCode.MISSION_SLOT_NOT_FOUND, "Daily assignment not found."));

        if (!today.equals(day.getBusinessDate())) {
            throw new ApiException(GameErrorCode.MISSION_SWAP_NOT_ALLOWED, "Cannot swap missions from a previous business date.");
        }

        if (day.isSwapUsed()) {
            JsonNode params = support.readJsonNode(day.getParamsJson());
            String lastKey = params.path("lastSwapIdempotencyKey").asText("");
            if (request.idempotencyKey() != null && !request.idempotencyKey().isBlank() && request.idempotencyKey().equals(lastKey)) {
                String swappedSlotId = params.path("swappedSlotId").asText(request.slotId());
                return buildSwapResponse(day, swappedSlotId);
            }
            throw new ApiException(GameErrorCode.MISSION_SWAP_NOT_ALLOWED, "Daily swap has already been used.");
        }

        List<EmbeddedSlot> slots = support.readSlots(day);
        EmbeddedSlot slot = support.findSlot(slots, request.slotId())
                .orElseThrow(() -> new ApiException(GameErrorCode.MISSION_SLOT_NOT_FOUND));

        if (!slot.getSlotType().startsWith("STD_")) {
            throw new ApiException(GameErrorCode.MISSION_SWAP_NOT_ALLOWED, "Only standard daily slots can be swapped.");
        }
        if (slot.getFirstCompletedAt() != null || "REWARDED".equals(slot.getState())) {
            throw new ApiException(GameErrorCode.MISSION_SWAP_NOT_ALLOWED, "Completed slots cannot be swapped.");
        }

        boolean hasConsumedOrReserved = slot.getEntitlements().stream()
                .anyMatch(e -> "CONSUMED".equals(e.getStatus()) || "RESERVED".equals(e.getStatus()));
        if (hasConsumedOrReserved) {
            throw new ApiException(GameErrorCode.MISSION_SWAP_NOT_ALLOWED, "Cannot swap a slot with consumed or reserved entitlements.");
        }

        List<String> assigned = slots.stream().map(EmbeddedSlot::getTemplateId).toList();
        List<GameContentCatalog> candidates = dedupeLatestByCode(catalogRepo.findReleasedMissionTemplatesForTenant(tenantId)).stream()
                .filter(t -> "STANDARD".equals(t.getTier()))
                .filter(t -> slot.getMissionGroup().equals(t.getGroupName()))
                .filter(t -> !assigned.contains(t.getCode()))
                .filter(t -> !"QUIZ".equals(support.readSpec(t).path("verificationKind").asText("")) || hasQuizContent(tenantId, t))
                .toList();

        if (candidates.isEmpty()) {
            throw new ApiException(GameErrorCode.MISSION_SWAP_NOT_ALLOWED, "No alternative released template in group " + slot.getMissionGroup());
        }

        int pickIdx = Math.floorMod(Objects.hash(tenantId, studentId, today, slot.getSlotId()), candidates.size());
        GameContentCatalog replacement = candidates.get(pickIdx);

        Map<String, String> unlockMap = loadDifficultyUnlocks(tenantId, studentId);
        String unlockedMax = unlockMap.getOrDefault(replacement.getCode(), "EASY");
        List<String> supported = support.readStringList(support.readSpec(replacement).path("supportedDifficulties"));
        String playable = support.clampDifficulty(unlockedMax, supported.isEmpty() ? List.of("EASY") : supported);

        slot.setTemplateId(replacement.getCode());
        slot.setTemplateVersion(replacement.getContentVersion());
        slot.setUnlockedDifficultyMax(unlockedMax);
        slot.setPlayableDifficulty(playable);
        applySafetyEligibility(slot, replacement);
        support.writeSlots(day, slots);

        day.setSwapUsed(true);
        try {
            ObjectNode params = objectMapper.createObjectNode();
            if (request.idempotencyKey() != null) {
                params.put("lastSwapIdempotencyKey", request.idempotencyKey());
            }
            params.put("swappedSlotId", slot.getSlotId());
            day.setParamsJson(objectMapper.writeValueAsString(params));
        } catch (Exception ignored) {
            // Keep existing paramsJson if serialization fails
        }
        day.setUpdatedAt(Instant.now());
        missionDayRepo.save(day);

        return buildSwapResponse(day, slot.getSlotId());
    }

    private SwapDailySlotResponse buildSwapResponse(GameMissionDay day, String swappedSlotId) {
        List<EmbeddedSlot> slots = support.readSlots(day);
        List<DailyMissionSlotDto> slotDtos = new ArrayList<>();
        DailyMissionSlotDto swappedDto = null;
        for (EmbeddedSlot s : slots) {
            DailyMissionSlotDto dto = support.toSlotDto(day.getId(), s);
            slotDtos.add(dto);
            if (swappedSlotId.equals(s.getSlotId())) {
                swappedDto = dto;
            }
        }
        if (swappedDto == null && !slotDtos.isEmpty()) {
            swappedDto = slotDtos.get(0);
        }
        return new SwapDailySlotResponse(toAssignmentDto(day, slotDtos), swappedDto);
    }

    private GameMissionDay createDailyMissionDay(UUID tenantId, UUID studentId, LocalDate today) {
        GameMissionDay d = new GameMissionDay();
        d.setId(UUID.randomUUID());
        d.setTenantId(tenantId);
        d.setStudentId(studentId);
        d.setBusinessDate(today);
        d.setMissionGroup(GameMissionSupport.DAILY_MISSION_GROUP);
        d.setTemplateId("DAILY");
        d.setParamsJson("{}");
        d.setStatus("AVAILABLE");
        d.setCatalogVersion("v7.5.2");
        d.setSwapUsed(false);
        d.setStandardCompletedCount(0);
        d.setMilestonesClaimedJson("[]");
        d.setDailyDurationUsedSec(0);
        d.setSlotsJson("[]");
        try {
            GameMissionDay saved = missionDayRepo.saveAndFlush(d);
            initializeSlotsAndEntitlements(tenantId, studentId, today, saved);
            return saved;
        } catch (DataIntegrityViolationException ex) {
            return missionDayRepo.findByTenantIdAndStudentIdAndBusinessDateAndMissionGroup(
                    tenantId, studentId, today, GameMissionSupport.DAILY_MISSION_GROUP).orElseThrow(() -> ex);
        }
    }

    private List<EmbeddedSlot> initializeSlotsAndEntitlements(
            UUID tenantId, UUID studentId, LocalDate today, GameMissionDay day) {
        List<GameContentCatalog> released = dedupeLatestByCode(catalogRepo.findReleasedMissionTemplatesForTenant(tenantId));
        Map<String, String> unlockMap = loadDifficultyUnlocks(tenantId, studentId);

        Random rng = new Random(Objects.hash(tenantId, today));

        List<GameContentCatalog> stdPhysicalPool = shuffledCopy(released.stream()
                .filter(t -> "STANDARD".equals(t.getTier()) && ("FITNESS".equals(t.getGroupName()) || "TECHNIQUE".equals(t.getGroupName())))
                .toList(), rng);

        List<GameContentCatalog> tkdKnowledgePool = shuffledCopy(released.stream()
                .filter(t -> "STANDARD".equals(t.getTier()) && "TKD_KNOWLEDGE".equals(t.getGroupName()))
                .toList(), rng);

        List<GameContentCatalog> centerKnowledgePool = shuffledCopy(released.stream()
                .filter(t -> "STANDARD".equals(t.getTier()) && "CENTER_KNOWLEDGE".equals(t.getGroupName()))
                .toList(), rng);

        List<GameContentCatalog> advPhysicalPool = shuffledCopy(released.stream()
                .filter(t -> "ADVANCED".equals(t.getTier()) && ("FITNESS".equals(t.getGroupName()) || "TECHNIQUE".equals(t.getGroupName())))
                .toList(), rng);

        List<GameContentCatalog> attendancePool = released.stream()
                .filter(t -> "ATTENDANCE".equals(t.getGroupName()))
                .toList();

        List<EmbeddedSlot> createdSlots = new ArrayList<>();

        // 3 STD_PHYSICAL
        for (int i = 0; i < 3; i++) {
            GameContentCatalog tpl = pickDistinct(stdPhysicalPool, i);
            if (tpl != null) {
                createdSlots.add(buildSlot("PHY_" + (i + 1), "STD_PHYSICAL", tpl, unlockMap));
            }
        }

        // 2 STD_KNOWLEDGE (1 TKD_KNOWLEDGE + 1 CENTER_KNOWLEDGE by default)
        GameContentCatalog knw1 = pickDistinct(tkdKnowledgePool, 0);
        if (!hasQuizContent(tenantId, knw1)) knw1 = null;
        if (knw1 != null) {
            createdSlots.add(buildSlot("KNW_1", "STD_KNOWLEDGE", knw1, unlockMap));
        }

        GameContentCatalog knw2 = pickDistinct(centerKnowledgePool, 0);
        if (!hasQuizContent(tenantId, knw2)) knw2 = null;
        if (knw2 != null) {
            createdSlots.add(buildSlot("KNW_2", "STD_KNOWLEDGE", knw2, unlockMap));
        }

        // 2 ADV_PHYSICAL
        for (int i = 0; i < 2; i++) {
            GameContentCatalog tpl = pickDistinct(advPhysicalPool, i);
            if (tpl != null) {
                createdSlots.add(buildSlot("ADV_" + (i + 1), "ADV_PHYSICAL", tpl, unlockMap));
            }
        }

        // 1 ATTENDANCE (separate)
        GameContentCatalog att = pickDistinct(attendancePool, 0);
        if (att != null) {
            createdSlots.add(buildSlot("ATT_1", "ATTENDANCE", att, unlockMap));
        }

        createdSlots.sort(Comparator.comparing(EmbeddedSlot::getSlotId));
        support.writeSlots(day, createdSlots);
        missionDayRepo.save(day);
        return createdSlots;
    }

    private EmbeddedSlot buildSlot(
            String slotId,
            String slotType,
            GameContentCatalog tpl,
            Map<String, String> unlockMap
    ) {
        String unlockedMax = unlockMap.getOrDefault(tpl.getCode(), "EASY");
        List<String> supported = support.readStringList(support.readSpec(tpl).path("supportedDifficulties"));
        String playable = support.clampDifficulty(unlockedMax, supported.isEmpty() ? List.of("EASY") : supported);

        EmbeddedSlot slot = new EmbeddedSlot();
        slot.setDailySlotId(UUID.randomUUID());
        slot.setSlotId(slotId);
        slot.setSlotType(slotType);
        slot.setTemplateId(tpl.getCode());
        slot.setTemplateVersion(tpl.getContentVersion());
        slot.setMissionGroup(tpl.getGroupName());
        slot.setUnlockedDifficultyMax(unlockedMax);
        slot.setPlayableDifficulty(playable);
        slot.setState("ASSIGNED");
        applySafetyEligibility(slot, tpl);

        int totalEnts = "STD_PHYSICAL".equals(slotType) ? 5 : 1;
        List<EmbeddedEntitlement> entitlements = new ArrayList<>(totalEnts);
        for (int idx = 0; idx < totalEnts; idx++) {
            EmbeddedEntitlement e = new EmbeddedEntitlement();
            e.setEntitlementId(UUID.randomUUID());
            e.setEntitlementIndex(idx);
            e.setSource(idx <= 2 ? "FREE" : "QUIZ");
            e.setStatus(idx <= 2 ? "AVAILABLE" : "LOCKED");
            entitlements.add(e);
        }
        slot.setEntitlements(entitlements);
        return slot;
    }

    private Map<String, String> loadDifficultyUnlocks(UUID tenantId, UUID studentId) {
        Optional<GamePlayer> playerOpt = playerRepo.findByTenantIdAndStudentId(tenantId, studentId);
        if (playerOpt.isEmpty() || playerOpt.get().getDifficultyUnlocks() == null) {
            return Map.of();
        }
        JsonNode root = support.readJsonNode(playerOpt.get().getDifficultyUnlocks());
        if (!root.isObject()) return Map.of();
        Map<String, String> out = new HashMap<>();
        Iterator<Map.Entry<String, JsonNode>> it = root.fields();
        while (it.hasNext()) {
            Map.Entry<String, JsonNode> entry = it.next();
            JsonNode val = entry.getValue();
            if (val.isTextual()) {
                out.put(entry.getKey(), val.asText());
            } else if (val.isObject() && val.hasNonNull("unlockedDifficultyMax")) {
                out.put(entry.getKey(), val.get("unlockedDifficultyMax").asText());
            }
        }
        return out;
    }

    private boolean hasQuizContent(UUID tenantId, GameContentCatalog template) {
        if (template == null) return false;
        int count = support.readSpec(template).path("difficultyProfiles").path("EASY").path("targetCount").asInt();
        return count > 0 && quizBank.getApprovedPool(tenantId, template.getGroupName(), "EASY").size() >= count;
    }

    private void applySafetyEligibility(EmbeddedSlot slot, GameContentCatalog tpl) {
        JsonNode safety = support.readSpec(tpl).path("safetyEligibility");
        if (!flagsService.isAcceptanceEnabled() && (safety.has("minAge") || safety.has("injuryExcludeTags"))) {
            slot.setEligible(false);
            slot.setIneligibleReason("SAFETY_REVIEW_REQUIRED");
        } else if (safety.path("requiresCoachApproval").asBoolean(false)) {
            slot.setEligible(false);
            slot.setIneligibleReason("COACH_APPROVAL_REQUIRED");
        } else {
            slot.setEligible(true);
            slot.setIneligibleReason(null);
        }
    }

    private List<GameContentCatalog> dedupeLatestByCode(List<GameContentCatalog> list) {
        Map<String, GameContentCatalog> map = new LinkedHashMap<>();
        for (GameContentCatalog t : list) {
            if (flagsService.allowsTemplate(t)) {
                map.putIfAbsent(t.getCode(), t);
            }
        }
        return new ArrayList<>(map.values());
    }

    private List<GameContentCatalog> shuffledCopy(List<GameContentCatalog> source, Random rng) {
        List<GameContentCatalog> copy = new ArrayList<>(source);
        Collections.shuffle(copy, rng);
        return copy;
    }

    private GameContentCatalog pickDistinct(List<GameContentCatalog> list, int idx) {
        return idx < list.size() ? list.get(idx) : null;
    }

    private DailyMissionAssignmentDto toAssignmentDto(GameMissionDay d, List<DailyMissionSlotDto> slots) {
        return new DailyMissionAssignmentDto(
                d.getVersion(),
                d.getTenantId(),
                d.getStudentId(),
                d.getBusinessDate().toString(),
                d.isSwapUsed(),
                d.getStandardCompletedCount(),
                support.readIntList(d.getMilestonesClaimedJson()),
                slots
        );
    }
}
