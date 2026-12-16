package com.dat.ai_receptionist_web.service.Game;

import com.dat.ai_receptionist_web.domain.Game.GameContentCatalog;
import com.dat.ai_receptionist_web.domain.Game.GameQuizReviewQueue;
import com.dat.ai_receptionist_web.dto.Game.GameQuizDtos.*;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.GameErrorCode;
import com.dat.ai_receptionist_web.repository.Game.GameContentCatalogRepository;
import com.dat.ai_receptionist_web.repository.Game.GameQuizReviewQueueRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class GameQuizBankService {
    private static final Set<String> VALID_GROUPS = Set.of("TKD_KNOWLEDGE", "CENTER_KNOWLEDGE");
    private static final Set<String> VALID_TYPES = Set.of("ABCD", "TRUE_FALSE", "MATCHING");
    private static final Set<String> VALID_DIFFICULTIES = Set.of("EASY", "MEDIUM", "HARD");
    private static final Pattern UNRESOLVED_PLACEHOLDER = Pattern.compile("\\{\\{[^}]+}}");

    private final GameContentCatalogRepository catalogRepository;
    private final GameQuizReviewQueueRepository reviewQueueRepository;
    private final GameCatalogService gameCatalogService;
    private final ObjectMapper objectMapper;
    private final GameExperimentalFeatureFlagsService flags;

    boolean canPlay(UUID tenantId, String group, GameContentCatalog q) {
        if (q == null || !GameContentCatalog.TYPE_QUIZ_QUESTION.equals(q.getContentType())
                || !"APPROVED".equals(q.getStatus()) || !group.equals(q.getGroupName())) {
            return false;
        }
        if (q.getTenantId() == null ? !"TKD_KNOWLEDGE".equals(group) : !tenantId.equals(q.getTenantId())) {
            return false;
        }
        if (!flags.isAcceptanceEnabled() && (q.getApprovedByUserId() == null || q.getApprovedAt() == null)) {
            return false;
        }
        return !hasUnresolvedPlaceholders(q);
    }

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
    public List<GameContentCatalog> getApprovedPool(UUID tenantId, String groupName, String difficultyFilter) {
        validateGroup(groupName);
        if (difficultyFilter != null && !difficultyFilter.isBlank() && !VALID_DIFFICULTIES.contains(difficultyFilter)) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Invalid difficulty: " + difficultyFilter);
        }

        List<GameContentCatalog> rawPool = catalogRepository.findApprovedQuizPool(tenantId, groupName);
        List<GameContentCatalog> filtered = new ArrayList<>();
        for (GameContentCatalog q : rawPool) {
            if (!canPlay(tenantId, groupName, q)) {
                continue;
            }
            if ("CENTER_KNOWLEDGE".equals(groupName) && !tenantId.equals(q.getTenantId())) {
                continue;
            }
            if (difficultyFilter != null && !difficultyFilter.isBlank() && !difficultyFilter.equals(q.getDifficulty())) {
                continue;
            }
            if ("CENTER_KNOWLEDGE".equals(groupName) && hasUnresolvedPlaceholders(q)) {
                continue;
            }
            filtered.add(q);
        }
        return filtered;
    }

    @Transactional
    public QuizQuestionAdminDto createQuestion(UUID tenantId, CreateQuizQuestionRequest req) {
        GameContentCatalog entity = new GameContentCatalog();
        entity.setId(UUID.randomUUID());
        entity.setTenantId(tenantId);
        entity.setContentType(GameContentCatalog.TYPE_QUIZ_QUESTION);
        entity.setContentVersion(1);
        return saveDraft(entity, req);
    }

    @Transactional
    public QuizQuestionAdminDto editDraft(UUID tenantId, UUID actor, UUID questionId, int expectedVersion,
                                          CreateQuizQuestionRequest request) {
        GameContentCatalog q = catalogRepository
                .findByTenantIdAndContentTypeAndId(tenantId, GameContentCatalog.TYPE_QUIZ_QUESTION, questionId)
                .orElseThrow(() -> new ApiException(GameErrorCode.ATTEMPT_NOT_FOUND));
        if ("APPROVED".equals(q.getStatus()) || q.getContentVersion() != expectedVersion) {
            throw new ApiException(GameErrorCode.REVISION_CONFLICT);
        }
        q.setContentVersion(expectedVersion + 1);
        q.setApprovedAt(null);
        q.setApprovedByUserId(null);
        q.setUpdatedAt(Instant.now());
        QuizQuestionAdminDto saved = saveDraft(q, request);
        org.slf4j.LoggerFactory.getLogger(getClass()).info("Quiz edit tenant={} actor={} question={} version={}",
                tenantId, actor, questionId, q.getContentVersion());
        return saved;
    }

    private QuizQuestionAdminDto saveDraft(GameContentCatalog entity, CreateQuizQuestionRequest req) {
        if (req == null) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Request body is required");
        }
        validateGroup(req.groupName());
        if (req.questionType() == null || !VALID_TYPES.contains(req.questionType())) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Invalid questionType: " + req.questionType());
        }
        if (req.difficulty() == null || !VALID_DIFFICULTIES.contains(req.difficulty())) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Invalid difficulty: " + req.difficulty());
        }
        if (req.prompt() == null || req.prompt().isBlank()) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Prompt is required");
        }

        entity.setContentType(GameContentCatalog.TYPE_QUIZ_QUESTION);
        entity.setGroupName(req.groupName());
        entity.setDifficulty(req.difficulty());
        entity.setCategory(req.category() != null && !req.category().isBlank() ? req.category() : "GENERAL");
        entity.setBody(req.prompt().trim());
        // NEVER auto-approve new or AI-generated questions
        entity.setStatus("PENDING_REVIEW");

        try {
            ObjectNode spec = objectMapper.createObjectNode();
            spec.put("questionType", req.questionType());
            spec.put("explanation", req.explanation() != null ? req.explanation().trim() : "");
            if (req.mediaUrl() != null) {
                spec.put("mediaUrl", req.mediaUrl());
            } else {
                spec.putNull("mediaUrl");
            }
            if ("MATCHING".equals(req.questionType())) {
                if (req.matchingPairs() == null || req.matchingPairs().isEmpty()
                        || req.correctPairs() == null || req.correctPairs().isEmpty()) {
                    throw new ApiException(GameErrorCode.VERIFICATION_REJECTED,
                            "matchingPairs and correctPairs are required for MATCHING questions");
                }
                spec.set("options", objectMapper.createArrayNode());
                spec.set("matchingPairs", objectMapper.valueToTree(req.matchingPairs()));
                spec.set("correctAnswer", objectMapper.valueToTree(Map.of("pairs", req.correctPairs())));
            } else {
                if (req.options() == null || req.options().isEmpty()
                        || req.correctOptionId() == null || req.correctOptionId().isBlank()) {
                    throw new ApiException(GameErrorCode.VERIFICATION_REJECTED,
                            "options and correctOptionId are required for " + req.questionType() + " questions");
                }
                spec.set("options", objectMapper.valueToTree(req.options()));
                spec.putNull("matchingPairs");
                spec.set("correctAnswer", objectMapper.valueToTree(Map.of("optionId", req.correctOptionId())));
            }
            entity.setSpecJson(objectMapper.writeValueAsString(spec));
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Invalid question payload");
        }

        GameContentCatalog saved = catalogRepository.save(entity);
        return toAdminDto(saved);
    }

    @Transactional(readOnly = true)
    public List<QuizQuestionAdminDto> listPendingReviewQuestions(UUID tenantId, String groupName) {
        List<GameContentCatalog> list;
        if (groupName != null && !groupName.isBlank()) {
            validateGroup(groupName);
            list = catalogRepository.findByTenantIdAndContentTypeAndGroupNameAndStatus(
                    tenantId, GameContentCatalog.TYPE_QUIZ_QUESTION, groupName, "PENDING_REVIEW");
        } else {
            List<GameContentCatalog> tkd = catalogRepository.findByTenantIdAndContentTypeAndGroupNameAndStatus(
                    tenantId, GameContentCatalog.TYPE_QUIZ_QUESTION, "TKD_KNOWLEDGE", "PENDING_REVIEW");
            List<GameContentCatalog> center = catalogRepository.findByTenantIdAndContentTypeAndGroupNameAndStatus(
                    tenantId, GameContentCatalog.TYPE_QUIZ_QUESTION, "CENTER_KNOWLEDGE", "PENDING_REVIEW");
            list = new ArrayList<>(tkd.size() + center.size());
            list.addAll(tkd);
            list.addAll(center);
        }
        return list.stream().map(this::toAdminDto).toList();
    }

    @Transactional
    public QuizQuestionAdminDto approveQuestion(UUID tenantId, UUID reviewerUserId, UUID questionId, boolean approved) {
        GameContentCatalog q = catalogRepository
                .findByTenantIdAndContentTypeAndId(tenantId, GameContentCatalog.TYPE_QUIZ_QUESTION, questionId)
                .orElseThrow(() -> new ApiException(GameErrorCode.ATTEMPT_NOT_FOUND, "Question not found: " + questionId));
        if (!tenantId.equals(q.getTenantId())) {
            throw new ApiException(GameErrorCode.CHAPTER_LOCKED, "Cross-tenant question access denied");
        }
        if (approved && hasUnresolvedPlaceholders(q)) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Resolve placeholders before approval");
        }
        q.setStatus(approved ? "APPROVED" : "REJECTED");
        q.setApprovedByUserId(reviewerUserId);
        q.setApprovedAt(Instant.now());
        q.setUpdatedAt(Instant.now());
        org.slf4j.LoggerFactory.getLogger(getClass()).info(
                "Quiz review tenant={} reviewer={} question={} version={} decision={}",
                tenantId, reviewerUserId, questionId, q.getContentVersion(), q.getStatus());
        return toAdminDto(catalogRepository.save(q));
    }

    @Transactional(readOnly = true)
    public List<StudentReviewQueueItemDto> listStudentWrongReviewQueue(UUID tenantId, UUID studentId) {
        List<GameQuizReviewQueue> entries = reviewQueueRepository
                .findByTenantIdAndStudentIdAndMasteredFalseOrderByLastWrongAtDesc(tenantId, studentId);
        if (entries.isEmpty()) {
            return List.of();
        }
        List<UUID> qIds = entries.stream().map(GameQuizReviewQueue::getQuestionId).toList();
        Map<UUID, GameContentCatalog> qMap = new HashMap<>();
        catalogRepository.findAllById(qIds).forEach(q -> qMap.put(q.getId(), q));

        List<StudentReviewQueueItemDto> out = new ArrayList<>();
        for (GameQuizReviewQueue entry : entries) {
            GameContentCatalog q = qMap.get(entry.getQuestionId());
            if (q == null || !canPlay(tenantId, q.getGroupName(), q)) continue;
            if ("CENTER_KNOWLEDGE".equals(q.getGroupName()) && !tenantId.equals(q.getTenantId())) continue;
            JsonNode spec = readSpec(q);
            out.add(new StudentReviewQueueItemDto(
                    entry.getId(),
                    q.getId(),
                    q.getGroupName(),
                    spec.path("questionType").asText("ABCD"),
                    q.getDifficulty(),
                    q.getBody(),
                    spec.path("explanation").asText(""),
                    entry.getWrongCount(),
                    entry.isMastered(),
                    entry.getLastWrongAt()
            ));
        }
        return out;
    }

    public JsonNode readSpec(GameContentCatalog q) {
        try {
            if (q == null || q.getSpecJson() == null || q.getSpecJson().isBlank()) {
                return objectMapper.createObjectNode();
            }
            return objectMapper.readTree(q.getSpecJson());
        } catch (Exception e) {
            return objectMapper.createObjectNode();
        }
    }

    public List<QuizOptionItem> parseOptions(GameContentCatalog q) {
        try {
            JsonNode opts = readSpec(q).path("options");
            if (!opts.isArray()) return List.of();
            return objectMapper.convertValue(opts, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    public List<QuizMatchingPairItem> parseMatchingPairs(GameContentCatalog q) {
        try {
            JsonNode pairs = readSpec(q).path("matchingPairs");
            if (!pairs.isArray()) return List.of();
            return objectMapper.convertValue(pairs, new TypeReference<>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private boolean hasUnresolvedPlaceholders(GameContentCatalog q) {
        if (q.getBody() != null && UNRESOLVED_PLACEHOLDER.matcher(q.getBody()).find()) {
            return true;
        }
        return q.getSpecJson() != null && UNRESOLVED_PLACEHOLDER.matcher(q.getSpecJson()).find();
    }

    private void validateGroup(String groupName) {
        if (groupName == null || !VALID_GROUPS.contains(groupName)) {
            throw new ApiException(GameErrorCode.VERIFICATION_REJECTED, "Invalid knowledge group: " + groupName);
        }
    }

    private QuizQuestionAdminDto toAdminDto(GameContentCatalog q) {
        JsonNode spec = readSpec(q);
        return new QuizQuestionAdminDto(
                q.getId(),
                q.getTenantId(),
                q.getGroupName(),
                spec.path("questionType").asText("ABCD"),
                q.getDifficulty(),
                q.getCategory(),
                q.getContentVersion(),
                q.getBody(),
                q.getStatus(),
                q.getApprovedByUserId(),
                q.getApprovedAt(),
                q.getCreatedAt()
        );
    }
}
