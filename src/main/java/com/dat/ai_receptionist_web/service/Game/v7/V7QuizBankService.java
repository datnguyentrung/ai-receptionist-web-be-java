package com.dat.ai_receptionist_web.service.Game.v7;

import com.dat.ai_receptionist_web.domain.Game.v7.GameV7QuizQuestion;
import com.dat.ai_receptionist_web.domain.Game.v7.GameV7QuizReviewQueue;
import com.dat.ai_receptionist_web.dto.Game.v7.V7QuizDtos.*;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.GameErrorCode;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7QuizQuestionRepository;
import com.dat.ai_receptionist_web.repository.Game.v7.GameV7QuizReviewQueueRepository;
import com.dat.ai_receptionist_web.service.Game.GameCatalogService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class V7QuizBankService {
    private static final Set<String> VALID_GROUPS = Set.of("TKD_KNOWLEDGE", "CENTER_KNOWLEDGE");
    private static final Set<String> VALID_TYPES = Set.of("ABCD", "TRUE_FALSE", "MATCHING");
    private static final Set<String> VALID_DIFFICULTIES = Set.of("EASY", "MEDIUM", "HARD");
    private static final Pattern UNRESOLVED_PLACEHOLDER = Pattern.compile("\\{\\{[^}]+}}");

    private final GameV7QuizQuestionRepository questionRepository;
    private final GameV7QuizReviewQueueRepository reviewQueueRepository;
    private final GameCatalogService gameCatalogService;
    private final ObjectMapper objectMapper;

    /**
     * Audits static V6 questions.json.
     * V6 questions with PENDING_REVIEW are NEVER auto-approved into active pools.
     */
    public V6QuestionsAuditDto auditV6QuestionsCatalog() {
        Collection<JsonNode> all = gameCatalogService.getAllQuestions();
        int pending = 0;
        int approved = 0;
        Map<String, Integer> byCategory = new LinkedHashMap<>();
        for (JsonNode q : all) {
            String status = q.path("reviewStatus").asText("PENDING_REVIEW");
            if ("APPROVED".equals(status)) {
                approved++;
            } else {
                pending++;
            }
            String cat = q.path("category").asText("UNKNOWN");
            byCategory.merge(cat, 1, Integer::sum);
        }
        return new V6QuestionsAuditDto(all.size(), pending, approved, 0, byCategory);
    }

    @Transactional(readOnly = true)
    public List<GameV7QuizQuestion> getApprovedPool(UUID tenantId, String groupName, String difficultyFilter) {
        validateGroup(groupName);
        if (difficultyFilter != null && !difficultyFilter.isBlank() && !VALID_DIFFICULTIES.contains(difficultyFilter)) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Invalid difficulty: " + difficultyFilter);
        }

        List<GameV7QuizQuestion> rawPool = questionRepository.findApprovedPool(tenantId, groupName);
        List<GameV7QuizQuestion> filtered = new ArrayList<>();
        for (GameV7QuizQuestion q : rawPool) {
            // Defense-in-depth: strictly enforce APPROVED status and CENTER_KNOWLEDGE tenant isolation
            if (!"APPROVED".equals(q.getApprovalStatus())) {
                continue;
            }
            if ("CENTER_KNOWLEDGE".equals(groupName) && !tenantId.equals(q.getTenantId())) {
                continue;
            }
            if (difficultyFilter != null && !difficultyFilter.isBlank() && !difficultyFilter.equals(q.getDifficulty())) {
                continue;
            }
            // Omit CENTER_KNOWLEDGE questions if parameterized placeholders are unresolved
            if ("CENTER_KNOWLEDGE".equals(groupName) && hasUnresolvedPlaceholders(q)) {
                continue;
            }
            filtered.add(q);
        }
        return filtered;
    }

    @Transactional
    public QuizQuestionAdminDto createQuestion(UUID tenantId, CreateQuizQuestionRequest req) {
        if (req == null) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Request body is required");
        }
        validateGroup(req.groupName());
        if (!VALID_TYPES.contains(req.questionType())) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Invalid questionType: " + req.questionType());
        }
        if (!VALID_DIFFICULTIES.contains(req.difficulty())) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Invalid difficulty: " + req.difficulty());
        }
        if (req.prompt() == null || req.prompt().isBlank()) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Prompt is required");
        }

        GameV7QuizQuestion entity = new GameV7QuizQuestion();
        entity.setId(UUID.randomUUID());
        entity.setTenantId(tenantId);
        entity.setGroupName(req.groupName());
        entity.setQuestionType(req.questionType());
        entity.setDifficulty(req.difficulty());
        entity.setCategory(req.category() != null && !req.category().isBlank() ? req.category() : "GENERAL");
        entity.setQuestionVersion(1);
        entity.setPrompt(req.prompt().trim());
        entity.setExplanation(req.explanation() != null ? req.explanation().trim() : "");
        entity.setMediaUrl(req.mediaUrl());
        // NEVER auto-approve new or AI-generated questions
        entity.setApprovalStatus("PENDING_REVIEW");

        try {
            if ("MATCHING".equals(req.questionType())) {
                if (req.matchingPairs() == null || req.matchingPairs().isEmpty()
                        || req.correctPairs() == null || req.correctPairs().isEmpty()) {
                    throw new ApiException(GameErrorCode.VERIFICATION_REJECTED,
                            "matchingPairs and correctPairs are required for MATCHING questions");
                }
                entity.setOptionsJson("[]");
                entity.setMatchingPairsJson(objectMapper.writeValueAsString(req.matchingPairs()));
                entity.setCorrectAnswerJson(objectMapper.writeValueAsString(Map.of("pairs", req.correctPairs())));
            } else {
                if (req.options() == null || req.options().isEmpty()
                        || req.correctOptionId() == null || req.correctOptionId().isBlank()) {
                    throw new ApiException(GameErrorCode.VERIFICATION_REJECTED,
                            "options and correctOptionId are required for " + req.questionType() + " questions");
                }
                entity.setOptionsJson(objectMapper.writeValueAsString(req.options()));
                entity.setMatchingPairsJson(null);
                entity.setCorrectAnswerJson(objectMapper.writeValueAsString(Map.of("optionId", req.correctOptionId())));
            }
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Invalid question payload");
        }

        GameV7QuizQuestion saved = questionRepository.save(entity);
        return toAdminDto(saved);
    }

    @Transactional(readOnly = true)
    public List<QuizQuestionAdminDto> listPendingReviewQuestions(UUID tenantId, String groupName) {
        List<GameV7QuizQuestion> list;
        if (groupName != null && !groupName.isBlank()) {
            validateGroup(groupName);
            list = questionRepository.findByTenantIdAndGroupNameAndApprovalStatus(tenantId, groupName, "PENDING_REVIEW");
        } else {
            List<GameV7QuizQuestion> tkd = questionRepository.findByTenantIdAndGroupNameAndApprovalStatus(
                    tenantId, "TKD_KNOWLEDGE", "PENDING_REVIEW");
            List<GameV7QuizQuestion> center = questionRepository.findByTenantIdAndGroupNameAndApprovalStatus(
                    tenantId, "CENTER_KNOWLEDGE", "PENDING_REVIEW");
            list = new ArrayList<>(tkd.size() + center.size());
            list.addAll(tkd);
            list.addAll(center);
        }
        return list.stream().map(this::toAdminDto).toList();
    }

    @Transactional
    public QuizQuestionAdminDto approveQuestion(UUID tenantId, UUID reviewerUserId, UUID questionId, boolean approved) {
        GameV7QuizQuestion q = questionRepository.findById(questionId)
                .orElseThrow(() -> new ApiException(GameErrorCode.ATTEMPT_NOT_FOUND, "Question not found: " + questionId));
        if (q.getTenantId() != null && !tenantId.equals(q.getTenantId())) {
            throw new ApiException(GameErrorCode.CHAPTER_LOCKED, "Cross-tenant question access denied");
        }
        q.setApprovalStatus(approved ? "APPROVED" : "REJECTED");
        q.setApprovedByUserId(reviewerUserId);
        q.setApprovedAt(Instant.now());
        q.setUpdatedAt(Instant.now());
        return toAdminDto(questionRepository.save(q));
    }

    @Transactional(readOnly = true)
    public List<StudentReviewQueueItemDto> listStudentWrongReviewQueue(UUID tenantId, UUID studentId) {
        List<GameV7QuizReviewQueue> entries = reviewQueueRepository
                .findByTenantIdAndStudentIdAndMasteredFalseOrderByLastWrongAtDesc(tenantId, studentId);
        if (entries.isEmpty()) {
            return List.of();
        }
        List<UUID> qIds = entries.stream().map(GameV7QuizReviewQueue::getQuestionId).toList();
        Map<UUID, GameV7QuizQuestion> qMap = new HashMap<>();
        questionRepository.findAllById(qIds).forEach(q -> qMap.put(q.getId(), q));

        List<StudentReviewQueueItemDto> out = new ArrayList<>();
        for (GameV7QuizReviewQueue entry : entries) {
            GameV7QuizQuestion q = qMap.get(entry.getQuestionId());
            if (q == null) continue;
            if ("CENTER_KNOWLEDGE".equals(q.getGroupName()) && !tenantId.equals(q.getTenantId())) continue;
            out.add(new StudentReviewQueueItemDto(
                    entry.getId(),
                    q.getId(),
                    q.getGroupName(),
                    q.getQuestionType(),
                    q.getDifficulty(),
                    q.getPrompt(),
                    q.getExplanation(),
                    entry.getWrongCount(),
                    entry.isMastered(),
                    entry.getLastWrongAt()
            ));
        }
        return out;
    }

    public List<QuizOptionItem> parseOptions(GameV7QuizQuestion q) {
        try {
            if (q.getOptionsJson() == null || q.getOptionsJson().isBlank()) return List.of();
            return objectMapper.readValue(q.getOptionsJson(), new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    public List<QuizMatchingPairItem> parseMatchingPairs(GameV7QuizQuestion q) {
        try {
            if (q.getMatchingPairsJson() == null || q.getMatchingPairsJson().isBlank()) return List.of();
            return objectMapper.readValue(q.getMatchingPairsJson(), new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private boolean hasUnresolvedPlaceholders(GameV7QuizQuestion q) {
        return (q.getPrompt() != null && UNRESOLVED_PLACEHOLDER.matcher(q.getPrompt()).find())
                || (q.getExplanation() != null && UNRESOLVED_PLACEHOLDER.matcher(q.getExplanation()).find());
    }

    private void validateGroup(String groupName) {
        if (groupName == null || !VALID_GROUPS.contains(groupName)) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Invalid knowledge group: " + groupName);
        }
    }

    private QuizQuestionAdminDto toAdminDto(GameV7QuizQuestion q) {
        return new QuizQuestionAdminDto(
                q.getId(),
                q.getTenantId(),
                q.getGroupName(),
                q.getQuestionType(),
                q.getDifficulty(),
                q.getCategory(),
                q.getQuestionVersion(),
                q.getPrompt(),
                q.getApprovalStatus(),
                q.getApprovedByUserId(),
                q.getApprovedAt(),
                q.getCreatedAt()
        );
    }
}
