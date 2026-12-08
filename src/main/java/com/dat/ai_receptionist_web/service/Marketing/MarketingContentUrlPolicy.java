package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.enums.Marketing.MarketingPlatform;
import java.net.URI;
import java.util.*;
import static com.dat.ai_receptionist_web.service.Marketing.MarketingAccessService.invalid;
/** Parses only supported canonical post URLs. Never fetches user-supplied URLs. */
public final class MarketingContentUrlPolicy {
    private MarketingContentUrlPolicy() {
    }
    public record Post(MarketingPlatform platform,String externalPostId,String canonicalUrl) {
    }
    public static Post parse(String input) {
        try {
            URI u=URI.create(input.trim());
            if(!"https".equalsIgnoreCase(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||u.getPort()!=-1)throw invalid("HTTPS post URL is required");
            String host=u.getHost().toLowerCase(Locale.ROOT);
            String path=u.getPath();
            if(host.equals("youtu.be")||Set.of("youtube.com","www.youtube.com","m.youtube.com").contains(host)) {
                String id=null;
                if(host.equals("youtu.be"))id=path.substring(1);
                else if(path.matches("/(shorts|embed)/[A-Za-z0-9_-]{11}"))id=path.substring(path.lastIndexOf('/')+1);
                else if(path.equals("/watch")&&u.getRawQuery()!=null)for(String part:u.getRawQuery().split("&"))if(part.startsWith("v="))id=part.substring(2);
                if(id==null||!id.matches("[A-Za-z0-9_-]{11}"))throw invalid("YouTube video ID is required");
                return new Post(MarketingPlatform.YOUTUBE,id,"https://www.youtube.com/watch?v="+id);
            }
            if(Set.of("tiktok.com","www.tiktok.com","m.tiktok.com").contains(host)) {
                if(!path.matches("/@[A-Za-z0-9_.]+/video/[0-9]+/?"))throw invalid("Use a full TikTok video URL");
                path=path.replaceAll("/$","");
                String id=path.substring(path.lastIndexOf('/')+1);
                return new Post(MarketingPlatform.TIKTOK,id,"https://www.tiktok.com"+path);
            }
            if(Set.of("facebook.com","www.facebook.com","m.facebook.com").contains(host)) {
                if(Set.of("/story.php","/permalink.php","/watch","/watch/").contains(path)) {
                    java.util.Map<String,String> query=new java.util.HashMap<>();
                    if(u.getRawQuery()!=null)for(String part:u.getRawQuery().split("&")) {
                        String[] pair=part.split("=",2);
                        if(pair.length==2)query.put(pair[0],pair[1]);
                    }
                    if(path.startsWith("/watch") && query.getOrDefault("v","").matches("[0-9]+"))
                        return new Post(MarketingPlatform.FACEBOOK,query.get("v"),"https://www.facebook.com/watch?v="+query.get("v"));
                    if(query.getOrDefault("id","").matches("[0-9]+") && query.getOrDefault("story_fbid","").matches("[A-Za-z0-9]+"))
                        return new Post(MarketingPlatform.FACEBOOK,query.get("story_fbid"),"https://www.facebook.com/"+query.get("id")+"/posts/"+query.get("story_fbid"));
                }
                if(path.matches("/reel/[0-9]+/?")) {
                    String id=path.replaceAll("/$","").substring(6);
                    return new Post(MarketingPlatform.FACEBOOK,id,"https://www.facebook.com/reel/"+id);
                }
                if(path.matches("/[A-Za-z0-9.]+/(posts|videos)/[A-Za-z0-9]+/?")) {
                    path=path.replaceAll("/$","");
                    String id=path.substring(path.lastIndexOf('/')+1);
                    return new Post(MarketingPlatform.FACEBOOK,id,"https://www.facebook.com"+path);
                }
                throw invalid("Use a canonical Facebook post, video or reel URL");
            }
            if(Set.of("instagram.com","www.instagram.com").contains(host)) {
                if(!path.matches("/(p|reel|tv)/[A-Za-z0-9_-]+/?"))throw invalid("Use a canonical Instagram post URL");
                path=path.replaceAll("/$", "");
                return new Post(MarketingPlatform.INSTAGRAM,path.substring(path.lastIndexOf('/')+1),"https://www.instagram.com"+path);
            }
            throw invalid("Unsupported social post host");
        }
        catch(IllegalArgumentException e) {
            throw invalid("Invalid post URL");
        }
    }
}
