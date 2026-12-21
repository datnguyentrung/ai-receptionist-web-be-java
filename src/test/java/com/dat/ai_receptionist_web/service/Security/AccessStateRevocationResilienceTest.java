package com.dat.ai_receptionist_web.service.Security;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.cache.RedisCircuitBreaker;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Core.UserPerson;
import com.dat.ai_receptionist_web.domain.Security.Permission;
import com.dat.ai_receptionist_web.domain.Security.Role;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.mapper.Core.PersonMapper;
import com.dat.ai_receptionist_web.mapper.Core.UserPersonMapper;
import com.dat.ai_receptionist_web.mapper.Security.PermissionMapper;
import com.dat.ai_receptionist_web.mapper.Security.RoleMapper;
import com.dat.ai_receptionist_web.mapper.Security.UserMapper;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Core.UserPersonRepository;
import com.dat.ai_receptionist_web.repository.Security.PermissionRepository;
import com.dat.ai_receptionist_web.repository.Security.RoleRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRoleRepository;
import com.dat.ai_receptionist_web.service.Core.PersonService;
import com.dat.ai_receptionist_web.service.Core.UserPersonService;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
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
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AccessStateRevocationResilienceTest {

    @Mock StringRedisTemplate redisTemplate;
    @Mock ValueOperations<String, String> valueOps;
    @Mock SetOperations<String, String> setOps;

    private ObjectMapper objectMapper;
    private AuthAccessStateCacheService cacheService;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        cacheService = new AuthAccessStateCacheService(redisTemplate, objectMapper);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    @SuppressWarnings("unchecked")
    void sessionRevokeTombstone_blocksSubsequentStalePut_andDeletesState() {
        Map<String, String> store = new ConcurrentHashMap<>();
        Map<String, Set<String>> sets = new ConcurrentHashMap<>();

        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(redisTemplate.opsForSet()).thenReturn(setOps);
        when(valueOps.get(anyString())).thenAnswer(inv -> store.get(inv.getArgument(0, String.class)));
        doAnswer(inv -> {
            store.put(inv.getArgument(0, String.class), inv.getArgument(1, String.class));
            return null;
        }).when(valueOps).set(anyString(), anyString(), any(Duration.class));
        when(redisTemplate.delete(anyString())).thenAnswer(inv -> store.remove(inv.getArgument(0, String.class)) != null);
        when(setOps.remove(anyString(), any())).thenAnswer(inv -> {
            Set<String> s = sets.get(inv.getArgument(0, String.class));
            return s != null && s.remove(String.valueOf(inv.getArgument(1))) ? 1L : 0L;
        });

        // Emulate PUT_IF_NOT_REVOKED_SCRIPT: write KEYS[1] only when tombstone KEYS[2] is absent
        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any(), any(), any())).thenAnswer(inv -> {
            RedisScript<Long> script = inv.getArgument(0);
            assertThat(script.getScriptAsString()).contains("EXISTS", "KEYS[2]");
            List<String> keys = inv.getArgument(1);
            String stateKey = keys.get(0);
            String revokedKey = keys.get(1);
            String userSessionsKey = keys.get(2);
            String json = inv.getArgument(2, String.class);
            String sessionIdArg = inv.getArgument(4, String.class);
            if (store.containsKey(revokedKey)) {
                return 0L;
            }
            store.put(stateKey, json);
            sets.computeIfAbsent(userSessionsKey, ignored -> ConcurrentHashMap.newKeySet()).add(sessionIdArg);
            return 1L;
        });

        UUID sessionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        var state = new AuthAccessStateCacheService.CachedAccessState(
                false, LocalDateTime.now().plusMinutes(10), tenantId,
                "ACTIVE", "ACTIVE", null, null, null, true, "ACTIVE", 1L, Map.of("MEMBER", 1L)
        );

        // Before revoke: put stores state and get returns it
        cacheService.put(sessionId, userId, state);
        assertThat(cacheService.get(sessionId, userId)).isPresent();

        // Revoke session: writes tombstone and deletes state
        cacheService.evictSessionNow(sessionId, userId);
        assertThat(store).containsKey(AuthAccessStateCacheService.REVOKED_PREFIX + sessionId);
        assertThat(cacheService.get(sessionId, userId)).isEmpty();

        // Stale concurrent writer attempts put after revoke -> blocked by tombstone
        cacheService.put(sessionId, userId, state);
        assertThat(cacheService.get(sessionId, userId)).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void redisDown_triggersCircuitBreaker_andAuthFallsBackToEmptyWithoutThrowing() {
        AtomicLong clock = new AtomicLong(0L);
        RedisCircuitBreaker breaker = new RedisCircuitBreaker(true, 2, Duration.ofSeconds(15), clock::get);
        ReflectionTestUtils.setField(cacheService, "circuitBreaker", breaker);

        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenThrow(new RuntimeException("Redis unreachable"));

        UUID sessionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        var state = new AuthAccessStateCacheService.CachedAccessState(
                false, LocalDateTime.now().plusMinutes(5), tenantId,
                "ACTIVE", "ACTIVE", null, null, null, true, "ACTIVE", 1L, Map.of()
        );

        // 2 failures trip the breaker without throwing so auth falls back to DB
        assertThat(cacheService.get(sessionId, userId)).isEmpty();
        assertThat(cacheService.get(sessionId, userId)).isEmpty();
        assertThat(breaker.getState()).isEqualTo(RedisCircuitBreaker.State.OPEN);

        // Subsequent get/put fast-fail without hitting Redis
        assertThat(cacheService.get(sessionId, userId)).isEmpty();
        cacheService.put(sessionId, userId, state);
        verify(valueOps, times(2)).get(anyString());
        verify(redisTemplate, never()).execute(any(RedisScript.class), anyList(), any(), any(), any(), any());

        // After open duration, probe succeeds and breaker closes
        clock.addAndGet(Duration.ofSeconds(15).toNanos());
        doReturn(null).when(valueOps).get(anyString());
        assertThat(cacheService.get(sessionId, userId)).isEmpty();
        assertThat(breaker.getState()).isEqualTo(RedisCircuitBreaker.State.CLOSED);
    }

    @Test
    void roleAndPermissionRevocation_bumpEpochAfterCommit() {
        UUID tenantId = UUID.randomUUID();
        TenantContext.setTenantId(tenantId);

        RoleRepository roleRepository = mock(RoleRepository.class);
        RoleMapper roleMapper = mock(RoleMapper.class);
        RolePermissionService rolePermissionService = mock(RolePermissionService.class);
        PlatformOwnerService platformOwnerService = mock(PlatformOwnerService.class);
        CacheInvalidator cacheInvalidator = mock(CacheInvalidator.class);

        RoleService roleService = new RoleService(roleRepository, roleMapper, rolePermissionService, platformOwnerService);
        ReflectionTestUtils.setField(roleService, "cacheInvalidator", cacheInvalidator);

        Role role = new Role();
        role.setCode("COACH");
        role.setTenantId(tenantId);
        when(roleRepository.findByTenantIdAndCode(tenantId, "COACH")).thenReturn(Optional.of(role));

        roleService.delete("COACH");
        verify(roleRepository).delete(role);
        verify(cacheInvalidator).bumpEpochAfterCommit(tenantId, CacheDomain.RBAC);

        PermissionRepository permissionRepository = mock(PermissionRepository.class);
        PermissionMapper permissionMapper = mock(PermissionMapper.class);
        PermissionService permissionService = new PermissionService(permissionRepository, permissionMapper);
        ReflectionTestUtils.setField(permissionService, "cacheInvalidator", cacheInvalidator);

        Permission permission = new Permission();
        permission.setPermissionId(42);
        when(permissionRepository.findById(42)).thenReturn(Optional.of(permission));

        permissionService.delete(42);
        verify(permissionRepository).delete(permission);
        verify(cacheInvalidator).bumpGlobalEpochAfterCommit(CacheDomain.PERMISSION, CacheDomain.RBAC);
    }

    @Test
    void userAndUserPersonRevocation_evictUserSessionsAfterCommit() {
        UUID userId = UUID.randomUUID();
        UUID userPersonId = UUID.randomUUID();
        AuthAccessStateCacheService mockAuthCache = mock(AuthAccessStateCacheService.class);

        // User revocation
        UserRepository userRepository = mock(UserRepository.class);
        UserRoleRepository userRoleRepository = mock(UserRoleRepository.class);
        UserPersonRepository userPersonRepository = mock(UserPersonRepository.class);
        UserService userService = new UserService(
                userRepository,
                mock(PasswordEncoder.class),
                mock(PersonRepository.class),
                mock(UserMapper.class),
                mock(UserPersonService.class),
                mock(PersonService.class),
                userPersonRepository,
                mock(PersonMapper.class),
                userRoleRepository,
                mock(RoleMapper.class)
        );
        ReflectionTestUtils.setField(userService, "authAccessStateCacheService", mockAuthCache);

        User user = new User();
        user.setUserId(userId);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));

        userService.delete(userId);
        verify(mockAuthCache).evictUserSessionsAfterCommit(userId);

        // UserPerson revocation
        UserPersonService userPersonService = new UserPersonService(
                userPersonRepository,
                mock(UserPersonMapper.class),
                userRepository,
                mock(PersonRepository.class),
                mock(NotificationEngine.class)
        );
        ReflectionTestUtils.setField(userPersonService, "authAccessStateCacheService", mockAuthCache);

        UserPerson link = new UserPerson();
        link.setUserPersonId(userPersonId);
        link.setUser(user);
        link.setActive(true);
        when(userPersonRepository.findById(userPersonId)).thenReturn(Optional.of(link));

        userPersonService.delete(userPersonId);
        assertThat(link.isActive()).isFalse();
        verify(mockAuthCache, times(2)).evictUserSessionsAfterCommit(userId);
    }

    @Test
    void evictSessionAfterCommit_defersRedisEvictionUntilCommit() {
        UUID sessionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(redisTemplate.opsForSet()).thenReturn(setOps);

        TransactionSynchronizationManager.initSynchronization();
        TransactionSynchronizationManager.setActualTransactionActive(true);

        cacheService.evictSessionAfterCommit(sessionId, userId);

        verify(redisTemplate, never()).delete(anyString());
        verify(valueOps, never()).set(anyString(), anyString(), any(Duration.class));

        for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
            sync.afterCommit();
        }

        verify(valueOps).set(AuthAccessStateCacheService.REVOKED_PREFIX + sessionId, "1", Duration.ofMinutes(5));
        verify(redisTemplate).delete(AuthAccessStateCacheService.ACCESS_STATE_PREFIX + sessionId + ":" + userId);
        verify(setOps).remove(AuthAccessStateCacheService.USER_SESSIONS_PREFIX + userId, sessionId.toString());
    }
}
