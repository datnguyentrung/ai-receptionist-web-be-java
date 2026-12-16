package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.config.GameExperimentalProperties;
import com.dat.ai_receptionist_web.domain.Game.GameActivityRecord;
import com.dat.ai_receptionist_web.domain.Game.GameContentCatalog;
import com.dat.ai_receptionist_web.domain.Game.GameMissionDay;
import com.dat.ai_receptionist_web.domain.Game.GameQuizReviewQueue;
import com.dat.ai_receptionist_web.dto.Game.GameQuizDtos.*;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.repository.Game.GameActivityRecordRepository;
import com.dat.ai_receptionist_web.repository.Game.GameContentCatalogRepository;
import com.dat.ai_receptionist_web.repository.Game.GameMissionDayRepository;
import com.dat.ai_receptionist_web.repository.Game.GameQuizReviewQueueRepository;
import com.dat.ai_receptionist_web.service.Game.GameMissionSupport.EmbeddedEntitlement;
import com.dat.ai_receptionist_web.service.Game.GameMissionSupport.EmbeddedSlot;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GameQuizServiceTest {
    private static final UUID TENANT_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID TENANT_B = UUID.fromString("99999999-9999-9999-9999-999999999999");
    private static final UUID STUDENT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID ASSIGNMENT_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

    @Mock private GameContentCatalogRepository catalogRepository;
    @Mock private GameQuizReviewQueueRepository reviewQueueRepository;
    @Mock private GameActivityRecordRepository activityRepository;
    @Mock private GameMissionDayRepository missionDayRepository;
    @Mock private GameCatalogService gameCatalogService;
    @Mock private ObjectProvider<GameDailyQuizRewardDelegate> dailyQuizRewardDelegateProvider;
    @Mock private GameDailyQuizRewardDelegate dailyQuizRewardDelegate;

    private ObjectMapper objectMapper;
    private GameMissionSupport support;
    private GameQuizBankService quizBankService;
    private GameQuizEngineService quizEngineService;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        support = new GameMissionSupport(objectMapper, missionDayRepository, activityRepository, catalogRepository);
        quizBankService = new GameQuizBankService(
                catalogRepository,
                reviewQueueRepository,
                gameCatalogService,
                objectMapper,
                new GameExperimentalFeatureFlagsService(new GameExperimentalProperties())
        );
        quizEngineService = new GameQuizEngineService(
                quizBankService,
                activityRepository,
                catalogRepository,
                reviewQueueRepository,
                missionDayRepository,
                support,
                dailyQuizRewardDelegateProvider,
                objectMapper
        );
    }

    @Test
    void auditV6QuestionsCatalog_neverAutoApprovesPendingReview() throws Exception {
        JsonNode q1 = objectMapper.readTree("{\"id\":\"Q1\",\"category\":\"Chung\",\"reviewStatus\":\"PENDING_REVIEW\"}");
        JsonNode q2 = objectMapper.readTree("{\"id\":\"Q2\",\"category\":\"NC\",\"reviewStatus\":\"PENDING_REVIEW\"}");
        when(gameCatalogService.getAllQuestions()).thenReturn(List.of(q1, q2));

        V6QuestionsAuditDto audit = quizBankService.auditV6QuestionsCatalog();
        assertEquals(2, audit.totalQuestions());
        assertEquals(2, audit.pendingReviewCount());
        assertEquals(0, audit.approvedCount());
        assertEquals(0, audit.autoApprovedCount());
    }

    @Test
    void createQuestion_startsPendingReview_andCenterKnowledgeIsolatesTenant() {
        when(catalogRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        CreateQuizQuestionRequest req = new CreateQuizQuestionRequest(
                "CENTER_KNOWLEDGE",
                "TRUE_FALSE",
                "EASY",
                "ETIQUETTE",
                "Cần chào HLV khi bước vào thảm tập?",
                List.of(new QuizOptionItem("TRUE", "Đúng"), new QuizOptionItem("FALSE", "Sai")),
                null,
                "TRUE",
                null,
                "Luôn chào khi vào và rời Dojang.",
                null
        );
        QuizQuestionAdminDto created = quizBankService.createQuestion(TENANT_A, req);
        assertEquals("PENDING_REVIEW", created.approvalStatus());
        assertEquals(TENANT_A, created.tenantId());

        GameContentCatalog pendingQ = makeAbcdQuestion(UUID.randomUUID(), TENANT_A, "CENTER_KNOWLEDGE", "A");
        pendingQ.setStatus("PENDING_REVIEW");

        GameContentCatalog otherTenantQ = makeAbcdQuestion(UUID.randomUUID(), TENANT_B, "CENTER_KNOWLEDGE", "A");

        GameContentCatalog unresolvedTemplateQ = makeAbcdQuestion(UUID.randomUUID(), TENANT_A, "CENTER_KNOWLEDGE", "A");
        unresolvedTemplateQ.setBody("Câu lạc bộ {{centerName}} thành lập năm nào?");

        GameContentCatalog validApprovedQ = makeAbcdQuestion(UUID.randomUUID(), TENANT_A, "CENTER_KNOWLEDGE", "B");

        when(catalogRepository.findApprovedQuizPool(TENANT_A, "CENTER_KNOWLEDGE"))
                .thenReturn(List.of(pendingQ, otherTenantQ, unresolvedTemplateQ, validApprovedQ));

        List<GameContentCatalog> pool = quizBankService.getApprovedPool(TENANT_A, "CENTER_KNOWLEDGE", null);
        assertEquals(1, pool.size());
        assertEquals(validApprovedQ.getId(), pool.get(0).getId());
    }

    @Test
    void unlockQuiz_blocksIfSequentialGateNotSatisfied() {
        GameMissionDay day = makeDayWithSlot("PHY_1", "STD_PHYSICAL",
                "CONSUMED", "CONSUMED", "AVAILABLE", "LOCKED", "LOCKED");
        when(missionDayRepository.findById(ASSIGNMENT_ID)).thenReturn(Optional.of(day));

        StartQuizSessionRequest req = new StartQuizSessionRequest(
                "UNLOCK", "COUNT", "TKD_KNOWLEDGE", ASSIGNMENT_ID, "PHY_1", 3, null);

        ApiException ex = assertThrows(ApiException.class,
                () -> quizEngineService.startSession(TENANT_A, STUDENT_ID, req));
        assertTrue(ex.responseDetail().contains("Sequential unlock gate blocked"));

        GameMissionDay day4Blocked = makeDayWithSlot("PHY_1", "STD_PHYSICAL",
                "CONSUMED", "CONSUMED", "CONSUMED", "LOCKED", "LOCKED");
        when(missionDayRepository.findById(ASSIGNMENT_ID)).thenReturn(Optional.of(day4Blocked));

        StartQuizSessionRequest req4 = new StartQuizSessionRequest(
                "UNLOCK", "COUNT", "TKD_KNOWLEDGE", ASSIGNMENT_ID, "PHY_1", 4, null);
        assertThrows(ApiException.class, () -> quizEngineService.startSession(TENANT_A, STUDENT_ID, req4));
    }

    @Test
    void unlockQuiz_requiresExact3Of3_andAtomicallyUnlocksEntitlementWithProofId() throws Exception {
        GameMissionDay day = makeDayWithSlot("PHY_1", "STD_PHYSICAL",
                "CONSUMED", "CONSUMED", "CONSUMED", "LOCKED", "LOCKED");
        when(missionDayRepository.findById(ASSIGNMENT_ID)).thenReturn(Optional.of(day));

        GameContentCatalog q1 = makeAbcdQuestion(UUID.randomUUID(), null, "TKD_KNOWLEDGE", "A");
        GameContentCatalog q2 = makeTrueFalseQuestion(UUID.randomUUID(), null, "TKD_KNOWLEDGE", "TRUE");
        GameContentCatalog q3 = makeMatchingQuestion(UUID.randomUUID(), null, "TKD_KNOWLEDGE");

        when(catalogRepository.findApprovedQuizPool(TENANT_A, "TKD_KNOWLEDGE")).thenReturn(List.of(q1, q2, q3));
        when(activityRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(missionDayRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        StartQuizSessionResponse startRes = quizEngineService.startSession(
                TENANT_A,
                STUDENT_ID,
                new StartQuizSessionRequest("UNLOCK", "COMBO", "TKD_KNOWLEDGE", ASSIGNMENT_ID, "PHY_1", 3, null)
        );
        assertEquals(3, startRes.session().questions().size());
        assertEquals("IN_PROGRESS", startRes.session().status());
        assertNull(startRes.session().unlockProofId());

        GameActivityRecord savedAttempt = new GameActivityRecord();
        savedAttempt.setId(startRes.session().quizSessionId());
        savedAttempt.setTenantId(TENANT_A);
        savedAttempt.setStudentId(STUDENT_ID);
        savedAttempt.setMissionDayId(ASSIGNMENT_ID);
        savedAttempt.setActivityType(GameActivityRecord.TYPE_QUIZ);
        savedAttempt.setSlotId("PHY_1");
        savedAttempt.setEntitlementIndex(3);
        savedAttempt.setStatus("IN_PROGRESS");
        savedAttempt.setPayloadJson("{\"purpose\":\"UNLOCK\",\"mode\":\"COMBO\",\"groupName\":\"TKD_KNOWLEDGE\",\"questionVersion\":1,\"totalQuestions\":3,\"questionIds\":"
                + objectMapper.writeValueAsString(List.of(q1.getId(), q2.getId(), q3.getId())) + "}");

        when(activityRepository.findByIdAndTenantIdAndStudentIdAndActivityType(
                savedAttempt.getId(), TENANT_A, STUDENT_ID, GameActivityRecord.TYPE_QUIZ))
                .thenReturn(Optional.of(savedAttempt));
        when(catalogRepository.findAllById(any())).thenReturn(List.of(q1, q2, q3));

        SubmitQuizSessionRequest submitReq = new SubmitQuizSessionRequest(
                List.of(
                        new QuizAnswerSubmission(q1.getId(), "A", null),
                        new QuizAnswerSubmission(q2.getId(), "TRUE", null),
                        new QuizAnswerSubmission(q3.getId(), null, List.of(
                                new MatchingSelection("L1", "R1"),
                                new MatchingSelection("L2", "R2")
                        ))
                ),
                12000,
                "idem-unlock-3"
        );

        SubmitQuizSessionResponse submitRes = quizEngineService.submitSession(TENANT_A, STUDENT_ID, savedAttempt.getId(), submitReq);
        assertEquals("PASSED", submitRes.session().status());
        assertEquals(3, submitRes.session().score());
        assertNotNull(submitRes.session().unlockProofId());
        assertNotNull(submitRes.unlockedEntitlement());
        assertEquals("AVAILABLE", submitRes.unlockedEntitlement().status());
        assertEquals(3, submitRes.unlockedEntitlement().entitlementIndex());
        assertEquals(submitRes.session().unlockProofId(), submitRes.unlockedEntitlement().unlockProofId());
        assertNull(submitRes.rewardClaim());
    }

    @Test
    void submitWrongAnswer_enqueuesIntoReviewQueue_andPracticeGrantsZeroReward() throws Exception {
        GameContentCatalog q1 = makeAbcdQuestion(UUID.randomUUID(), null, "TKD_KNOWLEDGE", "A");
        GameContentCatalog q2 = makeTrueFalseQuestion(UUID.randomUUID(), null, "TKD_KNOWLEDGE", "TRUE");

        GameActivityRecord attempt = new GameActivityRecord();
        attempt.setId(UUID.randomUUID());
        attempt.setTenantId(TENANT_A);
        attempt.setStudentId(STUDENT_ID);
        attempt.setActivityType(GameActivityRecord.TYPE_QUIZ);
        attempt.setStatus("IN_PROGRESS");
        attempt.setPayloadJson("{\"purpose\":\"PRACTICE\",\"mode\":\"SURVIVAL\",\"groupName\":\"TKD_KNOWLEDGE\",\"questionVersion\":1,\"totalQuestions\":2,\"questionIds\":"
                + objectMapper.writeValueAsString(List.of(q1.getId(), q2.getId())) + "}");

        when(activityRepository.findByIdAndTenantIdAndStudentIdAndActivityType(
                attempt.getId(), TENANT_A, STUDENT_ID, GameActivityRecord.TYPE_QUIZ))
                .thenReturn(Optional.of(attempt));
        when(catalogRepository.findAllById(any())).thenReturn(List.of(q1, q2));
        when(reviewQueueRepository.findByTenantIdAndStudentIdAndQuestionId(TENANT_A, STUDENT_ID, q1.getId()))
                .thenReturn(Optional.empty());
        when(activityRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        SubmitQuizSessionResponse res = quizEngineService.submitSession(
                TENANT_A,
                STUDENT_ID,
                attempt.getId(),
                new SubmitQuizSessionRequest(
                        List.of(
                                new QuizAnswerSubmission(q1.getId(), "B", null), // wrong
                                new QuizAnswerSubmission(q2.getId(), "TRUE", null) // right
                        ),
                        8000,
                        "idem-practice-1"
                )
        );

        assertEquals("FAILED", res.session().status());
        assertEquals(1, res.session().score());
        assertNull(res.rewardClaim());
        assertNull(res.unlockedEntitlement());
        verifyNoInteractions(dailyQuizRewardDelegateProvider);

        ArgumentCaptor<GameQuizReviewQueue> rqCaptor = ArgumentCaptor.forClass(GameQuizReviewQueue.class);
        verify(reviewQueueRepository).save(rqCaptor.capture());
        assertEquals(q1.getId(), rqCaptor.getValue().getQuestionId());
        assertEquals(1, rqCaptor.getValue().getWrongCount());
        assertFalse(rqCaptor.getValue().isMastered());
    }

    @Test
    void dailyQuizPass_delegatesRewardToBeReward() throws Exception {
        GameContentCatalog q1 = makeAbcdQuestion(UUID.randomUUID(), null, "TKD_KNOWLEDGE", "A");
        GameMissionDay day = makeDayWithSlot("KNW_1", "STD_KNOWLEDGE", "AVAILABLE");

        GameActivityRecord attempt = new GameActivityRecord();
        attempt.setId(UUID.randomUUID());
        attempt.setTenantId(TENANT_A);
        attempt.setStudentId(STUDENT_ID);
        attempt.setMissionDayId(ASSIGNMENT_ID);
        attempt.setActivityType(GameActivityRecord.TYPE_QUIZ);
        attempt.setSlotId("KNW_1");
        attempt.setStatus("IN_PROGRESS");
        attempt.setPayloadJson("{\"purpose\":\"DAILY\",\"mode\":\"COUNT\",\"groupName\":\"TKD_KNOWLEDGE\",\"questionVersion\":1,\"totalQuestions\":1,\"questionIds\":"
                + objectMapper.writeValueAsString(List.of(q1.getId())) + "}");

        when(activityRepository.findByIdAndTenantIdAndStudentIdAndActivityType(
                attempt.getId(), TENANT_A, STUDENT_ID, GameActivityRecord.TYPE_QUIZ))
                .thenReturn(Optional.of(attempt));
        when(catalogRepository.findAllById(any())).thenReturn(List.of(q1));
        when(dailyQuizRewardDelegateProvider.getIfAvailable()).thenReturn(dailyQuizRewardDelegate);
        when(missionDayRepository.findById(ASSIGNMENT_ID)).thenReturn(Optional.of(day));
        QuizRewardClaimDto expectedClaim = new QuizRewardClaimDto(
                UUID.randomUUID(), "MISSION:" + ASSIGNMENT_ID + ":KNW_1:0", "MISSION_QUIZ",
                25, 35, Map.of("INT", 2), 2, Instant.now());
        when(dailyQuizRewardDelegate.grantDailyQuizReward(eq(TENANT_A), eq(STUDENT_ID), eq(ASSIGNMENT_ID), eq("KNW_1"), any(), eq("idem-daily-1")))
                .thenReturn(expectedClaim);
        when(activityRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        SubmitQuizSessionResponse res = quizEngineService.submitSession(
                TENANT_A,
                STUDENT_ID,
                attempt.getId(),
                new SubmitQuizSessionRequest(
                        List.of(new QuizAnswerSubmission(q1.getId(), "A", null)),
                        5000,
                        "idem-daily-1"
                )
        );

        assertEquals("PASSED", res.session().status());
        assertNotNull(res.rewardClaim());
        assertEquals(25, res.rewardClaim().coinsDelta());
    }

    private GameMissionDay makeDayWithSlot(String slotId, String slotType, String... entStatuses) {
        GameMissionDay day = new GameMissionDay();
        day.setId(ASSIGNMENT_ID);
        day.setTenantId(TENANT_A);
        day.setStudentId(STUDENT_ID);
        day.setBusinessDate(LocalDate.of(2026, 12, 16));

        EmbeddedSlot s = new EmbeddedSlot();
        s.setDailySlotId(UUID.randomUUID());
        s.setSlotId(slotId);
        s.setSlotType(slotType);
        s.setTemplateId("FIT-01");
        s.setMissionGroup("FITNESS");
        List<EmbeddedEntitlement> ents = new ArrayList<>();
        for (int i = 0; i < entStatuses.length; i++) {
            EmbeddedEntitlement e = new EmbeddedEntitlement();
            e.setEntitlementId(UUID.randomUUID());
            e.setEntitlementIndex(i);
            e.setSource(i < 3 ? "FREE" : "QUIZ");
            e.setStatus(entStatuses[i]);
            ents.add(e);
        }
        s.setEntitlements(ents);
        support.writeSlots(day, List.of(s));
        return day;
    }

    private GameContentCatalog makeAbcdQuestion(UUID id, UUID tenantId, String group, String correctOption) {
        GameContentCatalog q = new GameContentCatalog();
        q.setId(id);
        q.setTenantId(tenantId);
        q.setContentType(GameContentCatalog.TYPE_QUIZ_QUESTION);
        q.setGroupName(group);
        q.setDifficulty("EASY");
        q.setBody("Test ABCD?");
        q.setStatus("APPROVED");
        q.setApprovedByUserId(UUID.randomUUID());
        q.setApprovedAt(Instant.now());
        q.setSpecJson("{\"questionType\":\"ABCD\",\"options\":[{\"id\":\"A\",\"label\":\"Opt A\"},{\"id\":\"B\",\"label\":\"Opt B\"}],"
                + "\"correctAnswer\":{\"optionId\":\"" + correctOption + "\"},\"explanation\":\"Explanation ABCD\"}");
        return q;
    }

    private GameContentCatalog makeTrueFalseQuestion(UUID id, UUID tenantId, String group, String correctOption) {
        GameContentCatalog q = new GameContentCatalog();
        q.setId(id);
        q.setTenantId(tenantId);
        q.setContentType(GameContentCatalog.TYPE_QUIZ_QUESTION);
        q.setGroupName(group);
        q.setDifficulty("EASY");
        q.setBody("Test TF?");
        q.setStatus("APPROVED");
        q.setApprovedByUserId(UUID.randomUUID());
        q.setApprovedAt(Instant.now());
        q.setSpecJson("{\"questionType\":\"TRUE_FALSE\",\"options\":[{\"id\":\"TRUE\",\"label\":\"Đúng\"},{\"id\":\"FALSE\",\"label\":\"Sai\"}],"
                + "\"correctAnswer\":{\"optionId\":\"" + correctOption + "\"},\"explanation\":\"Explanation TF\"}");
        return q;
    }

    private GameContentCatalog makeMatchingQuestion(UUID id, UUID tenantId, String group) {
        GameContentCatalog q = new GameContentCatalog();
        q.setId(id);
        q.setTenantId(tenantId);
        q.setContentType(GameContentCatalog.TYPE_QUIZ_QUESTION);
        q.setGroupName(group);
        q.setDifficulty("MEDIUM");
        q.setBody("Test Matching?");
        q.setStatus("APPROVED");
        q.setApprovedByUserId(UUID.randomUUID());
        q.setApprovedAt(Instant.now());
        q.setSpecJson("{\"questionType\":\"MATCHING\",\"options\":[],"
                + "\"matchingPairs\":[{\"leftId\":\"L1\",\"leftLabel\":\"Hana\",\"rightId\":\"R1\",\"rightLabel\":\"1\"},{\"leftId\":\"L2\",\"leftLabel\":\"Dul\",\"rightId\":\"R2\",\"rightLabel\":\"2\"}],"
                + "\"correctAnswer\":{\"pairs\":[{\"leftId\":\"L1\",\"rightId\":\"R1\"},{\"leftId\":\"L2\",\"rightId\":\"R2\"}]},\"explanation\":\"Explanation Matching\"}");
        return q;
    }
}
