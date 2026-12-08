package com.dat.ai_receptionist_web.service.Marketing;

import java.net.URI;
import java.net.URLDecoder;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import com.dat.ai_receptionist_web.error.ApiErrorResponseFactory;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.Flow;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;
import static com.dat.ai_receptionist_web.service.Marketing.MarketingAccessService.invalid;

/** Expands public Facebook share links without cookies or access tokens. */
@Slf4j
@Component
public class FacebookShareUrlResolver {
    record Page(int status, String location, String html) {}
    @FunctionalInterface interface Fetcher { Page fetch(URI uri) throws Exception; }
    private final Fetcher fetcher;
    public FacebookShareUrlResolver() {
        var client=HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(5)).build();
        fetcher=uri->{
            var request=HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(8))
                .header("User-Agent","Mozilla/5.0").header("Accept","text/html").GET().build();
            var pending=client.sendAsync(request, info->new LimitedBody());
            HttpResponse<String> response;
            try { response=pending.get(9,TimeUnit.SECONDS); }
            catch(TimeoutException | InterruptedException e) { pending.cancel(true); throw e; }
            return new Page(response.statusCode(),response.headers().firstValue("location").orElse(null),response.body());
        };
    }
    FacebookShareUrlResolver(Fetcher fetcher) { this.fetcher=fetcher; }
    private static final Set<String> HOSTS=Set.of("facebook.com","www.facebook.com","m.facebook.com","web.facebook.com","mbasic.facebook.com");
    private static URI facebook(String input) {
        try {
            URI uri=URI.create(input.trim());
            for(int depth=0;depth<4;depth++) {
                if(!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost()==null ||
                    uri.getUserInfo()!=null || (uri.getPort()!=-1 && uri.getPort()!=443))
                    throw invalid("Invalid Facebook share destination");
                String host=uri.getHost().toLowerCase(Locale.ROOT);
                if(HOSTS.contains(host)) return new URI("https",null,host,-1,uri.getPath(),uri.getQuery(),null);
                if(!host.equals("l.facebook.com") || !uri.getPath().equals("/l.php"))
                    throw invalid("Invalid Facebook share destination");
                String target=null;
                if(uri.getRawQuery()!=null) for(String pair:uri.getRawQuery().split("&")) {
                    String[] parts=pair.split("=",2);
                    if(parts.length==2 && parts[0].equals("u")) target=URLDecoder.decode(parts[1],StandardCharsets.UTF_8);
                }
                if(target==null) throw invalid("Facebook link wrapper has no destination");
                uri=URI.create(target);
            }
            throw invalid("Too many Facebook link wrappers");
        } catch(IllegalArgumentException | java.net.URISyntaxException e) { throw invalid("Invalid Facebook share URL"); }
    }
    private static void diagnostic(String stage,int status,int hop,URI uri,String reason) {
        log.warn("Facebook share stage={} status={} hop={} scheme={} host={} port={} path={} reason={} correlationId={}",
            stage,status,hop,uri==null?null:uri.getScheme(),uri==null?null:uri.getHost(),uri==null?-1:uri.getPort(),
            uri==null?null:uri.getRawPath(),reason,MDC.get(ApiErrorResponseFactory.CORRELATION_ID_MDC_KEY));
    }
    private static URI destination(URI base,String target,String stage,int status,int hop) {
        URI raw=null;
        try { raw=base.resolve(target); return facebook(raw.toString()); }
        catch(RuntimeException e) {
            diagnostic(stage,status,hop,raw,"DESTINATION_REJECTED");
            throw e;
        }
    }
    private static boolean login(URI uri) {
        String path=uri.getPath().toLowerCase(Locale.ROOT);
        return path.startsWith("/login") || path.startsWith("/checkpoint") || path.startsWith("/auth")
            || path.startsWith("/recover");
    }
    public static boolean isShare(String input) {
        try { return facebook(input).getPath().matches("/share/(?:[rvp]/)?[A-Za-z0-9]+/?"); }
        catch(com.dat.ai_receptionist_web.error.ApiException e) { return false; }
    }
    public String resolve(String input) {
        URI uri=facebook(input);
        if(!isShare(input)) throw invalid("Facebook share URL is required");
        Set<URI> seen=new HashSet<>();
        int hop=0;
        int status=0;
        String stage="input";
        try {
            for(;hop<5;hop++) {
                if(!seen.add(uri)) throw invalid("Facebook share redirect loop");
                if(login(uri)) throw invalid("Facebook share requires login or checkpoint; use a public post URL");
                if(!isShare(uri.toString())) return canonical(uri.toString());
                stage="fetch";
                var page=fetcher.fetch(uri);
                status=page.status();
                if(Set.of(301,302,303,307,308).contains(page.status()) && page.location()!=null) {
                    stage="redirect";
                    uri=destination(uri,page.location(),stage,status,hop);
                    continue;
                }
                if(page.status()!=200) throw invalid("Cannot open Facebook share link");
                stage="metadata";
                boolean loginCandidate=false;
                var tags=Pattern.compile("<(?:link|meta)\\b[^>]*>",Pattern.CASE_INSENSITIVE).matcher(page.html());
                while(tags.find()) {
                    Map<String,String> attrs=new HashMap<>();
                    var attributes=Pattern.compile("([\\w:-]+)\\s*=\\s*([\"'])(.*?)\\2",Pattern.DOTALL).matcher(tags.group());
                    while(attributes.find()) attrs.put(attributes.group(1).toLowerCase(Locale.ROOT),HtmlUtils.htmlUnescape(attributes.group(3)));
                    String target="canonical".equalsIgnoreCase(attrs.get("rel"))?attrs.get("href"):
                        "og:url".equalsIgnoreCase(attrs.get("property"))?attrs.get("content"):null;
                    if(target!=null) {
                        try {
                            var candidate=destination(uri,target,stage,status,hop);
                            if(login(candidate)) { loginCandidate=true; continue; }
                            if(!isShare(candidate.toString())) return canonical(candidate.toString());
                        } catch(com.dat.ai_receptionist_web.error.ApiException | IllegalArgumentException ignored) {
                            // A generic/unsafe canonical must not hide a later valid og:url.
                        }
                    }
                }
                if(loginCandidate || Pattern.compile("(?:action|href)=[\"'](?:https://[^/]+)?/(?:login|checkpoint)",Pattern.CASE_INSENSITIVE).matcher(page.html()).find())
                    throw invalid("Facebook share requires login or checkpoint; use a public post URL");
                throw invalid("Cannot resolve Facebook share link; use the original public post URL");
            }
            throw invalid("Too many Facebook share redirects");
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt(); throw invalid("Facebook share lookup interrupted");
        } catch(com.dat.ai_receptionist_web.error.ApiException e) { diagnostic(stage,status,hop,uri,"RESOLVE_REJECTED"); throw e; }
        catch(Exception e) { diagnostic(stage,status,hop,uri,e.getClass().getSimpleName()); throw invalid("Cannot resolve Facebook share link; try the original public post URL"); }
    }
    private String canonical(String url) {
        URI uri=facebook(url);
        try {
            return MarketingContentUrlPolicy.parse(new URI("https",null,"www.facebook.com",-1,uri.getPath(),uri.getQuery(),null).toString()).canonicalUrl();
        } catch(java.net.URISyntaxException e) { throw invalid("Invalid Facebook post URL"); }
    }

    static class LimitedBody implements HttpResponse.BodySubscriber<String> {
        private final HttpResponse.BodySubscriber<String> delegate=HttpResponse.BodySubscribers.ofString(StandardCharsets.UTF_8);
        private Flow.Subscription subscription;
        private int bytes;
        public CompletionStage<String> getBody(){return delegate.getBody();}
        public void onSubscribe(Flow.Subscription value){subscription=value;delegate.onSubscribe(value);}
        public void onNext(List<ByteBuffer> buffers){
            for(var buffer:buffers) bytes+=buffer.remaining();
            if(bytes>524288){subscription.cancel();delegate.onError(new IllegalStateException("Facebook page too large"));}
            else delegate.onNext(buffers);
        }
        public void onError(Throwable error){delegate.onError(error);}
        public void onComplete(){delegate.onComplete();}
    }
}
