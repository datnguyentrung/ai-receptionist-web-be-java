package com.dat.ai_receptionist_web.service.SocialPlatform;
import com.dat.ai_receptionist_web.service.Marketing.MarketingMetricProvider.Failure;
import com.fasterxml.jackson.databind.*;
import java.net.*;
import java.net.http.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
@Component
public class SocialPlatformHttpClient {
    private final ObjectMapper mapper;
    private final HttpClient client;
    private final Duration timeout;
    private com.dat.ai_receptionist_web.service.Security.RateLimitingService limiter;
    private int requestLimit=20;
    @org.springframework.beans.factory.annotation.Autowired
    public SocialPlatformHttpClient(ObjectMapper mapper, Environment env, com.dat.ai_receptionist_web.service.Security.RateLimitingService limiter) {
        this(mapper,HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(5)).build(),
            Duration.ofSeconds(Math.max(1,Math.min(30,env.getProperty("marketing.sync.http-timeout-seconds",Integer.class,10)))));
        this.limiter=limiter;
        this.requestLimit=Math.max(1,env.getProperty("marketing.sync.provider-requests-per-minute",Integer.class,20));
    }
    public SocialPlatformHttpClient(ObjectMapper mapper,HttpClient client,Duration timeout) {
        this.mapper=mapper;this.client=client;this.timeout=timeout;
    }
    public JsonNode request(String uri,String method,String body,String token, boolean apiKey) {
        if(token==null||token.isBlank())throw new Failure("CREDENTIAL_REQUIRED",null,false);
        URI target=URI.create(uri);
        if(!"https".equals(target.getScheme())||!Set.of("graph.facebook.com","open.tiktokapis.com","www.googleapis.com").contains(target.getHost())||target.getUserInfo()!=null||target.getPort()!=-1)
            throw new Failure("INVALID_PROVIDER_HOST",null,false);
        if(limiter!=null) {
            try {
                String identity=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(token.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                if(!limiter.allowDistributed("social-api",identity,requestLimit,Duration.ofMinutes(1)))throw new Failure("PROVIDER_RATE_LIMITED",Duration.ofMinutes(1),true);
            } catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException("SHA-256 unavailable");}
        }
        var builder=HttpRequest.newBuilder(URI.create(uri)).timeout(timeout).header("Accept","application/json");
        if(apiKey)builder.header("X-Goog-Api-Key",token);
        else builder.header("Authorization","Bearer "+token);
        if(method.equals("POST"))builder.header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        else builder.GET();
        try {
            long deadline=System.nanoTime()+timeout.toNanos();
            var response=client.send(builder.build(),HttpResponse.BodyHandlers.ofInputStream());
            try(var input=response.body()) {
                if(response.statusCode()==429)throw new Failure("PROVIDER_RATE_LIMITED",retryAfter(response.headers().firstValue("Retry-After").orElse(null)),
                true);
                if(response.statusCode()==401||response.statusCode()==403)throw new Failure("PROVIDER_ACCESS_DENIED",null,false);
                if(response.statusCode()<200||response.statusCode()>=300)throw new Failure(response.statusCode()>=500?"PROVIDER_UNAVAILABLE":"POST_NOT_ACCESSIBLE",
                null,response.statusCode()>=500);
                byte[] bytes=readBody(input,deadline);
                if(bytes.length>1024*1024)throw new Failure("PROVIDER_RESPONSE_TOO_LARGE",null,false);
                JsonNode value=mapper.readTree(bytes);
                if(value==null)throw new Failure("INVALID_PROVIDER_RESPONSE",null,false);
                if(value.has("error")) {
                    var error=value.path("error");
                    if(error.isObject() && error.has("code") && !"ok".equals(error.path("code").asText())) {
                        String code=error.path("code").asText();
                        boolean retry=Set.of("4","17","32","613","rate_limit_exceeded").contains(code)||error.path("is_transient").asBoolean(false);
                        throw new Failure(retry?"PROVIDER_RATE_LIMITED":"PROVIDER_ACCESS_DENIED",null,retry);
                    }
                }
                return value;
            }
        }
        catch(HttpTimeoutException e) {
            throw new Failure("PROVIDER_TIMEOUT",null,true);
        }
        catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Failure("PROVIDER_INTERRUPTED",null,true);
        }
        catch(java.io.IOException e) {
            throw new Failure("PROVIDER_IO_ERROR",null,true);
        }
    }
    private byte[] readBody(java.io.InputStream input,long deadline)throws java.io.IOException,InterruptedException {
        var read=new java.util.concurrent.FutureTask<byte[]>(()->input.readNBytes(1024*1024+1));
        Thread.ofVirtual().start(read);
        try {
            return read.get(Math.max(1,deadline-System.nanoTime()),java.util.concurrent.TimeUnit.NANOSECONDS);
        }
        catch(java.util.concurrent.TimeoutException e) {
            read.cancel(true);
            throw new HttpTimeoutException("Provider body timed out");
        }
        catch(java.util.concurrent.ExecutionException e) {
            throw new java.io.IOException("Provider body could not be read",e.getCause());
        }
    }
    public static Duration retryAfter(String value) {
        if(value==null)return null;
        try {
            long seconds=Long.parseLong(value);
            return Duration.ofSeconds(Math.max(0,seconds));
        }
        catch(NumberFormatException ignored) {
            try {
                return Duration.ofSeconds(Math.max(0,Duration.between(Instant.now(),ZonedDateTime.parse(value,DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()).getSeconds()));
            }
            catch(java.time.format.DateTimeParseException e) {
                return null;
            }
        }
    }
    public static Long metric(JsonNode node,String field) {
        var n=node.get(field);
        if(n==null||n.isNull())return null;
        try {
            return Long.valueOf(n.asText());
        }
        catch(NumberFormatException e) {
            throw new Failure("INVALID_PROVIDER_METRIC",null,false);
        }
    }
}
