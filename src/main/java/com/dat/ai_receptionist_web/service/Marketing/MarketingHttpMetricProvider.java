package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingPlatform;
import com.fasterxml.jackson.databind.*;
import org.springframework.core.env.Environment;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
/** Authenticated official APIs only. Redirects are disabled and no user-controlled host is used. */
public final class MarketingHttpMetricProvider implements MarketingMetricProvider {
    private final MarketingPlatform platform;
    private final Environment environment;
    private final ObjectMapper mapper;
    private final HttpClient client;
    private final Duration timeout;
    public MarketingHttpMetricProvider(MarketingPlatform platform,Environment environment,ObjectMapper mapper) {
        this(platform,environment,mapper,HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(5)).build());
    }
    MarketingHttpMetricProvider(MarketingPlatform platform,Environment environment,ObjectMapper mapper,HttpClient client) {
        this.platform=platform;
        this.environment=environment;
        this.mapper=mapper;
        this.client=client;
        this.timeout=Duration.ofSeconds(Math.max(1,Math.min(30,environment.getProperty("marketing.sync.http-timeout-seconds",
        Integer.class,10))));
    }
    public MarketingPlatform platform() {
        return platform;
    }
    public boolean available(String ref) {
        return secret(ref)!=null&&(platform!=MarketingPlatform.FACEBOOK||version()!=null);
    }
    private String secret(String ref) {
        if(ref==null||!ref.matches("[a-zA-Z0-9_-]{1,80}"))return null;
        String value=environment.getProperty("marketing.credentials."+TenantContext.requireTenantId()+"."+ref+".token");
        return value==null||value.isBlank()?null:value;
    }
    private String version() {
        String v=environment.getProperty("marketing.providers.facebook.graph-version");
        return v!=null&&v.matches("v[0-9]{1,2}[.][0-9]")?v:null;
    }
    private String token(String ref) {
        String secret=secret(ref);
        if(secret==null)throw new Failure("CREDENTIAL_REQUIRED",null,false);
        return secret;
    }
    public Metrics fetch(String postId,String accountId,String ref) {
        if(postId==null||!postId.matches("[A-Za-z0-9_-]{1,255}"))throw new Failure("INVALID_POST_ID",null,false);
        JsonNode result;
        switch(platform) {
            case YOUTUBE -> {
                result=request("https://www.googleapis.com/youtube/v3/videos?part=snippet,statistics&id="+encode(postId),"GET",null,
                ref);
                var video=result.path("items").path(0);
                if(video.isMissingNode())throw new Failure("POST_NOT_ACCESSIBLE",null,false);
                if(!accountId.equals(video.path("snippet").path("channelId").asText()))throw new Failure("ACCOUNT_MISMATCH",null,
                false);
                var s=video.path("statistics");
                return new Metrics(metric(s,"viewCount"),metric(s,"likeCount"),metric(s,"commentCount"),null,null);
            }
            case TIKTOK -> {
                result=request("https://open.tiktokapis.com/v2/video/query/?fields=id,view_count,like_count,comment_count,share_count",
                "POST","{\"filters\":{\"video_ids\":[\""+postId+"\"]}}",ref);
                if(!"ok".equals(result.path("error").path("code").asText("ok")))throw new Failure("PROVIDER_ACCESS_DENIED",null,
                false);
                var s=result.path("data").path("videos").path(0);
                if(s.isMissingNode()||!postId.equals(s.path("id").asText()))throw new Failure("POST_NOT_ACCESSIBLE",null,false);
                return new Metrics(metric(s,"view_count"),metric(s,"like_count"),metric(s,"comment_count"),metric(s,"share_count"),
                null);
            }
            case FACEBOOK -> {
                if(version()==null)throw new Failure("PROVIDER_VERSION_REQUIRED",null,false);
                if(!accountId.matches("[0-9]+"))throw new Failure("INVALID_ACCOUNT_ID",null,false);
                result=request("https://graph.facebook.com/"+version()+"/"+accountId+"_"+postId+"?fields=id,likes.limit(0).summary(true),comments.limit(0).summary(true),shares",
                "GET",null,ref);
                return new Metrics(null,metric(result.path("likes").path("summary"),"total_count"),metric(result.path("comments").path("summary"),
                "total_count"),metric(result.path("shares"),"count"),null);
            }
            default -> throw new Failure("UNSUPPORTED_PROVIDER",null,false);
        }
    }
    public Metadata metadata(String postId,String accountId,String ref) {
        if(postId==null||!postId.matches("[A-Za-z0-9_-]{1,255}"))throw new Failure("INVALID_POST_ID",null,false);
        JsonNode value;
        String title;
        java.time.LocalDateTime published;
        switch(platform) {
            case YOUTUBE-> {
                value=request("https://www.googleapis.com/youtube/v3/videos?part=snippet&id="+encode(postId),"GET",null,ref).path("items").path(0).path("snippet");
                if(!accountId.equals(value.path("channelId").asText()))throw new Failure("ACCOUNT_MISMATCH",null,false);
                title=value.path("title").asText(null);
                published=providerDate(value.path("publishedAt").asText(null));
            }
            case TIKTOK-> {
                value=request("https://open.tiktokapis.com/v2/video/query/?fields=id,title,create_time","POST","{\"filters\":{\"video_ids\":[\"" +
                postId+"\"]}}",ref).path("data").path("videos").path(0);
                if(!postId.equals(value.path("id").asText()))throw new Failure("POST_NOT_ACCESSIBLE",null,false);
                title=value.path("title").asText(null);
                published=value.hasNonNull("create_time")?java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochSecond(value.path("create_time").asLong()),
                java.time.ZoneId.systemDefault()):null;
            }
            case FACEBOOK-> {
                if(version()==null||!accountId.matches("[0-9]+"))throw new Failure("PROVIDER_CONFIGURATION_REQUIRED",null,false);
                value=request("https://graph.facebook.com/"+version()+"/"+accountId+"_"+postId+"?fields=message,created_time","GET",
                null,ref);
                title=value.path("message").asText(null);
                published=providerDate(value.path("created_time").asText(null));
            }
            default->throw new Failure("UNSUPPORTED_PROVIDER",null,false);
        }
        if(title!=null)title=title.strip();
        if(title!=null&&title.length()>255)title=title.substring(0,255);
        return new Metadata(title,published);
    }
    private java.time.LocalDateTime providerDate(String value) {
        if(value==null)return null;
        try {
            return java.time.OffsetDateTime.parse(value).atZoneSameInstant(java.time.ZoneId.systemDefault()).toLocalDateTime();
        }
        catch(java.time.format.DateTimeParseException invalid) {
            try {
                return java.time.OffsetDateTime.parse(value,java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssZ")).atZoneSameInstant(java.time.ZoneId.systemDefault()).toLocalDateTime();
            }
            catch(java.time.format.DateTimeParseException unsupported) {
                throw new Failure("INVALID_PROVIDER_DATE",null,false);
            }
        }
    }
    public void verify(String accountId,String ref) {
        if(accountId==null||!accountId.matches("[A-Za-z0-9_-]{1,255}"))throw new Failure("INVALID_ACCOUNT_ID",null,false);
        String found=switch(platform) {
            case YOUTUBE -> request("https://www.googleapis.com/youtube/v3/channels?part=id&id="+encode(accountId),"GET",null,
            ref).path("items").path(0).path("id").asText();
            case TIKTOK -> request("https://open.tiktokapis.com/v2/user/info/?fields=open_id","GET",null,ref).path("data").path("user").path("open_id").asText();
            case FACEBOOK -> {
                if(version()==null)throw new Failure("PROVIDER_VERSION_REQUIRED",null,false);
                yield request("https://graph.facebook.com/"+version()+"/"+encode(accountId)+"?fields=id","GET",null,ref).path("id").asText();
            }
            default -> throw new Failure("UNSUPPORTED_PROVIDER",null,false);
        };
        if(!accountId.equals(found))throw new Failure("ACCOUNT_NOT_ACCESSIBLE",null,false);
    }
    private JsonNode request(String uri,String method,String body,String ref) {
        String token=token(ref);
        var builder=HttpRequest.newBuilder(URI.create(uri)).timeout(timeout).header("Accept","application/json");
        if(platform==MarketingPlatform.YOUTUBE)builder.header("X-Goog-Api-Key",token);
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
                return mapper.readTree(bytes);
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
    static Duration retryAfter(String value) {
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
    static Long metric(JsonNode node,String field) {
        var n=node.get(field);
        if(n==null||n.isNull())return null;
        try {
            return Long.valueOf(n.asText());
        }
        catch(NumberFormatException e) {
            throw new Failure("INVALID_PROVIDER_METRIC",null,false);
        }
    }
    private String encode(String s) {
        return URLEncoder.encode(s,StandardCharsets.UTF_8);
    }
}
