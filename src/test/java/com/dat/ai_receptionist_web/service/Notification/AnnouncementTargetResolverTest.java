package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.config.AnnouncementProperties;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Core.UserPerson;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.dto.Notification.AnnouncementDTO.TargetRef;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementAudienceType;
import com.dat.ai_receptionist_web.enums.Notification.AnnouncementTargetType;
import com.dat.ai_receptionist_web.enums.Security.RelationshipType;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.AnnouncementErrorCode;
import com.dat.ai_receptionist_web.repository.Core.TenantMembershipRepository;
import com.dat.ai_receptionist_web.repository.Core.UserPersonRepository;
import com.dat.ai_receptionist_web.repository.Notification.AnnouncementQueryRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.service.Notification.AnnouncementAccessPolicy.TargetKey;
import com.dat.ai_receptionist_web.service.Notification.AnnouncementTargetResolver.RecipientKey;
import com.dat.ai_receptionist_web.service.Notification.AnnouncementTargetResolver.Resolution;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AnnouncementTargetResolverTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);
    private final UUID tenantId = UUID.randomUUID();
    private final AnnouncementQueryRepository queries = mock(AnnouncementQueryRepository.class);
    private final UserPersonRepository userPersons = mock(UserPersonRepository.class);
    private final TenantMembershipRepository memberships = mock(TenantMembershipRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final AnnouncementProperties properties = new AnnouncementProperties();
    private final AnnouncementTargetResolver resolver = new AnnouncementTargetResolver(
            queries, userPersons, memberships, users, new NotificationRecipientEligibilityPolicy(), properties);

    private static final Set<AnnouncementAudienceType> SG =
            EnumSet.of(AnnouncementAudienceType.STUDENT, AnnouncementAudienceType.GUARDIAN);

    private UserPerson link(UUID userId, UUID personId, RelationshipType type) {
        return UserPerson.builder().user(User.builder().userId(userId).build())
                .person(Person.builder().personId(personId).build()).relationshipType(type).active(true).build();
    }

    private Resolution resolve(List<TargetKey> keys, Set<AnnouncementAudienceType> audiences) {
        return resolver.resolve(keys, List.of(), audiences, tenantId, TODAY);
    }

    @Test
    void t04_t19_t20_unionDedupesStudentsAndKeepsContextPerGuardianChild() {
        UUID s1 = UUID.randomUUID(), s2 = UUID.randomUUID(), owner1 = UUID.randomUUID(), guardian = UUID.randomUUID();
        UUID schedule = UUID.randomUUID(), session = UUID.randomUUID();
        when(queries.studentPersonIds(AnnouncementTargetType.COURSE_SCHEDULE, schedule.toString(), TODAY)).thenReturn(Set.of(s1, s2));
        var sessionInfo = new AnnouncementQueryRepository.SessionInfo(session, schedule, UUID.randomUUID(), TODAY,
                com.dat.ai_receptionist_web.enums.Training.SessionStatus.SCHEDULED);
        when(queries.findSession(session)).thenReturn(Optional.of(sessionInfo));
        when(queries.sessionStudentPersonIds(sessionInfo)).thenReturn(Set.of(s1)); // s1 xuất hiện ở cả hai target
        when(userPersons.findActiveByPersonIdsAndTenantId(anySet(), any())).thenReturn(List.of(
                link(owner1, s1, RelationshipType.OWNER),
                link(guardian, s1, RelationshipType.GUARDIAN),
                link(guardian, s2, RelationshipType.GUARDIAN)));

        Resolution r = resolve(List.of(new TargetKey(AnnouncementTargetType.COURSE_SCHEDULE, schedule.toString()),
                new TargetKey(AnnouncementTargetType.CLASS_SESSION, session.toString())), SG);

        assertThat(r.recipients()).containsOnlyKeys(new RecipientKey(owner1, s1), new RecipientKey(guardian, s1),
                new RecipientKey(guardian, s2));
        assertThat(r.uniqueUserIds()).containsExactlyInAnyOrder(owner1, guardian);
        assertThat(r.studentPersonIds()).containsExactlyInAnyOrder(s1, s2);
        assertThat(r.recipients().get(new RecipientKey(owner1, s1))).containsExactly(AnnouncementAudienceType.STUDENT);
        assertThat(r.recipients().get(new RecipientKey(guardian, s2))).containsExactly(AnnouncementAudienceType.GUARDIAN);
    }

    @Test
    void t17_studentWithoutAccountIsCountedAsMissing() {
        UUID s1 = UUID.randomUUID(), s2 = UUID.randomUUID(), owner1 = UUID.randomUUID();
        when(queries.studentPersonIds(AnnouncementTargetType.COURSE, "c", TODAY)).thenReturn(Set.of(s1, s2));
        when(userPersons.findActiveByPersonIdsAndTenantId(anySet(), any())).thenReturn(List.of(link(owner1, s1, RelationshipType.OWNER)));

        Resolution r = resolve(List.of(new TargetKey(AnnouncementTargetType.COURSE, "c")), SG);

        assertThat(r.studentPersonIds()).hasSize(2);
        assertThat(r.studentsWithAccount()).containsExactly(s1);
    }

    @Test
    void managerRelationshipIsNeverAnAnnouncementRecipient() {
        UUID s1 = UUID.randomUUID(), manager = UUID.randomUUID();
        when(queries.studentPersonIds(AnnouncementTargetType.COURSE, "c", TODAY)).thenReturn(Set.of(s1));
        when(userPersons.findActiveByPersonIdsAndTenantId(anySet(), any())).thenReturn(List.of(link(manager, s1, RelationshipType.MANAGER)));

        assertThat(resolve(List.of(new TargetKey(AnnouncementTargetType.COURSE, "c")), SG).recipients()).isEmpty();
    }

    @Test
    void guardianOnlyAudienceSkipsStudentOwnerAccount() {
        UUID s1 = UUID.randomUUID(), owner1 = UUID.randomUUID(), guardian = UUID.randomUUID();
        when(queries.studentPersonIds(AnnouncementTargetType.COURSE, "c", TODAY)).thenReturn(Set.of(s1));
        when(userPersons.findActiveByPersonIdsAndTenantId(anySet(), any())).thenReturn(List.of(
                link(owner1, s1, RelationshipType.OWNER), link(guardian, s1, RelationshipType.GUARDIAN)));

        Resolution r = resolve(List.of(new TargetKey(AnnouncementTargetType.COURSE, "c")),
                EnumSet.of(AnnouncementAudienceType.GUARDIAN));

        assertThat(r.recipients().keySet()).containsExactly(new RecipientKey(guardian, s1));
    }

    @Test
    void staffAudienceResolvesAssignedStaffOwnerAccountsWithoutContext() {
        UUID staffPerson = UUID.randomUUID(), staffUser = UUID.randomUUID();
        when(queries.staffPersonIds(AnnouncementTargetType.COURSE_SCHEDULE, "cs", TODAY)).thenReturn(Set.of(staffPerson));
        when(userPersons.findActiveByPersonIdsAndTenantId(anySet(), any())).thenReturn(List.of(link(staffUser, staffPerson, RelationshipType.OWNER)));
        when(memberships.findActiveUserIdsInTenant(any(), anySet())).thenReturn(Set.of(staffUser));

        Resolution r = resolve(List.of(new TargetKey(AnnouncementTargetType.COURSE_SCHEDULE, "cs")),
                EnumSet.of(AnnouncementAudienceType.STAFF));

        assertThat(r.recipients()).containsOnlyKeys(new RecipientKey(staffUser, null));
        assertThat(r.recipients().get(new RecipientKey(staffUser, null))).containsExactly(AnnouncementAudienceType.STAFF);
    }

    @Test
    void userTargetMustBeAnActiveTenantMember() {
        UUID outsider = UUID.randomUUID();
        when(memberships.findActiveUserIdsInTenant(any(), anySet())).thenReturn(Set.of());
        assertThatThrownBy(() -> resolve(List.of(new TargetKey(AnnouncementTargetType.USER, outsider.toString())),
                EnumSet.of(AnnouncementAudienceType.STAFF)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode())
                        .isEqualTo(AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET));
    }

    @Test
    void roleTargetUsesTenantScopedRoleMembersAndActiveMembership() {
        UUID active = UUID.randomUUID(), revoked = UUID.randomUUID();
        when(users.findUserIdsByRoleCode(tenantId, "COACH")).thenReturn(List.of(active, revoked));
        when(memberships.findActiveUserIdsInTenant(any(), anySet())).thenReturn(Set.of(active));

        Resolution r = resolve(List.of(new TargetKey(AnnouncementTargetType.ROLE, "COACH")), EnumSet.of(AnnouncementAudienceType.STAFF));

        assertThat(r.recipients().keySet()).containsExactly(new RecipientKey(active, null));
        assertThat(r.recipients().get(new RecipientKey(active, null))).containsExactly(AnnouncementAudienceType.DIRECT);
    }

    @Test
    void normalizeRejectsMalformedAndOversizedTargetLists() {
        assertInvalid(List.of(new TargetRef(AnnouncementTargetType.COURSE, "not-a-uuid")), AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET);
        assertInvalid(List.of(new TargetRef(AnnouncementTargetType.COURSE, null)), AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET);
        assertInvalid(List.of(new TargetRef(AnnouncementTargetType.BRANCH, "abc")), AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET);
        assertInvalid(List.of(new TargetRef(AnnouncementTargetType.TENANT, UUID.randomUUID().toString())), AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET);
        assertInvalid(List.of(), AnnouncementErrorCode.ANNOUNCEMENT_INVALID_TARGET);
        List<TargetRef> many = new ArrayList<>();
        for (int i = 0; i < 51; i++) many.add(new TargetRef(AnnouncementTargetType.COURSE, UUID.randomUUID().toString()));
        assertInvalid(many, AnnouncementErrorCode.ANNOUNCEMENT_TARGET_LIMIT_EXCEEDED);
    }

    @Test
    void normalizeCanonicalizesIdsAndDeduplicatesTargets() {
        UUID id = UUID.randomUUID();
        List<TargetKey> keys = resolver.normalize(List.of(
                new TargetRef(AnnouncementTargetType.COURSE, id.toString().toUpperCase()),
                new TargetRef(AnnouncementTargetType.COURSE, id.toString()),
                new TargetRef(AnnouncementTargetType.TENANT, null),
                new TargetRef(AnnouncementTargetType.ROLE, "coach")), tenantId);
        assertThat(keys).containsExactly(new TargetKey(AnnouncementTargetType.COURSE, id.toString()),
                new TargetKey(AnnouncementTargetType.TENANT, tenantId.toString()),
                new TargetKey(AnnouncementTargetType.ROLE, "COACH"));
    }

    @Test
    void audiencesMustBePresentAndRequestable() {
        assertThatThrownBy(() -> resolver.normalizeAudiences(Set.of())).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> resolver.normalizeAudiences(EnumSet.of(AnnouncementAudienceType.DIRECT)))
                .isInstanceOf(ApiException.class);
        assertThat(resolver.normalizeAudiences(SG)).isEqualTo(SG);
    }

    private void assertInvalid(List<TargetRef> refs, AnnouncementErrorCode expected) {
        assertThatThrownBy(() -> resolver.normalize(refs, tenantId)).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(expected));
    }
}
