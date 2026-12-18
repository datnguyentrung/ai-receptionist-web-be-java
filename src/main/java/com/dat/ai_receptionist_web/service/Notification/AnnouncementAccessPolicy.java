package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.config.AnnouncementProperties;
import com.dat.ai_receptionist_web.dto.Notification.AnnouncementDTO.Capabilities;
import com.dat.ai_receptionist_web.dto.Notification.AnnouncementDTO.Limits;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementAudienceType;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementTargetType;
import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import com.dat.ai_receptionist_web.enums.Security.RelationshipType;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.AnnouncementErrorCode;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Training.access.StaffAssignmentScopeService;
import com.dat.ai_receptionist_web.service.Training.access.StaffAssignmentScopeService.Mode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.*;

/**
 * Quyết định quyền gửi/xem announcement dựa trên permission + phạm vi phân công thực tế. KHÔNG có logic theo tên role.
 * <ul>
 *   <li>ANNOUNCEMENT_SEND_TENANT: mọi loại target/audience trong tenant (tenant do RLS bảo đảm).</li>
 *   <li>ANNOUNCEMENT_SEND_ASSIGNED: chỉ khi active context là OWNER (chính nhân sự), và chỉ với
 *       CLASS_SESSION / COURSE_SCHEDULE / PERSON thuộc lịch được phân công ACTIVE; audience STUDENT/GUARDIAN.
 *       Mọi loại target khác (COURSE, CLASS_SCHEDULE, TRAINING_PLAN, BRANCH, TENANT, USER, ROLE) và audience STAFF cần
 *       SEND_TENANT.</li>
 *   <li>Quyền chỉ về điểm danh (SESSION_ATTENDANCE_*) hay role không bao giờ cấp quyền gửi.</li>
 * </ul>
 * Thứ tự: kiểm tra permission TRƯỚC khi tra cứu bất kỳ target nào; target không tồn tại và target ngoài phạm vi cho cùng
 * một kết quả (ANNOUNCEMENT_ACCESS_DENIED) nên không tạo oracle tồn tại.
 */
@Component
@RequiredArgsConstructor
public class AnnouncementAccessPolicy {
    static final Set<AnnouncementTargetType> ASSIGNED_TARGETS = EnumSet.of(
            AnnouncementTargetType.COURSE_SCHEDULE, AnnouncementTargetType.CLASS_SESSION, AnnouncementTargetType.PERSON);

    private final StaffAssignmentScopeService assignmentScope;
    private final AnnouncementProperties properties;

    public record TargetKey(AnnouncementTargetType type, String id) {
    }

    public boolean canSendTenant(AccessContext ctx) {
        return ctx.hasPermission(PermissionDefinition.ANNOUNCEMENT_SEND_TENANT.getCode());
    }

    /** Có permission ASSIGNED (chưa xét active context). */
    public boolean canSendAssigned(AccessContext ctx) {
        return ctx.hasPermission(PermissionDefinition.ANNOUNCEMENT_SEND_ASSIGNED.getCode());
    }

    /** Active context là chính nhân sự (OWNER) và có person: điều kiện cần của phạm vi theo phân công. */
    public boolean isOwnerContext(AccessContext ctx) {
        return ctx.relationshipType() == RelationshipType.OWNER && ctx.activePersonId() != null;
    }

    /** SEND_ASSIGNED hiệu lực: có permission VÀ đang ở context OWNER. */
    public boolean canSendAssignedInContext(AccessContext ctx) {
        return canSendAssigned(ctx) && isOwnerContext(ctx);
    }

    /** Có thể gửi (tenant hoặc assigned-hiệu-lực). Chưa tính urgent. */
    public boolean canSendAny(AccessContext ctx) {
        return canSendTenant(ctx) || canSendAssignedInContext(ctx);
    }

