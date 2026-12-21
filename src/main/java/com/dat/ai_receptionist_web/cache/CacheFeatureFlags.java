package com.dat.ai_receptionist_web.cache;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Evaluates {@code app.cache.<domain>.enabled} flags (default {@code true}) for
 * Spring cache {@code condition} SpEL expressions and runtime checks.
 */
@Component("cacheFeatureFlags")
public class CacheFeatureFlags {
    private static final String GLOBAL_FLAG = "app.cache.enabled";
    private final Environment environment;

    public CacheFeatureFlags(Environment environment) {
        this.environment = environment;
    }

    public boolean isEnabled(String groupOrDomain) {
        if (!environment.getProperty(GLOBAL_FLAG, Boolean.class, true)) {
            return false;
        }
        if (groupOrDomain == null || groupOrDomain.isBlank()) {
            return true;
        }
        String normalized = groupOrDomain.trim().toLowerCase(Locale.ROOT);
        return environment.getProperty("app.cache." + normalized + ".enabled", Boolean.class, true);
    }

    public boolean isEnabled(CacheDomain domain) {
        return domain == null ? isEnabled((String) null) : isEnabled(domain.key());
    }
}
