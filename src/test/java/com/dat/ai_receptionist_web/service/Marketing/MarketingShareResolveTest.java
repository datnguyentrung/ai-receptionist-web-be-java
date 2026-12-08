package com.dat.ai_receptionist_web.service.Marketing;

import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.assertj.core.api.Assertions.*;
import java.util.*;
import org.springframework.transaction.support.*;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import com.dat.ai_receptionist_web.service.SocialPlatform.*;
import com.dat.ai_receptionist_web.service.Security.RateLimitingService;
import com.dat.ai_receptionist_web.domain.Marketing.MarketingSocialAccount;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingPlatform;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingSocialAccountDTO;
import com.dat.ai_receptionist_web.repository.Marketing.MarketingSocialAccountRepository;
import com.dat.ai_receptionist_web.mapper.Marketing.MarketingSocialAccountMapper;

class MarketingShareResolveTest {
    @Test void expandsShareBeforeCallingAuthenticatedProvider() {
        var access=mock(MarketingAccessService.class);
        var cipher=mock(MarketingTokenCipher.class);
        var shares=mock(FacebookShareUrlResolver.class);
        var tx=mock(TransactionTemplate.class);
        var limiter=mock(RateLimitingService.class);
        var provider=mock(SocialPlatformProvider.class);
        when(provider.platform()).thenReturn(MarketingPlatform.FACEBOOK);
        when(provider.available("encrypted")).thenReturn(true);
        var account=MarketingSocialAccount.builder().platform(MarketingPlatform.FACEBOOK).externalAccountId("456")
            .accessTokenEncrypted("encrypted").active(true).build();
        when(tx.execute(any())).thenReturn(account);
        when(limiter.allowDistributed(anyString(),anyString(),anyInt(),any())).thenReturn(true);
        when(cipher.decrypt(any(),any(),eq("encrypted"))).thenReturn("token");
        String share="https://www.facebook.com/share/abc/";
        when(shares.resolve(share)).thenReturn("https://www.facebook.com/456/posts/123");
        var service=new MarketingSocialAccountService(mock(MarketingSocialAccountRepository.class),mock(MarketingSocialAccountMapper.class),
            access,new SocialPlatformRegistry(List.of(provider)),cipher,shares,tx,mock(NamedParameterJdbcTemplate.class),limiter);
        service.resolve(UUID.randomUUID(),new MarketingSocialAccountDTO.ResolveRequest(share,null));
        verify(provider).resolve("https://www.facebook.com/456/posts/123","123","456","token");
        assertThatThrownBy(()->service.resolve(UUID.randomUUID(),new MarketingSocialAccountDTO.ResolveRequest(share,"999")))
            .isInstanceOf(com.dat.ai_receptionist_web.error.ApiException.class);
    }
}