    public boolean canSendUrgent(AccessContext ctx) {
        return ctx.hasPermission(PermissionDefinition.ANNOUNCEMENT_SEND_URGENT.getCode());
    }

    public boolean canReadAll(AccessContext ctx) {
        return ctx.hasPermission(PermissionDefinition.ANNOUNCEMENT_READ_ALL.getCode());
    }

    public boolean canReadAssigned(AccessContext ctx) {
        return ctx.hasPermission(PermissionDefinition.ANNOUNCEMENT_READ_ASSIGNED.getCode());
    }

    /** Người gửi luôn xem được announcement do chính mình tạo. READ_ASSIGNED = chỉ của mình (own). */
    public boolean canReadOwn(AccessContext ctx) {
        return canReadAll(ctx) || canReadAssigned(ctx) || canSendTenant(ctx) || canSendAssigned(ctx);
    }

    public boolean canRevoke(AccessContext ctx) {
        return ctx.hasPermission(PermissionDefinition.ANNOUNCEMENT_REVOKE.getCode());
    }

    public boolean canRemind(AccessContext ctx) {
        return ctx.hasPermission(PermissionDefinition.ANNOUNCEMENT_REMIND.getCode());
    }

    public boolean canRetry(AccessContext ctx) {
        return ctx.hasPermission(PermissionDefinition.ANNOUNCEMENT_RETRY.getCode());
    }

