package com.dat.ai_receptionist_web.dto.Marketing;

import com.dat.ai_receptionist_web.enums.Marketing.*;
import java.util.UUID;
import java.time.LocalDateTime;
public record MarketingContentFilter(String keyword,MarketingPlatform platform,MarketingContentType contentType,
MarketingContentStatus status,MarketingSyncStatus syncStatus,UUID teamId,UUID primaryUserId,UUID contributorUserId,
UUID socialAccountId,LocalDateTime fromDate,LocalDateTime toDate) {
}
