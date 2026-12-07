package com.dat.ai_receptionist_web.service.SocialPlatform.instagram;
import com.dat.ai_receptionist_web.service.SocialPlatform.*;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingPlatform;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import static com.dat.ai_receptionist_web.service.SocialPlatform.PlatformSupport.*;
@Component
public class InstagramPlatformProvider implements SocialPlatformProvider {
    private final MetaGraph graph;
    public InstagramPlatformProvider(MetaGraph graph){this.graph=graph;}
    public MarketingPlatform platform(){return MarketingPlatform.INSTAGRAM;}
    public boolean available(String token){return token!=null&&!token.isBlank()&&graph.configured();}
    public void verify(String account,String token){
        if(!account.equals(graph.get(id(account)+"?fields=id,username",token).path("id").asText()))throw new Failure("ACCOUNT_NOT_ACCESSIBLE",null,false);
    }
    @Override
    public AccountProfile inspectToken(String externalAccountId, String token) {
        if (externalAccountId == null || externalAccountId.isBlank()) {
            throw new Failure("ACCOUNT_ID_REQUIRED", null, false);
        }
        var v = graph.get(id(externalAccountId) + "?fields=id,username,name,profile_picture_url", token);
        String resolvedId = v.path("id").asText();
        if (!externalAccountId.equals(resolvedId)) {
            throw new Failure("ACCOUNT_NOT_ACCESSIBLE", null, false);
        }
        String name = v.path("name").asText(null);
        if (name == null || name.isBlank()) {
            name = v.path("username").asText(null);
        }
        String avatar = v.path("profile_picture_url").asText(null);
        return new AccountProfile(
            resolvedId,
            name != null && !name.isBlank() ? name : resolvedId,
            avatar != null && !avatar.isBlank() ? avatar : null,
            java.util.List.of("instagram_basic", "instagram_manage_insights")
        );
    }
    private JsonNode media(String post,String account,String token){
        var v=graph.get(id(post)+"?fields=id,owner,caption,timestamp,permalink,thumbnail_url,media_type,like_count,comments_count",token);
        if(!account.equals(v.path("owner").path("id").asText()))throw new Failure("ACCOUNT_MISMATCH",null,false);
        return v;
    }
    public ResolvedPost resolve(String url,String post,String account,String token){
        verify(account,token);
        // A shortcode is not an API media ID. Search at most 500 owned media, never follow provider next URLs.
        if(post==null||!post.matches("[0-9]+")) {
            String after=null;String found=null;
            for(int page=0;page<5&&found==null;page++) {
                var result=graph.get(id(account)+"/media?fields=id,permalink&limit=100"+(after==null?"":"&after="+URLEncoder.encode(after,StandardCharsets.UTF_8)),token);
                for(var m:result.path("data"))if(normalize(url).equals(normalize(m.path("permalink").asText()))) {found=m.path("id").asText();break;}
                after=result.path("paging").path("cursors").path("after").asText(null);
                if(after==null||!result.path("paging").hasNonNull("next"))break;
            }
            if(found==null)throw new Failure("MEDIA_ID_REQUIRED",null,false);
            post=found;
        }
        var v=media(post,account,token);
        if(!normalize(url).equals(normalize(v.path("permalink").asText())))throw new Failure("POST_URL_MISMATCH",null,false);
        return new ResolvedPost(v.path("id").asText(),normalize(v.path("permalink").asText()),title(v.path("caption").asText(null)),date(v.path("timestamp").asText(null)),v.path("thumbnail_url").asText(null));
    }
    private String normalize(String url){return url.replace("www.instagram.com","instagram.com").replaceAll("[?].*$","").replaceAll("/+$","");}
    public Metadata metadata(String post,String account,String token){var v=media(post,account,token);return new Metadata(title(v.path("caption").asText(null)),date(v.path("timestamp").asText(null)));}
    public Metrics fetch(String post,String account,String token){
        var v=media(post,account,token);
        return new Metrics(graph.optionalInsight(post,"views","insights",token),metric(v,"like_count"),metric(v,"comments_count"),graph.optionalInsight(post,"shares","insights",token),graph.optionalInsight(post,"reach","insights",token));
    }
}
