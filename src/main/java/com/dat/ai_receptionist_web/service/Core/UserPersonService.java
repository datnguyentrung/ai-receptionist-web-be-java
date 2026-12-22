package com.dat.ai_receptionist_web.service.Core;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.domain.Core.UserPerson;
import com.dat.ai_receptionist_web.dto.Core.UserPersonDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CoreErrorCode;
import com.dat.ai_receptionist_web.error.code.SecurityErrorCode;
import com.dat.ai_receptionist_web.mapper.Core.UserPersonMapper;
import com.dat.ai_receptionist_web.repository.Core.UserPersonRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.service.Notification.engine.GenericNotificationCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients;
import com.dat.ai_receptionist_web.service.Security.AuthAccessStateCacheService;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class UserPersonService {
    private final UserPersonRepository repository;
    private final UserPersonMapper mapper;
    private final UserRepository userRepository;
    private final PersonRepository personRepository;
    private final NotificationEngine notificationEngine;
    @Autowired(required = false)
    private AuthAccessStateCacheService authAccessStateCacheService;
    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    /**
     * Tác dụng: Lấy danh sách bản ghi theo điều kiện phân trang.
     * Input: Nhận Pageable pageable từ caller hoặc request.
     * Output: Trả về PageResponse<UserPersonDTO.SimpleResponse> theo kết quả xử lý.
     */
    @Transactional(readOnly = true)
    public PageResponse<UserPersonDTO.SimpleResponse> list(Pageable pageable, UUID personId) {
        var result = personId == null
                ? repository.findAllDetailed(pageable)
                : repository.findAllDetailedByPersonId(personId, pageable);
        return PageResponse.of(result, mapper::toSimpleResponse);
    }

    /**
     * Tác dụng: Lấy chi tiết một bản ghi theo khóa định danh.
     * Input: Nhận UUID id từ caller hoặc request.
     * Output: Trả về UserPersonDTO.Response theo kết quả xử lý.
     */
    @Transactional(readOnly = true)
    public UserPersonDTO.Response get(UUID id) {
        return mapper.toResponse(find(id));
    }

    /**
     * Tác dụng: Tạo mới bản ghi và trả về dữ liệu sau khi tạo.
     * Input: Nhận UserPersonDTO.CreateRequest request từ caller hoặc request.
     * Output: Trả về UserPersonDTO.Response theo kết quả xử lý.
     */
    @Transactional
    public UserPersonDTO.Response create(UserPersonDTO.CreateRequest request) {
        UserPerson entity = new UserPerson();
        entity.setUser(userRepository.findById(request.userId()).orElseThrow(() -> new ApiException(SecurityErrorCode.USER_NOT_FOUND)));
        entity.setPerson(personRepository.findById(request.personId()).orElseThrow(() -> new ApiException(CoreErrorCode.PERSON_NOT_FOUND)));
        entity.setRelationshipType(request.relationshipType());
        entity.setActive(request.active());
        UserPerson saved = repository.save(entity);
        evictUserSessionsAfterCommit(saved.getUser() != null ? saved.getUser().getUserId() : null);
        bumpAccessEpochsAfterCommit();
        if (saved.isActive()) {
            publishLinkageChanged(saved, "LINKED");
        }
        return mapper.toResponse(saved);
    }

    @Transactional
    public UserPersonDTO.Response update(UUID id, UserPersonDTO.UpdateRequest request) {
        var entity = find(id);
        boolean wasActive = entity.isActive();
        UUID oldUserId = entity.getUser() != null ? entity.getUser().getUserId() : null;
        entity.setUser(userRepository.findById(request.userId()).orElseThrow(() -> new ApiException(SecurityErrorCode.USER_NOT_FOUND)));
        entity.setPerson(personRepository.findById(request.personId()).orElseThrow(() -> new ApiException(CoreErrorCode.PERSON_NOT_FOUND)));
        mapper.updateEntity(request, entity);
        UserPerson saved = repository.save(entity);
        UUID newUserId = saved.getUser() != null ? saved.getUser().getUserId() : null;
        if (oldUserId != null && !Objects.equals(oldUserId, newUserId)) {
            evictUserSessionsAfterCommit(oldUserId);
        }
        evictUserSessionsAfterCommit(newUserId);
        bumpAccessEpochsAfterCommit();
        if (wasActive != saved.isActive()) {
            publishLinkageChanged(saved, saved.isActive() ? "LINKED" : "REVOKED");
        }
        return mapper.toResponse(saved);
    }

    @Transactional
    public void delete(UUID id) {
        var entity = find(id);
        boolean wasActive = entity.isActive();
        UUID userId = entity.getUser() != null ? entity.getUser().getUserId() : null;
        entity.setActive(false);
        evictUserSessionsAfterCommit(userId);
        bumpAccessEpochsAfterCommit();
        if (wasActive) {
            publishLinkageChanged(entity, "REVOKED");
        }
    }

    private void evictUserSessionsAfterCommit(UUID userId) {
        if (authAccessStateCacheService != null && userId != null) {
            authAccessStateCacheService.evictUserSessionsAfterCommit(userId);
        }
    }

    private void bumpAccessEpochsAfterCommit() {
        if (cacheInvalidator != null) {
            cacheInvalidator.bumpCurrentTenantEpochAfterCommit(
                    CacheDomain.ENROLLMENT,
                    CacheDomain.SESSION
            );
        }
    }

    private void publishLinkageChanged(UserPerson link, String variant) {
        if (link.getUser() == null || link.getUser().getUserId() == null) {
            return;
        }
        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("userPersonId", link.getUserPersonId());
        if (link.getPerson() != null && link.getPerson().getPersonId() != null) {
            payload.put("personId", link.getPerson().getPersonId());
        }
        notificationEngine.publish(new GenericNotificationCommand(
                NotificationEventCode.PERSON_LINKAGE_CHANGED,
                variant,
                link.getUserPersonId() != null ? link.getUserPersonId().toString() : link.getUser().getUserId().toString(),
                NotificationRecipients.user(link.getUser().getUserId()),
                Map.of(),
                payload,
                null
        ));
    }

    /**
     * Tác dụng: Tìm và trả về dữ liệu nội bộ theo điều kiện đầu vào.
     * Input: Nhận UUID id từ caller hoặc request.
     * Output: Trả về UserPerson theo kết quả xử lý.
     */
    private UserPerson find(UUID id) {
        return repository.findById(id).orElseThrow(() -> new ApiException(CoreErrorCode.USER_PERSON_NOT_FOUND));
    }
}


