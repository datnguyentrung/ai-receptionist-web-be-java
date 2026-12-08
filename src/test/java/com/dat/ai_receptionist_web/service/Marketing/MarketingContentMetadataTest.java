package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.*;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingContentDTO;
import com.dat.ai_receptionist_web.enums.Marketing.*;
import com.dat.ai_receptionist_web.mapper.Marketing.MarketingContentMapper;
import com.dat.ai_receptionist_web.repository.Marketing.MarketingContentRepository;
import com.dat.ai_receptionist_web.service.Security.RateLimitingService;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.*;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class MarketingContentMetadataTest {
    @Test void providerMetadataIsFetchedBeforeDatabaseTransactionStarts()
    {
        var repository=mock(MarketingContentRepository.class);
        var mapper=mock(MarketingContentMapper.class);
        var access=mock(MarketingAccessService.class);
        var provider=mock(MarketingMetricProvider.class);
        var manager=mock(PlatformTransactionManager.class);
        var limiter=mock(RateLimitingService.class);
        var accounts=mock(MarketingSocialAccountService.class);
        var contributors=mock(MarketingContentContributorService.class);
        UUID tenant=UUID.randomUUID(),accountId=UUID.randomUUID(),userId=UUID.randomUUID();
        var account=MarketingSocialAccount.builder().platform(MarketingPlatform.YOUTUBE).externalAccountId("club").accessTokenEncrypted("channel").active(true).build();
        when(access.tenant()).thenReturn(tenant);
        when(access.user(userId)).thenReturn(User.builder().userId(userId).build());
        UUID personId=UUID.randomUUID();
        var person=com.dat.ai_receptionist_web.domain.Core.Person.builder().personId(personId).build();
        when(access.person(userId,personId)).thenReturn(person);
        when(accounts.find(accountId)).thenReturn(account);
        when(access.administrator()).thenReturn(true);
        when(provider.platform()).thenReturn(MarketingPlatform.YOUTUBE);
        when(provider.available("channel")).thenReturn(true);
        when(limiter.allowDistributed(anyString(),anyString(),anyInt(),any())).thenReturn(true);
        when(manager.getTransaction(any())).thenAnswer(i->new SimpleTransactionStatus());
        when(accounts.resolve(eq(accountId),any())).thenAnswer(i->{
            verify(manager,never()).getTransaction(any());
            return new MarketingMetricProvider.ResolvedPost("dQw4w9WgXcQ","https://www.youtube.com/watch?v=dQw4w9WgXcQ","Provider title",LocalDateTime.now().minusDays(1),null);
        });
        var service=new MarketingContentService(repository,mapper,access,List.of(provider),new TransactionTemplate(manager),
        limiter,accounts,contributors);
        service.create(new MarketingContentDTO.CreateRequest("https://youtu.be/dQw4w9WgXcQ",MarketingContentType.VIDEO,null,
        null,null,accountId,userId,Set.of(),null,null,personId,List.of()));
        var saved=org.mockito.ArgumentCaptor.forClass(MarketingContent.class);
        verify(repository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getTitle()).isEqualTo("Provider title");
        assertThat(saved.getValue().getPublishedAt()).isBefore(LocalDateTime.now());
        assertThat(saved.getValue().getViewCount()).isNull();
        assertThat(saved.getValue().getPrimaryUser().getUserId()).isEqualTo(userId);
        assertThat(saved.getValue().getPrimaryPerson()).isSameAs(person);
        verify(manager).commit(any());
    }
}
