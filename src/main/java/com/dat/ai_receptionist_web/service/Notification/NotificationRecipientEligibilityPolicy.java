package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.domain.Core.UserPerson;
import com.dat.ai_receptionist_web.enums.Notification.NotificationType;
import com.dat.ai_receptionist_web.enums.Security.RelationshipType;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Component
public class NotificationRecipientEligibilityPolicy {
    private static final Map<NotificationType, Set<RelationshipType>> PERSON_ALLOWED_RELATIONSHIPS = Map.ofEntries(
            Map.entry(NotificationType.ATTENDANCE, Set.of(RelationshipType.OWNER, RelationshipType.GUARDIAN)),
            Map.entry(NotificationType.CLASS_SCHEDULE, Set.of(RelationshipType.OWNER, RelationshipType.GUARDIAN)),
            Map.entry(NotificationType.TUITION, Set.of(RelationshipType.OWNER, RelationshipType.GUARDIAN)),
            Map.entry(NotificationType.CLASS_SESSION_REPORT, Set.of(RelationshipType.OWNER, RelationshipType.GUARDIAN)),
            Map.entry(NotificationType.BELT_EXAM, Set.of(RelationshipType.OWNER, RelationshipType.GUARDIAN)),
            Map.entry(NotificationType.FINANCE, Set.of(RelationshipType.OWNER, RelationshipType.GUARDIAN)),
            Map.entry(NotificationType.ANNOUNCEMENT, Set.of(RelationshipType.OWNER, RelationshipType.GUARDIAN)),
            Map.entry(NotificationType.COACH_TIMESHEET, Set.of(RelationshipType.OWNER)),
            Map.entry(NotificationType.STAFF_ASSIGNMENT, Set.of(RelationshipType.OWNER)),
            Map.entry(NotificationType.CRM, Set.of(RelationshipType.OWNER))
    );

    public EligibilityResult decide(Request request) {
        if (request.targetSource() != TargetSource.PERSON) {
            return EligibilityResult.ALLOW;
        }
        Set<RelationshipType> allowedRelationships = PERSON_ALLOWED_RELATIONSHIPS.get(request.notificationType());
        if (allowedRelationships == null) {
            return EligibilityResult.UNSUPPORTED;
        }
        if (request.candidateUserPerson() == null
                || !request.candidateUserPerson().isActive()
                || request.relationshipType() == null) {
            return EligibilityResult.DENY;
        }
        return allowedRelationships.contains(request.relationshipType())
                ? EligibilityResult.ALLOW
                : EligibilityResult.DENY;
    }

    public boolean supportsPersonTarget(NotificationType type) {
        return type != null && PERSON_ALLOWED_RELATIONSHIPS.containsKey(type);
    }

    public enum EligibilityResult {
        ALLOW,
        DENY,
        UNSUPPORTED
    }

    public enum TargetSource {
        DIRECT_USER,
        PERSON,
        ROLE,
        PERMISSION
    }

    public enum AudienceContext {
        ACCOUNT,
        PERSON
    }

    public record Request(
            NotificationType notificationType,
            String referenceType,
            String referenceId,
            TargetSource targetSource,
            RelationshipType relationshipType,
            UserPerson candidateUserPerson,
            AudienceContext audienceContext
    ) {
    }

    public record ResolvedRecipientTarget(
            UUID recipientUserId,
            UUID contextPersonId,
            TargetSource source,
            AudienceContext audienceContext
    ) {
    }
}
