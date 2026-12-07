package com.dat.ai_receptionist_web.service.SocialPlatform.youtube;
import com.dat.ai_receptionist_web.service.SocialPlatform.*;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingPlatform;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import static com.dat.ai_receptionist_web.service.SocialPlatform.PlatformSupport.*;
@Component
public class YouTubePlatformProvider implements SocialPlatformProvider {
    private final SocialPlatformHttpClient http;
    public YouTubePlatformProvider(SocialPlatformHttpClient http) {this.http=http;}
    public MarketingPlatform platform(){return MarketingPlatform.YOUTUBE;}
    public boolean available(String token){return token!=null&&!token.isBlank();}
    public void verify(String account,String token){
        var v=http.request("https://www.googleapis.com/youtube/v3/channels?part=id&id="+id(account),"GET",null,token,true);
        if(!account.equals(v.path("items").path(0).path("id").asText()))throw new Failure("ACCOUNT_NOT_ACCESSIBLE",null,false);
    }
    @Override
    public AccountProfile inspectToken(String externalAccountId, String token) {
        if (externalAccountId == null || externalAccountId.isBlank()) {
            throw new Failure("ACCOUNT_ID_REQUIRED", null, false);
        }
        var item = http.request("https://www.googleapis.com/youtube/v3/channels?part=id,snippet&id=" + id(externalAccountId), "GET", null, token, true)
            .path("items").path(0);
        String resolvedId = item.path("id").asText();
        if (!externalAccountId.equals(resolvedId)) {
            throw new Failure("ACCOUNT_NOT_ACCESSIBLE", null, false);
        }
        var snippet = item.path("snippet");
        String title = snippet.path("title").asText(null);
        String avatar = snippet.path("thumbnails").path("default").path("url").asText(null);
        return new AccountProfile(
            resolvedId,
            title != null && !title.isBlank() ? title : resolvedId,
            avatar != null && !avatar.isBlank() ? avatar : null,
            java.util.List.of("youtube.readonly")
        );
    }
    private JsonNode video(String post,String account,String token){
        var v=http.request("https://www.googleapis.com/youtube/v3/videos?part=snippet,statistics&id="+id(post),"GET",null,token,true).path("items").path(0);
        if(!account.equals(v.path("snippet").path("channelId").asText()))throw new Failure("ACCOUNT_MISMATCH",null,false);
        return v;
    }
    public Metadata metadata(String post,String account,String token){var s=video(post,account,token).path("snippet");return new Metadata(title(s.path("title").asText(null)),date(s.path("publishedAt").asText(null)));}
    public ResolvedPost resolve(String url,String post,String account,String token){
        var s=video(post,account,token).path("snippet");
        return new ResolvedPost(post,url,title(s.path("title").asText(null)),date(s.path("publishedAt").asText(null)),s.path("thumbnails").path("default").path("url").asText(null));
    }
    public Metrics fetch(String post,String account,String token){var s=video(post,account,token).path("statistics");return new Metrics(metric(s,"viewCount"),metric(s,"likeCount"),metric(s,"commentCount"),null,null);}
}
