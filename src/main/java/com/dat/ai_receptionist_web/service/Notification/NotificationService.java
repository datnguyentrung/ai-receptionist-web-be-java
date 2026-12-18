package com.dat.ai_receptionist_web.service.Notification;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Core.UserPerson;
import com.dat.ai_receptionist_web.domain.Notification.*;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.dto.Notification.NotificationDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.NotificationErrorCode;
import com.dat.ai_receptionist_web.mapper.Notification.NotificationMapper;
import com.dat.ai_receptionist_web.repository.Core.TenantMembershipRepository;
import com.dat.ai_receptionist_web.repository.Notification.*;
import com.dat.ai_receptionist_web.repository.Core.UserPersonRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.service.Notification.NotificationRecipientEligibilityPolicy.AudienceContext;
import com.dat.ai_receptionist_web.service.Notification.NotificationRecipientEligibilityPolicy.EligibilityResult;
import com.dat.ai_receptionist_web.service.Notification.NotificationRecipientEligibilityPolicy.ResolvedRecipientTarget;
import com.dat.ai_receptionist_web.service.Notification.NotificationRecipientEligibilityPolicy.TargetSource;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.dat.ai_receptionist_web.config.AnnouncementProperties;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus;
import java.time.LocalDateTime;
import java.util.*;
@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationService {
    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;
    private final UserPersonRepository userPersonRepository;
    private final TenantMembershipRepository tenantMembershipRepository;
    private final NotificationRecipientService recipientService;
    private final NotificationRecipientEligibilityPolicy eligibilityPolicy;
    private final NotificationDeliveryService deliveryService;
    private final NotificationMapper notificationMapper;
    private final AnnouncementProperties deliveryProperties;
    @org.springframework.beans.factory.annotation.Autowired
    private com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver accessContextResolver;

    private com.dat.ai_receptionist_web.service.Security.access.AccessContext currentContext() {
        return accessContextResolver == null ? null : accessContextResolver.current();
    }

    /**
     * Tác dụng: Lấy danh sách bản ghi theo điều kiện phân trang.
     * Input: Nhận Pageable pageable từ caller hoặc request.
     * Output: Trả về PageResponse<NotificationDTO.SimpleResponse> theo kết quả xử lý.
     */
    @Transactional(readOnly = true)
    public PageResponse<NotificationDTO.SimpleResponse> list(Pageable pageable) {
        // Announcement không đi qua kênh legacy: chỉ đọc qua /announcements (scope + quyền riêng).
        return PageResponse.of(notificationRepository.findLegacyVisible(pageable), notificationMapper::toSimpleResponse);
    }

    /**
     * Tác dụng: Lấy chi tiết một bản ghi theo khóa định danh.
     * Input: Nhận UUID id từ caller hoặc request.
     * Output: Trả về NotificationDTO.Response theo kết quả xử lý.
     */
    @Transactional(readOnly = true)
    public NotificationDTO.Response get(UUID id) {
        Notification notification = find(id);
        if (LegacyAnnouncementGuard.isAnnouncement(notification)) {
            var ctx = currentContext();
            if (ctx == null || !ctx.hasPermission(
                    com.dat.ai_receptionist_web.enums.Security.PermissionDefinition.ANNOUNCEMENT_READ_ALL.getCode())) {
                throw new ApiException(com.dat.ai_receptionist_web.error.code.AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
            }
        }
        return notificationMapper.toResponse(notification);
    }

    /**
     * Tác dụng: Tạo mới bản ghi và trả về dữ liệu sau khi tạo.
     * Input: Nhận NotificationDTO.CreateRequest request từ caller hoặc request.
     * Output: Trả về NotificationDTO.Response theo kết quả xử lý.
     */
    @Transactional
    public NotificationDTO.Response create(NotificationDTO.CreateRequest request) {
        // Kênh legacy không được tạo announcement: bỏ qua scope phân công, idempotency, rate limit và audit.
        if (request.type() == com.dat.ai_receptionist_web.enums.Notification.NotificationType.ANNOUNCEMENT
                || (request.notificationKey() != null && ANNOUNCEMENT_KEYS.contains(request.notificationKey()))) {
            throw new ApiException(com.dat.ai_receptionist_web.error.code.AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED,
                    "Announcements must be sent through /api/v1/notifications/announcements");
        }
        // Đường HTTP: người dùng không được phát sóng theo role/permission nếu không có quyền gửi toàn tenant.
        var ctx = currentContext();
        boolean broadcast = !safe(request.recipientRoleCodes()).isEmpty() || !safe(request.recipientPermissionCodes()).isEmpty();
        if (broadcast && (ctx == null || !ctx.hasPermission(
                com.dat.ai_receptionist_web.enums.Security.PermissionDefinition.ANNOUNCEMENT_SEND_TENANT.getCode()))) {
            throw new ApiException(com.dat.ai_receptionist_web.error.code.AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED,
                    "Broadcasting by role or permission requires tenant-wide announcement permission");
        }
        return createInternal(request, true, ctx)
                .orElseThrow(() -> new ApiException(NotificationErrorCode.NOTIFICATION_RECIPIENT_REQUIRED));
    }

    /**
     * Tác dụng: Tạo thông báo nếu có ít nhất một người nhận hợp lệ, bỏ qua âm thầm nếu không có.
     */
    @Transactional
    public Optional<NotificationDTO.Response> createIfHasRecipients(NotificationDTO.CreateRequest request) {
        return createInternal(request, false, null);
    }

    private Optional<NotificationDTO.Response> createInternal(NotificationDTO.CreateRequest request,
                                                              boolean requireRecipients,
                                                              com.dat.ai_receptionist_web.service.Security.access.AccessContext sender) {
        UUID tenantId = TenantContext.requireTenantId();
        String occurrenceKey = (request.occurrenceKey() != null && !request.occurrenceKey().isBlank())
                ? request.occurrenceKey().trim()
                : null;
        if (occurrenceKey != null && notificationRepository.existsByTenantIdAndOccurrenceKey(tenantId, occurrenceKey)) {
            log.info("[NOTIFICATION_TRACE] Duplicate occurrence skipped tenantId={} key={} occurrenceKey={}",
                    tenantId, request.notificationKey(), occurrenceKey);
            return Optional.empty();
        }
        List<ResolvedTarget> targets = resolveTargets(request);
        if (targets.isEmpty()) {
            if (requireRecipients) {
                throw new ApiException(NotificationErrorCode.NOTIFICATION_RECIPIENT_REQUIRED);
            }
            return Optional.empty();
        }
        Map<UUID, User> users = indexUsers(targets.stream()
                .map(target -> target.target().recipientUserId())
                .collect(java.util.stream.Collectors.toSet()));
        if (users.size() != targets.stream().map(target -> target.target().recipientUserId()).collect(java.util.stream.Collectors.toSet()).size())
            throw new ApiException(NotificationErrorCode.NOTIFICATION_RECIPIENTS_NOT_FOUND);
        Notification notification = notificationRepository.save(Notification.builder()
                .title(request.title()).body(request.body()).notificationType(request.type())
                .referenceType(request.referenceType()).referenceId(request.referenceId())
                .payload(request.payload())
                .notificationKey(request.notificationKey())
                .occurrenceKey(occurrenceKey)
                .createdByUserId(sender == null ? null : sender.userId())
                .createdByPersonId(sender == null ? null : sender.activePersonId())
                .build());
        List<NotificationRecipient> recipients = targets.stream()
                .map(resolved -> recipientService.createRecipient(
                        notification,
                        users.get(resolved.target().recipientUserId()),
                        resolved.candidateUserPerson() == null ? null : resolved.candidateUserPerson().getPerson(),
                        resolved.target().source(),
                        resolved.candidateUserPerson(),
                        EligibilityResult.ALLOW))
                .toList();
        LocalDateTime queuedAt = LocalDateTime.now();
        recipients.forEach(recipient -> {
            recipient.setPushStatus(AnnouncementPushStatus.PENDING);
            recipient.setPushNextAttemptAt(queuedAt);
            recipient.setPushAttemptLimit(deliveryProperties.getMaxAttempts());
        });
        recipientService.saveAll(recipients);
        log.info("[NOTIFICATION_TRACE] Persisted notification id={} type={} recipients={} referenceType={} referenceId={}",
                notification.getNotificationId(), notification.getNotificationType(), recipients.size(),
                notification.getReferenceType(), notification.getReferenceId());
        deliveryService.signalAfterCommit();
        return Optional.of(notificationMapper.toResponse(notification.getNotificationId(), recipients.size()));
    }

    /**
     * Tác dụng: Cập nhật bản ghi hiện có và trả về dữ liệu sau khi cập nhật.
     * Input: Nhận UUID id, NotificationDTO.UpdateRequest request từ caller hoặc request.
     * Output: Trả về NotificationDTO.Response theo kết quả xử lý.
     */
    @Transactional
    public NotificationDTO.Response update(UUID id, NotificationDTO.UpdateRequest request) {
        Notification notification = find(id);
        rejectAnnouncementMutation(notification);
        notificationMapper.updateEntity(request, notification);
        return notificationMapper.toResponse(notificationRepository.save(notification));
    }

    /**
     * Tác dụng: Xóa hoặc vô hiệu hóa bản ghi theo định danh đầu vào.
     * Input: Nhận UUID id từ caller hoặc request.
     * Output: Không trả về dữ liệu; cập nhật trạng thái hoặc ném lỗi khi xử lý thất bại.
     */
    @Transactional
    public void delete(UUID id) {
        Notification notification = find(id);
        rejectAnnouncementMutation(notification);
        notificationRepository.delete(notification);
    }

    private static final Set<String> ANNOUNCEMENT_KEYS = LegacyAnnouncementGuard.KEYS;

    /** Announcement là bất biến qua kênh legacy: không sửa/xóa (đã có người nhận, thống kê, audit). */
    private static void rejectAnnouncementMutation(Notification notification) {
        if ((notification.getNotificationKey() != null && ANNOUNCEMENT_KEYS.contains(notification.getNotificationKey())) || notification.getPublishStatus() != null
                || notification.getAudienceSpec() != null) {
            throw new ApiException(com.dat.ai_receptionist_web.error.code.AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED,
                    "Announcements cannot be modified through /api/v1/notifications");
        }
    }

    /**
     * Tác dụng: Thực hiện logic resolveRecipients của lớp hiện tại.
     * Input: Nhận NotificationDTO.CreateRequest request từ caller hoặc request.
     * Output: Trả về Set<UUID> theo kết quả xử lý.
     */
    private List<ResolvedTarget> resolveTargets(NotificationDTO.CreateRequest request) {
        UUID tenantId = TenantContext.requireTenantId();
        Map<TargetKey, ResolvedTarget> targets = new LinkedHashMap<>();

        Set<UUID> directUserIds = safe(request.recipientUserIds());
        if (!directUserIds.isEmpty()) {
            Set<UUID> activeTenantUserIds = tenantMembershipRepository.findActiveUserIdsInTenant(tenantId, directUserIds);
            if (!activeTenantUserIds.containsAll(directUserIds)) {
                throw NotificationRecipientService.notEligible(
                        NotificationRecipientEligibilityPolicy.EligibilityResult.DENY);
            }
            directUserIds.forEach(userId -> addTarget(targets,
                    new ResolvedTarget(new ResolvedRecipientTarget(userId, null, TargetSource.DIRECT_USER, AudienceContext.ACCOUNT), null)));
        }

        Set<String> roleCodes = safe(request.recipientRoleCodes());
        if (!roleCodes.isEmpty()) {
            Set<String> normalizedRoles = roleCodes.stream()
                    .map(code -> code.trim().toUpperCase(Locale.ROOT))
                    .collect(java.util.stream.Collectors.toSet());
            Set<UUID> roleUserIds = new LinkedHashSet<>(userRepository.findUserIdsByRoleCodes(tenantId, normalizedRoles));
            if (!roleUserIds.isEmpty()) {
                Set<UUID> activeRoleUserIds = tenantMembershipRepository.findActiveUserIdsInTenant(tenantId, roleUserIds);
                roleUserIds.stream()
                        .filter(activeRoleUserIds::contains)
                        .forEach(userId -> addTarget(targets,
                                new ResolvedTarget(new ResolvedRecipientTarget(userId, null, TargetSource.ROLE, AudienceContext.ACCOUNT), null)));
            }
        }

        Set<String> permissionCodes = safe(request.recipientPermissionCodes());
        if (!permissionCodes.isEmpty()) {
            Set<String> normalizedPermissions = permissionCodes.stream()
                    .map(code -> code.trim().toUpperCase(Locale.ROOT))
                    .collect(java.util.stream.Collectors.toSet());
            Set<UUID> permissionUserIds = new LinkedHashSet<>(
                    userRepository.findUserIdsByPermissionCodes(tenantId, normalizedPermissions));
            if (!permissionUserIds.isEmpty()) {
                Set<UUID> activePermUserIds = tenantMembershipRepository.findActiveUserIdsInTenant(tenantId, permissionUserIds);
                permissionUserIds.stream()
                        .filter(activePermUserIds::contains)
                        .forEach(userId -> addTarget(targets,
                                new ResolvedTarget(new ResolvedRecipientTarget(userId, null, TargetSource.PERMISSION, AudienceContext.ACCOUNT), null)));
            }
        }
        resolvePersonTargets(request, tenantId, targets);
        return List.copyOf(targets.values());
    }

    private void resolvePersonTargets(NotificationDTO.CreateRequest request,
                                      UUID tenantId,
                                      Map<TargetKey, ResolvedTarget> targets) {
        Set<UUID> personIds = safe(request.recipientPersonIds());
        if (personIds.isEmpty()) {
            return;
        }
        List<UserPerson> candidates = userPersonRepository.findActiveByPersonIdsAndTenantId(personIds, tenantId);
        for (UserPerson candidate : candidates) {
            EligibilityResult result = eligibilityPolicy.decide(new NotificationRecipientEligibilityPolicy.Request(
                    request.type(),
                    request.referenceType(),
                    request.referenceId(),
                    TargetSource.PERSON,
                    candidate.getRelationshipType(),
                    candidate,
                    AudienceContext.PERSON));
            if (result == EligibilityResult.UNSUPPORTED) {
                throw NotificationRecipientService.notEligible(result);
            }
            if (result == EligibilityResult.DENY) {
                continue;
            }
            addTarget(targets, new ResolvedTarget(
                    new ResolvedRecipientTarget(
                            candidate.getUser().getUserId(),
                            candidate.getPerson().getPersonId(),
                            TargetSource.PERSON,
                            AudienceContext.PERSON),
                    candidate));
        }
    }

    private void addTarget(Map<TargetKey, ResolvedTarget> targets, ResolvedTarget resolved) {
        ResolvedRecipientTarget target = resolved.target();
        targets.putIfAbsent(new TargetKey(target.recipientUserId(), target.contextPersonId()), resolved);
    }

    private Map<UUID, User> indexUsers(Set<UUID> userIds) {
        Map<UUID, User> users = new HashMap<>();
        userRepository.findAllById(userIds).forEach(user -> users.put(user.getUserId(), user));
        return users;
    }

    /**
     * Tác dụng: Thực hiện logic safe của lớp hiện tại.
     * Input: Nhận Set<T> values từ caller hoặc request.
     * Output: Trả về Set<T> theo kết quả xử lý.
     */
    private <T> Set<T> safe(Set<T> values) {
        return values == null ? Set.of() : values;
    }

    /**
     * Tác dụng: Tìm và trả về dữ liệu nội bộ theo điều kiện đầu vào.
     * Input: Nhận UUID id từ caller hoặc request.
     * Output: Trả về Notification theo kết quả xử lý.
     */
    private Notification find(UUID id) {
        Notification notification = notificationRepository.findById(id)
                .orElseThrow(() -> new ApiException(NotificationErrorCode.NOTIFICATION_NOT_FOUND));
        UUID tenantId = TenantContext.requireTenantId();
        if (notification.getTenantId() != null && !tenantId.equals(notification.getTenantId())) {
            throw new ApiException(NotificationErrorCode.NOTIFICATION_NOT_FOUND);
        }
        return notification;
    }

    private record TargetKey(UUID recipientUserId, UUID contextPersonId) {
    }

    private record ResolvedTarget(ResolvedRecipientTarget target, UserPerson candidateUserPerson) {
    }
}