    public void requireCanRead(AccessContext ctx) {
        if (!canReadOwn(ctx)) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        }
    }

    public void requireCanSendAny(AccessContext ctx) {
        if (!canSendAny(ctx)) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        }
    }

    public Capabilities capabilities(AccessContext ctx) {
        boolean tenant = canSendTenant(ctx);
        boolean assigned = canSendAssignedInContext(ctx);
        Set<AnnouncementTargetType> types = tenant ? EnumSet.allOf(AnnouncementTargetType.class)
                : assigned ? EnumSet.copyOf(ASSIGNED_TARGETS) : EnumSet.noneOf(AnnouncementTargetType.class);
        Set<AnnouncementAudienceType> audiences = tenant
                ? EnumSet.of(AnnouncementAudienceType.STUDENT, AnnouncementAudienceType.GUARDIAN, AnnouncementAudienceType.STAFF)
                : assigned ? EnumSet.of(AnnouncementAudienceType.STUDENT, AnnouncementAudienceType.GUARDIAN)
                : EnumSet.noneOf(AnnouncementAudienceType.class);
        // revoke/remind: có permission riêng; schedule do service tính theo cấu hình; template: không làm.
        return new Capabilities(tenant || assigned, (tenant || assigned) && canSendUrgent(ctx), canReadAll(ctx),
                canRetry(ctx), canReadOwn(ctx), types, audiences,
                new Limits(properties.getMaxTitleLength(), properties.getMaxBodyLength(), properties.getMaxTargets(),
                        properties.getMaxPageSize()),
                canReadAssigned(ctx), canRemind(ctx) && canReadOwn(ctx), canRevoke(ctx) && canReadOwn(ctx),
                (tenant || assigned) && properties.getScheduled().isEnabled(), false, null);
    }

    /**
     * Kiểm tra toàn bộ request. Bất kỳ target/audience/urgent vượt quyền ⇒ từ chối toàn bộ request.
     * Phải gọi lại tại thời điểm send, cả bên trong transaction ghi (preview không phải bằng chứng cấp quyền).
     * Không tra cứu tồn tại target: target không tồn tại hoặc ngoài phạm vi ⇒ cùng ANNOUNCEMENT_ACCESS_DENIED.
     */
    public void requireCanSend(AccessContext ctx, Collection<TargetKey> targets, Set<AnnouncementAudienceType> audiences,
                               boolean urgent, LocalDate today) {
        if (!canSendAny(ctx)) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        }
        if (urgent && !canSendUrgent(ctx)) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_URGENT_ACCESS_DENIED);
        }
        if (canSendTenant(ctx)) {
            return;
        }
        if (audiences.contains(AnnouncementAudienceType.STAFF)) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        }
        Set<TargetKey> distinct = new LinkedHashSet<>(targets);
        if (!sendableTargets(ctx, distinct, today).containsAll(distinct)) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_ACCESS_DENIED);
        }
    }

    /**
     * Tập con của {@code keys} mà người dùng được GỬI tới theo phạm vi (chưa xét tồn tại với SEND_TENANT).
     * Batch: tối đa 3 truy vấn bất kể số target. Không có permission ⇒ rỗng và KHÔNG chạm DB.
     */
    public Set<TargetKey> sendableTargets(AccessContext ctx, Collection<TargetKey> keys, LocalDate today) {
        if (canSendTenant(ctx)) {
            return new LinkedHashSet<>(keys);
        }
        if (!canSendAssignedInContext(ctx)) {
            return Set.of();
        }
        return assignedTargets(ctx.activePersonId(), keys, today, Mode.SEND);
    }

    /**
     * Tập con của {@code keys} mà người dùng có thể lọc lịch sử (announcement do mình gửi, hoặc tất cả với READ_ALL).
     * Với phạm vi phân công dùng ACTIVE + ENDED ({@link Mode#HISTORY}).
     */
    public Set<TargetKey> readableTargets(AccessContext ctx, Collection<TargetKey> keys, LocalDate today) {
        if (canReadAll(ctx) || canSendTenant(ctx)) {
            return new LinkedHashSet<>(keys);
        }
        if (!canReadOwn(ctx) || !isOwnerContext(ctx)) {
            return Set.of();
        }
        return assignedTargets(ctx.activePersonId(), keys, today, Mode.HISTORY);
    }

    private Set<TargetKey> assignedTargets(UUID staffPersonId, Collection<TargetKey> keys, LocalDate today, Mode mode) {
        Set<TargetKey> result = new LinkedHashSet<>();
        List<TargetKey> schedules = new ArrayList<>();
        List<TargetKey> sessions = new ArrayList<>();
        List<TargetKey> persons = new ArrayList<>();
        for (TargetKey key : keys) {
            if (key.type() == AnnouncementTargetType.COURSE_SCHEDULE) schedules.add(key);
            else if (key.type() == AnnouncementTargetType.CLASS_SESSION) sessions.add(key);
            else if (key.type() == AnnouncementTargetType.PERSON) persons.add(key);
        }
        Set<UUID> assigned = schedules.isEmpty() && persons.isEmpty() ? Set.of()
                : assignmentScope.assignedCourseScheduleIds(staffPersonId, today, mode);
        schedules.stream().filter(k -> assigned.contains(UUID.fromString(k.id()))).forEach(result::add);
        if (!sessions.isEmpty()) {
            Set<UUID> ok = assignmentScope.assignedSessionIds(staffPersonId,
                    sessions.stream().map(k -> UUID.fromString(k.id())).toList(), mode);
            sessions.stream().filter(k -> ok.contains(UUID.fromString(k.id()))).forEach(result::add);
        }
        if (!persons.isEmpty() && !assigned.isEmpty()) {
            Set<UUID> ok = assignmentScope.studentsEnrolledInSchedules(assigned,
                    persons.stream().map(k -> UUID.fromString(k.id())).toList(), today);
            persons.stream().filter(k -> ok.contains(UUID.fromString(k.id()))).forEach(result::add);
        }
        return result;
    }

    /** Tập courseSchedule mà người dùng bị giới hạn khi liệt kê target; null = không giới hạn. */
    public Set<UUID> listingRestriction(AccessContext ctx, LocalDate today) {
        if (canSendTenant(ctx)) return null;
        if (!canSendAssignedInContext(ctx)) return Set.of();
        return assignmentScope.assignedCourseScheduleIds(ctx.activePersonId(), today, Mode.SEND);
    }
}
