package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Game.*;
import com.dat.ai_receptionist_web.repository.Game.*;
import com.fasterxml.jackson.databind.JsonNode;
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
    private final GameMissionAssignmentRepository assignmentRepo;
    private final GameCommanderAxisScoreRepository axisRepo;
    private final GameAssessmentEvidenceRepository evidenceRepo;

    @Transactional
    public List<GameMissionAssignment> getOrCreateDailyMissions(UUID studentId) {
        UUID tenantId = TenantContext.requireTenantId();
        LocalDate today = LocalDate.now(VN_ZONE);
        List<GameMissionAssignment> list = assignmentRepo.findByTenantIdAndStudentIdAndLocalDate(tenantId, studentId, today);
        if (!list.isEmpty()) return list;

        List<GameMissionAssignment> created = new ArrayList<>();
        for (JsonNode g : catalog.getMissionsCatalog().get("groups")) {
            String grp = g.get("group").asText();
            GameMissionAssignment a = new GameMissionAssignment();
            a.setId(UUID.randomUUID());
            a.setTenantId(tenantId);
            a.setStudentId(studentId);
            a.setLocalDate(today);
            a.setMissionGroup(grp);
            a.setTemplateId(grp.startsWith("MOVE_") ? "V01" : grp);
            a.setParamsJson("{}");
            a.setStatus("LOGIN".equals(grp) ? "PASS" : "AVAILABLE");
            a.setCatalogVersion(catalog.getCatalogVersion());
            created.add(assignmentRepo.save(a));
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
        GameMissionAssignment assign = assignmentRepo.findByTenantIdAndStudentIdAndLocalDateAndMissionGroup(tenantId, studentId, today, group)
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
        assignmentRepo.save(assign);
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
    public GameCommanderAxisScore recordConfirmedAssessmentB(UUID studentId, String axis, String protocolId, double rawValue, double low, double target, boolean higherIsBetter, String sessionRef, UUID coachUserId) {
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

        GameCommanderAxisScore axisScore = axisRepo.findByTenantIdAndStudentIdAndAxis(tenantId, studentId, axis).orElseGet(() -> {
            GameCommanderAxisScore s = new GameCommanderAxisScore();
            s.setId(UUID.randomUUID());
            s.setTenantId(tenantId);
            s.setStudentId(studentId);
            s.setAxis(axis);
            return s;
        });
        if (axisScore.getConfirmedScoreB() != null && score < axisScore.getConfirmedScoreB() - 10) {
            axisScore.setReviewRequired(true);
        } else {
            axisScore.setConfirmedScoreB(score);
            axisScore.setReviewRequired(false);
        }
        axisScore.setLastMeasuredAt(Instant.now());
        return axisRepo.save(axisScore);
    }

    public List<GameCommanderAxisScore> getRadar(UUID studentId) {
        return axisRepo.findByTenantIdAndStudentId(TenantContext.requireTenantId(), studentId);
    }
}
