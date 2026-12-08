package com.dat.ai_receptionist_web.service.Marketing;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import java.util.concurrent.atomic.AtomicInteger;
import com.dat.ai_receptionist_web.error.ApiException;

class FacebookShareUrlResolverTest {
    @Test void acceptsExactFacebookHostsAndDefaultHttpsPort() {
        for(String host:new String[]{"facebook.com","www.facebook.com","m.facebook.com","web.facebook.com","mbasic.facebook.com"}) {
            var resolver=new FacebookShareUrlResolver(uri->new FacebookShareUrlResolver.Page(302,"https://"+host+":443/61597025617227/posts/122106361947567520/", ""));
            assertThat(resolver.resolve(SHARE)).isEqualTo("https://www.facebook.com/61597025617227/posts/122106361947567520");
        }
    }
    @Test void unwrapsFacebookLinkShimWithoutFetchingIt() {
        var calls=new AtomicInteger();
        var resolver=new FacebookShareUrlResolver(uri->{calls.incrementAndGet();
            return new FacebookShareUrlResolver.Page(302,"https://l.facebook.com/l.php?u=https%3A%2F%2Fweb.facebook.com%3A443%2Fclub%2Fposts%2F123%3Fx%3D1&h=unused", "");});
        assertThat(resolver.resolve(SHARE)).isEqualTo("https://www.facebook.com/club/posts/123");
        assertThat(calls.get()).isEqualTo(1);
        var unsafe=new FacebookShareUrlResolver(uri->new FacebookShareUrlResolver.Page(302,"https://l.facebook.com/l.php?u=https%3A%2F%2F127.0.0.1%2F", ""));
        assertThatThrownBy(()->unsafe.resolve(SHARE)).isInstanceOf(ApiException.class);
    }
    @Test void skipsUnusableMetadataBeforeValidOriginalPost() {
        var resolver=new FacebookShareUrlResolver(uri->new FacebookShareUrlResolver.Page(200,null,
            "<link rel='canonical' href='https://example.com/'>"+
            "<link rel='canonical' href='https://www.facebook.com/'>"+
            "<meta property='og:url' content='https://mbasic.facebook.com/122105982417567520/posts/122106361947567520'>"));
        assertThat(resolver.resolve(SHARE)).isEqualTo("https://www.facebook.com/122105982417567520/posts/122106361947567520");
    }
    @Test void distinguishesLoginAndCheckpoint() {
        for(String path:new String[]{"/login/?next=hidden","/checkpoint/123"}) {
            var resolver=new FacebookShareUrlResolver(uri->new FacebookShareUrlResolver.Page(302,path,""));
            assertThatThrownBy(()->resolver.resolve(SHARE)).isInstanceOfSatisfying(ApiException.class,
                error->assertThat(error.responseDetail()).contains("login or checkpoint"));
        }
        var html=new FacebookShareUrlResolver(uri->new FacebookShareUrlResolver.Page(200,null,"<form action='/login/'></form>"));
        assertThatThrownBy(()->html.resolve(SHARE)).isInstanceOf(ApiException.class);
    }
    @Test void limitsUniqueRedirects() {
        var calls=new AtomicInteger();
        var resolver=new FacebookShareUrlResolver(uri->new FacebookShareUrlResolver.Page(302,"/share/abc"+calls.incrementAndGet()+"/", ""));
        assertThatThrownBy(()->resolver.resolve(SHARE)).isInstanceOf(ApiException.class);
        assertThat(calls.get()).isEqualTo(5);
    }
    @Test void oversizedBodyCancelsSubscription() {
        var body=new FacebookShareUrlResolver.LimitedBody();
        var subscription=org.mockito.Mockito.mock(java.util.concurrent.Flow.Subscription.class);
        body.onSubscribe(subscription);
        body.onNext(java.util.List.of(java.nio.ByteBuffer.allocate(524289)));
        org.mockito.Mockito.verify(subscription).cancel();
        assertThatThrownBy(()->body.getBody().toCompletableFuture().join()).hasCauseInstanceOf(IllegalStateException.class);
    }
    @Test void diagnosticIncludesCorrelationButNoQueryOrCredentials() {
        var logger=(ch.qos.logback.classic.Logger)org.slf4j.LoggerFactory.getLogger(FacebookShareUrlResolver.class);
        var appender=new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        appender.start();logger.addAppender(appender);
        org.slf4j.MDC.put(com.dat.ai_receptionist_web.error.ApiErrorResponseFactory.CORRELATION_ID_MDC_KEY,"share-test-correlation");
        try {
            var resolver=new FacebookShareUrlResolver(uri->new FacebookShareUrlResolver.Page(302,
                "https://secret-user:secret-password@evil.test/posts/123?access_token=secret-token", ""));
            assertThatThrownBy(()->resolver.resolve(SHARE)).isInstanceOf(ApiException.class);
            String logs=appender.list.stream().map(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage)
                .collect(java.util.stream.Collectors.joining("\n"));
            assertThat(logs).contains("stage=redirect","status=302","host=evil.test","path=/posts/123","share-test-correlation")
                .doesNotContain("secret-user","secret-password","secret-token","access_token","mibextid");
        } finally {
            logger.detachAppender(appender);appender.stop();
            org.slf4j.MDC.remove(com.dat.ai_receptionist_web.error.ApiErrorResponseFactory.CORRELATION_ID_MDC_KEY);
        }
    }
    @Test
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named="facebook.share.live",matches="true")
    void liveShareResolvesToTheKnownPost() {
        assertThat(new FacebookShareUrlResolver().resolve(SHARE)).endsWith("/posts/122106361947567520");
    }
    private static final String SHARE="https://www.facebook.com/share/1FU5x19d1m/?mibextid=wwXIfr";
    @Test void redirectsToOriginalPostAndRemovesTracking() {
        var calls=new AtomicInteger();
        var resolver=new FacebookShareUrlResolver(uri->{calls.incrementAndGet();return new FacebookShareUrlResolver.Page(302,"/club/posts/123?tracking=x","");});
        assertThat(resolver.resolve(SHARE)).isEqualTo("https://www.facebook.com/club/posts/123");
        assertThat(calls.get()).isEqualTo(1);
    }
    @Test void readsCanonicalOrOpenGraphWithEitherAttributeOrder() {
        for(String html:new String[]{"<link href='https://m.facebook.com/reel/123/?x=1&amp;y=2' rel='canonical'>",
            "<meta content=\"https://www.facebook.com/club/videos/123\" property=\"og:url\">"}) {
            var resolver=new FacebookShareUrlResolver(uri->new FacebookShareUrlResolver.Page(200,null,html));
            assertThat(resolver.resolve(SHARE)).endsWith("/123");
        }
    }
    @Test void supportsShareReelsAndVideoWatchRedirects() {
        var resolver=new FacebookShareUrlResolver(uri->new FacebookShareUrlResolver.Page(302,"/watch/?v=123&tracking=x", ""));
        assertThat(resolver.resolve("https://m.facebook.com/share/v/abc/")).isEqualTo("https://www.facebook.com/watch?v=123");
    }
    @Test void rejectsUnsafeDestinationsBeforeFollowingThem() {
        for(String target:new String[]{"https://127.0.0.1/", "http://www.facebook.com/club/posts/1", "https://www.facebook.com.evil.test/",
            "https://evil@www.facebook.com/club/posts/1", "https://www.facebook.com:8443/club/posts/1", "/login/?next=https://evil.test"}) {
            var calls=new AtomicInteger();
            var resolver=new FacebookShareUrlResolver(uri->{calls.incrementAndGet();return new FacebookShareUrlResolver.Page(302,target,"");});
            assertThatThrownBy(()->resolver.resolve(SHARE)).isInstanceOf(ApiException.class);
            assertThat(calls.get()).isEqualTo(1);
        }
    }
    @Test void rejectsLoopsLoginPagesProviderErrorsAndNetworkFailure() {
        for(var resolver:new FacebookShareUrlResolver[]{
            new FacebookShareUrlResolver(uri->new FacebookShareUrlResolver.Page(302,SHARE,"")),
            new FacebookShareUrlResolver(uri->new FacebookShareUrlResolver.Page(200,null,"<html>Log in</html>")),
            new FacebookShareUrlResolver(uri->new FacebookShareUrlResolver.Page(403,null,"")),
            new FacebookShareUrlResolver(uri->{throw new java.net.http.HttpTimeoutException("timeout");})})
            assertThatThrownBy(()->resolver.resolve(SHARE)).isInstanceOf(ApiException.class);
    }
    @Test void canonicalStoryAndWatchUrlsHaveStableIdentity() {
        assertThat(MarketingContentUrlPolicy.parse("https://m.facebook.com/story.php?story_fbid=123&id=456&x=y").canonicalUrl())
            .isEqualTo("https://www.facebook.com/456/posts/123");
    }
}
