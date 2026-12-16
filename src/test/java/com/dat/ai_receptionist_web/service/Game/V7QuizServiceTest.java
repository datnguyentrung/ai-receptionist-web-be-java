package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.domain.Game.GameQuizAttempt;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7DailySlot;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7MissionEntitlement;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7QuizQuestion;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7QuizReviewQueue;
import com.dat.ai_receptionist_web.dto.Game.v7.V7QuizDtos.*;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.repository.Game.GameQuizAttemptRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7DailySlotRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7MissionEntitlementRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7QuizQuestionRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7QuizReviewQueueRepository;
import com.dat.ai_receptionist_web.service.Game.v7.V7DailyQuizRewardDelegate;
import com.dat.ai_receptionist_web.service.Game.v7.V7QuizBankService;
import com.dat.ai_receptionist_web.service.Game.v7.V7QuizEngineService;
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
class V7QuizServiceTest {
    private static final UUID TENANT_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID TENANT_B = UUID.fromString("99999999-9999-9999-9999-999999999999");
    private static final UUID STUDENT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID ASSIGNMENT_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

    @Mock private GameV7QuizQuestionRepository questionRepository;
    @Mock private GameV7QuizReviewQueueRepository reviewQueueRepository;
    @Mock private GameQuizAttemptRepository quizAttemptRepository;
    @Mock private GameV7DailySlotRepository dailySlotRepository;
    @Mock private GameV7MissionEntitlementRepository entitlementRepository;
    @Mock private GameCatalogService gameCatalogService;
    @Mock private ObjectProvider<V7DailyQuizRewardDelegate> dailyQuizRewardDelegateProvider;
    @Mock private V7DailyQuizRewardDelegate dailyQuizRewardDelegate;

