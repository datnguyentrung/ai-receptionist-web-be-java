package com.dat.ai_receptionist_web.dto.Marketing;

import com.dat.ai_receptionist_web.enums.Marketing.*;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
public final class MarketingContentContributorDTO {
    private MarketingContentContributorDTO() {
    }
    public record Response(UUID marketingContentContributorId, UUID marketingContentId, UUID userId, UUID personId, String fullName, LocalDateTime createdAt) {
    }
    public record UsersRequest(@NotNull @Size(max=100) @jakarta.validation.Valid java.util.List<MarketingContentDTO.Contributor> contributors) {
    }
}
