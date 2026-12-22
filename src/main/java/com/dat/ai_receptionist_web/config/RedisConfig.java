package com.dat.ai_receptionist_web.config;

import com.dat.ai_receptionist_web.cache.CacheMetrics;
import com.dat.ai_receptionist_web.cache.CircuitBreakingCacheManager;
import com.dat.ai_receptionist_web.cache.RedisCircuitBreaker;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.lettuce.core.ClientOptions;
import io.lettuce.core.SocketOptions;
import io.lettuce.core.TimeoutOptions;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.serializer.GenericJacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.scheduling.annotation.EnableAsync;
import tools.jackson.databind.DefaultTyping;
import tools.jackson.databind.jsontype.BasicPolymorphicTypeValidator;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

@Configuration
@EnableCaching
@Slf4j
@EnableAsync
public class RedisConfig implements CachingConfigurer {

    @Value("${spring.data.redis.host}")
    private String redisHost;

    @Value("${spring.data.redis.port}")
    private int redisPort;

    @Value("${spring.data.redis.username}")
    private String redisUsername;

    @Value("${spring.data.redis.password}")
    private String redisPassword;

    @Value("${spring.data.redis.connect-timeout:2s}")
    private Duration redisConnectTimeout;

    @Value("${spring.data.redis.timeout:2s}")
    private Duration redisCommandTimeout;

    @Value("${spring.data.redis.ssl.enabled:false}")
    private boolean redisSslEnabled;

    @Value("${spring.data.redis.ssl.disable-peer-verification:true}")
    private boolean redisDisablePeerVerification;

    @Value("${app.cache.env:default}")
    private String cacheEnv = "default";

    @Value("${app.cache.schema-version:1}")
    private int cacheSchemaVersion = 1;

    @Value("${app.cache.default-ttl:1h}")
    private Duration defaultCacheTtl = Duration.ofHours(1);

    private CacheMetrics cacheMetrics;
    private RedisCircuitBreaker circuitBreaker;

    @Autowired(required = false)
    void setCacheMetrics(CacheMetrics cacheMetrics) {
        this.cacheMetrics = cacheMetrics;
    }

    @Autowired(required = false)
    void setCircuitBreaker(RedisCircuitBreaker circuitBreaker) {
        this.circuitBreaker = circuitBreaker;
    }

    @Bean
    public LettuceConnectionFactory lettuceConnectionFactory() {
        RedisStandaloneConfiguration config = new RedisStandaloneConfiguration(redisHost, redisPort);

        // Chỉ set user/pass nếu trong .env có (phòng lỗi null)
        if (redisUsername != null && !redisUsername.isEmpty()) {
            config.setUsername(redisUsername);
        }
        if (redisPassword != null && !redisPassword.isEmpty()) {
            config.setPassword(redisPassword);
        }

        LettuceClientConfiguration.LettuceClientConfigurationBuilder clientBuilder =
                LettuceClientConfiguration.builder()
                        .commandTimeout(redisCommandTimeout)
                        .shutdownTimeout(Duration.ofMillis(100))
                        .clientOptions(ClientOptions.builder()
                                .socketOptions(SocketOptions.builder()
                                        .connectTimeout(redisConnectTimeout)
                                        // Phát hiện sớm kết nối half-open (NAT/firewall/Render cắt idle).
                                        .keepAlive(SocketOptions.KeepAliveOptions.builder()
                                                .enable()
                                                .idle(Duration.ofSeconds(30))
                                                .interval(Duration.ofSeconds(10))
                                                .count(3)
                                                .build())
                                        .build())
                                .autoReconnect(true)
                                // Fail nhanh khi đang reconnect thay vì xếp hàng lệnh chờ timeout.
                                .disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS)
                                // PING trước khi dùng kết nối mới/được nối lại.
                                .pingBeforeActivateConnection(true)
                                .timeoutOptions(TimeoutOptions.builder()
                                        .timeoutCommands()
                                        .fixedTimeout(redisCommandTimeout)
                                        .build())
                                .build());

