package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Core.UserPerson;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.enums.Security.RelationshipType;
import com.dat.ai_receptionist_web.enums.Notification.NotificationType;
import com.dat.ai_receptionist_web.service.Notification.NotificationRecipientEligibilityPolicy.AudienceContext;
import com.dat.ai_receptionist_web.service.Notification.NotificationRecipientEligibilityPolicy.EligibilityResult;
import com.dat.ai_receptionist_web.service.Notification.NotificationRecipientEligibilityPolicy.Request;
import com.dat.ai_receptionist_web.service.Notification.NotificationRecipientEligibilityPolicy.TargetSource;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationRecipientEligibilityPolicyTest {

    private final NotificationRecipientEligibilityPolicy policy = new NotificationRecipientEligibilityPolicy();

    @Test
    void directUserAndRoleTargetsAreAlwaysAllowed() {
        assertThat(policy.decide(new Request(
                NotificationType.SYSTEM, "SYSTEM", "1",
                TargetSource.DIRECT_USER, null, null, AudienceContext.ACCOUNT)))
                .isEqualTo(EligibilityResult.ALLOW);

        assertThat(policy.decide(new Request(
                NotificationType.DEVICE_ALERT, "DEVICE_ALERT", "1",
                TargetSource.ROLE, null, null, AudienceContext.ACCOUNT)))
                .isEqualTo(EligibilityResult.ALLOW);
    }

    @Test
    void studentScopedPersonNotificationsAllowOwnerAndGuardianAndDenyManager() {
        List<NotificationType> studentTypes = List.of(
                NotificationType.ATTENDANCE,
                NotificationType.CLASS_SCHEDULE,
                NotificationType.TUITION,
                NotificationType.CLASS_SESSION_REPORT,
                NotificationType.BELT_EXAM,
                NotificationType.FINANCE,
                NotificationType.ANNOUNCEMENT
        );

        for (NotificationType type : studentTypes) {
            assertThat(policy.decide(personRequest(type, RelationshipType.OWNER, true)))
                    .isEqualTo(EligibilityResult.ALLOW);
            assertThat(policy.decide(personRequest(type, RelationshipType.GUARDIAN, true)))
                    .isEqualTo(EligibilityResult.ALLOW);
            assertThat(policy.decide(personRequest(type, RelationshipType.MANAGER, true)))
                    .isEqualTo(EligibilityResult.DENY);
        }
    }

    @Test
    void coachStaffAndCrmPersonNotificationsAllowOnlyOwner() {
        for (NotificationType type : List.of(
                NotificationType.COACH_TIMESHEET,
                NotificationType.STAFF_ASSIGNMENT,
                NotificationType.CRM)) {
            assertThat(policy.decide(personRequest(type, RelationshipType.OWNER, true)))
                    .isEqualTo(EligibilityResult.ALLOW);
            assertThat(policy.decide(personRequest(type, RelationshipType.GUARDIAN, true)))
                    .isEqualTo(EligibilityResult.DENY);
            assertThat(policy.decide(personRequest(type, RelationshipType.MANAGER, true)))
                    .isEqualTo(EligibilityResult.DENY);
        }
    }

    @Test
    void unsupportedNotificationTypesReturnUnsupportedForPersonTarget() {
        for (NotificationType type : List.of(
                NotificationType.SYSTEM,
                NotificationType.DEVICE_ALERT,
                NotificationType.SECURITY,
                NotificationType.MARKETING)) {
            assertThat(policy.decide(personRequest(type, RelationshipType.OWNER, true)))
                    .isEqualTo(EligibilityResult.UNSUPPORTED);
        }
    }

    @Test
    void missingOrInactiveUserPersonIsDenied() {
        assertThat(policy.decide(new Request(
                NotificationType.ATTENDANCE, "SESSION_ATTENDANCE", "1",
                TargetSource.PERSON, RelationshipType.OWNER, null, AudienceContext.PERSON)))
                .isEqualTo(EligibilityResult.DENY);

        assertThat(policy.decide(personRequest(NotificationType.ATTENDANCE, RelationshipType.OWNER, false)))
                .isEqualTo(EligibilityResult.DENY);

        assertThat(policy.decide(personRequest(NotificationType.ATTENDANCE, null, true)))
                .isEqualTo(EligibilityResult.DENY);
    }

    private Request personRequest(NotificationType type, RelationshipType relationshipType, boolean active) {
        UserPerson candidate = UserPerson.builder()
                .user(User.builder().userId(UUID.randomUUID()).build())
                .person(Person.builder().personId(UUID.randomUUID()).build())
                .relationshipType(relationshipType)
                .active(active)
                .build();
        return new Request(
                type,
                "REF",
                "1",
                TargetSource.PERSON,
                relationshipType,
                candidate,
                AudienceContext.PERSON
        );
    }
}
