package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.config.AnnouncementProperties;
import com.dat.ai_receptionist_web.domain.Core.UserPerson;
import com.dat.ai_receptionist_web.dto.Notification.AnnouncementDTO.TargetRef;
import com.dat.ai_receptionist_web.dto.Notification.AnnouncementDTO.TargetView;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementAudienceType;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementTargetType;
import com.dat.ai_receptionist_web.enums.Notification.NotificationType;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.AnnouncementErrorCode;
import com.dat.ai_receptionist_web.repository.Core.TenantMembershipRepository;
import com.dat.ai_receptionist_web.repository.Core.UserPersonRepository;
import com.dat.ai_receptionist_web.repository.Notification.AnnouncementQueryRepository;
import com.dat.ai_receptionist_web.repository.Notification.AnnouncementQueryRepository.SessionInfo;
import com.dat.ai_receptionist_web.repository.Notification.AnnouncementQueryRepository.TargetInfo;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.service.Notification.AnnouncementAccessPolicy.TargetKey;
import com.dat.ai_receptionist_web.service.Notification.NotificationRecipientEligibilityPolicy.AudienceContext;
import com.dat.ai_receptionist_web.service.Notification.NotificationRecipientEligibilityPolicy.EligibilityResult;
import com.dat.ai_receptionist_web.service.Notification.NotificationRecipientEligibilityPolicy.TargetSource;
import com.dat.ai_receptionist_web.enums.Security.RelationshipType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Pipeline resolve người nhận DUY NHẤT cho preview và send: validate target → kiểm tra tồn tại (tenant-scoped)
 * → resolve học viên/nhân sự/tài khoản → eligibility → union + dedup theo (userId, contextPersonId).
 * Không ghi database.
 */
@Service
@RequiredArgsConstructor
public class AnnouncementTargetResolver {
    private final AnnouncementQueryRepository queries;
    private final UserPersonRepository userPersonRepository;
    private final TenantMembershipRepository membershipRepository;
    private final UserRepository userRepository;
    private final NotificationRecipientEligibilityPolicy eligibilityPolicy;
    private final AnnouncementProperties properties;

    public record RecipientKey(UUID userId, UUID contextPersonId) {
    }

    public record Resolution(
            List<TargetKey> targetKeys,
            List<TargetView> targets,
            Set<AnnouncementAudienceType> audiences,
            Map<RecipientKey, EnumSet<AnnouncementAudienceType>> recipients,
            Set<UUID> studentPersonIds,
            Set<UUID> studentsWithAccount,
            LocalDateTime resolvedAt) {
        public Set<UUID> uniqueUserIds() {
            Set<UUID> users = new LinkedHashSet<>();
            recipients.keySet().forEach(k -> users.add(k.userId()));
            return users;
        }

        public Set<UUID> usersWith(AnnouncementAudienceType type) {
            Set<UUID> users = new LinkedHashSet<>();
            recipients.forEach((k, v) -> {
                if (v.contains(type)) users.add(k.userId());
            });
            return users;
        }
    }

