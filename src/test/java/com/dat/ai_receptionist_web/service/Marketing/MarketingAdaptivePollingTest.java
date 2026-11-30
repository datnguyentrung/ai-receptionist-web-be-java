package com.dat.ai_receptionist_web.service.Marketing;

import org.junit.jupiter.api.Test;
import java.time.*;
import static org.assertj.core.api.Assertions.*;
class MarketingAdaptivePollingTest {
    private final LocalDateTime now=LocalDateTime.of(2026,11,30,12,0);
    @Test void pollingChangesExactlyAtAgeBoundaries()
    {
        assertThat(MarketingContentSyncService.nextSync(now.minusDays(7).plusSeconds(1),now)).isEqualTo(now.plusHours(6));
        assertThat(MarketingContentSyncService.nextSync(now.minusDays(7),now)).isEqualTo(now.plusHours(24));
        assertThat(MarketingContentSyncService.nextSync(now.minusDays(30).plusSeconds(1),now)).isEqualTo(now.plusHours(24));
        assertThat(MarketingContentSyncService.nextSync(now.minusDays(30),now)).isEqualTo(now.plusDays(7));
        assertThat(MarketingContentSyncService.nextSync(now.minusDays(90).plusSeconds(1),now)).isEqualTo(now.plusDays(7));
        assertThat(MarketingContentSyncService.nextSync(now.minusDays(90),now)).isNull();
    }
    @Test void providerCannotCreateEmptyOrNegativeSnapshot()
    {
        assertThatThrownBy(()->new MarketingMetricProvider.Metrics(null,null,null,null,null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new MarketingMetricProvider.Metrics(-1L,null,null,null,null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(new MarketingMetricProvider.Metrics(0L,null,null,null,null).viewCount()).isZero();
    }
    @Test void providerErrorsCannotPersistRawSecrets()
    {
        assertThatThrownBy(()->new MarketingMetricProvider.Failure("token=secret",null,true)).isInstanceOf(IllegalArgumentException.class);
    }
}
