package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.config.AnnouncementProperties;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Notification.Notification;
import com.dat.ai_receptionist_web.domain.Notification.NotificationRecipient;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.dto.Notification.AnnouncementDTO.*;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementAudienceType;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementPublishStatus;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementPushStatus;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementTargetType;
import com.dat.ai_receptionist_web.enums.Notification.NotificationRecipientStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.AnnouncementErrorCode;
import com.dat.ai_receptionist_web.repository.Notification.AnnouncementDeliveryRepository;
import com.dat.ai_receptionist_web.repository.Notification.AnnouncementQueryRepository;
import com.dat.ai_receptionist_web.repository.Notification.AnnouncementQueryRepository.TargetInfo;
import com.dat.ai_receptionist_web.repository.Notification.AnnouncementReadRepository;
import com.dat.ai_receptionist_web.repository.Notification.AnnouncementReadRepository.HistoryFilter;
import com.dat.ai_receptionist_web.repository.Notification.NotificationRecipientRepository;
import com.dat.ai_receptionist_web.repository.Notification.NotificationRepository;
import com.dat.ai_receptionist_web.service.Notification.AnnouncementAccessPolicy.TargetKey;
import com.dat.ai_receptionist_web.service.Notification.AnnouncementPushPlanner.UserPush;
import com.dat.ai_receptionist_web.service.Notification.AnnouncementTargetResolver.RecipientKey;
import com.dat.ai_receptionist_web.service.Notification.AnnouncementTargetResolver.Resolution;
import com.dat.ai_receptionist_web.service.Notification.engine.GenericNotificationCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine.PreparedNotification;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Điều phối duy nhất cho Manual Announcement: validate → authorize → resolve (dùng chung preview/send) →
 * lưu notification + recipient + delivery state trong MỘT transaction → worker nền đẩy push.
 * Nội dung hiển thị render từ YAML template qua NotificationEngine.prepare (không hardcode title/body).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AnnouncementService {
    static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final Pattern HTML_TAG = Pattern.compile("<\\s*/?\\s*[a-zA-Z!][^>]*>");
    private static final String URGENT_PREFIX = "Khẩn: ";

    private final AnnouncementProperties properties;
    private final CurrentAccessContextResolver accessContextResolver;
    private final AnnouncementAccessPolicy accessPolicy;
    private final AnnouncementTargetResolver resolver;
    private final AnnouncementPushPlanner pushPlanner;
    private final AnnouncementQueryRepository queries;
    private final AnnouncementReadRepository readRepository;
    private final AnnouncementDeliveryRepository deliveryRepository;
    private final NotificationRepository notificationRepository;
    private final NotificationRecipientRepository recipientRepository;
    private final NotificationEngine notificationEngine;
    private final PlatformTransactionManager transactionManager;
    private final ObjectMapper objectMapper;
    private final NotificationDeliveryService deliveryService;
    private final AnnouncementPreviewTokenService previewTokens;

    @PersistenceContext
    private EntityManager em;

    @org.springframework.beans.factory.annotation.Autowired
    private com.dat.ai_receptionist_web.repository.Notification.AnnouncementActionLogRepository actionLogRepository;

    @org.springframework.beans.factory.annotation.Autowired
    private com.dat.ai_receptionist_web.repository.Notification.NotificationReminderStateRepository reminderStateRepository;

    static final String REMIND_STATE_KEY = "ANNOUNCEMENT_REMIND";
    static final String REMIND_ACTION = "REMIND";

    private record Plan(AccessContext ctx, UUID tenantId, String title, String body, boolean urgent, UUID clientRequestId,
                        String fingerprint, Resolution resolution, Optional<Notification> existing) {
    }

    // ------------------------------------------------------------------ capabilities / targets

    public Capabilities capabilities() {
        return accessPolicy.capabilities(accessContextResolver.current());
    }

    /**
     * Capabilities + (tùy chọn) quyền trên một target cụ thể. {@code targetType} và {@code targetId} cùng tùy chọn;
     * TENANT không cần id. Không có permission nào liên quan ⇒ targetAccess bị từ chối mà không tra cứu DB.
     */
    @Transactional(readOnly = true)
    public Capabilities capabilities(AnnouncementTargetType targetType, String targetId) {
        AccessContext ctx = accessContextResolver.current();
        Capabilities caps = accessPolicy.capabilities(ctx);
        boolean hasId = targetId != null && !targetId.isBlank();
        if (targetType == null && !hasId) {
            return caps;
        }
        if (targetType == null) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET, "targetType is required with targetId");
        }
        return caps.withTargetAccess(evaluateTargets(ctx, List.of(new TargetRef(targetType, targetId))).get(0));
    }

    /**
     * Kiểm tra hàng loạt (dry-run) quyền gửi tới các target mà KHÔNG tạo gì. Một bộ truy vấn batch cho cả danh sách,
     * không lộ thông tin cross-tenant; target không tồn tại và ngoài phạm vi giống hệt nhau (ANNOUNCEMENT_ACCESS_DENIED).
     */
    @Transactional(readOnly = true)
    public ValidateTargetsResponse validateTargets(ValidateTargetsRequest request) {
        AccessContext ctx = accessContextResolver.current();
        accessPolicy.requireCanSendAny(ctx);
        List<TargetRef> refs = request == null ? null : request.targets();
        if (refs == null || refs.isEmpty()) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET, "At least one target is required");
        }
        if (refs.size() > properties.getMaxTargets()) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_TARGET_LIMIT_EXCEEDED);
        }
        requireNoNullTargets(refs);
        Capabilities caps = accessPolicy.capabilities(ctx);
        return new ValidateTargetsResponse(caps.canSend(), caps.canSendUrgent(), caps.allowedAudienceTypes(),
                evaluateTargets(ctx, refs));
    }

    private static final String DENIED = AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED.code();

    private List<TargetAccess> evaluateTargets(AccessContext ctx, List<TargetRef> refs) {
        UUID tenantId = TenantContext.requireTenantId();
        LocalDate today = LocalDate.now(ZONE);
        // Không có permission liên quan ⇒ từ chối đồng loạt, KHÔNG tra cứu target.
        if (!accessPolicy.canSendAny(ctx) && !accessPolicy.canReadOwn(ctx)) {
            return refs.stream().map(r -> denied(r.type(), r.id(), DENIED)).toList();
        }
        Capabilities caps = accessPolicy.capabilities(ctx);
        List<TargetKey> keys = new ArrayList<>(refs.size());
        for (TargetRef ref : refs) {
            try {
                keys.add(resolver.normalizeOne(ref, tenantId));
            } catch (ApiException e) {
                keys.add(null); // sai cú pháp: chỉ là lỗi định dạng, không liên quan tồn tại
            }
        }
        List<TargetKey> valid = keys.stream().filter(Objects::nonNull).distinct().toList();
        Set<TargetKey> sendable = accessPolicy.sendableTargets(ctx, valid, today);
        Set<TargetKey> readable = accessPolicy.readableTargets(ctx, valid, today);
        Set<TargetKey> candidates = new LinkedHashSet<>(sendable);
        candidates.addAll(readable);
        Map<TargetKey, TargetInfo> found = candidates.isEmpty() ? Map.of() : resolver.describeLenient(candidates, tenantId, null);
        List<TargetAccess> out = new ArrayList<>(refs.size());
        for (int i = 0; i < refs.size(); i++) {
            TargetKey key = keys.get(i);
            if (key == null) {
                out.add(denied(refs.get(i).type(), refs.get(i).id(), AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET.code()));
                continue;
            }
            TargetInfo info = found.get(key);
            boolean canSend = info != null && sendable.contains(key);
            boolean canRead = info != null && readable.contains(key);
            out.add(new TargetAccess(key.type(), key.id(), canSend || canRead ? info.displayName() : null, canSend, canSend,
                    canRead, canSend ? audiencesFor(key.type(), caps.allowedAudienceTypes()) : Set.of(),
                    canSend ? null : DENIED));
        }
        return out;
    }

    private static TargetAccess denied(AnnouncementTargetType type, String id, String code) {
        return new TargetAccess(type, id, null, false, false, false, Set.of(), code);
    }

    @Transactional(readOnly = true)
    public PageResponse<TargetOption> targets(AnnouncementTargetType type, String keyword, Long branchId, UUID courseId,
                                              UUID courseScheduleId, LocalDate from, LocalDate to, int page, int size) {
        AccessContext ctx = accessContextResolver.current();
        Capabilities caps = accessPolicy.capabilities(ctx);
        if (!caps.canSend() || type == null || !caps.allowedTargetTypes().contains(type)) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        }
        int safeSize = clampSize(size);
        int safePage = Math.max(page, 0);
        LocalDate today = LocalDate.now(ZONE);
        Set<AnnouncementAudienceType> audiences = audiencesFor(type, caps.allowedAudienceTypes());
        if (type == AnnouncementTargetType.TENANT) {
            TargetOption tenant = option(TargetInfo.builder().type(type).id(TenantContext.requireTenantId().toString())
                    .displayName("Toàn trung tâm").build(), audiences);
            return page(List.of(tenant), safePage, safeSize, 1);
        }
        var result = queries.listTargets(type, keyword, branchId, courseId, courseScheduleId, from, to,
                accessPolicy.listingRestriction(ctx, today), today, safePage, safeSize);
        // Người gửi theo phân công: kiểm tra lại từng item của trang theo ĐÚNG điều kiện send (vd. CLASS_SESSION phải
        // nằm trong khoảng ngày phân công) để không hiển thị selectable rồi mới bị 403 khi gửi.
        Set<TargetKey> sendable = null;
        if (!accessPolicy.canSendTenant(ctx) && !result.content().isEmpty()) {
            List<TargetKey> pageKeys = result.content().stream().map(i -> new TargetKey(i.type(), i.id())).toList();
            sendable = accessPolicy.sendableTargets(ctx, pageKeys, today);
        }
        final Set<TargetKey> allowed = sendable;
        List<TargetOption> content = result.content().stream().map((TargetInfo i) -> {
            TargetOption o = option(i, audiences);
            if (allowed != null && o.selectable() && !allowed.contains(new TargetKey(i.type(), i.id()))) {
                return o.withSelectable(false, "OUT_OF_ASSIGNMENT_SCOPE");
            }
            return o;
        }).toList();
        return page(content, safePage, safeSize, result.total());
    }

    private static TargetOption option(TargetInfo i, Set<AnnouncementAudienceType> audiences) {
        boolean directType = i.type() == AnnouncementTargetType.USER || i.type() == AnnouncementTargetType.ROLE;
        boolean selectable = directType || !audiences.isEmpty();
        return new TargetOption(i.type(), i.id(), i.displayName(), i.description(), i.branchId(), i.branchName(),
                i.courseId(), i.courseName(), audiences, i.status(), i.weekday(), i.startTime(), i.endTime(),
                i.sessionDate(), i.sessionStatus(), i.courseScheduleId(), i.branchAddress(), i.studentCode(),
                i.roleCode(), selectable, selectable ? null : "NO_ALLOWED_AUDIENCE");
    }

    // ------------------------------------------------------------------ preview / send

    public PreviewResponse preview(Request request) {
        Plan plan = readTx().execute(s -> buildPlan(request, false));
        Resolution r = plan.resolution();
        if (r.recipients().isEmpty()) {
            return emptyPreview(r);
        }
        Map<UUID, UserPush> push = readTx().execute(s -> pushPlanner.plan(plan.tenantId(), r.uniqueUserIds(), LocalDateTime.now()));
        PreviewResponse response = toPreview(r, push);
        // Token chỉ cho preview gửi được; tắt (thiếu secret) ⇒ previewToken=null và luồng legacy tiếp tục.
        // Token gắn với clientRequestId: preview PHẢI mang clientRequestId (UUID) thì mới được cấp token.
        return previewTokens.issue(plan.tenantId(), plan.ctx().userId(), plan.ctx().activePersonId(),
                        optionalClientRequestId(request.clientRequestId()), plan.fingerprint(), recipientSetHash(r))
                .map(t -> response.withToken(t.token(), t.expiresAt())).orElse(response);
    }

    public SendResponse send(Request request) {
        return doSend(request, accessContextResolver.current(), true);
    }

    /**
     * Đường gửi DUY NHẤT dùng chung cho gửi tức thời và hẹn giờ (không nhân đôi logic). {@code ctx} do worker dựng lại
     * từ quyền/phân công HIỆN TẠI của người tạo; hẹn giờ không có preview token nên bỏ kiểm tra token.
     */
    public SendResponse sendScheduled(AccessContext ctx, Request request) {
        return doSend(request, ctx, false);
    }

    /** Kiểm tra lúc tạo/sửa lịch: quyền + phạm vi + có người nhận. Trả số tài khoản hiện tại (chỉ để tham khảo). */
    public ScheduleCheck checkSchedulable(AccessContext ctx, Request request) {
        Plan plan = readTx().execute(s -> buildPlan(request, false, ctx, false));
        if (plan.resolution().recipients().isEmpty()) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_NO_RECIPIENTS);
        }
        return new ScheduleCheck(plan.resolution().uniqueUserIds().size(), recipientSetHash(plan.resolution()));
    }

    /** Số tài khoản người nhận hiện tại + hash tập người nhận (lưu cùng lịch để phát hiện tập đổi lớn lúc chạy). */
    public record ScheduleCheck(int accountCount, String recipientSetHash) {
    }

    private SendResponse doSend(Request request, AccessContext callerCtx, boolean enforceToken) {
        Plan plan = readTx().execute(s -> buildPlan(request, true, callerCtx, enforceToken));
        if (plan.existing().isPresent()) {
            return replay(plan.existing().get());
        }
        if (plan.resolution().recipients().isEmpty()) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_NO_RECIPIENTS);
        }
        long started = System.nanoTime();
        try {
            SendResponse response = new TransactionTemplate(transactionManager).execute(s -> {
                // 1) Tuần tự hóa các lần gửi của cùng một người gửi: rate limit kiểm tra + ghi trở thành atomic.
                notificationRepository.lockSenderRateWindow("announcement.send:" + plan.tenantId() + ":" + plan.ctx().userId());
                // 2) Request trùng clientRequestId vừa thắng trong lúc chờ khóa ⇒ replay (không tính rate limit).
                Optional<Notification> winner = findExisting(plan.tenantId(), plan.ctx().userId(), plan.clientRequestId());
                if (winner != null && winner.isPresent()) {
                    if (!plan.fingerprint().equals(winner.get().getRequestFingerprint())) {
                        throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_IDEMPOTENCY_CONFLICT);
                    }
                    return replay(winner.get());
                }
                // 3) Kiểm tra lại quyền + phạm vi phân công TRONG transaction ghi (đóng khoảng TOCTOU với buildPlan).
                accessPolicy.requireCanSend(plan.ctx(), plan.resolution().targetKeys(), plan.resolution().audiences(),
                        plan.urgent(), LocalDate.now(ZONE));
                // 4) Rate limit sau khi đã giữ khóa.
                enforceRateLimit(plan);
                SendResponse persisted = persist(plan);
                deliveryService.signalAfterCommit();
                return persisted;
            });
            if (response != null && !response.idempotentReplay()) {
                log.info("[ANNOUNCEMENT] created announcementId={} tenantId={} sender={} targets={} recipients={} accounts={} elapsedMs={}",
                        response.announcementId(), plan.tenantId(), plan.ctx().userId(), plan.resolution().targetKeys().size(),
                        response.recipientCount(), response.uniqueAccountCount(), (System.nanoTime() - started) / 1_000_000);
            }
            return response;
        } catch (ApiException e) {
            throw e;
        } catch (RuntimeException e) {
            // Race trên unique index (tenant, sender, clientRequestId): request song song thắng trước.
            Optional<Notification> winner = readTx().execute(s -> findExisting(plan.tenantId(), plan.ctx().userId(), plan.clientRequestId()));
            if (winner != null && winner.isPresent()) {
                if (!plan.fingerprint().equals(winner.get().getRequestFingerprint())) {
                    throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_IDEMPOTENCY_CONFLICT);
                }
                return replay(winner.get());
            }
            throw e;
        }
    }

    /** Phục hồi sau timeout: tra cứu send theo clientRequestId của CHÍNH người gửi trong tenant hiện tại. */
    @Transactional(readOnly = true)
    public RequestStatusResponse requestStatus(UUID clientRequestId) {
        AccessContext ctx = accessContextResolver.current();
        accessPolicy.requireCanSendAny(ctx);
        Notification n = findExisting(TenantContext.requireTenantId(), ctx.userId(), clientRequestId)
                .filter(x -> x.getNotificationKey() != null && AnnouncementReadRepository.KEYS.contains(x.getNotificationKey()))
                .orElseThrow(() -> new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_NOT_FOUND));
        long[] totals = readRepository.recipientTotals(n.getNotificationId());
        return new RequestStatusResponse(clientRequestId, n.getNotificationId(), n.getNotificationId(),
                n.getPublishStatus() == null ? AnnouncementPublishStatus.COMPLETED : n.getPublishStatus(),
                (int) totals[0], (int) totals[1]);
    }

    private Plan buildPlan(Request request, boolean forSend) {
        return buildPlan(request, forSend, accessContextResolver.current(), true);
    }

    private Plan buildPlan(Request request, boolean forSend, AccessContext ctx, boolean enforceToken) {
        UUID tenantId = TenantContext.requireTenantId();
        boolean hasLegacy = (request.userIds() != null && !request.userIds().isEmpty())
                || (request.roleCodes() != null && !request.roleCodes().isEmpty());
        boolean hasTargets = request.targets() != null && !request.targets().isEmpty();
        if (request.targets() != null) {
            requireNoNullTargets(request.targets());
        }
        if (hasLegacy && hasTargets) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET,
                    "Do not combine targets with deprecated userIds/roleCodes");
        }
        boolean legacy = hasLegacy;
        String title = request.title() == null ? "" : request.title().trim();
        String body = request.body() == null ? "" : request.body().trim();
        validateContent(title, body, request.urgent());

        List<TargetRef> refs = legacy ? legacyTargets(request) : request.targets();
        List<TargetKey> keys = resolver.normalize(refs, tenantId);
        Set<AnnouncementAudienceType> audiences = audiencesOrDefault(request.audiences(), keys);

        LocalDate today = LocalDate.now(ZONE);
        // Quyền TRƯỚC khi tra cứu target: không tạo oracle tồn tại (not-found ≡ out-of-scope ≡ 403).
        accessPolicy.requireCanSend(ctx, keys, audiences, request.urgent(), today);
        List<TargetView> views = resolver.describe(keys, tenantId, null);
        Resolution resolution = resolver.resolve(keys, views, audiences, tenantId, today);

        UUID clientRequestId = null;
        Optional<Notification> existing = Optional.empty();
        String fingerprint = fingerprint(title, body, request.urgent(), keys, audiences);
        if (forSend) {
            clientRequestId = parseClientRequestId(request.clientRequestId(), legacy);
            existing = findExisting(tenantId, ctx.userId(), clientRequestId);
            if (existing.isPresent() && !fingerprint.equals(existing.get().getRequestFingerprint())) {
                throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_IDEMPOTENCY_CONFLICT);
            }
            if (existing.isEmpty()) {
                // Replay đã xử lý ở trên (bỏ qua token). Request mới: kiểm tra token trước khi cho phép tạo.
                if (enforceToken) {
                    verifyPreviewToken(request.previewToken(), ctx, tenantId, clientRequestId, fingerprint, resolution);
                }
            }
        }
        return new Plan(ctx, tenantId, title, body, request.urgent(), clientRequestId, fingerprint, resolution, existing);
    }

    private static void requireNoNullTargets(List<TargetRef> refs) {
        for (TargetRef r : refs) {
            if (r == null || r.type() == null) {
                throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET, "Target entries must not be null");
            }
        }
    }

    static UUID optionalClientRequestId(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private void verifyPreviewToken(String token, AccessContext ctx, UUID tenantId, UUID clientRequestId, String fingerprint, Resolution resolution) {
        if (token == null || token.isBlank()) {
            if (properties.isRequirePreviewToken()) {
                throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_REQUIRED);
            }
            return; // legacy: không token
        }
        var claims = previewTokens.verify(token.trim(), tenantId, ctx.userId(), ctx.activePersonId(), clientRequestId, fingerprint);
        if (!claims.recipientSetHash().equals(recipientSetHash(resolution))) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_PREVIEW_CHANGED);
        }
    }

    /** Hash xác định của tập người nhận (userId|contextPersonId|audiences, sắp xếp) dùng cho preview token. */
    static String recipientSetHash(Resolution r) {
        List<String> lines = r.recipients().entrySet().stream().map(e -> e.getKey().userId() + "|"
                + (e.getKey().contextPersonId() == null ? "-" : e.getKey().contextPersonId()) + "|"
                + String.join(",", e.getValue().stream().map(Enum::name).sorted().toList())).sorted().toList();
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(String.join("\n", lines).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private SendResponse persist(Plan plan) {
        Resolution r = plan.resolution();
        LocalDateTime now = LocalDateTime.now();
        NotificationEventCode event = plan.urgent() ? NotificationEventCode.URGENT_ANNOUNCEMENT
                : NotificationEventCode.MANUAL_ANNOUNCEMENT;
        String referenceId = plan.clientRequestId().toString();
        Set<UUID> userIds = r.uniqueUserIds();
        PreparedNotification prepared = notificationEngine.prepare(new GenericNotificationCommand(
                        event, null, referenceId, event.name() + ":" + plan.ctx().userId() + ":" + referenceId,
                        NotificationRecipients.users(userIds),
                        Map.of("announcementTitle", plan.title(), "announcementBody", plan.body()),
                        Map.of(), null))
                .orElseThrow(() -> new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED,
                        "Announcements are disabled for this tenant"));

        Notification notification = notificationRepository.save(Notification.builder()
                .title(prepared.title()).body(prepared.body()).notificationType(prepared.type())
                .referenceType(prepared.referenceType()).referenceId(prepared.referenceId())
                .payload(prepared.payload()).notificationKey(prepared.notificationKey())
                .occurrenceKey(prepared.occurrenceKey())
                .createdByUserId(plan.ctx().userId()).createdByPersonId(plan.ctx().activePersonId())
                .audienceSpec(audienceSpecJson(r, now)).clientRequestId(plan.clientRequestId())
                .requestFingerprint(plan.fingerprint()).publishedAt(now)
                .publishStatus(AnnouncementPublishStatus.QUEUED).build());

        Map<UUID, UserPush> push = pushPlanner.plan(plan.tenantId(), userIds, now);
        Set<UUID> leadAssigned = new HashSet<>();
        List<NotificationRecipient> rows = new ArrayList<>(r.recipients().size());
        // Recipient không có context đứng đầu để recipient dẫn đầu (mang push của tài khoản) ổn định.
        List<Map.Entry<RecipientKey, EnumSet<AnnouncementAudienceType>>> ordered = new ArrayList<>(r.recipients().entrySet());
        ordered.sort(Comparator.comparing((Map.Entry<RecipientKey, EnumSet<AnnouncementAudienceType>> e) -> e.getKey().contextPersonId() != null)
                .thenComparing(e -> String.valueOf(e.getKey().contextPersonId())));
        int pending = 0;
        for (var entry : ordered) {
            RecipientKey key = entry.getKey();
            boolean lead = leadAssigned.add(key.userId());
            UserPush userPush = push.get(key.userId());
            AnnouncementPushStatus status;
            String code = null;
            if (!lead) {
                status = AnnouncementPushStatus.COALESCED;
            } else if (userPush == null || !userPush.pushEnabled()) {
                status = AnnouncementPushStatus.SKIPPED;
                code = "PUSH_DISABLED";
            } else if (userPush.tokens().isEmpty()) {
                status = AnnouncementPushStatus.SKIPPED;
                code = "NO_DEVICE";
            } else {
                status = AnnouncementPushStatus.PENDING;
                pending++;
            }
            rows.add(NotificationRecipient.builder()
                    .notification(notification)
                    .recipientUser(em.getReference(User.class, key.userId()))
                    .contextPerson(key.contextPersonId() == null ? null : em.getReference(Person.class, key.contextPersonId()))
                    .read(false)
                    .notificationRecipientStatus(NotificationRecipientStatus.PENDING)
                    .audienceTypes(joinAudiences(entry.getValue()))
                    .pushStatus(status).pushLastErrorCode(code)
                    .pushAttemptLimit(properties.getMaxAttempts())
                    .pushNextAttemptAt(status == AnnouncementPushStatus.PENDING ? now : null)
                    .build());
        }
        recipientRepository.saveAll(rows);
        if (pending == 0) {
            notification.setPublishStatus(AnnouncementPublishStatus.COMPLETED);
            notification.setPublishCompletedAt(now);
        }
        return new SendResponse(notification.getNotificationId(), notification.getNotificationId(),
                notification.getPublishStatus(), rows.size(), userIds.size(), pending, now, false, true);
    }

    private SendResponse replay(Notification n) {
        long[] totals = readTx().execute(s -> readRepository.recipientTotals(n.getNotificationId()));
        Map<String, Long> counts = readTx().execute(s -> readRepository.pushStatusCounts(n.getNotificationId()));
        long eligible = counts.getOrDefault("PENDING", 0L) + counts.getOrDefault("PROCESSING", 0L)
                + counts.getOrDefault("ACCEPTED", 0L) + counts.getOrDefault("FAILED", 0L);
        return new SendResponse(n.getNotificationId(), n.getNotificationId(), n.getPublishStatus(), (int) totals[0],
                (int) totals[1], (int) eligible, n.getPublishedAt(), true, true);
    }

    private Optional<Notification> findExisting(UUID tenantId, UUID senderId, UUID clientRequestId) {
        return notificationRepository.findByTenantIdAndCreatedByUserIdAndClientRequestId(tenantId, senderId, clientRequestId);
    }

    private void enforceRateLimit(Plan plan) {
        long recent = notificationRepository.countByTenantIdAndCreatedByUserIdAndPublishedAtAfter(plan.tenantId(),
                plan.ctx().userId(), LocalDateTime.now().minusMinutes(properties.getRateLimitWindowMinutes()));
        if (recent >= properties.getRateLimitPerWindow()) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_RATE_LIMIT_EXCEEDED);
        }
    }

    // ------------------------------------------------------------------ history / detail / recipients

    @Transactional(readOnly = true)
    public PageResponse<HistoryItem> history(String keyword, AnnouncementTargetType targetType, String targetId, UUID senderUserId,
                                             AnnouncementPublishStatus status, Boolean urgent, LocalDate fromDate,
                                             LocalDate toDate, int page, int size, String sort) {
        AccessContext ctx = accessContextResolver.current();
        accessPolicy.requireCanRead(ctx);
        boolean all = accessPolicy.canReadAll(ctx);
        int safeSize = clampSize(size);
        int safePage = Math.max(page, 0);
        // Lọc target: enum đã được Spring validate (400 nếu sai); id (nếu có) được chuẩn hóa cú pháp theo loại target.
        String filterType = null;
        String filterId = null;
        if (targetType != null) {
            filterType = targetType.name();
            if (targetId != null && !targetId.isBlank()) {
                filterId = resolver.normalizeOne(new TargetRef(targetType, targetId), TenantContext.requireTenantId()).id();
            }
        } else if (targetId != null && !targetId.isBlank()) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET, "targetType is required with targetId");
        }
        var result = readRepository.history(new HistoryFilter(keyword, filterType, filterId, senderUserId, status, urgent,
                        fromDate == null ? null : fromDate.atStartOfDay(),
                        toDate == null ? null : toDate.plusDays(1).atStartOfDay(), all ? null : ctx.userId()),
                safePage, safeSize, sort != null && sort.toLowerCase(Locale.ROOT).endsWith(",asc"));
        Set<UUID> personIds = new HashSet<>();
        Set<UUID> userIds = new HashSet<>();
        result.content().forEach(r -> {
            if (r.senderPersonId() != null) personIds.add(r.senderPersonId());
            if (r.senderUserId() != null) userIds.add(r.senderUserId());
        });
        Map<UUID, String> personNames = readRepository.personNames(personIds);
        Map<UUID, String> userNames = readRepository.userNames(userIds);
        List<HistoryItem> items = result.content().stream().map(r -> new HistoryItem(r.id(), r.title(),
                "URGENT_ANNOUNCEMENT".equals(r.key()),
                sender(r.senderUserId(), r.senderPersonId(), personNames, userNames), targetSummary(r.audienceSpec()),
                r.status() == null ? AnnouncementPublishStatus.COMPLETED : r.status(), r.recipients(), r.accounts(), r.read(),
                r.accepted(), r.failed(), r.publishedAt(), r.revokedAt())).toList();
        return page(items, safePage, safeSize, result.total());
    }

    @Transactional(readOnly = true)
    public Detail detail(UUID id) {
        AccessContext ctx = accessContextResolver.current();
        Notification n = loadVisible(id, ctx);
        enforceCurrentScope(n, ctx);
        long[] totals = readRepository.recipientTotals(id);
        Map<String, Long> push = readRepository.pushStatusCounts(id);
        long pushTotal = push.entrySet().stream().filter(e -> !"COALESCED".equals(e.getKey())).mapToLong(Map.Entry::getValue).sum();
        double rate = totals[0] == 0 ? 0.0 : Math.round(totals[2] * 1000.0 / totals[0]) / 10.0;
        Statistics stats = new Statistics(totals[0], totals[1], totals[2], totals[0] - totals[2], rate,
                new PushStats("ACCOUNT", pushTotal, push.getOrDefault("PENDING", 0L), push.getOrDefault("PROCESSING", 0L),
                        push.getOrDefault("ACCEPTED", 0L), push.getOrDefault("FAILED", 0L), push.getOrDefault("SKIPPED", 0L)));
        Map<UUID, String> personNames = n.getCreatedByPersonId() == null ? Map.of()
                : readRepository.personNames(List.of(n.getCreatedByPersonId()));
        Map<UUID, String> userNames = n.getCreatedByUserId() == null ? Map.of()
                : readRepository.userNames(List.of(n.getCreatedByUserId()));
        JsonNode spec = parseSpec(n.getAudienceSpec());
        List<TargetView> targets = new ArrayList<>();
        List<AnnouncementAudienceType> audiences = new ArrayList<>();
        if (spec != null) {
            spec.path("targets").forEach(t -> targets.add(new TargetView(
                    AnnouncementTargetType.valueOf(t.path("type").asText()), t.path("id").asText(null), t.path("displayName").asText(null))));
            spec.path("audiences").forEach(a -> audiences.add(AnnouncementAudienceType.valueOf(a.asText())));
        }
        return new Detail(id, id, n.getTitle(), n.getBody(), "URGENT_ANNOUNCEMENT".equals(n.getNotificationKey()),
                n.getPublishStatus() == null ? AnnouncementPublishStatus.COMPLETED : n.getPublishStatus(),
                sender(n.getCreatedByUserId(), n.getCreatedByPersonId(), personNames, userNames), targets, audiences, stats,
                n.getPublishedAt() == null ? n.getCreatedAt() : n.getPublishedAt(), n.getPublishCompletedAt(),
                actions(ctx, n), lifecycle(n));
    }

    private record RemindState(boolean can, LocalDateTime next, int count, int max) {
    }

    /** Trạng thái nhắc tính ở server: quyền + chưa thu hồi + đã phát hành xong + còn người chưa đọc + cooldown + trần số lần. */
    private RemindState remindState(AccessContext ctx, Notification n) {
        int max = properties.getRemind().getMaxCount();
        if (!accessPolicy.canRemind(ctx)) {
            return new RemindState(false, null, 0, 0);
        }
        var state = reminderStateRepository.findByTenantIdAndNotificationKeyAndBusinessEntityId(
                n.getTenantId(), REMIND_STATE_KEY, n.getNotificationId());
        int count = state.map(s -> s.getReminderCount()).orElse(0);
        LocalDateTime next = state.map(s -> s.getNextDueAt()).filter(t -> t != null && t.isAfter(LocalDateTime.now())).orElse(null);
        long[] totals = readRepository.recipientTotals(n.getNotificationId());
        boolean can = n.getRevokedAt() == null && isFullyPublished(n) && totals[0] - totals[2] > 0
                && count < max && next == null && storedSendScopeOk(n, ctx);
        return new RemindState(can, next, count, max);
    }

    private static boolean isFullyPublished(Notification n) {
        return n.getPublishedAt() != null && n.getPublishStatus() != null
                && n.getPublishStatus() != AnnouncementPublishStatus.QUEUED
                && n.getPublishStatus() != AnnouncementPublishStatus.PROCESSING;
    }

    // ------------------------------------------------------------------ remind unread

    /**
     * Nhắc người CHƯA ĐỌC bằng push (khác retry: retry gửi lại push LỖI cho cùng đợt). Không tạo inbox mới: xếp lại hàng
     * đợi dòng dẫn đầu của mỗi tài khoản còn chưa đọc (kiểm tra lại lúc xử lý, tôn trọng preferences ở worker).
     * Idempotent theo (announcement, clientRequestId); cooldown và trần số lần lấy từ cấu hình; serialize bằng khóa dòng.
     */
    @Transactional
    public RemindResponse remindUnread(UUID id, RemindRequest request) {
        AccessContext ctx = accessContextResolver.current();
        if (!accessPolicy.canRemind(ctx)) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        }
        Notification n = loadVisible(id, ctx);
        enforceCurrentScope(n, ctx);
        requireStoredSendScope(n, ctx);
        UUID crid = optionalClientRequestId(request == null ? null : request.clientRequestId());
        if (crid == null) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_CONTENT, "clientRequestId (UUID) is required");
        }
        if (request.channel() != null && !"PUSH".equalsIgnoreCase(request.channel())) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_CONTENT, "Only channel PUSH is supported");
        }
        // Khóa dòng announcement: tuần tự hóa mọi lần nhắc (cooldown/trần/idempotency không bị race giữa các instance).
        em.lock(n, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        em.refresh(n);
        var logged = actionLogRepository.findByTenantIdAndNotificationIdAndActionAndClientRequestId(
                n.getTenantId(), id, REMIND_ACTION, crid);
        if (logged.isPresent()) {
            return remindResponse(id, crid, logged.get().getAffectedAccountCount(), logged.get().getSequenceNo(),
                    logged.get().getCreatedAt(), true);
        }
        if (n.getRevokedAt() != null) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_REVOKED);
        }
        if (!isFullyPublished(n)) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_REMIND_NOTHING_TO_SEND,
                    "The announcement is still being published");
        }
        LocalDateTime now = LocalDateTime.now();
        int max = properties.getRemind().getMaxCount();
        var state = reminderStateRepository.findByTenantIdAndNotificationKeyAndBusinessEntityId(
                n.getTenantId(), REMIND_STATE_KEY, id)
                .orElseGet(() -> com.dat.ai_receptionist_web.domain.Notification.NotificationReminderState.builder()
                        .notificationKey(REMIND_STATE_KEY).businessEntityId(id).build());
        if (state.getReminderCount() >= max) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_REMIND_LIMIT_REACHED);
        }
        if (state.getNextDueAt() != null && state.getNextDueAt().isAfter(now)) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_REMIND_COOLDOWN,
                    "nextRemindAvailableAt=" + state.getNextDueAt());
        }
        int targeted = deliveryRepository.requeueUnreadLeads(id, properties.getMaxAttempts(),
                properties.getManualRetryMaxAttempts(), AnnouncementDeliveryProcessor.MANUAL_RETRYABLE, now);
        if (targeted == 0) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_REMIND_NOTHING_TO_SEND);
        }
        int sequence = state.getReminderCount() + 1;
        state.setReminderCount(sequence);
        state.setLastSentAt(now);
        state.setNextDueAt(now.plusHours(properties.getRemind().getCooldownHours()));
        state.setStopped(sequence >= max);
        reminderStateRepository.save(state);
        actionLogRepository.save(com.dat.ai_receptionist_web.domain.Notification.AnnouncementActionLog.builder()
                .notificationId(id).action(REMIND_ACTION).clientRequestId(crid).actorUserId(ctx.userId())
                .affectedAccountCount(targeted).sequenceNo(sequence).build());
        deliveryService.signalAfterCommit(); // publishStatus của lần phát hành gốc KHÔNG đổi; worker tự tính lại khi gửi xong
        log.info("[ANNOUNCEMENT_AUDIT] action=REMIND announcementId={} tenantId={} by={} accounts={} sequence={}/{}",
                id, n.getTenantId(), ctx.userId(), targeted, sequence, max);
        return remindResponse(id, crid, targeted, sequence, now, false);
    }

    private RemindResponse remindResponse(UUID id, UUID crid, int accounts, int sequence, LocalDateTime at, boolean replay) {
        int max = properties.getRemind().getMaxCount();
        LocalDateTime next = sequence >= max ? null : at.plusHours(properties.getRemind().getCooldownHours());
        return new RemindResponse(id, crid, accounts, sequence, max, next, replay);
    }

    private Lifecycle lifecycle(Notification n) {
        if (n.getRevokedAt() == null) {
            return new Lifecycle(false, null, null, null);
        }
        String by = n.getRevokedByUserId() == null ? null
                : readRepository.userNames(List.of(n.getRevokedByUserId())).get(n.getRevokedByUserId());
        return new Lifecycle(true, n.getRevokedAt(), by, n.getRevokeReason());
    }

    /** Hành động khả dụng tính ở server theo quyền + trạng thái (retry khác remind: retry gửi lại push LỖI). */
    private Actions actions(AccessContext ctx, Notification n) {
        boolean revoked = n.getRevokedAt() != null;
        int retryable = revoked ? 0 : (int) readRepository.retryableFailedCount(n.getNotificationId(),
                AnnouncementDeliveryProcessor.MANUAL_RETRYABLE, properties.getMaxAttempts(), properties.getManualRetryMaxAttempts());
        boolean canRevoke = !revoked && accessPolicy.canRevoke(ctx) && storedSendScopeOk(n, ctx);
        RemindState remind = remindState(ctx, n);
        return new Actions(!revoked && accessPolicy.canRetry(ctx) && retryable > 0, retryable, canRevoke,
                remind.can(), remind.next(), remind.count(), remind.max());
    }

    /** Phạm vi gửi hiện tại còn bao phủ các target đã lưu (READ_ALL luôn đạt). */
    private boolean storedSendScopeOk(Notification n, AccessContext ctx) {
        try {
            requireStoredSendScope(n, ctx);
            return true;
        } catch (ApiException e) {
            return false;
        }
    }

    private void requireStoredSendScope(Notification n, AccessContext ctx) {
        if (accessPolicy.canReadAll(ctx)) {
            return;
        }
        JsonNode spec = parseSpec(n.getAudienceSpec());
        Set<AnnouncementAudienceType> stored = EnumSet.noneOf(AnnouncementAudienceType.class);
        if (spec != null) spec.path("audiences").forEach(a -> stored.add(AnnouncementAudienceType.valueOf(a.asText())));
        accessPolicy.requireCanSend(ctx, storedKeys(spec), stored, "URGENT_ANNOUNCEMENT".equals(n.getNotificationKey()),
                LocalDate.now(ZONE));
    }

    // ------------------------------------------------------------------ revoke

    /**
     * Thu hồi announcement: ẩn khỏi inbox mọi người nhận, hủy push chưa gửi, KHÔNG xóa dữ liệu. Push đã tới FCM không
     * thể thu hồi. Idempotent: gọi lại trả trạng thái hiện tại (alreadyRevoked=true).
     */
    @Transactional
    public RevokeResponse revoke(UUID id, RevokeRequest request) {
        AccessContext ctx = accessContextResolver.current();
        if (!accessPolicy.canRevoke(ctx)) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        }
        Notification n = loadVisible(id, ctx);
        enforceCurrentScope(n, ctx);
        requireStoredSendScope(n, ctx);
        String reason = request == null || request.reason() == null ? "" : request.reason().trim();
        if (reason.length() < 5 || reason.length() > 500 || reason.chars().anyMatch(Character::isISOControl)) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_CONTENT, "reason must be 5-500 characters");
        }
        em.lock(n, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        em.refresh(n);
        if (n.getRevokedAt() != null) {
            return new RevokeResponse(id, true, true, n.getRevokedAt(), n.getRevokeReason(), 0);
        }
        LocalDateTime now = LocalDateTime.now();
        n.setRevokedAt(now);
        n.setRevokedByUserId(ctx.userId());
        n.setRevokeReason(reason);
        int skipped = deliveryRepository.skipUnsentForRevoked(id, now);
        // Tính lại publishStatus ngay trong transaction thu hồi (worker không còn claim announcement đã thu hồi).
        AnnouncementDeliveryProcessor.refreshPublishStatus(n, deliveryRepository.statusCounts(Set.of(id))
                .getOrDefault(id, Map.of()), now);
        UUID auditRequestId = optionalClientRequestId(request == null ? null : request.clientRequestId());
        actionLogRepository.save(com.dat.ai_receptionist_web.domain.Notification.AnnouncementActionLog.builder()
                .notificationId(id).action("REVOKE").clientRequestId(auditRequestId == null ? UUID.randomUUID() : auditRequestId)
                .actorUserId(ctx.userId()).affectedAccountCount(skipped).sequenceNo(1).build());
        log.info("[ANNOUNCEMENT_AUDIT] action=REVOKE announcementId={} tenantId={} by={} skippedPending={}",
                id, n.getTenantId(), ctx.userId(), skipped);
        return new RevokeResponse(id, true, false, now, reason, skipped);
    }

    @Transactional(readOnly = true)
    public PageResponse<RecipientItem> recipients(UUID id, String keyword, Boolean read, String pushStatus,
                                                  String audienceType, int page, int size) {
        AccessContext rctx = accessContextResolver.current();
        enforceCurrentScope(loadVisible(id, rctx), rctx);
        int safeSize = clampSize(size);
        int safePage = Math.max(page, 0);
        var result = readRepository.recipients(id, keyword, read, pushStatus, audienceType, safePage, safeSize);
        Map<UUID, String> names = readRepository.userNames(result.content().stream()
                .map(AnnouncementReadRepository.RecipientRow::userId).collect(java.util.stream.Collectors.toSet()));
        List<RecipientItem> items = result.content().stream().map(r -> new RecipientItem(r.recipientId(), r.userId(),
                names.get(r.userId()), r.contextPersonId(), r.contextPersonName(), parseAudiences(r.audienceTypes()),
                r.read(), r.readAt(), r.pushStatus(), r.errorCode())).toList();
        return page(items, safePage, safeSize, result.total());
    }

    // ------------------------------------------------------------------ retry

    @Transactional
    public RetryResponse retry(UUID id) {
        AccessContext ctx = accessContextResolver.current();
        if (!accessPolicy.canRetry(ctx)) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        }
        Notification n = loadVisible(id, ctx);
        enforceCurrentScope(n, ctx);
        if (n.getRevokedAt() != null) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_REVOKED);
        }
        // Người gửi không còn phạm vi gửi tới các target đã lưu ⇒ không được retry (push sẽ tới ngoài phạm vi).
        requireStoredSendScope(n, ctx);
        LocalDateTime now = LocalDateTime.now();
        em.lock(n, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        em.refresh(n);
        if (n.getRevokedAt() != null) { // revoke có thể commit giữa lần kiểm tra đầu và khóa
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_REVOKED);
        }
        int queued = deliveryRepository.requeueFailed(id, AnnouncementDeliveryProcessor.MANUAL_RETRYABLE,
                properties.getMaxAttempts(), properties.getManualRetryMaxAttempts(), now);
        if (queued == 0) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_RETRY_NOT_ALLOWED);
        }
        deliveryService.signalAfterCommit();
        n.setPublishStatus(AnnouncementPublishStatus.QUEUED);
        n.setPublishCompletedAt(null);
        log.info("[ANNOUNCEMENT] retry announcementId={} by={} queued={}", id, ctx.userId(), queued);
        return new RetryResponse(id, queued, AnnouncementPublishStatus.QUEUED);
    }

    // ------------------------------------------------------------------ helpers

    /** Announcement không hiển thị ⇒ 404 (không lộ tồn tại ngoài quyền/tenant). */
    private Notification loadVisible(UUID id, AccessContext ctx) {
        accessPolicy.requireCanRead(ctx);
        Notification n = notificationRepository.findById(id)
                .filter(x -> AnnouncementReadRepository.KEYS.contains(x.getNotificationKey()))
                .filter(x -> TenantContext.requireTenantId().equals(x.getTenantId()))
                .orElseThrow(() -> new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_NOT_FOUND));
        if (!accessPolicy.canReadAll(ctx) && !ctx.userId().equals(n.getCreatedByUserId())) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_NOT_FOUND);
        }
        return n;
    }

    private List<TargetKey> storedKeys(JsonNode spec) {
        List<TargetKey> keys = new ArrayList<>();
        if (spec != null) {
            spec.path("targets").forEach(t -> keys.add(new TargetKey(
                    AnnouncementTargetType.valueOf(t.path("type").asText()), t.path("id").asText(null))));
        }
        return keys;
    }

    /**
     * Người xem không có READ_ALL: phạm vi HIỆN TẠI (ACTIVE+ENDED) phải còn bao phủ mọi target đã lưu của announcement;
     * nếu không ⇒ 404 (không lộ tên học viên/phụ huynh sau khi mất phân công).
     */
    private void enforceCurrentScope(Notification n, AccessContext ctx) {
        if (accessPolicy.canReadAll(ctx)) {
            return;
        }
        List<TargetKey> keys = storedKeys(parseSpec(n.getAudienceSpec()));
        if (keys.isEmpty()) {
            return;
        }
        Set<TargetKey> distinct = new LinkedHashSet<>(keys);
        if (!accessPolicy.readableTargets(ctx, distinct, LocalDate.now(ZONE)).containsAll(distinct)) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_NOT_FOUND);
        }
    }

    private void validateContent(String title, String body, boolean urgent) {
        int maxTitle = properties.getMaxTitleLength() - (urgent ? URGENT_PREFIX.length() : 0);
        if (title.isEmpty() || body.isEmpty() || title.length() > maxTitle || body.length() > properties.getMaxBodyLength()
                || HTML_TAG.matcher(title).find() || HTML_TAG.matcher(body).find()
                || title.chars().anyMatch(Character::isISOControl)) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_CONTENT);
        }
    }

    private List<TargetRef> legacyTargets(Request request) {
        List<TargetRef> refs = new ArrayList<>();
        if (request.userIds() != null) {
            request.userIds().forEach(u -> refs.add(new TargetRef(AnnouncementTargetType.USER, u.toString())));
        }
        if (request.roleCodes() != null) {
            request.roleCodes().stream().filter(c -> c != null && !c.isBlank())
                    .forEach(c -> refs.add(new TargetRef(AnnouncementTargetType.ROLE, c.trim())));
        }
        return refs;
    }

    private Set<AnnouncementAudienceType> audiencesOrDefault(Set<AnnouncementAudienceType> requested, List<TargetKey> keys) {
        boolean directOnly = keys.stream().allMatch(k -> k.type() == AnnouncementTargetType.USER || k.type() == AnnouncementTargetType.ROLE);
        if ((requested == null || requested.isEmpty()) && directOnly) {
            return EnumSet.of(AnnouncementAudienceType.STAFF);
        }
        return resolver.normalizeAudiences(requested);
    }

    private UUID parseClientRequestId(String raw, boolean legacy) {
        if (raw == null || raw.isBlank()) {
            if (legacy) return UUID.randomUUID();
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_CONTENT, "clientRequestId is required");
        }
        try {
            return UUID.fromString(raw.trim());
        } catch (IllegalArgumentException e) {
            if (legacy) return UUID.nameUUIDFromBytes(raw.trim().getBytes(StandardCharsets.UTF_8));
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_CONTENT, "clientRequestId must be a UUID");
        }
    }

    static String fingerprint(String title, String body, boolean urgent, List<TargetKey> keys,
                              Set<AnnouncementAudienceType> audiences) {
        List<String> targets = keys.stream().map(k -> k.type() + ":" + k.id()).sorted().toList();
        List<String> aud = audiences.stream().map(Enum::name).sorted().toList();
        String canonical = urgent + "\n" + title + "\n" + body + "\n" + String.join(",", targets) + "\n" + String.join(",", aud);
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private String audienceSpecJson(Resolution r, LocalDateTime now) {
        Map<String, Object> spec = new LinkedHashMap<>();
        spec.put("schemaVersion", 1);
        spec.put("targets", r.targets().stream().map(t -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("type", t.type().name());
            m.put("id", t.id());
            m.put("displayName", t.displayName());
            return m;
        }).toList());
        spec.put("audiences", r.audiences().stream().map(Enum::name).sorted().toList());
        spec.put("resolvedAt", ZonedDateTime.of(now, ZONE).toOffsetDateTime().toString());
        try {
            return objectMapper.writeValueAsString(spec);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize audience spec", e);
        }
    }

    private JsonNode parseSpec(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            JsonNode node = objectMapper.readTree(json);
            return node.isTextual() ? objectMapper.readTree(node.asText()) : node;
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return null;
        }
    }

    private String targetSummary(String audienceSpec) {
        JsonNode spec = parseSpec(audienceSpec);
        if (spec == null || !spec.path("targets").isArray() || spec.path("targets").isEmpty()) return null;
        JsonNode targets = spec.path("targets");
        String first = targets.get(0).path("displayName").asText("");
        return targets.size() == 1 ? first : first + " +" + (targets.size() - 1);
    }

    private Sender sender(UUID userId, UUID personId, Map<UUID, String> personNames, Map<UUID, String> userNames) {
        String name = personId != null ? personNames.get(personId) : null;
        if (name == null && userId != null) name = userNames.get(userId);
        return new Sender(userId, personId, name);
    }

    private List<AnnouncementAudienceType> parseAudiences(String joined) {
        if (joined == null || joined.isBlank()) return List.of();
        return Arrays.stream(joined.split(",")).map(String::trim).filter(s -> !s.isEmpty())
                .map(AnnouncementAudienceType::valueOf).toList();
    }

    private String joinAudiences(Set<AnnouncementAudienceType> set) {
        return String.join(",", set.stream().map(Enum::name).sorted().toList());
    }

    private Set<AnnouncementAudienceType> audiencesFor(AnnouncementTargetType type, Set<AnnouncementAudienceType> allowed) {
        EnumSet<AnnouncementAudienceType> set = EnumSet.noneOf(AnnouncementAudienceType.class);
        switch (type) {
            case PERSON -> {
                set.add(AnnouncementAudienceType.STUDENT);
                set.add(AnnouncementAudienceType.GUARDIAN);
            }
            case USER, ROLE -> {
                // Gửi trực tiếp tới tài khoản: audience không áp dụng.
            }
            default -> set.addAll(EnumSet.of(AnnouncementAudienceType.STUDENT, AnnouncementAudienceType.GUARDIAN,
                    AnnouncementAudienceType.STAFF));
        }
        set.retainAll(allowed);
        return set;
    }

    private PreviewResponse emptyPreview(Resolution r) {
        return new PreviewResponse(false, r.studentPersonIds().size(), 0, 0, 0, 0, 0, r.studentPersonIds().size(), 0, 0,
                LocalDateTime.now(), r.targets(), List.of("Không có người nhận hợp lệ cho phạm vi đã chọn"), null, null);
    }

    private PreviewResponse toPreview(Resolution r, Map<UUID, UserPush> push) {
        Set<UUID> users = r.uniqueUserIds();
        int eligible = (int) users.stream().filter(u -> push.get(u) != null && push.get(u).eligible()).count();
        int noDevice = (int) users.stream().filter(u -> push.get(u) != null && push.get(u).pushEnabled()
                && push.get(u).tokens().isEmpty()).count();
        int missing = (int) r.studentPersonIds().stream().filter(p -> !r.studentsWithAccount().contains(p)).count();
        Set<UUID> staff = new HashSet<>(r.usersWith(AnnouncementAudienceType.STAFF));
        staff.addAll(r.usersWith(AnnouncementAudienceType.DIRECT));
        List<String> warnings = new ArrayList<>();
        if (missing > 0) warnings.add(missing + " học viên chưa có tài khoản nhận hợp lệ");
        if (noDevice > 0) warnings.add(noDevice + " tài khoản chưa có thiết bị push (vẫn nhận trong inbox)");
        return new PreviewResponse(true, r.studentPersonIds().size(), r.usersWith(AnnouncementAudienceType.STUDENT).size(),
                r.usersWith(AnnouncementAudienceType.GUARDIAN).size(), staff.size(), users.size(), r.recipients().size(),
                missing, eligible, noDevice, r.resolvedAt(), r.targets(), warnings, null, null);
    }

    private int clampSize(int size) {
        return Math.min(Math.max(size, 1), properties.getMaxPageSize());
    }

    private <T> PageResponse<T> page(List<T> content, int page, int size, long total) {
        int totalPages = (int) Math.ceil(total / (double) size);
        return PageResponse.<T>builder().content(content).pageNumber(page).pageSize(size).totalElements(total)
                .totalPages(totalPages).first(page == 0).last(page + 1 >= totalPages).empty(content.isEmpty()).build();
    }

    private TransactionTemplate readTx() {
        TransactionTemplate t = new TransactionTemplate(transactionManager);
        t.setReadOnly(true);
        return t;
    }
}
