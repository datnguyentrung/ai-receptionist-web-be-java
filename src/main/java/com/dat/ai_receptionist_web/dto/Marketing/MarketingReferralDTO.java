package com.dat.ai_receptionist_web.dto.Marketing;

import jakarta.validation.constraints.*;
import java.util.UUID;
public final class MarketingReferralDTO {
    private MarketingReferralDTO() {
    }
    public record VisitRequest(UUID referrerUserId,@Size(max=2048) String journeyToken,@Size(max=2048) String visitorToken) {
    }
    public record JourneyRequest(@NotBlank @Size(max=2048) String journeyToken) {
    }
    public record JourneyResponse(String journeyToken,UUID visitorId,UUID visitId,String visitorToken) {
    }
    public record LinkResponse(String path) {
    }
}
