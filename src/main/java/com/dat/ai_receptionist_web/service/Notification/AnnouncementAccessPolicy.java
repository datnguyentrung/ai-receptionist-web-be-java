package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.dto.Notification.AnnouncementDTO.Capabilities;
import com.dat.ai_receptionist_web.dto.Notification.AnnouncementDTO.Limits;
import com.dat.ai_receptionist_web.config.AnnouncementProperties;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementAudienceType;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementTargetType;
import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.AnnouncementErrorCode;
import com.dat.ai_receptionist_web.repository.Notification.AnnouncementQueryRepository;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.*;

/**
 * Quyết định quyền gửi/xem announcement dựa trên permission + phạm vi phân công thực tế (không hardcode role).
 * <ul>
 *   <li>ANNOUNCEMENT_SEND_TENANT: mọi loại target/audience trong tenant (tenant do RLS bảo đảm).</li>
 *   <li>ANNOUNCEMENT_SEND_ASSIGNED: chỉ COURSE_SCHEDULE / CLASS_SESSION / PERSON thuộc lịch mình đang được
 *       phân công ACTIVE; audience STUDENT/GUARDIAN.</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class AnnouncementAccessPolicy {
    static final Set<AnnouncementTargetType> ASSIGNED_TARGETS = EnumSet.of(
            AnnouncementTargetType.COURSE_SCHEDULE, AnnouncementTargetType.CLASS_SESSION, AnnouncementTargetType.PERSON);

    private final AnnouncementQueryRepository queries;
    private final AnnouncementProperties properties;

    public record TargetKey(AnnouncementTargetType type, String id) {
    }

    public boolean canSendTenant(AccessContext ctx) {
        return ctx.hasPermission(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT.getCode());
    }

    public boolean canSendAssigned(AccessContext ctx) {
        return ctx.hasPermission(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED.getCode());
    }

    public boolean canSendUrgent(AccessContext ctx) {
        return ctx.hasPermission(PermissionDefinition.ANNOUNCEMENT_SEND_URGENT.getCode());
    }

    public boolean canReadAll(AccessContext ctx) {
        return ctx.hasPermission(PermissionDefinition.ANNOUNCEMENT_READ_ALL.getCode());
    }

    /** Người gửi luôn xem được announcement do chính mình tạo. */
    public boolean canReadOwn(AccessContext ctx) {
        return canReadAll(ctx) || ctx.hasPermission(PermissionDefinition.ANNOUNCEMENT_READ_ASSIGNED.getCode())
                || canSendTenant(ctx) || canSendAssigned(ctx);
    }

    public boolean canRetry(AccessContext ctx) {
        return ctx.hasPermission(PermissionDefinition.ANNOUNCEMENT_RETRY.getCode());
    }

    public void requireCanRead(AccessContext ctx) {
        if (!canReadOwn(ctx)) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        }
    }

    public Capabilities capabilities(AccessContext ctx) {
        boolean tenant = canSendTenant(ctx);
        boolean assigned = canSendAssigned(ctx);
        Set<AnnouncementTargetType> types = tenant ? EnumSet.allOf(AnnouncementTargetType.class)
                : assigned ? EnumSet.copyOf(ASSIGNED_TARGETS) : EnumSet.noneOf(AnnouncementTargetType.class);
        Set<AnnouncementAudienceType> audiences = tenant
                ? EnumSet.of(AnnouncementAudienceType.STUDENT, AnnouncementAudienceType.GUARDIAN, AnnouncementAudienceType.STAFF)
                : assigned ? EnumSet.of(AnnouncementAudienceType.STUDENT, AnnouncementAudienceType.GUARDIAN)
                : EnumSet.noneOf(AnnouncementAudienceType.class);
        return new Capabilities(tenant || assigned, (tenant || assigned) && canSendUrgent(ctx), canReadAll(ctx),
                canRetry(ctx), canReadOwn(ctx), types, audiences,
                new Limits(properties.getMaxTitleLength(), properties.getMaxBodyLength(), properties.getMaxTargets(),
                        properties.getMaxPageSize()));
    }

    /**
     * Kiểm tra toàn bộ request. Bất kỳ target/audience/urgent vượt quyền ⇒ từ chối toàn bộ request.
     * Phải gọi lại tại thời điểm send (preview không phải bằng chứng cấp quyền).
     */
    public void requireCanSend(AccessContext ctx, Collection<TargetKey> targets, Set<AnnouncementAudienceType> audiences,
                               boolean urgent, LocalDate today) {
        if (urgent && !canSendUrgent(ctx)) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_URGENT_ACCESS_DENIED);
        }
        if (canSendTenant(ctx)) {
            return;
        }
        if (!canSendAssigned(ctx) || ctx.activePersonId() == null) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        }
        if (audiences.contains(AnnouncementAudienceType.STAFF)) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        }
        UUID staffPersonId = ctx.activePersonId();
        Set<UUID> assigned = queries.assignedCourseScheduleIds(staffPersonId, today);
        for (TargetKey target : targets) {
            if (!ASSIGNED_TARGETS.contains(target.type())) {
                throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
            }
            boolean allowed = switch (target.type()) {
                case COURSE_SCHEDULE -> assigned.contains(UUID.fromString(target.id()));
                case CLASS_SESSION -> queries.findSession(UUID.fromString(target.id()))
                        .map(s -> queries.hasActiveAssignment(staffPersonId, s.courseScheduleId(), s.sessionDate()))
                        .orElse(false);
                case PERSON -> !queries.studentPersonIdsInSchedules(assigned,
                        List.of(UUID.fromString(target.id())), today).isEmpty();
                default -> false;
            };
            if (!allowed) {
                throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
            }
        }
    }

    /** Tập courseSchedule mà người dùng bị giới hạn khi liệt kê target; null = không giới hạn. */
    public Set<UUID> listingRestriction(AccessContext ctx, LocalDate today) {
        if (canSendTenant(ctx)) return null;
        if (!canSendAssigned(ctx) || ctx.activePersonId() == null) return Set.of();
        return queries.assignedCourseScheduleIds(ctx.activePersonId(), today);
    }
}
