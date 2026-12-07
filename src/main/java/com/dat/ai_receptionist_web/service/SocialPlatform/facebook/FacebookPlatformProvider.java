package com.dat.ai_receptionist_web.service.SocialPlatform.facebook;
import com.dat.ai_receptionist_web.service.SocialPlatform.*;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingPlatform;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import static com.dat.ai_receptionist_web.service.SocialPlatform.PlatformSupport.*;
@Component
public class FacebookPlatformProvider implements SocialPlatformProvider {
    private final MetaGraph graph;
    public FacebookPlatformProvider(MetaGraph graph){this.graph=graph;}
    public MarketingPlatform platform(){return MarketingPlatform.FACEBOOK;}
    public boolean available(String token){return token!=null&&!token.isBlank()&&graph.configured();}
    public void verify(String account,String token){
        if(!account.equals(graph.get("me?fields=id",token).path("id").asText()))throw new Failure("ACCOUNT_MISMATCH",null,false);
    }
    @Override
    public AccountProfile inspectToken(String externalAccountId, String token) {
        var v = graph.get("me?fields=id,name,picture.type(large)", token);
        String resolvedId = v.path("id").asText();
        if (resolvedId == null || resolvedId.isBlank()) {
            throw new Failure("ACCOUNT_NOT_ACCESSIBLE", null, false);
        }
        if (externalAccountId != null && !externalAccountId.isBlank() && !externalAccountId.equals(resolvedId)) {
            throw new Failure("ACCOUNT_MISMATCH", null, false);
        }
        String name = v.path("name").asText(null);
        String avatar = v.path("picture").path("data").path("url").asText(null);
        var scopes = graph.optionalTokenScopes(token);
        return new AccountProfile(
            resolvedId,
            name != null && !name.isBlank() ? name : resolvedId,
            avatar != null && !avatar.isBlank() ? avatar : null,
            scopes.isEmpty() ? java.util.List.of("pages_read_engagement", "read_insights") : scopes
        );
    }
    private JsonNode post(String post,String account,String token){
        verify(account,token);
        var v=graph.get(id(post)+"?fields=id,from,created_time,"+(post.contains("_")?"message":"description"),token);
        if(!account.equals(v.path("from").path("id").asText()))throw new Failure("ACCOUNT_MISMATCH",null,false);
        return v;
    }
    public ResolvedPost resolve(String url,String post,String account,String token){
        id(account);id(post);
        String apiId=url.contains("/posts/")&&!post.contains("_")?account+"_"+post:post;
        var v=post(apiId,account,token);
        String found=v.path("id").asText();id(found);
        return new ResolvedPost(found,url,title(v.path(apiId.contains("_")?"message":"description").asText(null)),date(v.path("created_time").asText(null)),null);
    }
    public Metadata metadata(String post,String account,String token){var v=post(post,account,token);return new Metadata(title(v.path(post.contains("_")?"message":"description").asText(null)),date(v.path("created_time").asText(null)));}
    public Metrics fetch(String post,String account,String token){
        post(post,account,token);
        var v=graph.get(id(post)+"?fields=likes.limit(0).summary(true),comments.limit(0).summary(true)",token);
        Long shares=null;
        try{shares=metric(graph.get(id(post)+"?fields=shares",token).path("shares"),"count");}catch(Failure f){if(f.retryable())throw f;}
        Long views=graph.optionalInsight(post,post.contains("_")?"post_media_view":"total_video_views",post.contains("_")?"insights":"video_insights",token);
        Long reach=graph.optionalInsight(post,post.contains("_")?"post_total_media_view_unique":"total_video_views_unique",post.contains("_")?"insights":"video_insights",token);
        return new Metrics(views,metric(v.path("likes").path("summary"),"total_count"),metric(v.path("comments").path("summary"),"total_count"),shares,reach);
    }
}