    /** Chuẩn hóa + validate cú pháp target (không truy vấn DB). */
    public List<TargetKey> normalize(List<TargetRef> refs, UUID tenantId) {
        if (refs == null || refs.isEmpty()) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET, "At least one target is required");
        }
        if (refs.size() > properties.getMaxTargets()) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_TARGET_LIMIT_EXCEEDED);
        }
        Set<TargetKey> keys = new LinkedHashSet<>();
        for (TargetRef ref : refs) {
            keys.add(normalizeOne(ref, tenantId));
        }
        return List.copyOf(keys);
    }

    /** Chuẩn hóa + validate cú pháp MỘT target; ném ANNOUNCEMENT_INVALID_TARGET nếu sai cú pháp. */
    public TargetKey normalizeOne(TargetRef ref, UUID tenantId) {
        if (ref == null || ref.type() == null) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET);
        }
        String id = ref.id() == null ? null : ref.id().trim();
        switch (ref.type()) {
            case TENANT -> {
                if (id != null && !id.isEmpty() && !id.equals(tenantId.toString())) {
                    throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET, "TENANT target must not carry a foreign id");
                }
                id = tenantId.toString();
            }
            case BRANCH -> {
                try {
                    id = String.valueOf(Long.parseLong(Objects.requireNonNull(id)));
                } catch (RuntimeException e) {
                    throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET, "BRANCH id must be a number");
                }
            }
            case ROLE -> {
                if (id == null || id.isBlank()) {
                    throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET, "ROLE id must be a role code");
                }
                id = id.toUpperCase(Locale.ROOT);
            }
            default -> {
                try {
                    id = UUID.fromString(Objects.requireNonNull(id)).toString();
                } catch (RuntimeException e) {
                    throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET, ref.type() + " id must be a UUID");
                }
            }
        }
        return new TargetKey(ref.type(), id);
    }

    public Set<AnnouncementAudienceType> normalizeAudiences(Set<AnnouncementAudienceType> audiences) {
        if (audiences == null || audiences.isEmpty()) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_AUDIENCE, "At least one audience is required");
        }
        EnumSet<AnnouncementAudienceType> set = EnumSet.copyOf(audiences);
        if (set.stream().anyMatch(a -> !a.requestable())) {
            throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_AUDIENCE);
        }
        return set;
    }

    /** Xác nhận mọi target tồn tại trong tenant hiện tại và lấy tên hiển thị từ DB. */
    @Transactional(readOnly = true)
    public List<TargetView> describe(List<TargetKey> keys, UUID tenantId, String tenantName) {
        Map<TargetKey, TargetInfo> found = describeLenient(keys, tenantId, tenantName);
        List<TargetView> views = new ArrayList<>();
        for (TargetKey key : keys) {
            TargetInfo info = found.get(key);
            if (info == null) {
                throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_TARGET_NOT_FOUND);
            }
            views.add(new TargetView(key.type(), key.id(), info.displayName()));
        }
        return views;
    }

    /**
     * Như {@link #describe} nhưng KHÔNG ném lỗi: chỉ trả các target tồn tại trong tenant hiện tại (RLS), một truy vấn
     * cho mỗi loại target (không N+1). TENANT luôn tồn tại.
     */
    @Transactional(readOnly = true)
    public Map<TargetKey, TargetInfo> describeLenient(Collection<TargetKey> keys, UUID tenantId, String tenantName) {
        Map<AnnouncementTargetType, List<String>> byType = new EnumMap<>(AnnouncementTargetType.class);
        keys.forEach(k -> byType.computeIfAbsent(k.type(), t -> new ArrayList<>()).add(k.id()));
        Map<TargetKey, TargetInfo> result = new LinkedHashMap<>();
        byType.forEach((type, ids) -> {
            if (type == AnnouncementTargetType.TENANT) return;
            queries.findInfo(type, ids).forEach((id, info) -> result.put(new TargetKey(type, id), info));
        });
        for (TargetKey key : keys) {
            if (key.type() == AnnouncementTargetType.TENANT) {
                result.put(key, TargetInfo.builder().type(key.type()).id(tenantId.toString())
                        .displayName(tenantName == null ? "Toàn trung tâm" : tenantName).build());
            }
        }
        return result;
    }

    @Transactional(readOnly = true)
    public Resolution resolve(List<TargetKey> keys, List<TargetView> views, Set<AnnouncementAudienceType> audiences,
                              UUID tenantId, LocalDate today) {
        boolean wantStudent = audiences.contains(AnnouncementAudienceType.STUDENT);
        boolean wantGuardian = audiences.contains(AnnouncementAudienceType.GUARDIAN);
        boolean wantStaff = audiences.contains(AnnouncementAudienceType.STAFF);

        Set<UUID> studentPersons = new LinkedHashSet<>();     // học viên suy ra từ target đào tạo
        Set<UUID> explicitPersons = new LinkedHashSet<>();    // PERSON target
        Set<UUID> staffPersons = new LinkedHashSet<>();
        Set<UUID> staffUsers = new LinkedHashSet<>();
        Set<UUID> directUsers = new LinkedHashSet<>();

        for (TargetKey key : keys) {
            switch (key.type()) {
                case TENANT -> {
                    if (wantStudent || wantGuardian) studentPersons.addAll(queries.studentPersonIds(key.type(), key.id(), today));
                    if (wantStaff) staffUsers.addAll(queries.nonGuardianRoleUserIds(tenantId));
                }
                case BRANCH, COURSE, COURSE_SCHEDULE, CLASS_SCHEDULE, TRAINING_PLAN -> {
                    if (wantStudent || wantGuardian) studentPersons.addAll(queries.studentPersonIds(key.type(), key.id(), today));
                    if (wantStaff) staffPersons.addAll(queries.staffPersonIds(key.type(), key.id(), today));
                }
                case CLASS_SESSION -> {
                    SessionInfo session = queries.findSession(UUID.fromString(key.id()))
                            .orElseThrow(() -> new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_TARGET_NOT_FOUND));
                    if (wantStudent || wantGuardian) studentPersons.addAll(queries.sessionStudentPersonIds(session));
                    if (wantStaff) staffPersons.addAll(queries.staffPersonIds(key.type(),
                            session.courseScheduleId().toString(), session.sessionDate()));
                }
                case PERSON -> explicitPersons.add(UUID.fromString(key.id()));
                case USER -> directUsers.add(UUID.fromString(key.id()));
                case ROLE -> directUsers.addAll(userRepository.findUserIdsByRoleCode(tenantId, key.id()));
            }
        }

        Set<UUID> allPersons = new LinkedHashSet<>(studentPersons);
        allPersons.addAll(explicitPersons);
        allPersons.addAll(staffPersons);
        Map<UUID, List<UserPerson>> accountsByPerson = new HashMap<>();
        if (!allPersons.isEmpty()) {
            for (UserPerson up : userPersonRepository.findActiveByPersonIdsAndTenantId(allPersons, tenantId)) {
                accountsByPerson.computeIfAbsent(up.getPerson().getPersonId(), k -> new ArrayList<>()).add(up);
            }
        }

        Map<RecipientKey, EnumSet<AnnouncementAudienceType>> recipients = new LinkedHashMap<>();
        Set<UUID> students = new LinkedHashSet<>(studentPersons);
        students.addAll(explicitPersons);
        Set<UUID> withAccount = new LinkedHashSet<>();

        for (UUID personId : students) {
            for (UserPerson up : accountsByPerson.getOrDefault(personId, List.of())) {
                AnnouncementAudienceType type = up.getRelationshipType() == RelationshipType.OWNER
                        ? AnnouncementAudienceType.STUDENT
                        : up.getRelationshipType() == RelationshipType.GUARDIAN ? AnnouncementAudienceType.GUARDIAN : null;
                if (type == null || !audiences.contains(type)) continue;
                EligibilityResult decision = eligibilityPolicy.decide(new NotificationRecipientEligibilityPolicy.Request(
                        NotificationType.ANNOUNCEMENT, "ANNOUNCEMENT", null, TargetSource.PERSON,
                        up.getRelationshipType(), up, AudienceContext.PERSON));
                if (decision != EligibilityResult.ALLOW) continue;
                recipients.computeIfAbsent(new RecipientKey(up.getUser().getUserId(), personId),
                        k -> EnumSet.noneOf(AnnouncementAudienceType.class)).add(type);
                withAccount.add(personId);
            }
        }
        for (UUID personId : staffPersons) {
            for (UserPerson up : accountsByPerson.getOrDefault(personId, List.of())) {
                if (up.getRelationshipType() == RelationshipType.OWNER) staffUsers.add(up.getUser().getUserId());
            }
        }

        Set<UUID> candidateUsers = new LinkedHashSet<>(staffUsers);
        candidateUsers.addAll(directUsers);
        Set<UUID> activeUsers = candidateUsers.isEmpty() ? Set.of()
                : membershipRepository.findActiveUserIdsInTenant(tenantId, candidateUsers);
        // USER target phải là thành viên hợp lệ; thiếu ⇒ từ chối cả request thay vì bỏ qua âm thầm.
        for (TargetKey key : keys) {
            if (key.type() == AnnouncementTargetType.USER && !activeUsers.contains(UUID.fromString(key.id()))) {
                throw new ApiException(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET, "USER is not an active member of this tenant");
            }
        }
        staffUsers.stream().filter(activeUsers::contains).forEach(u -> recipients
                .computeIfAbsent(new RecipientKey(u, null), k -> EnumSet.noneOf(AnnouncementAudienceType.class))
                .add(AnnouncementAudienceType.STAFF));
        directUsers.stream().filter(activeUsers::contains).forEach(u -> recipients
                .computeIfAbsent(new RecipientKey(u, null), k -> EnumSet.noneOf(AnnouncementAudienceType.class))
                .add(AnnouncementAudienceType.DIRECT));

        return new Resolution(keys, views, audiences, recipients, students, withAccount, LocalDateTime.now());
    }
}
