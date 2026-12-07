package com.dat.ai_receptionist_web.service.Marketing;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
class MarketingTokenCipherTest {
    private final UUID tenant=UUID.randomUUID(),account=UUID.randomUUID();
    private MarketingTokenCipher cipher(byte value){byte[] key=new byte[32];Arrays.fill(key,value);return new MarketingTokenCipher(new MockEnvironment().withProperty("marketing.credentials.encryption-key",Base64.getEncoder().encodeToString(key)));}
    @Test void roundTripsWithIndependentNonces(){var c=cipher((byte)1);String first=c.encrypt(tenant,account,"secret-token"),second=c.encrypt(tenant,account,"secret-token");assertThat(first).isNotEqualTo(second).doesNotContain("secret-token");assertThat(c.decrypt(tenant,account,first)).isEqualTo("secret-token");}
    @Test void refusesOtherTenantAccountKeyAndTamperedEnvelope(){var c=cipher((byte)1);String encrypted=c.encrypt(tenant,account,"secret-token");assertThatThrownBy(()->c.decrypt(UUID.randomUUID(),account,encrypted)).hasMessage("MARKETING_TOKEN_DECRYPTION_FAILED");assertThatThrownBy(()->c.decrypt(tenant,UUID.randomUUID(),encrypted)).hasMessage("MARKETING_TOKEN_DECRYPTION_FAILED");assertThatThrownBy(()->cipher((byte)2).decrypt(tenant,account,encrypted)).hasMessage("MARKETING_TOKEN_DECRYPTION_FAILED");assertThatThrownBy(()->c.decrypt(tenant,account,encrypted+"corrupt")).hasMessage("MARKETING_TOKEN_DECRYPTION_FAILED");}
    @Test void missingKeyIsAnExplicitConfigurationFailure(){var c=new MarketingTokenCipher(new MockEnvironment());assertThatThrownBy(()->c.encrypt(tenant,account,"secret-token")).hasMessage("MARKETING_ENCRYPTION_KEY_INVALID");}
    @Test void missingTokenIsNonRetryable(){assertThatThrownBy(()->cipher((byte)1).decrypt(tenant,account,null)).isInstanceOfSatisfying(MarketingMetricProvider.Failure.class,f->assertThat(f.retryable()).isFalse());}
}
