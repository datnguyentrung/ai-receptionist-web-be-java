package com.dat.ai_receptionist_web.dto.Marketing;

import com.dat.ai_receptionist_web.enums.Marketing.*;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
public final class MarketingTargetDTO {
    private MarketingTargetDTO() {
    }
    public record CreateRequest(@NotNull MarketingTargetScope scope, UUID marketingTeamId, UUID userId, @NotNull MarketingTargetType targetType,
    @NotNull MarketingTargetPeriod periodType, @NotNull LocalDate periodStart, @NotNull LocalDate periodEnd, @Positive int targetValue)
    {
    }
    public record Response(UUID marketingTargetId, MarketingTargetScope scope, UUID marketingTeamId, UUID userId, MarketingTargetType targetType,
    MarketingTargetPeriod periodType, LocalDate periodStart, LocalDate periodEnd, int targetValue, long version) {
    }
}
