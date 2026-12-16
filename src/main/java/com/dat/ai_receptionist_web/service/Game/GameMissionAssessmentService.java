package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Game.GameAssessmentEvidence;
import com.dat.ai_receptionist_web.domain.Game.GameMissionDay;
import com.dat.ai_receptionist_web.domain.Game.GamePlayerStats;
import com.dat.ai_receptionist_web.repository.Game.GameAssessmentEvidenceRepository;
import com.dat.ai_receptionist_web.repository.Game.GameMissionDayRepository;
import com.dat.ai_receptionist_web.repository.Game.GamePlayerStatsRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

@Service
@RequiredArgsConstructor
public class GameMissionAssessmentService {
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final GameCatalogService catalog;
    private final GameProfileEconomyService economyService;
    private final GameMissionDayRepository missionDayRepo;
    private final GamePlayerStatsRepository statsRepo;
    private final GameAssessmentEvidenceRepository evidenceRepo;
    private final ObjectMapper objectMapper;

    @Transactional
    public List<GameMissionDay> getOrCreateDailyMissions(UUID studentId) {
        UUID tenantId = TenantContext.requireTenantId();
        LocalDate today = LocalDate.now(VN_ZONE);
        List<GameMissionDay> list = missionDayRepo.findByTenantIdAndStudentIdAndBusinessDate(tenantId, studentId, today);
        if (!list.isEmpty()) return list;

        List<GameMissionDay> created = new ArrayList<>();
        for (JsonNode g : catalog.getMissionsCatalog().get("groups")) {
            String grp = g.get("group").asText();
            GameMissionDay d = new GameMissionDay();
            d.setId(UUID.randomUUID());
            d.setTenantId(tenantId);
            d.setStudentId(studentId);
            d.setBusinessDate(today);
            d.setMissionGroup(grp);
            d.setTemplateId(grp.startsWith("MOVE_") ? "V01" : grp);
            d.setParamsJson("{}");
            d.setStatus("LOGIN".equals(grp) ? "PASS" : "AVAILABLE");
            d.setCatalogVersion(catalog.getCatalogVersion());
            created.add(missionDayRepo.save(d));
        }
        // Grant LOGIN reward idempotently
        economyService.applyLedgerMutation(studentId, "G", 20, "DAILY_LOGIN", today.toString());
        economyService.grantAccountXp(studentId, 10);
        return created;
    }

    @Transactional
    public Map<String, Object> submitQuiz(UUID studentId, String group, List<Map<String, String>> answers, String idempotencyKey) {
        UUID tenantId = TenantContext.requireTenantId();
        LocalDate today = LocalDate.now(VN_ZONE);
        GameMissionDay assign = missionDayRepo
                .findByTenantIdAndStudentIdAndBusinessDateAndMissionGroup(tenantId, studentId, today, group)
                .orElseThrow();
        if ("PASS".equals(assign.getStatus())) {
            return Map.of("status", "PASS", "alreadyPassed", true);
        }
        if (assign.getQuizAttemptsUsed() >= 3) {
            throw new IllegalStateException("QUIZ_RETRY_CAP_REACHED");
        }
        assign.setQuizAttemptsUsed(assign.getQuizAttemptsUsed() + 1);

        int correct = 0;
        List<Map<String, Object>> explanations = new ArrayList<>();
        for (Map<String, String> ans : answers) {
            String qid = ans.get("questionId");
            String chosen = ans.get("answer");
            JsonNode q = catalog.getQuestion(qid);
            boolean ok = q != null && q.get("correct").asText().equals(chosen);
            if (ok) correct++;
            explanations.add(Map.of(
                    "questionId", qid,
                    "correct", ok,
                    "correctAnswer", q != null ? q.get("correct").asText() : "",
                    "explanation", q != null ? q.get("explanation").asText() : ""
            ));
        }
        int required = switch (group) {
            case "QUIZ_ADV", "MOVE_M" -> 3;
            case "MOVE_H" -> 4;
            default -> 2;
        };
        boolean passed = correct >= required;
        if (passed) {
            assign.setStatus("PASS");
            int rewardG = switch (group) {
                case "MOVE_M", "QUIZ_ADV" -> 60;
                case "MOVE_H" -> 90;
                default -> 30;
            };
            economyService.applyLedgerMutation(studentId, "G", rewardG, "DAILY_MISSION_" + group, today + "_" + group);
            economyService.grantAccountXp(studentId, resolveMissionRewardXp(group));
        }
        assign.setUpdatedAt(Instant.now());
        missionDayRepo.save(assign);
        return Map.of("passed", passed, "correct", correct, "required", required, "explanations", explanations);
    }

