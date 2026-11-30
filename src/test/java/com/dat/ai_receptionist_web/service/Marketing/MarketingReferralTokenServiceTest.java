package com.dat.ai_receptionist_web.service.Marketing;

import org.junit.jupiter.api.Test;
import java.util.*;
import java.time.*;
import static org.assertj.core.api.Assertions.*;
class MarketingReferralTokenServiceTest {
    private MarketingReferralTokenService service() {
        return new MarketingReferralTokenService(Base64.getEncoder().encodeToString(new byte[64]));
    }
    @Test void roundTripPreservesServerIssuedJourney()
    {
        var j=new MarketingReferralTokenService.Journey(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),Instant.now().plusSeconds(60).getEpochSecond());
        assertThat(service().verify(service().issue(j))).isEqualTo(j);
    }
    @Test void rejectsExpiredAndForgedCapabilities()
    {
        var j=new MarketingReferralTokenService.Journey(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),Instant.now().minusSeconds(1).getEpochSecond());
        assertThatThrownBy(()->service().verify(service().issue(j))).isInstanceOf(com.dat.ai_receptionist_web.error.ApiException.class);
        assertThatThrownBy(()->service().verify("forged.token")).isInstanceOf(com.dat.ai_receptionist_web.error.ApiException.class);
    }
    @Test void tokenCannotBeReSignedWithAnotherKey()
    {
        var j=new MarketingReferralTokenService.Journey(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),Instant.now().plusSeconds(60).getEpochSecond());
        byte[] other=new byte[64];
        Arrays.fill(other,(byte)1);
        var verifier=new MarketingReferralTokenService(Base64.getEncoder().encodeToString(other));
        assertThatThrownBy(()->verifier.verify(service().issue(j))).isInstanceOf(com.dat.ai_receptionist_web.error.ApiException.class);
    }
}
