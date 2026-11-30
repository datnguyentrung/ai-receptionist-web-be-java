package com.dat.ai_receptionist_web.config;

import com.dat.ai_receptionist_web.service.Marketing.*;
import com.dat.ai_receptionist_web.enums.Marketing.MarketingPlatform;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
@Configuration
public class MarketingProviderConfiguration {
    @Bean MarketingMetricProvider youtubeMarketingProvider(Environment env,ObjectMapper mapper)
    {
        return new MarketingHttpMetricProvider(MarketingPlatform.YOUTUBE,env,mapper);
    }
    @Bean MarketingMetricProvider tiktokMarketingProvider(Environment env,ObjectMapper mapper)
    {
        return new MarketingHttpMetricProvider(MarketingPlatform.TIKTOK,env,mapper);
    }
    @Bean MarketingMetricProvider facebookMarketingProvider(Environment env,ObjectMapper mapper)
    {
        return new MarketingHttpMetricProvider(MarketingPlatform.FACEBOOK,env,mapper);
    }
}