    private int resolveMissionRewardXp(String group) {
        JsonNode groups = catalog.getMissionsCatalog().get("groups");
        if (groups != null && groups.isArray()) {
            for (JsonNode g : groups) {
                if (group.equals(g.path("group").asText()) && g.has("rewardXp")) {
                    return g.get("rewardXp").asInt();
                }
            }
        }
        return switch (group) {
            case "MOVE_M", "QUIZ_ADV" -> 20;
            case "MOVE_H" -> 30;
            default -> 10;
        };
    }

    @Transactional
    public Map<String, Object> recordConfirmedAssessmentB(UUID studentId, String axis, String protocolId, double rawValue, double low, double target, boolean higherIsBetter, String sessionRef, UUID coachUserId) {
        UUID tenantId = TenantContext.requireTenantId();
        double r = higherIsBetter ? rawValue : -rawValue;
        double l = higherIsBetter ? low : -low;
        double t = higherIsBetter ? target : -target;
        if (t <= l) throw new IllegalArgumentException("target must be > low");
        int score = (int) Math.max(0, Math.min(100, Math.round(100.0 * (r - l) / (t - l))));

        GameAssessmentEvidence ev = new GameAssessmentEvidence();
        ev.setId(UUID.randomUUID());
        ev.setTenantId(tenantId);
        ev.setStudentId(studentId);
        ev.setProtocolId(protocolId);
        ev.setAxis(axis);
        ev.setSourceType("B");
        ev.setRawValue(rawValue);
        ev.setNormalizedScore(score);
        ev.setSessionRef(sessionRef);
        ev.setRecordedByUserId(coachUserId);
        evidenceRepo.save(ev);

        GamePlayerStats stats = statsRepo.findByTenantIdAndStudentId(tenantId, studentId).orElseGet(() -> {
            GamePlayerStats s = new GamePlayerStats();
            s.setId(UUID.randomUUID());
            s.setTenantId(tenantId);
            s.setStudentId(studentId);
            return s;
        });

        ObjectNode axisScores = readObjectNode(stats.getAxisScores());
        ObjectNode axisEntry = axisScores.has(axis) && axisScores.get(axis).isObject()
                ? (ObjectNode) axisScores.get(axis)
                : objectMapper.createObjectNode();

        Integer prevConfirmed = axisEntry.hasNonNull("confirmedScoreB") ? axisEntry.get("confirmedScoreB").asInt() : null;
        boolean reviewRequired;
        int effectiveConfirmed;
        if (prevConfirmed != null && score < prevConfirmed - 10) {
            reviewRequired = true;
            effectiveConfirmed = prevConfirmed;
        } else {
            reviewRequired = false;
            effectiveConfirmed = score;
            axisEntry.put("confirmedScoreB", score);
        }
        axisEntry.put("axis", axis);
        axisEntry.put("reviewRequired", reviewRequired);
        Instant now = Instant.now();
        axisEntry.put("lastMeasuredAt", now.toString());
        axisScores.set(axis, axisEntry);

        try {
            stats.setAxisScores(objectMapper.writeValueAsString(axisScores));
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize axisScores", e);
        }
        stats.setUpdatedAt(now);
        statsRepo.save(stats);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("axis", axis);
        result.put("confirmedScoreB", effectiveConfirmed);
        result.put("reviewRequired", reviewRequired);
        result.put("lastMeasuredAt", now);
        return result;
    }

    public List<Map<String, Object>> getRadar(UUID studentId) {
        UUID tenantId = TenantContext.requireTenantId();
        return statsRepo.findByTenantIdAndStudentId(tenantId, studentId)
                .map(stats -> {
                    ObjectNode obj = readObjectNode(stats.getAxisScores());
                    List<Map<String, Object>> out = new ArrayList<>();
                    obj.fields().forEachRemaining(e -> {
                        Map<String, Object> item = new LinkedHashMap<>();
                        item.put("axis", e.getKey());
                        JsonNode v = e.getValue();
                        if (v.hasNonNull("confirmedScoreB")) item.put("confirmedScoreB", v.get("confirmedScoreB").asInt());
                        if (v.hasNonNull("provisionalScoreA")) item.put("provisionalScoreA", v.get("provisionalScoreA").asInt());
                        item.put("reviewRequired", v.path("reviewRequired").asBoolean(false));
                        if (v.hasNonNull("lastMeasuredAt")) item.put("lastMeasuredAt", v.get("lastMeasuredAt").asText());
                        out.add(item);
                    });
                    return out;
                })
                .orElseGet(List::of);
    }

    private ObjectNode readObjectNode(String json) {
        if (json == null || json.isBlank()) return objectMapper.createObjectNode();
        try {
            JsonNode n = objectMapper.readTree(json);
            return n instanceof ObjectNode o ? o : objectMapper.createObjectNode();
        } catch (Exception e) {
            return objectMapper.createObjectNode();
        }
    }
}
