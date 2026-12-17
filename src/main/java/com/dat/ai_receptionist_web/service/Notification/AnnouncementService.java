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

    @PersistenceContext
    private EntityManager em;

    private record Plan(AccessContext ctx, UUID tenantId, String title, String body, boolean urgent, UUID clientRequestId,
                        String fingerprint, Resolution resolution, Optional<Notification> existing) {
    }

    // ------------------------------------------------------------------ capabilities / targets

    public Capabilities capabilities() {
        return accessPolicy.capabilities(accessContextResolver.current());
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
            TargetOption tenant = new TargetOption(type, TenantContext.requireTenantId().toString(), "Toàn trung tâm",
                    null, null, null, null, null, audiences);
            return page(List.of(tenant), safePage, safeSize, 1);
        }
        var result = queries.listTargets(type, keyword, branchId, courseId, courseScheduleId, from, to,
                accessPolicy.listingRestriction(ctx, today), today, safePage, safeSize);
        List<TargetOption> content = result.content().stream().map((TargetInfo i) -> new TargetOption(i.type(), i.id(),
                i.displayName(), i.description(), i.branchId(), i.branchName(), i.courseId(), i.courseName(), audiences)).toList();
        return page(content, safePage, safeSize, result.total());
    }

    // ------------------------------------------------------------------ preview / send

    public PreviewResponse preview(Request request) {
        Plan plan = readTx().execute(s -> buildPlan(request, false));
        Resolution r = plan.resolution();
        if (r.recipients().isEmpty()) {
            return emptyPreview(r);
        }
        Map<UUID, UserPush> push = readTx().execute(s -> pushPlanner.plan(plan.tenantId(), r.uniqueUserIds(), LocalDateTime.now()));
        return toPreview(r, push);
    }

    public SendResponse send(Request request) {
        Plan plan = readTx().execute(s -> buildPlan(request, true));
        if (plan.existing().isPresent()) {
            return replay(plan.existing().get());
        }
        if (plan.resolution().recipients().isEmpty()) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_NO_RECIPIENTS);
        }
        enforceRateLimit(plan);
        long started = System.nanoTime();
        try {
            SendResponse response = new TransactionTemplate(transactionManager).execute(s -> persist(plan));
            log.info("[ANNOUNCEMENT] created announcementId={} tenantId={} sender={} targets={} recipients={} accounts={} elapsedMs={}",
                    response.announcementId(), plan.tenantId(), plan.ctx().userId(), plan.resolution().targetKeys().size(),
                    response.recipientCount(), response.uniqueAccountCount(), (System.nanoTime() - started) / 1_000_000);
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

    private Plan buildPlan(Request request, boolean forSend) {
        AccessContext ctx = accessContextResolver.current();
        UUID tenantId = TenantContext.requireTenantId();
        boolean hasLegacy = (request.userIds() != null && !request.userIds().isEmpty())
                || (request.roleCodes() != null && !request.roleCodes().isEmpty());
        boolean hasTargets = request.targets() != null && !request.targets().isEmpty();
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
        List<TargetView> views = resolver.describe(keys, tenantId, null);
        accessPolicy.requireCanSend(ctx, keys, audiences, request.urgent(), today);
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
        }
        return new Plan(ctx, tenantId, title, body, request.urgent(), clientRequestId, fingerprint, resolution, existing);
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
    public PageResponse<HistoryItem> history(String keyword, String targetType, String targetId, UUID senderUserId,
                                             AnnouncementPublishStatus status, Boolean urgent, LocalDate fromDate,
                                             LocalDate toDate, int page, int size, String sort) {
        AccessContext ctx = accessContextResolver.current();
        accessPolicy.requireCanRead(ctx);
        boolean all = accessPolicy.canReadAll(ctx);
        int safeSize = clampSize(size);
        int safePage = Math.max(page, 0);
        var result = readRepository.history(new HistoryFilter(keyword, targetType, targetId, senderUserId, status, urgent,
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
                r.accepted(), r.failed(), r.publishedAt())).toList();
        return page(items, safePage, safeSize, result.total());
    }

    @Transactional(readOnly = true)
    public Detail detail(UUID id) {
        Notification n = loadVisible(id, accessContextResolver.current());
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
                n.getPublishedAt() == null ? n.getCreatedAt() : n.getPublishedAt(), n.getPublishCompletedAt());
    }

    @Transactional(readOnly = true)
    public PageResponse<RecipientItem> recipients(UUID id, String keyword, Boolean read, String pushStatus,
                                                  String audienceType, int page, int size) {
        loadVisible(id, accessContextResolver.current());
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
        LocalDateTime now = LocalDateTime.now();
        int queued = deliveryRepository.requeueFailed(id, AnnouncementDeliveryProcessor.MANUAL_RETRYABLE,
                properties.getMaxAttempts(), properties.getMaxAttempts() * 3, now);
        if (queued == 0) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_RETRY_NOT_ALLOWED);
        }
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
                LocalDateTime.now(), r.targets(), List.of("Không có người nhận hợp lệ cho phạm vi đã chọn"));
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
                missing, eligible, noDevice, r.resolvedAt(), r.targets(), warnings);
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
