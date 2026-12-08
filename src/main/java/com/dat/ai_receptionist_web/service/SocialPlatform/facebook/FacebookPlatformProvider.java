package com.dat.ai_receptionist_web.service.SocialPlatform.facebook;
import com.dat.ai_receptionist_web.service.SocialPlatform.*;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingPlatform;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import static com.dat.ai_receptionist_web.service.SocialPlatform.PlatformSupport.*;
@Slf4j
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
        String thumbnailUrl=v.path("full_picture").asText(null);
        if(thumbnailUrl==null||thumbnailUrl.isBlank())thumbnailUrl=optionalThumbnail(found,token);
        return new ResolvedPost(found,url,title(v.path(apiId.contains("_")?"message":"description").asText(null)),date(v.path("created_time").asText(null)),thumbnailUrl);
    }
    private String optionalThumbnail(String post,String token){
        try {
            var pic=graph.get(id(post)+"?fields="+(post.contains("_")?"full_picture":"picture"),token);
            if(pic==null)return null;
            String value=pic.path(post.contains("_")?"full_picture":"picture").asText(null);
            if(value!=null&&!value.isBlank())return value;
            if(post.contains("_")) {
                var attachments=graph.get(id(post)+"?fields=attachments{media,subattachments{media}}",token);
                return attachments==null?null:attachmentThumbnail(attachments.path("attachments"));
            }
            return null;
        }catch(Failure f){
            if(f.retryable())throw f;
            log.debug("Facebook optional thumbnail unavailable for post={}: {}",post,f.safeCode());
            return null;
        }
    }
    private String attachmentThumbnail(JsonNode attachments){
        for(var attachment:attachments.path("data")){
            String src=attachment.path("media").path("image").path("src").asText(null);
            if(src!=null&&!src.isBlank())return src;
            String nested=attachmentThumbnail(attachment.path("subattachments"));
            if(nested!=null)return nested;
        }
        return null;
    }
    public Metadata metadata(String post,String account,String token){var v=post(post,account,token);return new Metadata(title(v.path(post.contains("_")?"message":"description").asText(null)),date(v.path("created_time").asText(null)));}
    public Metrics fetch(String post,String account,String token){
        post(post,account,token);
        var v=graph.get(id(post)+"?fields=reactions.limit(0).summary(true),comments.limit(0).summary(true)",token);
        Long shares=null;
        try{shares=metric(graph.get(id(post)+"?fields=shares",token).path("shares"),"count");}catch(Failure f){
            if(f.retryable())throw f;
            log.warn("Facebook shares metric unavailable for post={}: {}",post,f.safeCode());
        }
        Long likes=metric(v.path("reactions").path("summary"),"total_count");
        if(likes==null)likes=metric(v.path("likes").path("summary"),"total_count");
        Long views=graph.optionalInsight(post,post.contains("_")?"post_media_view":"total_video_views",post.contains("_")?"insights":"video_insights",token);
        Long reach=graph.optionalInsight(post,post.contains("_")?"post_total_media_view_unique":"total_video_views_unique",post.contains("_")?"insights":"video_insights",token);
        return new Metrics(views,likes,metric(v.path("comments").path("summary"),"total_count"),shares,reach,optionalThumbnail(post,token));
    }
}
