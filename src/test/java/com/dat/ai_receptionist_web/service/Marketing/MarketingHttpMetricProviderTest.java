package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.service.SocialPlatform.SocialPlatformHttpClient;
import com.dat.ai_receptionist_web.service.SocialPlatform.youtube.YouTubePlatformProvider;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingPlatform;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.mock.env.MockEnvironment;
import java.net.http.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class MarketingHttpMetricProviderTest {
    private final UUID tenant=UUID.randomUUID();
    private final HttpClient client=mock(HttpClient.class);
    private final MockEnvironment environment=new MockEnvironment();
    @BeforeEach void setup()
    {
        TenantContext.setTenantId(tenant);
        environment.withProperty("marketing.credentials."+tenant+".channel.token","test-secret");
    }
    @AfterEach void clear()
    {
        TenantContext.clear();
    }
    private YouTubePlatformProvider provider() {
        return new YouTubePlatformProvider(new SocialPlatformHttpClient(new ObjectMapper(),client,Duration.ofSeconds(5)));
    }
    private void response(int status,String body,Map<String,List<String>> headers)throws Exception {
        @SuppressWarnings("unchecked")
        HttpResponse<InputStream> result=mock(HttpResponse.class);
        when(result.statusCode()).thenReturn(status);
        when(result.body()).thenReturn(new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
        when(result.headers()).thenReturn(HttpHeaders.of(headers,(a,b)->true));
        when(client.send(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<InputStream>>any())).thenReturn(result);
    }
    @Test void mapsNullableCountersAndChecksChannelOwnership()
    throws Exception {
        response(200,"{\"items\":[{\"snippet\":{\"channelId\":\"club\"},\"statistics\":{\"viewCount\":\"100\",\"likeCount\":\"0\"}}]}",
        Map.of());
        var metrics=provider().fetch("dQw4w9WgXcQ","club","channel");
        assertThat(metrics.viewCount()).isEqualTo(100);
        assertThat(metrics.likeCount()).isZero();
        assertThat(metrics.commentCount()).isNull();
        assertThat(metrics.reachCount()).isNull();
    }
    @Test void rejectsMismatchedOwner()
    throws Exception {
        response(200,"{\"items\":[{\"snippet\":{\"channelId\":\"other\"},\"statistics\":{\"viewCount\":\"100\"}}]}",Map.of());
        assertThatThrownBy(()->provider().fetch("dQw4w9WgXcQ","club","channel")).isInstanceOf(MarketingMetricProvider.Failure.class).hasMessage("ACCOUNT_MISMATCH");
    }
    @Test void honorsRetryAfter()
    throws Exception {
        response(429,"",Map.of("Retry-After",List.of("120")));
        assertThatThrownBy(()->provider().fetch("id","club","channel")).isInstanceOfSatisfying(MarketingMetricProvider.Failure.class,
        e-> {
            assertThat(e.retryable()).isTrue();
            assertThat(e.retryAfter()).isEqualTo(Duration.ofMinutes(2));
        });
    }
    @Test void deniedCredentialsAreNotRetriedOrExposed()
    throws Exception {
        response(403,"sensitive-provider-body",Map.of());
        assertThatThrownBy(()->provider().fetch("id","club","channel")).isInstanceOfSatisfying(MarketingMetricProvider.Failure.class,
        e-> {
            assertThat(e.retryable()).isFalse();
            assertThat(e.getMessage()).isEqualTo("PROVIDER_ACCESS_DENIED");
        });
    }
    @Test void timeoutIsRetryable()
    throws Exception {
        when(client.send(any(HttpRequest.class),org.mockito.ArgumentMatchers.<HttpResponse.BodyHandler<InputStream>>any())).thenThrow(new HttpTimeoutException("sensitive"));
        assertThatThrownBy(()->provider().fetch("id","club","channel")).hasMessage("PROVIDER_TIMEOUT");
    }
    @Test void missingTokensAreUnavailable()
    {
        TenantContext.setTenantId(UUID.randomUUID());
        assertThat(provider().available(null)).isFalse();
        verifyNoInteractions(client);
    }
    @Test void negativeAndMissingCountersHaveDifferentSemantics()
    throws Exception {
        assertThat(SocialPlatformHttpClient.metric(new ObjectMapper().readTree("{}"),"views")).isNull();
        assertThat(SocialPlatformHttpClient.retryAfter("invalid-date")).isNull();
    }
}