    private ObjectMapper objectMapper;
    private V7QuizBankService quizBankService;
    private V7QuizEngineService quizEngineService;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        quizBankService = new V7QuizBankService(questionRepository, reviewQueueRepository, gameCatalogService, objectMapper, new com.dat.ai_receptionist_web.service.Game.v7.V7ExperimentalFeatureFlagsService(new com.dat.ai_receptionist_web.config.V7ExperimentalProperties()));
        quizEngineService = new V7QuizEngineService(
                quizBankService,
                quizAttemptRepository,
                questionRepository,
                reviewQueueRepository,
                dailySlotRepository,
                entitlementRepository,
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
        when(questionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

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

        // Defense-in-depth: even if repo returned a PENDING_REVIEW or cross-tenant or unresolved template question,
        // getApprovedPool filters them out.
        GameV7QuizQuestion pendingQ = makeAbcdQuestion(UUID.randomUUID(), TENANT_A, "CENTER_KNOWLEDGE", "A");
        pendingQ.setApprovalStatus("PENDING_REVIEW");

        GameV7QuizQuestion otherTenantQ = makeAbcdQuestion(UUID.randomUUID(), TENANT_B, "CENTER_KNOWLEDGE", "A");

        GameV7QuizQuestion unresolvedTemplateQ = makeAbcdQuestion(UUID.randomUUID(), TENANT_A, "CENTER_KNOWLEDGE", "A");
        unresolvedTemplateQ.setPrompt("Câu lạc bộ {{centerName}} thành lập năm nào?");

        GameV7QuizQuestion validApprovedQ = makeAbcdQuestion(UUID.randomUUID(), TENANT_A, "CENTER_KNOWLEDGE", "B");

        when(questionRepository.findApprovedPool(TENANT_A, "CENTER_KNOWLEDGE"))
                .thenReturn(List.of(pendingQ, otherTenantQ, unresolvedTemplateQ, validApprovedQ));

        List<GameV7QuizQuestion> pool = quizBankService.getApprovedPool(TENANT_A, "CENTER_KNOWLEDGE", null);
        assertEquals(1, pool.size());
        assertEquals(validApprovedQ.getId(), pool.get(0).getId());
    }

    @Test
    void unlockQuiz_blocksIfSequentialGateNotSatisfied() {
        GameV7DailySlot slot = makeSlot("PHY_1", "STD_PHYSICAL");
        when(dailySlotRepository.findByDailyAssignmentIdAndSlotId(ASSIGNMENT_ID, "PHY_1"))
                .thenReturn(Optional.of(slot));

        // Entitlement 2 is still AVAILABLE (not CONSUMED) -> cannot unlock 3
        List<GameV7MissionEntitlement> entitlements = makeEntitlements("PHY_1", "CONSUMED", "CONSUMED", "AVAILABLE", "LOCKED", "LOCKED");
        when(entitlementRepository.findByDailyAssignmentIdAndSlotIdOrderByEntitlementIndexAsc(ASSIGNMENT_ID, "PHY_1"))
                .thenReturn(entitlements);

        StartQuizSessionRequest req = new StartQuizSessionRequest(
                "UNLOCK", "COUNT", "TKD_KNOWLEDGE", ASSIGNMENT_ID, "PHY_1", 3, null);

        ApiException ex = assertThrows(ApiException.class,
                () -> quizEngineService.startSession(TENANT_A, STUDENT_ID, req));
        assertTrue(ex.responseDetail().contains("Sequential unlock gate blocked"));

        // Entitlement 3 is LOCKED -> cannot unlock 4 before 3 is CONSUMED
        List<GameV7MissionEntitlement> ent4Blocked = makeEntitlements("PHY_1", "CONSUMED", "CONSUMED", "CONSUMED", "LOCKED", "LOCKED");
        when(entitlementRepository.findByDailyAssignmentIdAndSlotIdOrderByEntitlementIndexAsc(ASSIGNMENT_ID, "PHY_1"))
                .thenReturn(ent4Blocked);

        StartQuizSessionRequest req4 = new StartQuizSessionRequest(
                "UNLOCK", "COUNT", "TKD_KNOWLEDGE", ASSIGNMENT_ID, "PHY_1", 4, null);
        assertThrows(ApiException.class, () -> quizEngineService.startSession(TENANT_A, STUDENT_ID, req4));
    }

    @Test
    void unlockQuiz_requiresExact3Of3_andAtomicallyUnlocksEntitlementWithProofId() throws Exception {
        GameV7DailySlot slot = makeSlot("PHY_1", "STD_PHYSICAL");
        when(dailySlotRepository.findByDailyAssignmentIdAndSlotId(ASSIGNMENT_ID, "PHY_1"))
                .thenReturn(Optional.of(slot));

        List<GameV7MissionEntitlement> entitlements = makeEntitlements("PHY_1", "CONSUMED", "CONSUMED", "CONSUMED", "LOCKED", "LOCKED");
        when(entitlementRepository.findByDailyAssignmentIdAndSlotIdOrderByEntitlementIndexAsc(ASSIGNMENT_ID, "PHY_1"))
                .thenReturn(entitlements);

        GameV7QuizQuestion q1 = makeAbcdQuestion(UUID.randomUUID(), null, "TKD_KNOWLEDGE", "A");
        GameV7QuizQuestion q2 = makeTrueFalseQuestion(UUID.randomUUID(), null, "TKD_KNOWLEDGE", "TRUE");
        GameV7QuizQuestion q3 = makeMatchingQuestion(UUID.randomUUID(), null, "TKD_KNOWLEDGE");

        when(questionRepository.findApprovedPool(TENANT_A, "TKD_KNOWLEDGE")).thenReturn(List.of(q1, q2, q3));
        when(quizAttemptRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        StartQuizSessionResponse startRes = quizEngineService.startSession(
                TENANT_A,
                STUDENT_ID,
                new StartQuizSessionRequest("UNLOCK", "COMBO", "TKD_KNOWLEDGE", ASSIGNMENT_ID, "PHY_1", 3, null)
        );
        assertEquals(3, startRes.session().questions().size());
        assertEquals("IN_PROGRESS", startRes.session().status());
        assertNull(startRes.session().unlockProofId());

        // Prepare submit with 3/3 correct answers
        GameQuizAttempt savedAttempt = new GameQuizAttempt();
        savedAttempt.setId(startRes.session().quizSessionId());
        savedAttempt.setTenantId(TENANT_A);
        savedAttempt.setStudentId(STUDENT_ID);
        savedAttempt.setAssignmentId(ASSIGNMENT_ID);
        savedAttempt.setPurpose("UNLOCK");
        savedAttempt.setMode("COMBO");
        savedAttempt.setGroupName("TKD_KNOWLEDGE");
        savedAttempt.setTargetSlotId("PHY_1");
        savedAttempt.setTargetEntitlementIndex(3);
        savedAttempt.setStatus("IN_PROGRESS");
        savedAttempt.setTotalQuestions(3);
        savedAttempt.setQuestionIdsJson(objectMapper.writeValueAsString(List.of(q1.getId(), q2.getId(), q3.getId())));

        when(quizAttemptRepository.findByIdAndTenantIdAndStudentId(savedAttempt.getId(), TENANT_A, STUDENT_ID))
                .thenReturn(Optional.of(savedAttempt));
        when(questionRepository.findAllById(any())).thenReturn(List.of(q1, q2, q3));
        when(entitlementRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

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
        GameV7QuizQuestion q1 = makeAbcdQuestion(UUID.randomUUID(), null, "TKD_KNOWLEDGE", "A");
        GameV7QuizQuestion q2 = makeTrueFalseQuestion(UUID.randomUUID(), null, "TKD_KNOWLEDGE", "TRUE");

        GameQuizAttempt attempt = new GameQuizAttempt();
        attempt.setId(UUID.randomUUID());
        attempt.setTenantId(TENANT_A);
        attempt.setStudentId(STUDENT_ID);
        attempt.setPurpose("PRACTICE");
        attempt.setMode("SURVIVAL");
        attempt.setGroupName("TKD_KNOWLEDGE");
        attempt.setStatus("IN_PROGRESS");
        attempt.setTotalQuestions(2);
        attempt.setQuestionIdsJson(objectMapper.writeValueAsString(List.of(q1.getId(), q2.getId())));

        when(quizAttemptRepository.findByIdAndTenantIdAndStudentId(attempt.getId(), TENANT_A, STUDENT_ID))
                .thenReturn(Optional.of(attempt));
        when(questionRepository.findAllById(any())).thenReturn(List.of(q1, q2));
        when(reviewQueueRepository.findByTenantIdAndStudentIdAndQuestionId(TENANT_A, STUDENT_ID, q1.getId()))
                .thenReturn(Optional.empty());
        when(quizAttemptRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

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

        ArgumentCaptor<GameV7QuizReviewQueue> rqCaptor = ArgumentCaptor.forClass(GameV7QuizReviewQueue.class);
        verify(reviewQueueRepository).save(rqCaptor.capture());
        assertEquals(q1.getId(), rqCaptor.getValue().getQuestionId());
        assertEquals(1, rqCaptor.getValue().getWrongCount());
        assertFalse(rqCaptor.getValue().isMastered());
    }

    @Test
    void dailyQuizPass_delegatesRewardToBeReward() throws Exception {
        GameV7QuizQuestion q1 = makeAbcdQuestion(UUID.randomUUID(), null, "TKD_KNOWLEDGE", "A");
        GameV7DailySlot slot = makeSlot("KNW_1", "STD_KNOWLEDGE");

        GameQuizAttempt attempt = new GameQuizAttempt();
        attempt.setId(UUID.randomUUID());
        attempt.setTenantId(TENANT_A);
        attempt.setStudentId(STUDENT_ID);
        attempt.setAssignmentId(ASSIGNMENT_ID);
        attempt.setTargetSlotId("KNW_1");
        attempt.setPurpose("DAILY");
        attempt.setMode("COUNT");
        attempt.setGroupName("TKD_KNOWLEDGE");
        attempt.setStatus("IN_PROGRESS");
        attempt.setTotalQuestions(1);
        attempt.setQuestionIdsJson(objectMapper.writeValueAsString(List.of(q1.getId())));

        when(quizAttemptRepository.findByIdAndTenantIdAndStudentId(attempt.getId(), TENANT_A, STUDENT_ID))
                .thenReturn(Optional.of(attempt));
        when(questionRepository.findAllById(any())).thenReturn(List.of(q1));
        when(dailyQuizRewardDelegateProvider.getIfAvailable()).thenReturn(dailyQuizRewardDelegate);
        when(dailySlotRepository.findByDailyAssignmentIdAndSlotId(ASSIGNMENT_ID, "KNW_1"))
                .thenReturn(Optional.of(slot));
        QuizRewardClaimDto expectedClaim = new QuizRewardClaimDto(
                UUID.randomUUID(), "MISSION:" + ASSIGNMENT_ID + ":KNW_1:0", "MISSION_QUIZ",
                25, 35, Map.of("INT", 2), 2, Instant.now());
        when(dailyQuizRewardDelegate.grantDailyQuizReward(eq(TENANT_A), eq(STUDENT_ID), eq(ASSIGNMENT_ID), eq("KNW_1"), any(), eq("idem-daily-1")))
                .thenReturn(expectedClaim);
        when(quizAttemptRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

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

    private GameV7DailySlot makeSlot(String slotId, String slotType) {
        GameV7DailySlot s = new GameV7DailySlot();
        s.setId(UUID.randomUUID());
        s.setTenantId(TENANT_A);
        s.setStudentId(STUDENT_ID);
        s.setDailyAssignmentId(ASSIGNMENT_ID);
        s.setBusinessDate(LocalDate.of(2026, 12, 16));
        s.setSlotId(slotId);
        s.setSlotType(slotType);
        s.setTemplateId("FIT-01");
        s.setMissionGroup("FITNESS");
        return s;
    }

    private List<GameV7MissionEntitlement> makeEntitlements(String slotId, String... statuses) {
        List<GameV7MissionEntitlement> list = new ArrayList<>();
        for (int i = 0; i < statuses.length; i++) {
            GameV7MissionEntitlement e = new GameV7MissionEntitlement();
            e.setId(UUID.randomUUID());
            e.setTenantId(TENANT_A);
            e.setStudentId(STUDENT_ID);
            e.setDailyAssignmentId(ASSIGNMENT_ID);
            e.setSlotId(slotId);
            e.setEntitlementIndex(i);
            e.setSource(i < 3 ? "FREE" : "QUIZ");
            e.setStatus(statuses[i]);
            list.add(e);
        }
        return list;
    }

    private GameV7QuizQuestion makeAbcdQuestion(UUID id, UUID tenantId, String group, String correctOption) {
        GameV7QuizQuestion q = new GameV7QuizQuestion();
        q.setId(id);
        q.setTenantId(tenantId);
        q.setGroupName(group);
        q.setQuestionType("ABCD");
        q.setDifficulty("EASY");
        q.setPrompt("Test ABCD?");
        q.setOptionsJson("[{\"id\":\"A\",\"label\":\"Opt A\"},{\"id\":\"B\",\"label\":\"Opt B\"}]");
        q.setCorrectAnswerJson("{\"optionId\":\"" + correctOption + "\"}");
        q.setExplanation("Explanation ABCD");
        q.setApprovalStatus("APPROVED");
        q.setApprovedByUserId(UUID.randomUUID());
        q.setApprovedAt(java.time.Instant.now());
        return q;
    }

    private GameV7QuizQuestion makeTrueFalseQuestion(UUID id, UUID tenantId, String group, String correctOption) {
        GameV7QuizQuestion q = new GameV7QuizQuestion();
        q.setId(id);
        q.setTenantId(tenantId);
        q.setGroupName(group);
        q.setQuestionType("TRUE_FALSE");
        q.setDifficulty("EASY");
        q.setPrompt("Test TF?");
        q.setOptionsJson("[{\"id\":\"TRUE\",\"label\":\"Đúng\"},{\"id\":\"FALSE\",\"label\":\"Sai\"}]");
        q.setCorrectAnswerJson("{\"optionId\":\"" + correctOption + "\"}");
        q.setExplanation("Explanation TF");
        q.setApprovalStatus("APPROVED");
        q.setApprovedByUserId(UUID.randomUUID());
        q.setApprovedAt(java.time.Instant.now());
        return q;
    }

    private GameV7QuizQuestion makeMatchingQuestion(UUID id, UUID tenantId, String group) {
        GameV7QuizQuestion q = new GameV7QuizQuestion();
        q.setId(id);
        q.setTenantId(tenantId);
        q.setGroupName(group);
        q.setQuestionType("MATCHING");
        q.setDifficulty("MEDIUM");
        q.setPrompt("Test Matching?");
        q.setOptionsJson("[]");
        q.setMatchingPairsJson("[{\"leftId\":\"L1\",\"leftLabel\":\"Hana\",\"rightId\":\"R1\",\"rightLabel\":\"1\"},{\"leftId\":\"L2\",\"leftLabel\":\"Dul\",\"rightId\":\"R2\",\"rightLabel\":\"2\"}]");
        q.setCorrectAnswerJson("{\"pairs\":[{\"leftId\":\"L1\",\"rightId\":\"R1\"},{\"leftId\":\"L2\",\"rightId\":\"R2\"}]}");
        q.setExplanation("Explanation Matching");
        q.setApprovalStatus("APPROVED");
        q.setApprovedByUserId(UUID.randomUUID());
        q.setApprovedAt(java.time.Instant.now());
        return q;
    }
}
