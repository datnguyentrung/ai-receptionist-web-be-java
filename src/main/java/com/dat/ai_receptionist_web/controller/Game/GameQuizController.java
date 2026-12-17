package com.dat.ai_receptionist_web.controller.Game;

import com.dat.ai_receptionist_web.dto.Game.GameQuizDtos.*;
import com.dat.ai_receptionist_web.service.Game.GameQuizBankService;
import com.dat.ai_receptionist_web.service.Game.GameQuizEngineService;
import com.dat.ai_receptionist_web.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/game/quiz")
@RequiredArgsConstructor
public class GameQuizController {
    private final GameQuizEngineService quizEngineService;
    private final GameQuizBankService quizBankService;

    private UUID currentUserId() {
        return SecurityUtil.getCurrentUserId().orElseThrow();
    }

    @PostMapping("/sessions/start")
    public StartQuizSessionResponse startSession(@RequestBody StartQuizSessionRequest request) {
        return quizEngineService.startSession(currentUserId(), request);
    }

    @PostMapping("/sessions/{id}/submit")
    public SubmitQuizSessionResponse submitSession(
            @PathVariable UUID id,
            @RequestBody SubmitQuizSessionRequest request
    ) {
        return quizEngineService.submitSession(currentUserId(), id, request);
    }

    @GetMapping("/review-queue")
    public List<StudentReviewQueueItemDto> getStudentReviewQueue() {
        return quizBankService.listStudentWrongReviewQueue(currentUserId());
    }

    @GetMapping("/questions/audit")
    public V6QuestionsAuditDto auditV6Questions() {
        return quizBankService.auditV6QuestionsCatalog();
    }

    @GetMapping("/questions/review-queue")
    @PreAuthorize("hasAnyRole('ADMIN', 'COACH', 'HEAD_COACH', 'STAFF') or hasAuthority('COURSE_UPDATE')")
    public List<QuizQuestionAdminDto> listPendingQuestions(@RequestParam(required = false) String group) {
        return quizBankService.listPendingReviewQuestions(group);
    }

    @PostMapping("/questions")
    @PreAuthorize("hasAnyRole('ADMIN', 'COACH', 'HEAD_COACH', 'STAFF') or hasAuthority('COURSE_CREATE')")
    public QuizQuestionAdminDto createQuestion(@RequestBody CreateQuizQuestionRequest request) {
        return quizBankService.createQuestion(request);
    }

    @PutMapping("/questions/{questionId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'COACH', 'HEAD_COACH', 'STAFF') or hasAuthority('COURSE_UPDATE')")
    public QuizQuestionAdminDto editDraft(@PathVariable UUID questionId, @RequestParam int expectedVersion,
                                          @RequestBody CreateQuizQuestionRequest request) {
        return quizBankService.editDraft(currentUserId(), questionId, expectedVersion, request);
    }

    @PostMapping("/questions/{questionId}/approve")
    @PreAuthorize("hasAnyRole('ADMIN', 'COACH', 'HEAD_COACH', 'STAFF') or hasAuthority('COURSE_UPDATE')")
    public QuizQuestionAdminDto approveQuestion(
            @PathVariable UUID questionId,
            @RequestBody ApproveQuizQuestionRequest request
    ) {
        return quizBankService.approveQuestion(currentUserId(), questionId, request.approved());
    }
}
