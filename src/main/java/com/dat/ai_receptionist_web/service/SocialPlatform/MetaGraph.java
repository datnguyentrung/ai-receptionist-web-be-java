package com.dat.ai_receptionist_web.service.SocialPlatform;
import com.dat.ai_receptionist_web.service.Marketing.MarketingMetricProvider.Failure;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
@Slf4j
@Component
public class MetaGraph {
    private final Environment env;
    private final SocialPlatformHttpClient http;
    public MetaGraph(Environment env,SocialPlatformHttpClient http){this.env=env;this.http=http;}
    public boolean configured(){return version()!=null;}
    private String version(){String v=env.getProperty("marketing.providers.facebook.graph-version");return v!=null&&v.matches("v[0-9]{1,2}[.][0-9]")?v:null;}
    public JsonNode get(String path,String token){
        if(version()==null)throw new Failure("PROVIDER_VERSION_REQUIRED",null,false);
        return http.request("https://graph.facebook.com/"+version()+"/"+path,"GET",null,token,false);
    }
    public Long optionalInsight(String post,String metric,String edge,String token){
        try {
            var values=get(PlatformSupport.id(post)+"/"+edge+"?metric="+metric,token).path("data");
            for(var v:values)if(metric.equals(v.path("name").asText())) {
                if(v.hasNonNull("total_value"))return PlatformSupport.metric(v.path("total_value"),"value");
                if(!v.path("values").isEmpty())return PlatformSupport.metric(v.path("values").path(0),"value");
            }
            return null;
        }catch(Failure f){if(f.retryable())throw f;return null;}
    }
    public List<String> optionalTokenScopes(String inputToken) {
        if (inputToken == null || inputToken.isBlank()) {
            return List.of();
        }
        String cleanToken = inputToken.strip();
        String encoded = URLEncoder.encode(cleanToken, StandardCharsets.UTF_8);
        return fetchDebugTokenScopes(encoded, cleanToken);
    }

    private List<String> fetchDebugTokenScopes(String encodedInputToken, String accessToken) {
        try {
            var root = get("debug_token?input_token=" + encodedInputToken, accessToken);
            var data = root.path("data");
            List<String> scopes = new ArrayList<>();
            for (var s : data.path("scopes")) {
                String value = s.asText();
                if (value != null && !value.isBlank()) {
                    scopes.add(value);
                }
            }
            if (scopes.isEmpty()) {
                log.warn("Facebook debug_token returned empty scopes (is_valid={}, app_id={})",
                    data.path("is_valid").asText(), data.path("app_id").asText());
            }
            return List.copyOf(scopes);
        } catch (RuntimeException e) {
            log.warn("Facebook debug_token failed: {}", e.getMessage());
            return List.of();
        }
    }
}
