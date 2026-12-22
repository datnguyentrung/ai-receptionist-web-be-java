package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.domain.Training.BeltExam;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.dto.Training.BeltExamDTO;
import com.dat.ai_receptionist_web.enums.Training.BeltExamResult;
import com.dat.ai_receptionist_web.enums.Training.BeltExamType;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CoreErrorCode;
import com.dat.ai_receptionist_web.error.code.GeneralErrorCode;
import com.dat.ai_receptionist_web.error.code.SecurityErrorCode;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.mapper.Training.BeltExamMapper;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.repository.Training.BeltExamRepository;
import com.dat.ai_receptionist_web.service.Notification.engine.GenericNotificationCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationFormatters;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class BeltExamService {
    private final BeltExamRepository repository;
    private final BeltExamMapper mapper;
    private final PersonRepository personRepository;
    private final UserRepository userRepository;

    @Autowired(required = false)
    private NotificationEngine notificationEngine;
    @Autowired(required = false)
    private CurrentAccessContextResolver accessContextResolver;
    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    @Transactional(readOnly = true)
    public PageResponse<BeltExamDTO.SimpleResponse> list(Pageable pageable) {
        return PageResponse.of(repository.findAllDetailed(pageable), mapper::toSimpleResponse);
    }

    @Transactional(readOnly = true)
    public BeltExamDTO.Response get(UUID id) {
        return mapper.toResponse(findDetailed(id));
    }

    @Transactional
    public BeltExamDTO.Response create(BeltExamDTO.CreateRequest request) {
        var person = personRepository.findById(request.personId())
                .orElseThrow(() -> new ApiException(CoreErrorCode.PERSON_NOT_FOUND));
        BeltExam entity = new BeltExam();
        entity.setPerson(person);
        entity.setCreatedByUser(userRepository.findById(request.createdByUserId())
                .orElseThrow(() -> new ApiException(SecurityErrorCode.USER_NOT_FOUND)));
        entity.setFromBelt(request.fromBelt());
        entity.setTargetBelt(request.targetBelt());
        entity.setYear(request.year());
        entity.setQuarter(request.quarter());
        entity.setExamDate(request.examDate());
        entity.setResult(request.result() == null ? BeltExamResult.PENDING : request.result());
        entity.setNote(request.note());
        entity.setType(request.type());
        applyPassedBelt(entity);
        BeltExam saved = repository.save(entity);
        publishRegistered(saved);
        return mapper.toResponse(saved);
    }

    @Transactional
    public BeltExamDTO.Response publishResult(UUID id) {
        BeltExam entity = findDetailed(id);
        return mapper.toResponse(publishSingle(entity));
    }

    @Transactional
    public int publishResultsBatch(Integer year, Integer quarter, BeltExamType type) {
        if (year == null || quarter == null) {
            throw new ApiException(GeneralErrorCode.INVALID_REQUEST_BODY, "year and quarter are required");
        }
        List<BeltExam> candidates = repository.findPublishable(year, quarter, type, BeltExamResult.PENDING);
        for (BeltExam exam : candidates) {
            publishSingle(exam);
        }
        return candidates.size();
    }

    private BeltExam publishSingle(BeltExam entity) {
        if (entity.getResult() == null || entity.getResult() == BeltExamResult.PENDING) {
            throw new ApiException(GeneralErrorCode.INVALID_REQUEST_BODY, "Cannot publish PENDING belt exam result");
        }
        boolean beltUpdated = applyPassedBelt(entity);
        entity.setPublished(true);
        entity.setPublishedAt(LocalDateTime.now());
        if (accessContextResolver != null) {
            entity.setPublishedByUserId(accessContextResolver.current().userId());
        }
        entity.setPublicationVersion(entity.getPublicationVersion() + 1);
        BeltExam saved = repository.save(entity);
        publishResultNotification(saved, beltUpdated);
        return saved;
    }

    @Transactional
    public BeltExamDTO.Response update(UUID id, BeltExamDTO.UpdateRequest request) {
        var entity = find(id);
        entity.setPerson(personRepository.findById(request.personId())
                .orElseThrow(() -> new ApiException(CoreErrorCode.PERSON_NOT_FOUND)));
        entity.setCreatedByUser(userRepository.findById(request.createdByUserId())
                .orElseThrow(() -> new ApiException(SecurityErrorCode.USER_NOT_FOUND)));
        mapper.updateEntity(request, entity);
        applyPassedBelt(entity);
        return mapper.toResponse(repository.save(entity));
    }

    @Transactional
    public void delete(UUID id) {
        repository.delete(find(id));
    }

    private BeltExam find(UUID id) {
        return repository.findById(id)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.BELT_EXAM_NOT_FOUND));
    }

    private BeltExam findDetailed(UUID id) {
        return repository.findDetailedById(id)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.BELT_EXAM_NOT_FOUND));
    }

    private boolean applyPassedBelt(BeltExam entity) {
        if (entity.getType() == BeltExamType.PROMOTION && entity.getResult() == BeltExamResult.PASSED) {
            boolean changed = entity.getPerson().getCurrentBelt() != entity.getTargetBelt();
            entity.getPerson().setCurrentBelt(entity.getTargetBelt());
            if (changed && cacheInvalidator != null) {
                cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.PERSON, CacheDomain.ENROLLMENT);
            }
            return changed;
        }
        return false;
    }

    private void publishRegistered(BeltExam exam) {
        if (notificationEngine == null || exam.getPerson() == null || exam.getPerson().getPersonId() == null) {
            return;
        }
        String variant = exam.getType() == BeltExamType.MOCK ? "MOCK" : "PROMOTION";
        Map<String, Object> vars = new LinkedHashMap<>();
        vars.put("studentName", exam.getPerson().getFullName());
        vars.put("examDateLabel", NotificationFormatters.formatDate(exam.getExamDate()));
        if ("PROMOTION".equals(variant)) {
            vars.put("fromBeltLabel", exam.getFromBelt() != null ? exam.getFromBelt().name() : "");
            vars.put("targetBeltLabel", exam.getTargetBelt() != null ? exam.getTargetBelt().name() : "");
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("beltExamId", exam.getBeltExamId());
        payload.put("personId", exam.getPerson().getPersonId());
        if (exam.getType() != null) {
            payload.put("examType", exam.getType().name());
        }
        notificationEngine.publish(new GenericNotificationCommand(
                NotificationEventCode.BELT_EXAM_REGISTERED,
                variant,
                exam.getBeltExamId().toString(),
                "BE01:" + exam.getBeltExamId(),
                NotificationRecipients.person(exam.getPerson().getPersonId()),
                vars,
                payload,
                null
        ));
    }

    private void publishResultNotification(BeltExam exam, boolean beltUpdated) {
        if (notificationEngine == null || exam.getPerson() == null || exam.getPerson().getPersonId() == null) {
            return;
        }
        boolean isMock = exam.getType() == BeltExamType.MOCK;
        String variant;
        if (isMock) {
            variant = switch (exam.getResult()) {
                case PASSED -> "MOCK_PASSED";
                case FAILED -> "MOCK_FAILED";
                case ABSENT -> "MOCK_ABSENT";
                default -> throw new IllegalStateException("Unexpected result " + exam.getResult());
            };
        } else {
            variant = switch (exam.getResult()) {
                case PASSED -> beltUpdated ? "PROMOTION_PASSED_WITH_BELT" : "PROMOTION_PASSED";
                case FAILED -> "PROMOTION_FAILED";
                case ABSENT -> "PROMOTION_ABSENT";
                default -> throw new IllegalStateException("Unexpected result " + exam.getResult());
            };
        }
        Map<String, Object> vars = new LinkedHashMap<>();
        vars.put("studentName", exam.getPerson().getFullName());
        if ("PROMOTION_PASSED_WITH_BELT".equals(variant) && exam.getTargetBelt() != null) {
            vars.put("newBeltLabel", exam.getTargetBelt().name());
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("beltExamId", exam.getBeltExamId());
        payload.put("personId", exam.getPerson().getPersonId());
        payload.put("result", exam.getResult().name());
        payload.put("examType", exam.getType().name());
        payload.put("publicationVersion", exam.getPublicationVersion());

        notificationEngine.publish(new GenericNotificationCommand(
                NotificationEventCode.BELT_EXAM_RESULT_PUBLISHED,
                variant,
                exam.getBeltExamId().toString(),
                "BE03:" + exam.getBeltExamId() + ":v" + exam.getPublicationVersion(),
                NotificationRecipients.person(exam.getPerson().getPersonId()),
                vars,
                payload,
                null
        ));
    }
}
