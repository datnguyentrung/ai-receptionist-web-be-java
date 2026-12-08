package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.MarketingContent;
import java.time.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class MarketingManualSyncPolicy {
    private final long cooldown;
    private final Clock clock;
    @Autowired
    public MarketingManualSyncPolicy(@Value("${marketing.sync.manual-cooldown-seconds:30}") int seconds) {
        this(seconds,Clock.systemDefaultZone());
    }
    MarketingManualSyncPolicy(int seconds,Clock clock) { this.cooldown=Math.max(30,seconds);this.clock=clock; }
    public OffsetDateTime now() { return OffsetDateTime.now(clock); }
    public OffsetDateTime nextAllowedAt(MarketingContent content) {
        LocalDateTime last=content.getLastManualSyncRequestedAt();
        if(content.getLastSyncedAt()!=null && (last==null || content.getLastSyncedAt().isAfter(last))) last=content.getLastSyncedAt();
        return last==null?null:last.plusSeconds(cooldown).atZone(clock.getZone()).toOffsetDateTime();
    }
}
