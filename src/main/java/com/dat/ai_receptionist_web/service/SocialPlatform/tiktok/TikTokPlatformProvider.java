package com.dat.ai_receptionist_web.service.SocialPlatform.tiktok;
import com.dat.ai_receptionist_web.service.SocialPlatform.*;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingPlatform;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import java.time.*;
import static com.dat.ai_receptionist_web.service.SocialPlatform.PlatformSupport.*;
@Component
public class TikTokPlatformProvider implements SocialPlatformProvider {
    private final SocialPlatformHttpClient http;
    public TikTokPlatformProvider(SocialPlatformHttpClient http){this.http=http;}
    public MarketingPlatform platform(){return MarketingPlatform.TIKTOK;}
    public boolean available(String token){return token!=null&&!token.isBlank();}
    public void verify(String account,String token){
        var v=http.request("https://open.tiktokapis.com/v2/user/info/?fields=open_id","GET",null,token,false);
        if(!account.equals(v.path("data").path("user").path("open_id").asText()))throw new Failure("ACCOUNT_MISMATCH",null,false);
    }
    @Override
    public AccountProfile inspectToken(String externalAccountId, String token) {
        var user = http.request("https://open.tiktokapis.com/v2/user/info/?fields=open_id,display_name,avatar_url", "GET", null, token, false)
            .path("data").path("user");
        String resolvedId = user.path("open_id").asText();
        if (resolvedId == null || resolvedId.isBlank()) {
            throw new Failure("ACCOUNT_NOT_ACCESSIBLE", null, false);
        }
        if (externalAccountId != null && !externalAccountId.isBlank() && !externalAccountId.equals(resolvedId)) {
            throw new Failure("ACCOUNT_MISMATCH", null, false);
        }
        String name = user.path("display_name").asText(null);
        String avatar = user.path("avatar_url").asText(null);
        return new AccountProfile(
            resolvedId,
            name != null && !name.isBlank() ? name : resolvedId,
            avatar != null && !avatar.isBlank() ? avatar : null,
            java.util.List.of("user.info.basic", "video.list")
        );
    }
    private JsonNode video(String post,String account,String token){
        verify(account,token);
        var v=http.request("https://open.tiktokapis.com/v2/video/query/?fields=id,title,create_time,cover_image_url,view_count,like_count,comment_count,share_count",
            "POST","{\"filters\":{\"video_ids\":[\""+id(post)+"\"]}}",token,false).path("data").path("videos").path(0);
        if(!post.equals(v.path("id").asText()))throw new Failure("POST_NOT_ACCESSIBLE",null,false);
        return v;
    }
    public Metadata metadata(String post,String account,String token){var v=video(post,account,token);return new Metadata(title(v.path("title").asText(null)),v.hasNonNull("create_time")?LocalDateTime.ofInstant(Instant.ofEpochSecond(v.path("create_time").asLong()),ZoneId.systemDefault()):null);}
    public ResolvedPost resolve(String url,String post,String account,String token){
        var v=video(post,account,token);
        return new ResolvedPost(post,url,title(v.path("title").asText(null)),v.hasNonNull("create_time")?LocalDateTime.ofInstant(Instant.ofEpochSecond(v.path("create_time").asLong()),ZoneId.systemDefault()):null,v.path("cover_image_url").asText(null));
    }
    public Metrics fetch(String post,String account,String token){var v=video(post,account,token);return new Metrics(metric(v,"view_count"),metric(v,"like_count"),metric(v,"comment_count"),metric(v,"share_count"),null);}
}