        if (redisSslEnabled) {
            LettuceClientConfiguration.LettuceSslClientConfigurationBuilder sslBuilder = clientBuilder.useSsl();
            if (redisDisablePeerVerification) {
                sslBuilder.disablePeerVerification();
            }
            sslBuilder.and();
        }
        log.info(
                "Redis connection configured host={} port={} usernameConfigured={} sslEnabled={} connectTimeout={} commandTimeout={}",
                redisHost,
                redisPort,
                redisUsername != null && !redisUsername.isBlank(),
                redisSslEnabled,
                redisConnectTimeout,
                redisCommandTimeout
        );
        return new LettuceConnectionFactory(config, clientBuilder.build());
    }

    @Bean
    public RedisSerializer<Object> redisValueSerializer() {
        BasicPolymorphicTypeValidator ptv = BasicPolymorphicTypeValidator.builder()
                .allowIfSubType("com.dat.ai_receptionist_web.")
                .allowIfSubType("java.util.")
                .allowIfSubType("java.time.")
                .allowIfSubType("java.math.")
                .allowIfSubType(Long.class)
                .allowIfSubType(Integer.class)
                .allowIfSubType(Double.class)
                .allowIfSubType(Boolean.class)
                .allowIfSubType(String.class)
                .build();

        return GenericJacksonJsonRedisSerializer.builder()
                .customize(mapper -> mapper.activateDefaultTyping(
                        ptv,
                        DefaultTyping.NON_FINAL,
                        JsonTypeInfo.As.WRAPPER_ARRAY))
                // Cache values are deserialized as Object; force the writer to use the
                // same root type so immutable lists also retain their collection type id.
                .writer((mapper, value) -> mapper.writerFor(Object.class).writeValueAsBytes(value))
                .build();
    }

    @Bean
    public StringRedisTemplate stringRedisTemplate() {
        StringRedisTemplate template = new StringRedisTemplate();
        template.setConnectionFactory(lettuceConnectionFactory());

        template.setKeySerializer(new StringRedisSerializer());
        template.setValueSerializer(new StringRedisSerializer());
        template.setHashKeySerializer(new StringRedisSerializer());
        template.setHashValueSerializer(new StringRedisSerializer());

        template.afterPropertiesSet();
        return template;
    }

    @Bean
    public RedisCacheConfiguration cacheConfiguration(RedisSerializer<Object> redisValueSerializer) {
        String env = (cacheEnv == null || cacheEnv.isBlank()) ? "default" : cacheEnv.trim();
        String globalPrefix = env + ":v" + cacheSchemaVersion + ":c:";
        Duration baseDefaultTtl = defaultCacheTtl == null ? Duration.ofHours(1) : defaultCacheTtl;

        return RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl((key, value) -> CacheTtlConfig.withJitter(baseDefaultTtl))
                .disableCachingNullValues()
                .computePrefixWith(cacheName -> globalPrefix + cacheName + ":")
                .serializeKeysWith(RedisSerializationContext.SerializationPair.fromSerializer(new StringRedisSerializer()))
                .serializeValuesWith(RedisSerializationContext.SerializationPair.fromSerializer(redisValueSerializer));
    }

    @Override
    public CacheErrorHandler errorHandler() {
        return new CacheErrorHandler() {
            @Override
            @SuppressWarnings("NullableProblems")
            public void handleCacheGetError(RuntimeException exception, Cache cache, Object key) {
                String cacheName = cache == null ? "unknown" : cache.getName();
                if (cacheMetrics != null) {
                    cacheMetrics.recordError(cacheName, "get");
                }
                if (circuitBreaker != null) {
                    circuitBreaker.recordFailure();
                }
                log.warn("Redis GET error cache={} key={}: {}", cacheName, key, exception.getMessage());
            }

            @Override
            @SuppressWarnings("NullableProblems")
            public void handleCachePutError(RuntimeException exception, Cache cache, Object key, Object value) {
                String cacheName = cache == null ? "unknown" : cache.getName();
                if (cacheMetrics != null) {
                    cacheMetrics.recordError(cacheName, "put");
                }
                if (circuitBreaker != null) {
                    circuitBreaker.recordFailure();
                }
                log.warn("Redis PUT error cache={} key={}: {}", cacheName, key, exception.getMessage());
            }

            @Override
            @SuppressWarnings("NullableProblems")
            public void handleCacheEvictError(RuntimeException exception, Cache cache, Object key) {
                String cacheName = cache == null ? "unknown" : cache.getName();
                if (cacheMetrics != null) {
                    cacheMetrics.recordError(cacheName, "evict");
                }
                if (circuitBreaker != null) {
                    circuitBreaker.recordFailure();
                }
                log.error("Redis EVICT error cache={} key={}: {}", cacheName, key, exception.getMessage());
            }

            @Override
            @SuppressWarnings("NullableProblems")
            public void handleCacheClearError(RuntimeException exception, Cache cache) {
                String cacheName = cache == null ? "unknown" : cache.getName();
                if (cacheMetrics != null) {
                    cacheMetrics.recordError(cacheName, "clear");
                }
                if (circuitBreaker != null) {
                    circuitBreaker.recordFailure();
                }
                log.error("Redis CLEAR error cache={}: {}", cacheName, exception.getMessage());
            }
        };
    }

    @Bean(name = "redisCacheManager")
    @Primary
    public CacheManager redisCacheManager(
            LettuceConnectionFactory connectionFactory,
            RedisCacheConfiguration cacheConfiguration,
            @Value("${app.background.active-tenant-cache-ttl:60s}") Duration activeTenantTtl,
            @Value("${app.background.notification-policy-cache-ttl:60s}") Duration policyTtl
    ) {
        RedisCacheConfiguration defaultConfig = cacheConfiguration;
        Map<String, RedisCacheConfiguration> specificCacheConfigs = new HashMap<>();

        specificCacheConfigs.put("activeJobTenants", withJitteredTtl(defaultConfig, activeTenantTtl));
        specificCacheConfigs.put("tenantNotificationPolicies", withJitteredTtl(defaultConfig, policyTtl));
        specificCacheConfigs.put("tenantByPath", withJitteredTtl(defaultConfig, Duration.ofMinutes(10)));
        specificCacheConfigs.put("permissionList", withJitteredTtl(defaultConfig, Duration.ofHours(6)));
        specificCacheConfigs.put("roleList", withJitteredTtl(defaultConfig, Duration.ofHours(1)));
        specificCacheConfigs.put("deviceSummary", withJitteredTtl(defaultConfig, Duration.ofSeconds(60)));
        specificCacheConfigs.put("marketingAnalytics", withJitteredTtl(defaultConfig, Duration.ofSeconds(90)));
        specificCacheConfigs.put("marketingAlerts", withJitteredTtl(defaultConfig, Duration.ofSeconds(60)));
        specificCacheConfigs.put("classSessionList", withJitteredTtl(defaultConfig, Duration.ofSeconds(60)));
        specificCacheConfigs.put("classSessionCalendar", withJitteredTtl(defaultConfig, Duration.ofSeconds(60)));
        specificCacheConfigs.put("personYearlySummary", withJitteredTtl(defaultConfig, Duration.ofSeconds(120)));
        specificCacheConfigs.put("personYearlySummaryClosed", withJitteredTtl(defaultConfig, Duration.ofHours(1)));
        specificCacheConfigs.put("leadReferrers", withJitteredTtl(defaultConfig, Duration.ofMinutes(5)));

        RedisCacheManager delegate = RedisCacheManager.builder(connectionFactory)
                .cacheDefaults(defaultConfig)
                .withInitialCacheConfigurations(specificCacheConfigs)
                .build();
        return new CircuitBreakingCacheManager(delegate, circuitBreaker);
    }

    @Bean
    public ApplicationRunner cacheManagerStartupLogger(Map<String, CacheManager> cacheManagers) {
        return args -> {
            cacheManagers.forEach((name, cacheManager) ->
                    log.info("CacheManager bean [{}] = {}", name, cacheManager.getClass().getName())
            );
            CacheManager redisCacheManager = cacheManagers.get("redisCacheManager");
            log.info("Spring cache annotations explicitly use CacheManager [redisCacheManager] = {}",
                    redisCacheManager == null ? "<missing>" : redisCacheManager.getClass().getName());
        };
    }

    private static RedisCacheConfiguration withJitteredTtl(RedisCacheConfiguration baseConfig, Duration baseTtl) {
        return baseConfig.entryTtl((key, value) -> CacheTtlConfig.withJitter(baseTtl));
    }
}
