package com.dat.ai_receptionist_web.service.Marketing;
import com.dat.ai_receptionist_web.domain.Marketing.MarketingContent;
import org.junit.jupiter.api.Test;
import java.time.*;
import static org.assertj.core.api.Assertions.*;

class MarketingManualSyncPolicyTest {
    Clock clock=Clock.fixed(Instant.parse("2026-12-08T04:30:00Z"),ZoneId.of("Asia/Ho_Chi_Minh"));
    @Test void reportsOffsetTimeAndUsesMostRecentSuccessfulOrManualSync() {
        var policy=new MarketingManualSyncPolicy(300,clock);
        var c=new MarketingContent();
        assertThat(policy.nextAllowedAt(c)).isNull();
        c.setLastManualSyncRequestedAt(LocalDateTime.parse("2026-12-08T11:28:00"));
        assertThat(policy.nextAllowedAt(c)).isEqualTo(OffsetDateTime.parse("2026-12-08T11:33:00+07:00"));
        c.setLastSyncedAt(LocalDateTime.parse("2026-12-08T11:29:00"));
        assertThat(policy.nextAllowedAt(c)).isEqualTo(OffsetDateTime.parse("2026-12-08T11:34:00+07:00"));
        assertThat(policy.now()).isEqualTo(OffsetDateTime.parse("2026-12-08T11:30:00+07:00"));
    }
    @Test void preservesMinimumThirtySecondsAndElapsedDeadlines() {
        var policy=new MarketingManualSyncPolicy(1,clock);
        var c=new MarketingContent();c.setLastSyncedAt(LocalDateTime.parse("2026-12-08T11:00:00"));
        assertThat(policy.nextAllowedAt(c)).isEqualTo(OffsetDateTime.parse("2026-12-08T11:00:30+07:00"));
    }
    @Test void detailMapperReturnsTheSameAvailabilityAsSyncRequests() {
        var mapper=org.mapstruct.factory.Mappers.getMapper(com.dat.ai_receptionist_web.mapper.Marketing.MarketingContentMapper.class);
        org.springframework.test.util.ReflectionTestUtils.setField(mapper,"manualSync",new MarketingManualSyncPolicy(300,clock));
        var c=new MarketingContent();c.setLastManualSyncRequestedAt(LocalDateTime.parse("2026-12-08T11:28:00"));
        var response=mapper.toResponse(c);
        assertThat(response.serverTime()).isEqualTo(OffsetDateTime.parse("2026-12-08T11:30:00+07:00"));
        assertThat(response.nextManualSyncAt()).isEqualTo(OffsetDateTime.parse("2026-12-08T11:33:00+07:00"));
    }
}
