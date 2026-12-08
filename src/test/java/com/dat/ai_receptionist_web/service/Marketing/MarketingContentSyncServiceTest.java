package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.*;
import com.dat.ai_receptionist_web.enums.Marketing.*;
import com.dat.ai_receptionist_web.repository.Marketing.*;
import com.dat.ai_receptionist_web.service.Security.RateLimitingService;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class MarketingContentSyncServiceTest {
    @Test void acceptedRequestReturnsPersistedCooldownAndRepeatedRequestDoesNotExtendIt() {
        var accepted=service.request(id);
        assertThat(accepted.status()).isEqualTo("ACCEPTED");
        assertThat(Duration.between(accepted.serverTime(),accepted.nextManualSyncAt()).toSeconds()).isEqualTo(300);
        var requested=content.getLastManualSyncRequestedAt();
        var repeated=service.request(id);
        assertThat(repeated.status()).isEqualTo("COOLDOWN");
        assertThat(repeated.nextManualSyncAt()).isEqualTo(accepted.nextManualSyncAt());
        assertThat(content.getLastManualSyncRequestedAt()).isEqualTo(requested);
        var restarted=new MarketingContentSyncService(contents,snapshots,access,new TransactionTemplate(manager),jdbc,List.of(provider),limiter,cipher,new MarketingManualSyncPolicy(300));
        assertThat(restarted.request(id).status()).isEqualTo("COOLDOWN");
    }
    @Test void successfulAutomaticSyncAlsoStartsCooldownAndUnavailableDoesNotReserveIt() {
        content.setLastSyncedAt(LocalDateTime.now());
        assertThat(service.request(id).status()).isEqualTo("COOLDOWN");
        content.setLastSyncedAt(null);content.getMarketingSocialAccount().setActive(false);
        assertThat(service.request(id).status()).isEqualTo("UNAVAILABLE");
        assertThat(content.getLastManualSyncRequestedAt()).isNull();
    }
    @Test void controllerReturnsRetryAfterAndStructuredCooldown() {
        var cooldown=new MarketingContentSyncService.Accepted("COOLDOWN","MANUAL_SYNC_COOLDOWN",OffsetDateTime.parse("2026-12-08T11:35:00+07:00"),OffsetDateTime.parse("2026-12-08T11:30:00+07:00"));
        var mockSync=mock(MarketingContentSyncService.class);when(mockSync.request(id)).thenReturn(cooldown);
        var controller=new com.dat.ai_receptionist_web.controller.Marketing.MarketingContentController(null,mockSync,null);
        var response=controller.sync(id);
        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("300");
        assertThat(response.getBody()).isEqualTo(cooldown);
    }
    private final UUID tenant=UUID.randomUUID(),id=UUID.randomUUID();
    private final MarketingContentRepository contents=mock(MarketingContentRepository.class);
    private final MarketingContentMetricSnapshotRepository snapshots=mock(MarketingContentMetricSnapshotRepository.class);
    private final MarketingAccessService access=mock(MarketingAccessService.class);
    private final NamedParameterJdbcTemplate jdbc=mock(NamedParameterJdbcTemplate.class);
    private final MarketingMetricProvider provider=mock(MarketingMetricProvider.class);
    private final RateLimitingService limiter=mock(RateLimitingService.class);
    private final PlatformTransactionManager manager=mock(PlatformTransactionManager.class);
    private final MarketingContent content=MarketingContent.builder().marketingContentId(id).canonicalUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ").externalPostId("dQw4w9WgXcQ").platform(MarketingPlatform.YOUTUBE).status(MarketingContentStatus.PUBLISHED).publishedAt(LocalDateTime.now().minusDays(2)).nextSyncAt(LocalDateTime.now().minusMinutes(1)).viewCount(10L).marketingSocialAccount(MarketingSocialAccount.builder().active(true).externalAccountId("club").accessTokenEncrypted("channel").build()).build();
    private final MarketingTokenCipher cipher=mock(MarketingTokenCipher.class);
    private MarketingContentSyncService service;
    @BeforeEach void setup()
    {
        when(access.tenant()).thenReturn(tenant);
        when(cipher.decrypt(eq(tenant),any(),eq("channel"))).thenReturn("token");
        when(manager.getTransaction(any())).thenAnswer(i->new SimpleTransactionStatus());
        when(contents.lock(tenant,id)).thenReturn(Optional.of(content));
        when(contents.findDueSyncIds(eq(tenant),any(),anyInt())).thenReturn(List.of(id));
        when(provider.platform()).thenReturn(MarketingPlatform.YOUTUBE);
        when(provider.available("channel")).thenReturn(true);
        when(limiter.allowDistributed(anyString(),anyString(),anyInt(),any())).thenReturn(true);
        doAnswer(i-> {
            content.setVersion(content.getVersion()+1);
            return null;
        }).when(contents).flush();
        service=new MarketingContentSyncService(contents,snapshots,access,new TransactionTemplate(manager),jdbc,List.of(provider),
        limiter,cipher,new MarketingManualSyncPolicy(300));
    }
    @Test void successAtomicallyWritesLatestAndSnapshot()
    {
        when(provider.fetch(anyString(),anyString(),anyString())).thenAnswer(i-> {
            verify(manager,atLeast(2)).commit(any());
            return new MarketingMetricProvider.Metrics(15L,null,2L,null,null);
        });
        service.poll();
        assertThat(content.getViewCount()).isEqualTo(15);
        assertThat(content.getLikeCount()).isNull();
        assertThat(content.getSyncStatus()).isEqualTo(MarketingSyncStatus.SUCCESS);
        var captor=ArgumentCaptor.forClass(MarketingContentMetricSnapshot.class);
        verify(snapshots).save(captor.capture());
        assertThat(captor.getValue().getCapturedAt()).isEqualTo(content.getLastSyncedAt());
        assertThat(captor.getValue().getViewCount()).isEqualTo(15);
    }
    @Test void syncBackfillsThumbnailAndMissingImagePreservesExistingThumbnail() {
        when(provider.fetch(anyString(),anyString(),anyString())).thenReturn(
            new MarketingMetricProvider.Metrics(15L,null,null,null,null,"https://cdn.example/post.jpg"));
        service.poll();
        assertThat(content.getThumbnailUrl()).isEqualTo("https://cdn.example/post.jpg");
        content.setNextSyncAt(LocalDateTime.now().minusMinutes(1));
        when(provider.fetch(anyString(),anyString(),anyString())).thenReturn(
            new MarketingMetricProvider.Metrics(16L,null,null,null,null));
        service.poll();
        assertThat(content.getThumbnailUrl()).isEqualTo("https://cdn.example/post.jpg");
    }
    @Test void failureKeepsLatestAndNeverCreatesSnapshot()
    {
        when(provider.fetch(anyString(),anyString(),anyString())).thenThrow(new MarketingMetricProvider.Failure("PROVIDER_TIMEOUT",
        null,true));
        service.poll();
        assertThat(content.getViewCount()).isEqualTo(10);
        assertThat(content.getSyncFailureCount()).isEqualTo(1);
        assertThat(content.getSyncStatus()).isEqualTo(MarketingSyncStatus.FAILED);
        assertThat(content.getNextSyncAt()).isAfter(LocalDateTime.now());
        verifyNoInteractions(snapshots);
    }
    @Test void staleWorkerCannotOverwriteNewerVersion()
    {
        when(provider.fetch(anyString(),anyString(),anyString())).thenAnswer(i-> {
            content.setVersion(content.getVersion()+1);
            return new MarketingMetricProvider.Metrics(100L,null,null,null,null);
        });
        service.poll();
        assertThat(content.getViewCount()).isEqualTo(10);
        verifyNoInteractions(snapshots);
    }
    @Test void disabledAccountsAreNeverFetched()
    {
        content.getMarketingSocialAccount().setActive(false);
        service.poll();
        verify(provider,never()).fetch(anyString(),anyString(),anyString());
        assertThat(content.getNextSyncAt()).isNull();
        verifyNoInteractions(snapshots);
    }
    @Test void providerRetryAfterControlsBackoff()
    {
        when(provider.fetch(anyString(),anyString(),anyString())).thenThrow(new MarketingMetricProvider.Failure("PROVIDER_RATE_LIMITED",
        Duration.ofHours(4),true));
        service.poll();
        assertThat(content.getNextSyncAt()).isAfter(LocalDateTime.now().plusHours(3));
        verifyNoInteractions(snapshots);
    }
    @Test void replacedCredentialInvalidatesInflightResult() {
        when(provider.fetch(anyString(),anyString(),anyString())).thenAnswer(i->{
            content.getMarketingSocialAccount().setVersion(1);
            return new MarketingMetricProvider.Metrics(99L,null,null,null,null);
        });
        service.poll();
        assertThat(content.getViewCount()).isEqualTo(10);
        verifyNoInteractions(snapshots);
    }
    @Test void configurationFailureDoesNotRetryForever() {
        when(cipher.decrypt(eq(tenant),any(),eq("channel"))).thenThrow(new IllegalStateException("MARKETING_ENCRYPTION_KEY_INVALID"));
        service.poll();
        assertThat(content.getLastSyncError()).isEqualTo("CREDENTIAL_CONFIGURATION_ERROR");
        assertThat(content.getNextSyncAt()).isNull();
    }
}
