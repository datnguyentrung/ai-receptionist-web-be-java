package com.dat.ai_receptionist_web.controller.Game;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.dto.Game.v7.V7QuizDtos.*;
import com.dat.ai_receptionist_web.service.Game.v7.V7QuizBankService;
import com.dat.ai_receptionist_web.service.Game.v7.V7QuizEngineService;
import com.dat.ai_receptionist_web.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/game/v7/quiz")
@RequiredArgsConstructor
public class V7QuizController {
    private final V7QuizEngineService quizEngineService;
    private final V7QuizBankService quizBankService;

    private UUID currentUserId() {
        return SecurityUtil.getCurrentUserId().orElseThrow();
    }

    private UUID currentTenantId() {
        return TenantContext.requireTenantId();
    }

    @PostMapping("/sessions/start")
    public StartQuizSessionResponse startSession(@RequestBody StartQuizSessionRequest request) {
        return quizEngineService.startSession(currentTenantId(), currentUserId(), request);
    }

    @PostMapping("/sessions/{id}/submit")
    public SubmitQuizSessionResponse submitSession(
            @PathVariable UUID id,
            @RequestBody SubmitQuizSessionRequest request
    ) {
        return quizEngineService.submitSession(currentTenantId(), currentUserId(), id, request);
    }

    @GetMapping("/review-queue")
    public List<StudentReviewQueueItemDto> getStudentReviewQueue() {
        return quizBankService.listStudentWrongReviewQueue(currentTenantId(), currentUserId());
    }

    @GetMapping("/questions/audit-v6")
    public V6QuestionsAuditDto auditV6Questions() {
        return quizBankService.auditV6QuestionsCatalog();
    }

    @GetMapping("/questions/review-queue")
    @PreAuthorize("hasAnyRole('ADMIN', 'COACH', 'HEAD_COACH', 'STAFF') or hasAuthority('COURSE_UPDATE')")
    public List<QuizQuestionAdminDto> listPendingQuestions(@RequestParam(required = false) String group) {
        return quizBankService.listPendingReviewQuestions(currentTenantId(), group);
    }

    @PostMapping("/questions")
    @PreAuthorize("hasAnyRole('ADMIN', 'COACH', 'HEAD_COACH', 'STAFF') or hasAuthority('COURSE_CREATE')")
    public QuizQuestionAdminDto createQuestion(@RequestBody CreateQuizQuestionRequest request) {
        return quizBankService.createQuestion(currentTenantId(), request);
    }

    @PutMapping("/questions/{questionId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'COACH', 'HEAD_COACH', 'STAFF') or hasAuthority('COURSE_UPDATE')")
    public QuizQuestionAdminDto editDraft(@PathVariable UUID questionId, @RequestParam int expectedVersion,
                                          @RequestBody CreateQuizQuestionRequest request) {
        return quizBankService.editDraft(currentTenantId(), currentUserId(), questionId, expectedVersion, request);
    }

    @PostMapping("/questions/{questionId}/approve")
    @PreAuthorize("hasAnyRole('ADMIN', 'COACH', 'HEAD_COACH', 'STAFF') or hasAuthority('COURSE_UPDATE')")
    public QuizQuestionAdminDto approveQuestion(
            @PathVariable UUID questionId,
            @RequestBody ApproveQuizQuestionRequest request
    ) {
        return quizBankService.approveQuestion(currentTenantId(), currentUserId(), questionId, request.approved());
    }
}
