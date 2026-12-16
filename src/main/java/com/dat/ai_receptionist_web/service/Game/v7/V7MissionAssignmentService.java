package com.dat.ai_receptionist_web.service.Game.v7;

import com.dat.ai_receptionist_web.domain.Game.GameMissionAssignment;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7DailySlot;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7MissionEntitlement;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7MissionTemplate;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7StudentDifficultyUnlock;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionDtos.*;
import com.dat.ai_receptionist_web.dto.Game.v7.V7MissionStatFormDtos.ActiveFormDto;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.GameErrorCode;
import com.dat.ai_receptionist_web.repository.Game.GameMissionAssignmentRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7DailySlotRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7MissionEntitlementRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7MissionTemplateRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7StudentDifficultyUnlockRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class V7MissionAssignmentService {

    private final GameMissionAssignmentRepository assignmentRepo;
    private final GameV7DailySlotRepository slotRepo;
    private final GameV7MissionEntitlementRepository entitlementRepo;
    private final GameV7MissionTemplateRepository templateRepo;
    private final GameV7StudentDifficultyUnlockRepository unlockRepo;
    private final V7MissionSupport support;
    private final V7CharacterStatFormService statFormService;
    private final V7ExperimentalFeatureFlagsService flagsService;
    private final ObjectMapper objectMapper;
    private final V7QuizBankService quizBank;

    @Transactional
    public GetDailyMissionsResponse getDailyMissions(UUID tenantId, UUID studentId) {
        LocalDate today = LocalDate.now(V7MissionSupport.VN_ZONE);
        support.sweepExpiredAttempts(tenantId, studentId, Instant.now());

        GameMissionAssignment assignment = assignmentRepo
                .findByTenantIdAndStudentIdAndLocalDateAndMissionGroup(
                        tenantId, studentId, today, V7MissionSupport.V7_DAILY_MISSION_GROUP)
                .orElseGet(() -> createDailyAssignment(tenantId, studentId, today));

        List<GameV7DailySlot> slots = slotRepo.findByDailyAssignmentIdOrderBySlotIdAsc(assignment.getId());
        if (slots.isEmpty()) {
            slots = initializeSlotsAndEntitlements(tenantId, studentId, today, assignment);
        }

        List<GameV7MissionEntitlement> allEntitlements =
                entitlementRepo.findByDailyAssignmentIdOrderBySlotIdAscEntitlementIndexAsc(assignment.getId());
        Map<String, List<GameV7MissionEntitlement>> entBySlot = allEntitlements.stream()
                .collect(Collectors.groupingBy(GameV7MissionEntitlement::getSlotId, LinkedHashMap::new, Collectors.toList()));

        int dailyCapSec = flagsService.getDailyDurationCapSec();
        List<DailyMissionSlotDto> slotDtos = new ArrayList<>();
        Map<String, PracticeQuotaDto> quotasBySlot = new LinkedHashMap<>();

        for (GameV7DailySlot slot : slots) {
            List<GameV7MissionEntitlement> slotEnts = entBySlot.getOrDefault(slot.getSlotId(), List.of());
            slotDtos.add(support.toSlotDto(slot, slotEnts));
            if ("STD_PHYSICAL".equals(slot.getSlotType()) || "ADV_PHYSICAL".equals(slot.getSlotType())) {
                quotasBySlot.put(slot.getSlotId(), support.buildPracticeQuota(assignment, slot, slotEnts, dailyCapSec));
            }
        }

        DailyMissionAssignmentDto assignmentDto = toAssignmentDto(assignment, slotDtos);
        ActiveFormDto activeForm = statFormService.getActiveForm(tenantId, studentId, today);
        ExperimentalFeatureFlags flags = flagsService.getFlags(tenantId);

        return new GetDailyMissionsResponse(assignmentDto, quotasBySlot, activeForm, flags);
    }

    @Transactional
    public SwapDailySlotResponse swapDailySlot(UUID tenantId, UUID studentId, SwapDailySlotRequest request) {
        if (request.dailyAssignmentId() == null || request.slotId() == null || request.slotId().isBlank()) {
            throw new ApiException(GameErrorCode.MISSION_SLOT_NOT_FOUND, "dailyAssignmentId and slotId are required.");
        }
        LocalDate today = LocalDate.now(V7MissionSupport.VN_ZONE);

        GameMissionAssignment assignment = assignmentRepo.findById(request.dailyAssignmentId())
                .filter(a -> tenantId.equals(a.getTenantId()) && studentId.equals(a.getStudentId()))
                .orElseThrow(() -> new ApiException(GameErrorCode.MISSION_SLOT_NOT_FOUND, "Daily assignment not found."));

        LocalDate assignDate = assignment.getBusinessDate() != null ? assignment.getBusinessDate() : assignment.getLocalDate();
        if (!today.equals(assignDate)) {
            throw new ApiException(GameErrorCode.MISSION_SWAP_NOT_ALLOWED, "Cannot swap missions from a previous business date.");
        }

        if (assignment.isSwapUsed()) {
            JsonNode params = support.readJsonNode(assignment.getParamsJson());
            String lastKey = params.path("lastSwapIdempotencyKey").asText("");
            if (request.idempotencyKey() != null && !request.idempotencyKey().isBlank() && request.idempotencyKey().equals(lastKey)) {
                String swappedSlotId = params.path("swappedSlotId").asText(request.slotId());
                return buildSwapResponse(assignment, swappedSlotId);
            }
            throw new ApiException(GameErrorCode.MISSION_SWAP_NOT_ALLOWED, "Daily swap has already been used.");
        }

        GameV7DailySlot slot = slotRepo.findByDailyAssignmentIdAndSlotId(assignment.getId(), request.slotId())
                .orElseThrow(() -> new ApiException(GameErrorCode.MISSION_SLOT_NOT_FOUND));

        if (!slot.getSlotType().startsWith("STD_")) {
            throw new ApiException(GameErrorCode.MISSION_SWAP_NOT_ALLOWED, "Only standard daily slots can be swapped.");
        }
        if (slot.getFirstCompletedAt() != null || "REWARDED".equals(slot.getState())) {
            throw new ApiException(GameErrorCode.MISSION_SWAP_NOT_ALLOWED, "Completed slots cannot be swapped.");
        }

        List<GameV7MissionEntitlement> slotEntitlements =
                entitlementRepo.findByDailyAssignmentIdAndSlotIdOrderByEntitlementIndexAsc(assignment.getId(), slot.getSlotId());
        boolean hasConsumedOrReserved = slotEntitlements.stream()
                .anyMatch(e -> "CONSUMED".equals(e.getStatus()) || "RESERVED".equals(e.getStatus()));
        if (hasConsumedOrReserved) {
            throw new ApiException(GameErrorCode.MISSION_SWAP_NOT_ALLOWED, "Cannot swap a slot with consumed or reserved entitlements.");
        }

        var assigned = slotRepo.findByDailyAssignmentIdOrderBySlotIdAsc(assignment.getId()).stream()
                .map(GameV7DailySlot::getTemplateId).toList();
        List<GameV7MissionTemplate> candidates = dedupeLatestByTemplateId(templateRepo.findReleasedForTenant(tenantId)).stream()
                .filter(t -> "STANDARD".equals(t.getTier()))
                .filter(t -> slot.getMissionGroup().equals(t.getMissionGroup()))
                .filter(t -> !assigned.contains(t.getTemplateId()))
                .filter(t -> !"QUIZ".equals(t.getVerificationKind()) || hasQuizContent(tenantId, t))
                .toList();

        if (candidates.isEmpty()) {
            throw new ApiException(GameErrorCode.MISSION_SWAP_NOT_ALLOWED, "No alternative released template in group " + slot.getMissionGroup());
        }

        int pickIdx = Math.floorMod(Objects.hash(tenantId, studentId, today, slot.getSlotId()), candidates.size());
        GameV7MissionTemplate replacement = candidates.get(pickIdx);

        Map<String, String> unlockMap = unlockRepo.findByTenantIdAndStudentId(tenantId, studentId).stream()
                .collect(Collectors.toMap(
                        GameV7StudentDifficultyUnlock::getTemplateId,
                        GameV7StudentDifficultyUnlock::getUnlockedDifficultyMax,
                        (a, b) -> a));

        String unlockedMax = unlockMap.getOrDefault(replacement.getTemplateId(), "EASY");
        List<String> supported = support.readStringList(replacement.getSupportedDifficultiesJson());
        String playable = support.clampDifficulty(unlockedMax, supported.isEmpty() ? List.of("EASY") : supported);

        slot.setTemplateId(replacement.getTemplateId());
        slot.setTemplateVersion(replacement.getTemplateVersion());
        slot.setUnlockedDifficultyMax(unlockedMax);
        slot.setPlayableDifficulty(playable);
        applySafetyEligibility(slot, replacement);
        slot.setUpdatedAt(Instant.now());
        slotRepo.save(slot);

        assignment.setSwapUsed(true);
        try {
            ObjectNode params = objectMapper.createObjectNode();
            if (request.idempotencyKey() != null) {
                params.put("lastSwapIdempotencyKey", request.idempotencyKey());
            }
            params.put("swappedSlotId", slot.getSlotId());
            assignment.setParamsJson(objectMapper.writeValueAsString(params));
        } catch (Exception ignored) {
            // Keep existing paramsJson if serialization fails
        }
        assignmentRepo.save(assignment);

        return buildSwapResponse(assignment, slot.getSlotId());
    }

    private SwapDailySlotResponse buildSwapResponse(GameMissionAssignment assignment, String swappedSlotId) {
        List<GameV7DailySlot> slots = slotRepo.findByDailyAssignmentIdOrderBySlotIdAsc(assignment.getId());
        List<GameV7MissionEntitlement> allEntitlements =
                entitlementRepo.findByDailyAssignmentIdOrderBySlotIdAscEntitlementIndexAsc(assignment.getId());
        Map<String, List<GameV7MissionEntitlement>> entBySlot = allEntitlements.stream()
                .collect(Collectors.groupingBy(GameV7MissionEntitlement::getSlotId, LinkedHashMap::new, Collectors.toList()));

        List<DailyMissionSlotDto> slotDtos = new ArrayList<>();
        DailyMissionSlotDto swappedDto = null;
        for (GameV7DailySlot s : slots) {
            DailyMissionSlotDto dto = support.toSlotDto(s, entBySlot.getOrDefault(s.getSlotId(), List.of()));
            slotDtos.add(dto);
            if (swappedSlotId.equals(s.getSlotId())) {
                swappedDto = dto;
            }
        }
        if (swappedDto == null && !slotDtos.isEmpty()) {
            swappedDto = slotDtos.get(0);
        }
        return new SwapDailySlotResponse(toAssignmentDto(assignment, slotDtos), swappedDto);
    }

    private GameMissionAssignment createDailyAssignment(UUID tenantId, UUID studentId, LocalDate today) {
        GameMissionAssignment a = new GameMissionAssignment();
        a.setId(UUID.randomUUID());
        a.setTenantId(tenantId);
        a.setStudentId(studentId);
        a.setLocalDate(today);
        a.setBusinessDate(today);
        a.setMissionGroup(V7MissionSupport.V7_DAILY_MISSION_GROUP);
        a.setTemplateId("V7_DAILY");
        a.setParamsJson("{}");
        a.setStatus("AVAILABLE");
        a.setCatalogVersion("v7.5.2");
        a.setSwapUsed(false);
        a.setStandardCompletedCount(0);
        a.setMilestonesClaimedJson("[]");
        a.setDailyDurationUsedSec(0);
        try {
            GameMissionAssignment saved = assignmentRepo.saveAndFlush(a);
            initializeSlotsAndEntitlements(tenantId, studentId, today, saved);
            return saved;
        } catch (DataIntegrityViolationException ex) {
            return assignmentRepo.findByTenantIdAndStudentIdAndLocalDateAndMissionGroup(
                    tenantId, studentId, today, V7MissionSupport.V7_DAILY_MISSION_GROUP).orElseThrow(() -> ex);
        }
    }

    private List<GameV7DailySlot> initializeSlotsAndEntitlements(
            UUID tenantId, UUID studentId, LocalDate today, GameMissionAssignment assignment) {
        List<GameV7MissionTemplate> released = dedupeLatestByTemplateId(templateRepo.findReleasedForTenant(tenantId));
        Map<String, String> unlockMap = unlockRepo.findByTenantIdAndStudentId(tenantId, studentId).stream()
                .collect(Collectors.toMap(
                        GameV7StudentDifficultyUnlock::getTemplateId,
                        GameV7StudentDifficultyUnlock::getUnlockedDifficultyMax,
                        (a, b) -> a));

        Random rng = new Random(Objects.hash(tenantId, today));

        List<GameV7MissionTemplate> stdPhysicalPool = shuffledCopy(released.stream()
                .filter(t -> "STANDARD".equals(t.getTier()) && ("FITNESS".equals(t.getMissionGroup()) || "TECHNIQUE".equals(t.getMissionGroup())))
                .toList(), rng);

        List<GameV7MissionTemplate> tkdKnowledgePool = shuffledCopy(released.stream()
                .filter(t -> "STANDARD".equals(t.getTier()) && "TKD_KNOWLEDGE".equals(t.getMissionGroup()))
                .toList(), rng);

        List<GameV7MissionTemplate> centerKnowledgePool = shuffledCopy(released.stream()
                .filter(t -> "STANDARD".equals(t.getTier()) && "CENTER_KNOWLEDGE".equals(t.getMissionGroup()))
                .toList(), rng);

        List<GameV7MissionTemplate> advPhysicalPool = shuffledCopy(released.stream()
                .filter(t -> "ADVANCED".equals(t.getTier()) && ("FITNESS".equals(t.getMissionGroup()) || "TECHNIQUE".equals(t.getMissionGroup())))
                .toList(), rng);

        List<GameV7MissionTemplate> attendancePool = released.stream()
                .filter(t -> "ATTENDANCE".equals(t.getMissionGroup()))
                .toList();

        List<GameV7DailySlot> createdSlots = new ArrayList<>();
        List<GameV7MissionEntitlement> createdEntitlements = new ArrayList<>();

        // 3 STD_PHYSICAL
        for (int i = 0; i < 3; i++) {
            GameV7MissionTemplate tpl = pickDistinct(stdPhysicalPool, i);
            if (tpl != null) {
                createdSlots.add(buildSlot(tenantId, studentId, today, assignment.getId(),
                        "PHY_" + (i + 1), "STD_PHYSICAL", tpl, unlockMap, createdEntitlements));
            }
        }

        // 2 STD_KNOWLEDGE (1 TKD_KNOWLEDGE + 1 CENTER_KNOWLEDGE by default)
        GameV7MissionTemplate knw1 = pickDistinct(tkdKnowledgePool, 0);
        if (!hasQuizContent(tenantId, knw1)) knw1 = null;
        if (knw1 != null) {
            createdSlots.add(buildSlot(tenantId, studentId, today, assignment.getId(),
                    "KNW_1", "STD_KNOWLEDGE", knw1, unlockMap, createdEntitlements));
        }

        GameV7MissionTemplate knw2 = pickDistinct(centerKnowledgePool, 0);
        if (!hasQuizContent(tenantId, knw2)) knw2 = null;
        if (knw2 != null) {
            createdSlots.add(buildSlot(tenantId, studentId, today, assignment.getId(),
                    "KNW_2", "STD_KNOWLEDGE", knw2, unlockMap, createdEntitlements));
        }

        // 2 ADV_PHYSICAL
        for (int i = 0; i < 2; i++) {
            GameV7MissionTemplate tpl = pickDistinct(advPhysicalPool, i);
            if (tpl != null) {
                createdSlots.add(buildSlot(tenantId, studentId, today, assignment.getId(),
                        "ADV_" + (i + 1), "ADV_PHYSICAL", tpl, unlockMap, createdEntitlements));
            }
        }

        // 1 ATTENDANCE (separate)
        GameV7MissionTemplate att = pickDistinct(attendancePool, 0);
        if (att != null) {
            createdSlots.add(buildSlot(tenantId, studentId, today, assignment.getId(),
                    "ATT_1", "ATTENDANCE", att, unlockMap, createdEntitlements));
        }

        slotRepo.saveAll(createdSlots);
        entitlementRepo.saveAll(createdEntitlements);
        return createdSlots;
    }

    private GameV7DailySlot buildSlot(
            UUID tenantId,
            UUID studentId,
            LocalDate today,
            UUID dailyAssignmentId,
            String slotId,
            String slotType,
            GameV7MissionTemplate tpl,
            Map<String, String> unlockMap,
            List<GameV7MissionEntitlement> outEntitlements
    ) {
        String unlockedMax = unlockMap.getOrDefault(tpl.getTemplateId(), "EASY");
        List<String> supported = support.readStringList(tpl.getSupportedDifficultiesJson());
        String playable = support.clampDifficulty(unlockedMax, supported.isEmpty() ? List.of("EASY") : supported);

        GameV7DailySlot slot = new GameV7DailySlot();
        slot.setId(UUID.randomUUID());
        slot.setTenantId(tenantId);
        slot.setStudentId(studentId);
        slot.setDailyAssignmentId(dailyAssignmentId);
        slot.setBusinessDate(today);
        slot.setSlotId(slotId);
        slot.setSlotType(slotType);
        slot.setTemplateId(tpl.getTemplateId());
        slot.setTemplateVersion(tpl.getTemplateVersion());
        slot.setMissionGroup(tpl.getMissionGroup());
        slot.setUnlockedDifficultyMax(unlockedMax);
        slot.setPlayableDifficulty(playable);
        slot.setState("ASSIGNED");
        applySafetyEligibility(slot, tpl);

        int totalEnts = "STD_PHYSICAL".equals(slotType) ? 5 : 1;
        for (int idx = 0; idx < totalEnts; idx++) {
            GameV7MissionEntitlement e = new GameV7MissionEntitlement();
            e.setId(UUID.randomUUID());
            e.setTenantId(tenantId);
            e.setStudentId(studentId);
            e.setDailyAssignmentId(dailyAssignmentId);
            e.setSlotId(slotId);
            e.setEntitlementIndex(idx);
            e.setSource(idx <= 2 ? "FREE" : "QUIZ");
            e.setStatus(idx <= 2 ? "AVAILABLE" : "LOCKED");
            outEntitlements.add(e);
        }
        return slot;
    }

    private boolean hasQuizContent(UUID tenantId, GameV7MissionTemplate template) {
        if (template == null) return false;
        int count = support.readJsonNode(template.getDifficultyProfilesJson()).path("EASY").path("targetCount").asInt();
        return count > 0 && quizBank.getApprovedPool(tenantId, template.getMissionGroup(), "EASY").size() >= count;
    }

    private void applySafetyEligibility(GameV7DailySlot slot, GameV7MissionTemplate tpl) {
        JsonNode safety = support.readJsonNode(tpl.getSafetyEligibilityJson());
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

    private List<GameV7MissionTemplate> dedupeLatestByTemplateId(List<GameV7MissionTemplate> list) {
        Map<String, GameV7MissionTemplate> map = new LinkedHashMap<>();
        for (GameV7MissionTemplate t : list) {
            if (flagsService.allowsTemplate(t)) map.putIfAbsent(t.getTemplateId(), t);
        }
        return new ArrayList<>(map.values());
    }

    private List<GameV7MissionTemplate> shuffledCopy(List<GameV7MissionTemplate> source, Random rng) {
        List<GameV7MissionTemplate> copy = new ArrayList<>(source);
        Collections.shuffle(copy, rng);
        return copy;
    }

    private GameV7MissionTemplate pickDistinct(List<GameV7MissionTemplate> list, int idx) {
        return idx < list.size() ? list.get(idx) : null;
    }

    private DailyMissionAssignmentDto toAssignmentDto(GameMissionAssignment a, List<DailyMissionSlotDto> slots) {
        String dateStr = (a.getBusinessDate() != null ? a.getBusinessDate() : a.getLocalDate()).toString();
        return new DailyMissionAssignmentDto(
                a.getVersion(), a.getTenantId(),
                a.getStudentId(),
                dateStr,
                a.isSwapUsed(),
                a.getStandardCompletedCount(),
                support.readIntList(a.getMilestonesClaimedJson()),
                slots
        );
    }
}
