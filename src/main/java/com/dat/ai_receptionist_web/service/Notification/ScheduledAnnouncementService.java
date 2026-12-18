package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.config.AnnouncementProperties;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Notification.AnnouncementSchedule;
import com.dat.ai_receptionist_web.dto.Notification.AnnouncementDTO.*;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementAudienceType;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementTargetType;
import com.dat.ai_receptionist_web.enums.Security.UserStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.AnnouncementErrorCode;
import com.dat.ai_receptionist_web.repository.Core.UserPersonRepository;
import com.dat.ai_receptionist_web.repository.Notification.AnnouncementScheduleRepository;
import com.dat.ai_receptionist_web.service.Security.AuthorizationService;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Announcement hẹn giờ. Tạo/sửa/hủy qua API; thực thi bởi {@link AnnouncementScheduleWorker}.
 * Thực thi tái dùng đường {@link AnnouncementService#sendScheduled} (clientRequestId = id lịch ⇒ idempotent giữa các
 * instance) sau khi dựng lại AccessContext từ quyền/phân công HIỆN TẠI của người tạo và re-resolve người nhận.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ScheduledAnnouncementService {
    private final AnnouncementService announcementService;
    private final AnnouncementScheduleRepository repository;
    private final CurrentAccessContextResolver accessContextResolver;
    private final AnnouncementAccessPolicy accessPolicy;
    private final AnnouncementProperties properties;
    private final ObjectMapper objectMapper;
    private final AuthorizationService authorizationService;
    private final UserPersonRepository userPersonRepository;
    private final PlatformTransactionManager transactionManager;

    // ------------------------------------------------------------------ API

    public ScheduledAnnouncement create(ScheduleRequest request) {
        AccessContext ctx = accessContextResolver.current();
        requireEnabledAndSender(ctx);
        UUID crid = AnnouncementService.optionalClientRequestId(request.clientRequestId());
        if (crid == null) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_CONTENT, "clientRequestId (UUID) is required");
        }
        LocalDateTime at = parseTime(request.scheduledAt());
        String payload = payloadJson(request);
        String fingerprint = fingerprint(payload, at);
        UUID tenantId = TenantContext.requireTenantId();
        try {
            return inTx(() -> createInTx(ctx, tenantId, crid, at, payload, fingerprint));
        } catch (org.springframework.dao.DataIntegrityViolationException race) {
            // Hai request cùng clientRequestId: unique index chọn người thắng; người thua trả về bản ghi đã có (idempotent).
            return inTx(() -> {
                var winner = repository.findByRequest(tenantId, ctx.userId(), crid).orElseThrow(() -> race);
                if (!winner.getRequestFingerprint().equals(fingerprint)) {
                    throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_IDEMPOTENCY_CONFLICT);
                }
                return toDto(winner, ctx);
            });
        }
    }

    private ScheduledAnnouncement createInTx(AccessContext ctx, UUID tenantId, UUID crid, LocalDateTime at, String payload,
                                             String fingerprint) {
        var existing = repository.findByRequest(tenantId, ctx.userId(), crid);
        if (existing.isPresent()) {
            if (!existing.get().getRequestFingerprint().equals(fingerprint)) {
                throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_IDEMPOTENCY_CONFLICT);
            }
            return toDto(existing.get(), ctx);
        }
        // Giới hạn lịch đang chờ mỗi người: khóa theo người tạo để kiểm tra + insert là atomic.
        repository.lockOwner("announcement.schedule:" + tenantId + ":" + ctx.userId());
        if (repository.countPending(tenantId, ctx.userId()) >= properties.getScheduled().getMaxPendingPerUser()) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_RATE_LIMIT_EXCEEDED,
                    "Too many pending scheduled announcements");
        }
        var check = announcementService.checkSchedulable(ctx, toSendRequest(payload, null));
        AnnouncementSchedule saved = repository.save(AnnouncementSchedule.builder()
                .createdByUserId(ctx.userId()).createdByPersonId(ctx.activePersonId())
                .createdRelationshipType(ctx.relationshipType() == null ? null : ctx.relationshipType().name())
                .clientRequestId(crid).requestFingerprint(fingerprint).scheduledAt(at).payload(payload)
                .recipientCountAtSchedule(check.accountCount()).recipientSetHash(check.recipientSetHash())
                .status(AnnouncementSchedule.SCHEDULED).build());
        log.info("[ANNOUNCEMENT_AUDIT] action=SCHEDULE_CREATE scheduleId={} by={} at={} accounts={}",
                saved.getAnnouncementScheduleId(), ctx.userId(), at, check.accountCount());
        return toDto(saved, ctx);
    }

    public ScheduledAnnouncement update(UUID id, ScheduleRequest request) {
        AccessContext ctx = accessContextResolver.current();
        requireEnabledAndSender(ctx);
        LocalDateTime at = parseTime(request.scheduledAt());
        String payload = payloadJson(request);
        String fingerprint = fingerprint(payload, at);
        UUID tenantId = TenantContext.requireTenantId();
        return inTx(() -> {
            AnnouncementSchedule s = loadOwned(tenantId, id, ctx, false);
            if (!AnnouncementSchedule.SCHEDULED.equals(s.getStatus())) {
                throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_SCHEDULE_NOT_EDITABLE);
            }
            // Worker dựng lại context từ createdByPersonId/relationship đã lưu: phải validate đúng context đó.
            if (!java.util.Objects.equals(ctx.activePersonId(), s.getCreatedByPersonId())
                    || !java.util.Objects.equals(ctx.relationshipType() == null ? null : ctx.relationshipType().name(),
                    s.getCreatedRelationshipType())) {
                throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
            }
            var check = announcementService.checkSchedulable(ctx, toSendRequest(payload, null));
            repository.detach(s);
            if (!repository.update(tenantId, id, at, payload, fingerprint, check.accountCount(), check.recipientSetHash(),
                    LocalDateTime.now())) {
                throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_SCHEDULE_NOT_EDITABLE); // worker nhận trước
            }
            return toDto(repository.find(tenantId, id).orElseThrow(), ctx);
        });
    }

    public ScheduledAnnouncement cancel(UUID id) {
        AccessContext ctx = accessContextResolver.current();
        UUID tenantId = TenantContext.requireTenantId();
        return inTx(() -> {
            AnnouncementSchedule s = loadOwned(tenantId, id, ctx, true);
            if (!ctx.userId().equals(s.getCreatedByUserId()) && !accessPolicy.canRevoke(ctx)) {
                // Người khác chỉ hủy được khi có quyền riêng (READ_ALL một mình là quyền đọc, không được ghi).
                throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
            }
            repository.detach(s);
            if (!repository.cancel(tenantId, id, ctx.userId(), LocalDateTime.now())) {
                AnnouncementSchedule now = repository.find(tenantId, id).orElseThrow();
                if (AnnouncementSchedule.CANCELED.equals(now.getStatus())) {
                    return toDto(now, ctx); // idempotent
                }
                throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_SCHEDULE_NOT_EDITABLE); // đã chạy / đang chạy
            }
            log.info("[ANNOUNCEMENT_AUDIT] action=SCHEDULE_CANCEL scheduleId={} by={}", id, ctx.userId());
            return toDto(repository.find(tenantId, id).orElseThrow(), ctx);
        });
    }

    public ScheduledAnnouncement get(UUID id) {
        AccessContext ctx = accessContextResolver.current();
        requireReader(ctx);
        UUID tenantId = TenantContext.requireTenantId();
        return inTx(() -> toDto(loadOwned(tenantId, id, ctx, true), ctx));
    }

    public PageResponse<ScheduledAnnouncement> list(String status, int page, int size) {
        AccessContext ctx = accessContextResolver.current();
        requireReader(ctx);
        String st = status == null || status.isBlank() ? null : status.trim().toUpperCase(Locale.ROOT);
        if (st != null && !Set.of("SCHEDULED", "PROCESSING", "SENT", "CANCELED", "FAILED").contains(st)) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_CONTENT, "Unknown status");
        }
        int safeSize = Math.min(Math.max(size, 1), properties.getMaxPageSize());
        int safePage = Math.max(page, 0);
        var result = inTx(() -> repository.list(TenantContext.requireTenantId(),
                accessPolicy.canReadAll(ctx) ? null : ctx.userId(), st, safePage, safeSize));
        List<ScheduledAnnouncement> items = result.content().stream().map(s -> toDto(s, ctx)).toList();
        int totalPages = (int) Math.ceil(result.total() / (double) safeSize);
        return PageResponse.<ScheduledAnnouncement>builder().content(items).pageNumber(safePage).pageSize(safeSize)
                .totalElements(result.total()).totalPages(totalPages).first(safePage == 0)
                .last(safePage + 1 >= totalPages).empty(items.isEmpty()).build();
    }

    // ------------------------------------------------------------------ worker side

    /** Xử lý các lịch đến hạn của một tenant. Trả số lịch đã claim. */
    public int runDue(UUID tenantId) {
        LocalDateTime now = LocalDateTime.now(AnnouncementService.ZONE);
        UUID token = UUID.randomUUID();
        var sched = properties.getScheduled();
        expireStale(tenantId);
        List<UUID> ids = inTx(() -> repository.claimDue(tenantId, token, now, now.plusSeconds(sched.getLeaseSeconds()),
                sched.getBatchSize()));
        for (UUID id : ids) {
            try {
                executeOne(tenantId, id, token);
            } catch (RuntimeException ex) {
                // Lỗi bất ngờ: giữ PROCESSING để lease hết hạn rồi claim lại (gửi idempotent theo id lịch).
                log.error("[ANNOUNCEMENT_SCHEDULE] unexpected failure scheduleId={} tenantId={}", id, tenantId, ex);
            }
        }
        return ids.size();
    }

    /** Lịch quá hạn quá max-lateness ⇒ FAILED/SCHEDULE_EXPIRED (gọi cả khi cờ hẹn giờ tắt để không tồn hàng). */
    public int expireStale(UUID tenantId) {
        LocalDateTime now = LocalDateTime.now(AnnouncementService.ZONE);
        int n = inTx(() -> repository.expireStale(tenantId,
                now.minusMinutes(properties.getScheduled().getMaxLatenessMinutes()), now));
        if (n > 0) log.warn("[ANNOUNCEMENT_AUDIT] action=SCHEDULE_EXPIRED tenantId={} count={}", tenantId, n);
        return n;
    }

    void executeOne(UUID tenantId, UUID id, UUID token) {
        AnnouncementSchedule s = inTx(() -> repository.find(tenantId, id)).orElse(null);
        if (s == null) return;
        LocalDateTime nowLocal = LocalDateTime.now(AnnouncementService.ZONE);
        if (s.getScheduledAt().isBefore(nowLocal.minusMinutes(properties.getScheduled().getMaxLatenessMinutes()))) {
            finishFailed(id, token, "SCHEDULE_EXPIRED"); // lease hết hạn / downtime: không gửi muộn
            return;
        }
        if (s.getAttemptCount() > properties.getScheduled().getMaxAttempts()) {
            finishFailed(id, token, "ATTEMPTS_EXHAUSTED");
            return;
        }
        AccessContext ctx;
        try {
            ctx = rebuildContext(tenantId, s);
        } catch (ApiException e) {
            finishFailed(id, token, e.getErrorCode().code());
            return;
        }
        try {
            if (s.getRecipientCountAtSchedule() != null) {
                var check = announcementService.checkSchedulable(ctx, toSendRequest(s.getPayload(), null));
                if (audienceGrewTooMuch(s.getRecipientCountAtSchedule(), check.accountCount())) {
                    finishFailed(id, token, "AUDIENCE_CHANGED"); // người tạo cần xem lại trước khi gửi
                    return;
                }
            }
            SendResponse response = announcementService.sendScheduled(ctx, toSendRequest(s.getPayload(), id));
            boolean ok = inTx(() -> repository.markSent(id, token, response.announcementId(), LocalDateTime.now(AnnouncementService.ZONE)));
            log.info("[ANNOUNCEMENT_AUDIT] action=SCHEDULE_SENT scheduleId={} tenantId={} announcementId={} leaseKept={}",
                    id, tenantId, response.announcementId(), ok);
        } catch (ApiException e) {
            if (e.getErrorCode() == AnnouncementErrorCode.ANNOUNCEMENT_RATE_LIMIT_EXCEEDED) {
                // Rate limit không phải lỗi vĩnh viễn: hoãn sang cửa sổ sau (bị chặn bởi max-lateness).
                LocalDateTime now = LocalDateTime.now(AnnouncementService.ZONE);
                boolean ok = inTx(() -> repository.defer(id, token, now.plusMinutes(properties.getRateLimitWindowMinutes()), now));
                log.warn("[ANNOUNCEMENT_AUDIT] action=SCHEDULE_DEFERRED scheduleId={} leaseKept={}", id, ok);
                return;
            }
            // Mất quyền / không còn người nhận...: KHÔNG gửi, ghi lý do.
            finishFailed(id, token, e.getErrorCode().code());
        }
    }

    /** Tăng quá ngưỡng cả theo % lẫn số tài khoản tuyệt đối (cấu hình) ⇒ cần người tạo xem lại. */
    boolean audienceGrewTooMuch(int atSchedule, int now) {
        var cfg = properties.getScheduled();
        int grown = now - atSchedule;
        return grown > cfg.getAudienceGrowthMinAccounts()
                && now * 100L > atSchedule * (100L + cfg.getAudienceGrowthPercent());
    }

    private void finishFailed(UUID id, UUID token, String reason) {
        boolean ok = inTx(() -> repository.markFailed(id, token, reason, LocalDateTime.now(AnnouncementService.ZONE)));
        log.warn("[ANNOUNCEMENT_AUDIT] action=SCHEDULE_FAILED scheduleId={} reason={} leaseKept={}", id, reason, ok);
    }

    /** Quyền + context HIỆN TẠI của người tạo (không dùng snapshot lúc tạo lịch). */
    AccessContext rebuildContext(UUID tenantId, AnnouncementSchedule s) {
        var snapshot = authorizationService.loadSnapshot(s.getCreatedByUserId(), tenantId);
        if (snapshot.userStatus() != UserStatus.ACTIVE) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED, "Creator is not active");
        }
        UUID userPersonId = null;
        com.dat.ai_receptionist_web.enums.Security.RelationshipType relationship = null;
        if (s.getCreatedByPersonId() != null) {
            var link = userPersonRepository.findByUser_UserIdAndPerson_PersonIdAndActiveTrue(
                    s.getCreatedByUserId(), s.getCreatedByPersonId())
                    .orElseThrow(() -> new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED, "Creator context is gone"));
            relationship = link.getRelationshipType();
            userPersonId = link.getUserPersonId();
            if (s.getCreatedRelationshipType() != null && !s.getCreatedRelationshipType().equals(relationship.name())) {
                throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED, "Creator context changed");
            }
        }
        return new AccessContext(s.getCreatedByUserId(), userPersonId, s.getCreatedByPersonId(), relationship,
                snapshot.roleCodes(), snapshot.permissionCodes());
    }

    // ------------------------------------------------------------------ helpers

    private void requireEnabledAndSender(AccessContext ctx) {
        if (!properties.getScheduled().isEnabled()) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_SCHEDULE_DISABLED);
        }
        accessPolicy.requireCanSendAny(ctx);
    }

    private void requireReader(AccessContext ctx) {
        if (!accessPolicy.canSendAny(ctx) && !accessPolicy.canReadAll(ctx)) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        }
    }

    /** Chủ sở hữu, hoặc (khi {@code allowReadAll}) người có READ_ALL. Không phải ⇒ 404 (không lộ tồn tại). */
    private AnnouncementSchedule loadOwned(UUID tenantId, UUID id, AccessContext ctx, boolean allowReadAll) {
        AnnouncementSchedule s = repository.find(tenantId, id)
                .orElseThrow(() -> new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_SCHEDULED_NOT_FOUND));
        boolean owner = ctx.userId().equals(s.getCreatedByUserId());
        if (!owner && !(allowReadAll && accessPolicy.canReadAll(ctx))) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_SCHEDULED_NOT_FOUND);
        }
        return s;
    }

    private static final java.util.regex.Pattern LOCAL_DATE_TIME =
            java.util.regex.Pattern.compile("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}(:\\d{2}(\\.\\d{1,9})?)?$");

    /** Chỉ nhận giờ địa phương không offset ("yyyy-MM-ddTHH:mm[:ss]"); có Z/offset ⇒ 400 (tránh lệch 7 giờ). */
    LocalDateTime parseTime(String raw) {
        if (raw == null || !LOCAL_DATE_TIME.matcher(raw.trim()).matches()) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_SCHEDULE_INVALID_TIME,
                    "scheduledAt must be local Asia/Ho_Chi_Minh time without offset, e.g. 2026-12-20T08:00:00");
        }
        try {
            return validateTime(LocalDateTime.parse(raw.trim()));
        } catch (java.time.format.DateTimeParseException e) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_SCHEDULE_INVALID_TIME);
        }
    }

    LocalDateTime validateTime(LocalDateTime at) {
        var cfg = properties.getScheduled();
        LocalDateTime now = LocalDateTime.now(AnnouncementService.ZONE);
        if (at == null || at.isBefore(now.plusMinutes(cfg.getMinLeadMinutes()))
                || at.isAfter(now.plusDays(cfg.getMaxDaysAhead()))) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_SCHEDULE_INVALID_TIME);
        }
        return at.withNano(0);
    }

    private String payloadJson(ScheduleRequest r) {
        if (r.targets() != null && r.targets().stream().anyMatch(t -> t == null || t.type() == null)) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET, "Target entries must not be null");
        }
        ObjectNode n = objectMapper.createObjectNode();
        n.put("title", r.title() == null ? "" : r.title().trim());
        n.put("body", r.body() == null ? "" : r.body().trim());
        n.put("urgent", r.urgent());
        ArrayNode targets = n.putArray("targets");
        for (TargetRef t : r.targets() == null ? List.<TargetRef>of() : r.targets()) {
            ObjectNode o = targets.addObject();
            o.put("type", t.type().name());
            if (t.id() != null) o.put("id", t.id());
        }
        ArrayNode audiences = n.putArray("audiences");
        if (r.audiences() != null) r.audiences().stream().sorted().forEach(a -> audiences.add(a.name()));
        return n.toString();
    }

    Request toSendRequest(String payload, UUID scheduleId) {
        try {
            JsonNode n = objectMapper.readTree(payload);
            List<TargetRef> targets = new ArrayList<>();
            n.path("targets").forEach(t -> targets.add(new TargetRef(AnnouncementTargetType.valueOf(t.path("type").asText()),
                    t.hasNonNull("id") ? t.path("id").asText() : null)));
            Set<AnnouncementAudienceType> audiences = EnumSet.noneOf(AnnouncementAudienceType.class);
            n.path("audiences").forEach(a -> audiences.add(AnnouncementAudienceType.valueOf(a.asText())));
            return new Request(n.path("title").asText(), n.path("body").asText(), n.path("urgent").asBoolean(), targets,
                    audiences.isEmpty() ? null : audiences, scheduleId == null ? null : scheduleId.toString(), null, null, null);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Corrupt schedule payload", e);
        }
    }

    private static String fingerprint(String payload, LocalDateTime at) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest((payload + "|" + at).getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(d);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private ScheduledAnnouncement toDto(AnnouncementSchedule s, AccessContext ctx) {
        Request r = toSendRequest(s.getPayload(), null);
        boolean owner = ctx.userId().equals(s.getCreatedByUserId());
        boolean pending = AnnouncementSchedule.SCHEDULED.equals(s.getStatus());
        return new ScheduledAnnouncement(s.getAnnouncementScheduleId(), s.getStatus(), s.getScheduledAt(), r.title(), r.body(),
                r.urgent(), r.targets(), r.audiences() == null ? Set.of() : r.audiences(), s.getFailureReason(),
                s.getNotificationId(), s.getCreatedByUserId(), s.getCreatedAt(), s.getExecutedAt(), s.getCanceledAt(),
                pending && owner, pending && (owner || (accessPolicy.canReadAll(ctx) && accessPolicy.canRevoke(ctx))));
    }

    private <T> T inTx(java.util.function.Supplier<T> work) {
        return new TransactionTemplate(transactionManager).execute(s -> work.get());
    }
}
