package com.dat.ai_receptionist_web.dto.Marketing;

import com.dat.ai_receptionist_web.enums.Marketing.*;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
public final class MarketingReferralEventDTO {
    private MarketingReferralEventDTO() {
    }
    public record Response(UUID marketingReferralEventId, UUID referrerUserId, UUID marketingTeamId, UUID visitorId,
    UUID visitId, MarketingReferralEventType eventType, UUID leadId, LocalDateTime occurredAt) {
    }
}
