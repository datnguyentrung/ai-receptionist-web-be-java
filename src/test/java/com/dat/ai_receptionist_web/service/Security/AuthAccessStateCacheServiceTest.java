package com.dat.ai_receptionist_web.service.Security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthAccessStateCacheServiceTest {
    @Mock StringRedisTemplate redisTemplate;
    @Mock ValueOperations<String, String> valueOps;
    @Mock SetOperations<String, String> setOps;

    AuthAccessStateCacheService cacheService;
    ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        cacheService = new AuthAccessStateCacheService(redisTemplate, objectMapper);
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void putsAndGetsCachedAccessState() throws Exception {
        UUID sessionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        var state = new AuthAccessStateCacheService.CachedAccessState(
                false, LocalDateTime.now().plusMinutes(10), tenantId,
                "ACTIVE", "ACTIVE", null, null, null, true, "ACTIVE", 3L, Map.of("MANAGER", 7L)
        );
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(redisTemplate.opsForSet()).thenReturn(setOps);

        cacheService.put(sessionId, userId, state);

        verify(valueOps).set(eq("auth:access-state:" + sessionId + ":" + userId), anyString(), any(Duration.class));
        verify(setOps).add("auth:user-sessions:" + userId, sessionId.toString());

        String json = objectMapper.writeValueAsString(state);
        when(valueOps.get("auth:access-state:" + sessionId + ":" + userId)).thenReturn(json);

        Optional<AuthAccessStateCacheService.CachedAccessState> loaded = cacheService.get(sessionId, userId);
        assertThat(loaded).isPresent();
        assertThat(loaded.get().authorizationVersion()).isEqualTo(3L);
        assertThat(loaded.get().rolePermissionVersions()).containsEntry("MANAGER", 7L);
    }

    @Test
    void returnsEmptySilentlyWhenRedisFails() {
        when(redisTemplate.opsForValue()).thenThrow(new RuntimeException("Redis down"));
        assertThat(cacheService.get(UUID.randomUUID(), UUID.randomUUID())).isEmpty();
    }

    @Test
    void evictsUserSessionsOnlyAfterTransactionCommits() {
        UUID userId = UUID.randomUUID();
        UUID s1 = UUID.randomUUID();
        when(redisTemplate.opsForSet()).thenReturn(setOps);
        when(setOps.members("auth:user-sessions:" + userId)).thenReturn(Set.of(s1.toString()));

        TransactionSynchronizationManager.initSynchronization();
        cacheService.evictUserSessionsAfterCommit(userId);

        verify(redisTemplate, never()).delete(anyCollection());

        for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
            sync.afterCommit();
        }

        verify(redisTemplate).delete(List.of(
                "auth:user-sessions:" + userId,
                "auth:access-state:" + s1 + ":" + userId
        ));
    }
}
