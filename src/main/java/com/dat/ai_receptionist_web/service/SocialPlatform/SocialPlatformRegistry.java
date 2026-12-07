package com.dat.ai_receptionist_web.service.SocialPlatform;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingPlatform;
import com.dat.ai_receptionist_web.service.Marketing.MarketingMetricProvider.Failure;
import org.springframework.stereotype.Component;
import java.util.*;
@Component
public class SocialPlatformRegistry {
    private final Map<MarketingPlatform,SocialPlatformProvider> providers=new EnumMap<>(MarketingPlatform.class);
    public SocialPlatformRegistry(List<SocialPlatformProvider> values) {
        for(var p:values)if(providers.put(p.platform(),p)!=null)throw new IllegalStateException("Duplicate social platform provider");
    }
    public Optional<SocialPlatformProvider> find(MarketingPlatform platform) {return Optional.ofNullable(providers.get(platform));}
    public SocialPlatformProvider get(MarketingPlatform platform) {
        var p=providers.get(platform);
        if(p==null)throw new Failure("UNSUPPORTED_PROVIDER",null,false);
        return p;
    }
}
