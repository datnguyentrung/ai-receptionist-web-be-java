package com.dat.ai_receptionist_web.service.Security;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.dto.Core.PersonDTO;
import com.dat.ai_receptionist_web.dto.Core.UserPersonDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.dto.Security.ChangePasswordReq;
import com.dat.ai_receptionist_web.dto.Security.RoleDTO;
import com.dat.ai_receptionist_web.dto.Security.UserDTO;
import com.dat.ai_receptionist_web.enums.Security.UserStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CoreErrorCode;
import com.dat.ai_receptionist_web.error.code.SecurityErrorCode;
import com.dat.ai_receptionist_web.mapper.Core.PersonMapper;
import com.dat.ai_receptionist_web.mapper.Security.RoleMapper;
import com.dat.ai_receptionist_web.mapper.Security.UserMapper;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Core.TenantMembershipRepository;
import com.dat.ai_receptionist_web.repository.Core.UserPersonRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRoleRepository;
import com.dat.ai_receptionist_web.service.Core.PersonService;
import com.dat.ai_receptionist_web.service.Core.UserPersonService;
import com.dat.ai_receptionist_web.service.Notification.engine.GenericNotificationCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients;
import com.dat.ai_receptionist_web.util.PhoneNumberUtil;
import com.dat.ai_receptionist_web.error.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class UserService {
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final PersonRepository personRepository;
    private final UserMapper userMapper;
    private final UserPersonService userPersonService;
    private final PersonService personService;
    private final UserPersonRepository userPersonRepository;
    private final PersonMapper personMapper;
    private final UserRoleRepository userRoleRepository;
    private final RoleMapper roleMapper;

    @Autowired(required = false)
    private AuthAccessStateCacheService authAccessStateCacheService;
    @Autowired(required = false)
    private PlatformOwnerService platformOwnerService;
    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;
    @Autowired(required = false)
    private TenantMembershipRepository tenantMembershipRepository;
    @Autowired(required = false)
    private NotificationEngine notificationEngine;

    /**
     * Tác dụng: Lấy danh sách bản ghi theo điều kiện phân trang.
     * Input: Nhận Pageable pageable từ caller hoặc request.
     * Output: Trả về PageResponse<UserDTO.SimpleResponse> theo kết quả xử lý.
     */
    @Transactional(readOnly = true)
    public PageResponse<UserDTO.SimpleResponse> list(Pageable pageable) {
        return list(null, null, pageable);
    }

    @Transactional(readOnly = true)
    public PageResponse<UserDTO.SimpleResponse> list(String search, Pageable pageable) {
        return list(search, null, pageable);
    }

    @Transactional(readOnly = true)
    public PageResponse<UserDTO.SimpleResponse> list(String search, UserStatus status, Pageable pageable) {
        String normalizedSearch = normalizeSearch(search);
        org.springframework.data.domain.Page<User> users;
        if (normalizedSearch.isBlank()) {
            users = status == null
                    ? userRepository.findAll(pageable)
                    : userRepository.findAllByStatus(status, pageable);
        } else {
            users = status == null
                    ? userRepository.searchByPhoneNumberOrPersonFullName(
                    normalizedSearch,
                    normalizePhoneSearch(normalizedSearch),
                    pageable
            )
                    : userRepository.searchByPhoneNumberOrPersonFullNameAndStatus(
                    normalizedSearch,
                    normalizePhoneSearch(normalizedSearch),
                    status,
                    pageable
            );
        }
        Set<UUID> userIds = users.getContent().stream()
                .map(User::getUserId)
                .collect(Collectors.toSet());
        Map<UUID, List<PersonDTO.SimpleResponse>> personsByUserId = userIds.isEmpty()
                ? Map.of()
                : userPersonRepository.findAllActiveByUserIds(userIds).stream()
                .collect(Collectors.groupingBy(
                        userPerson -> userPerson.getUser().getUserId(),
                        Collectors.mapping(
                                userPerson -> personMapper.toSimpleResponse(userPerson.getPerson()),
                                Collectors.toList()
                        )
                ));

        return PageResponse.of(users, user -> new UserDTO.SimpleResponse(
                user.getUserId(),
                user.getPhoneNumber(),
                user.getStatus(),
                user.getLastLoginAt(),
                personsByUserId.getOrDefault(user.getUserId(), List.of())
        ));
    }

    private String normalizeSearch(String search) {
        return search == null ? "" : search.trim().toLowerCase();
    }

    private String normalizePhoneSearch(String search) {
        String phoneSearch = search.replaceAll("[\\s.\\-()]", "");
        if (phoneSearch.startsWith("+84")) {
            return "0" + phoneSearch.substring(3);
        }
        if (phoneSearch.startsWith("84") && phoneSearch.length() > 2) {
            return "0" + phoneSearch.substring(2);
        }
        return phoneSearch.replaceAll("[^0-9]", "");
    }

    /**
     * Tác dụng: Lấy chi tiết một bản ghi theo khóa định danh.
     * Input: Nhận UUID id từ caller hoặc request.
     * Output: Trả về UserDTO.Response theo kết quả xử lý.
     */
    @Transactional(readOnly = true)
    public UserDTO.Response get(UUID id) {
        return toResponse(find(id));
    }

    private UserDTO.Response toResponse(User user) {
        UUID tenantId = com.dat.ai_receptionist_web.context.TenantContext.requireTenantId();
        List<PersonDTO.SimpleResponse> persons = userPersonRepository
                .findAllByTenantIdAndUser_UserIdAndActiveTrue(tenantId, user.getUserId())
                .stream()
                .map(userPerson -> personMapper.toSimpleResponse(userPerson.getPerson()))
                .toList();
        List<RoleDTO.BriefResponse> roles = userRoleRepository
                .findAllDetailedByTenantIdAndUserId(tenantId, user.getUserId())
                .stream()
                .map(userRole -> roleMapper.toBriefResponse(userRole.getRole()))
                .toList();

        return new UserDTO.Response(
                user.getUserId(),
                user.getPhoneNumber(),
                user.getStatus(),
                user.getAuthorizationVersion(),
                user.getLastLoginAt(),
                user.getCreatedAt(),
                user.getUpdatedAt(),
                persons,
                roles
        );
    }

    /**
     * Tác dụng: Tạo mới bản ghi và trả về dữ liệu sau khi tạo.
     * Input: Nhận UserDTO.CreateRequest request từ caller hoặc request.
     * Output: Trả về UserDTO.Response theo kết quả xử lý.
     */
    @Transactional
    public UserDTO.Response create(UserDTO.CreateRequest request) {
        UUID personId;

        if (request.personId() != null) {
            personId = request.personId();

            if (!personRepository.existsById(personId)) {
                throw new ApiException(CoreErrorCode.PERSON_NOT_FOUND);
            }
        } else {
            personId = personService.create(request.person()).personId();
        }

        User user = createLoginUser(request.phoneNumber(), request.passwordHash());

        userPersonService.create(
                new UserPersonDTO.CreateRequest(
                        user.getUserId(),
                        personId,
                        request.relationshipType(),
                        true
                )
        );

        return toResponse(user);
    }

    /**
     * Tác dụng: Cập nhật bản ghi hiện có và trả về dữ liệu sau khi cập nhật.
     * Input: Nhận UUID id, UserDTO.UpdateRequest request từ caller hoặc request.
     * Output: Trả về UserDTO.Response theo kết quả xử lý.
     */
    @Transactional
    public UserDTO.Response update(UUID id, UserDTO.UpdateRequest request) {
        User user = find(id);
        userMapper.updateEntity(request, user);
        user.setPasswordHash(passwordEncoder.encode(request.passwordHash()));
        User saved = userRepository.save(user);
        if (authAccessStateCacheService != null) {
            authAccessStateCacheService.evictUserSessionsAfterCommit(id);
        }
        evictPlatformOwnerIfNeeded(id);
        bumpLeadEpochForUser(id);
        return toResponse(saved);
    }

    /**
     * Tác dụng: Xóa hoặc vô hiệu hóa bản ghi theo định danh đầu vào.
     * Input: Nhận UUID id từ caller hoặc request.
     * Output: Không trả về dữ liệu; cập nhật trạng thái hoặc ném lỗi khi xử lý thất bại.
     */
    @Transactional
    public void delete(UUID id) {
        User user = find(id);
        List<UUID> memberTenantIds = resolveMemberTenantIds(id);
        userRoleRepository.deleteAllById_UserId(id);
        userPersonRepository.deleteAllByUser_UserId(id);
        userRepository.delete(user);
        userRepository.flush();
        if (authAccessStateCacheService != null) {
            authAccessStateCacheService.evictUserSessionsAfterCommit(id);
        }
        evictPlatformOwnerIfNeeded(id);
        bumpLeadEpochForTenants(memberTenantIds);
    }

    private void bumpLeadEpochForUser(UUID userId) {
        bumpLeadEpochForTenants(resolveMemberTenantIds(userId));
    }

    private List<UUID> resolveMemberTenantIds(UUID userId) {
        java.util.LinkedHashSet<UUID> tenantIds = new java.util.LinkedHashSet<>();
        if (tenantMembershipRepository != null && userId != null) {
            List<UUID> found = tenantMembershipRepository.findTenantIdsByUserId(userId);
            if (found != null) {
                tenantIds.addAll(found);
            }
        }
        UUID currentTenant = com.dat.ai_receptionist_web.context.TenantContext.getTenantIdOrNull();
        if (currentTenant != null) {
            tenantIds.add(currentTenant);
        }
        return List.copyOf(tenantIds);
    }

    private void bumpLeadEpochForTenants(List<UUID> tenantIds) {
        if (cacheInvalidator == null) {
            return;
        }
        for (UUID tenantId : tenantIds) {
            if (tenantId != null) {
                cacheInvalidator.bumpEpochAfterCommit(tenantId, CacheDomain.LEAD);
            }
        }
    }

    private void evictPlatformOwnerIfNeeded(UUID userId) {
        if (cacheInvalidator != null && platformOwnerService != null && platformOwnerService.isPlatformOwner(userId)) {
            cacheInvalidator.afterCommit(platformOwnerService::evictPlatformOwnerCache);
        }
    }

    /**
     * Tác dụng: Thực hiện logic getUserById của lớp hiện tại.
     * Input: Nhận UUID id từ caller hoặc request.
     * Output: Trả về User theo kết quả xử lý.
     */
    @Transactional(readOnly = true)
    public User getUserById(UUID id) {
        return find(id);
    }

    /**
     * Tác dụng: Thực hiện logic getUserByPhoneNumber của lớp hiện tại.
     * Input: Nhận String phoneNumber từ caller hoặc request.
     * Output: Trả về User theo kết quả xử lý.
     */
    @Transactional(readOnly = true)
    public User getUserByPhoneNumber(String phoneNumber) {
        return userRepository.findByPhoneNumber(PhoneNumberUtil.normalize(phoneNumber))
                .orElseThrow(() -> new ApiException(
                        SecurityErrorCode.USER_NOT_FOUND));
    }

    /**
     * Tác dụng: Thực hiện logic createLoginUser của lớp hiện tại.
     * Input: Nhận String phoneNumber, String rawPassword từ caller hoặc request.
     * Output: Trả về User theo kết quả xử lý.
     */
    @Transactional
    public User createLoginUser(String phoneNumber, String rawPassword) {
        String normalized = PhoneNumberUtil.normalize(phoneNumber);
        if (userRepository.findByPhoneNumber(normalized).isPresent()) {
            throw new ApiException(
                    SecurityErrorCode.PHONE_NUMBER_ALREADY_EXISTS);
        }
        return createLoginUserWithoutDuplicateCheck(normalized, rawPassword);
    }

    /**
     * Tác dụng: Thực hiện logic createLoginUserWithoutDuplicateCheck của lớp hiện tại.
     * Input: Nhận String phoneNumber, String rawPassword từ caller hoặc request.
     * Output: Trả về User theo kết quả xử lý.
     */
    @Transactional
    public User createLoginUserWithoutDuplicateCheck(String phoneNumber, String rawPassword) {
        String normalized = PhoneNumberUtil.normalize(phoneNumber);
        return userRepository.save(User.builder()
                .phoneNumber(normalized)
                .passwordHash(passwordEncoder.encode(rawPassword))
                .status(UserStatus.ACTIVE)
                .authorizationVersion(0L)
                .build());
    }

    /**
     * Tác dụng: Thực hiện logic updateLastLogin của lớp hiện tại.
     * Input: Nhận UUID userId từ caller hoặc request.
     * Output: Không trả về dữ liệu; cập nhật trạng thái hoặc ném lỗi khi xử lý thất bại.
     */
    @Transactional
    public void updateLastLogin(UUID userId) {
        userRepository.updateLastLogin(userId);
    }

    /**
     * Tác dụng: Thực hiện logic changePassword của lớp hiện tại.
     * Input: Nhận UUID userId, ChangePasswordReq request từ caller hoặc request.
     * Output: Không trả về dữ liệu; cập nhật trạng thái hoặc ném lỗi khi xử lý thất bại.
     */
    @Transactional
    public void changePassword(UUID userId, ChangePasswordReq request) {
        User user = getUserById(userId);
        if (!passwordEncoder.matches(request.getOldPassword(), user.getPasswordHash())) {
            throw new ApiException(
                    SecurityErrorCode.OLD_PASSWORD_INCORRECT);
        }
        if (!request.getNewPassword().equals(request.getConfirmPassword())) {
            throw new ApiException(
                    SecurityErrorCode.PASSWORD_CONFIRMATION_MISMATCH);
        }
        if (passwordEncoder.matches(request.getNewPassword(), user.getPasswordHash())) {
            throw new ApiException(SecurityErrorCode.PASSWORD_REUSE_NOT_ALLOWED);
        }
        user.setPasswordHash(passwordEncoder.encode(request.getNewPassword()));
        publishPasswordChanged(user.getUserId());
    }

    @Transactional
    public void resetPassword(UUID userId, String newPassword, String confirmPassword) {
        User user = getUserById(userId);
        if (!newPassword.equals(confirmPassword)) {
            throw new ApiException(SecurityErrorCode.PASSWORD_CONFIRMATION_MISMATCH);
        }
        if (passwordEncoder.matches(newPassword, user.getPasswordHash())) {
            throw new ApiException(SecurityErrorCode.PASSWORD_REUSE_NOT_ALLOWED);
        }
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        publishPasswordChanged(user.getUserId());
    }

    private void publishPasswordChanged(UUID userId) {
        if (notificationEngine == null || userId == null) {
            return;
        }
        notificationEngine.publish(new GenericNotificationCommand(
                NotificationEventCode.PASSWORD_CHANGED,
                null,
                userId.toString(),
                NotificationRecipients.user(userId),
                Map.of(),
                Map.of(),
                null
        ));
    }

    /**
     * Tác dụng: Tìm và trả về dữ liệu nội bộ theo điều kiện đầu vào.
     * Input: Nhận UUID id từ caller hoặc request.
     * Output: Trả về User theo kết quả xử lý.
     */
    private User find(UUID id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new ApiException(
                        SecurityErrorCode.USER_NOT_FOUND,
                        "User not found: " + id));
    }
}


