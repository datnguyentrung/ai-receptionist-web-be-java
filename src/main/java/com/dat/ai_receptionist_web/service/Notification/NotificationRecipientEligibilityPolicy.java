package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.domain.Core.UserPerson;
import com.dat.ai_receptionist_web.enums.Security.RelationshipType;
import com.dat.ai_receptionist_web.enums.Training.NotificationType;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Component
public class NotificationRecipientEligibilityPolicy {
    private static final Map<NotificationType, Set<RelationshipType>> PERSON_ALLOWED_RELATIONSHIPS = Map.of(
            NotificationType.ATTENDANCE, Set.of(RelationshipType.OWNER, RelationshipType.GUARDIAN),
            NotificationType.CLASS_SCHEDULE, Set.of(RelationshipType.OWNER, RelationshipType.GUARDIAN),
            NotificationType.TUITION, Set.of(RelationshipType.OWNER, RelationshipType.GUARDIAN),
            NotificationType.CLASS_SESSION_REPORT, Set.of(RelationshipType.OWNER, RelationshipType.GUARDIAN),
            NotificationType.COACH_TIMESHEET, Set.of(RelationshipType.OWNER)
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
        ROLE
    }

    public enum AudienceContext {
        ACCOUNT,
        PERSON
    }

    public record Request(NotificationType notificationType, String referenceType, String referenceId,
                          TargetSource targetSource, RelationshipType relationshipType,
                          UserPerson candidateUserPerson, AudienceContext audienceContext) {
    }

    public record ResolvedRecipientTarget(UUID recipientUserId, UUID contextPersonId,
                                          TargetSource source, AudienceContext audienceContext) {
    }
}
