package com.dat.ai_receptionist_web.dto.Marketing;

import com.dat.ai_receptionist_web.enums.Marketing.*;
import jakarta.validation.constraints.*;
import java.time.*;
import java.util.*;
public final class MarketingContentMetricSnapshotDTO {
    private MarketingContentMetricSnapshotDTO() {
    }
    public record Response(LocalDateTime capturedAt, Long viewCount, Long likeCount, Long commentCount, Long shareCount,
    Long reachCount) {
    }
}
