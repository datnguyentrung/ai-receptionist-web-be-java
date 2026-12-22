package com.dat.ai_receptionist_web.service.Security;

import com.dat.ai_receptionist_web.repository.Security.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthorizationServiceTest {
    @Mock UserRepository userRepository;
    @Mock AuthSessionRepository sessionRepository;
    @Mock AuthAccessStateCacheService accessStateCacheService;
    @Mock AuthSessionRepository.AccessStateRow row;
    @InjectMocks AuthorizationService service;

    @BeforeEach
    void injectCacheService() {
        org.springframework.test.util.ReflectionTestUtils.setField(
                service, "accessStateCacheService", accessStateCacheService);
    }

    @Test
    void validatesFromRedisCacheWithZeroDatabaseQueries() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        var cached = new AuthAccessStateCacheService.CachedAccessState(
                false, LocalDateTime.now().plusMinutes(5), tenantId,
                "ACTIVE", "ACTIVE", null, null, null, true, "ACTIVE", 3L, Map.of("MANAGER", 7L)
        );
        when(accessStateCacheService.get(sessionId, userId)).thenReturn(Optional.of(cached));

        var verified = service.validateAccessToken(
                jwt(userId, sessionId, tenantId, null, 3L, List.of("MANAGER"), Map.of("MANAGER", 7L)));

        assertThat(verified.userId()).isEqualTo(userId);
        assertThat(verified.tenantId()).isEqualTo(tenantId);
        verifyNoInteractions(sessionRepository);
        verifyNoInteractions(userRepository);
    }

    @Test
    void validatesSessionAndRoleVersionsWithOneDatabaseQuery() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        stubValidRow(tenantId);
        when(accessStateCacheService.get(sessionId, userId)).thenReturn(Optional.empty());
        var writeToken = new AuthAccessStateCacheService.WriteToken("0", "0");
        when(accessStateCacheService.captureWriteToken(sessionId, userId)).thenReturn(writeToken);
        when(sessionRepository.findAccessState(sessionId, userId)).thenReturn(List.of(row));

        var verified = service.validateAccessToken(
                jwt(userId, sessionId, tenantId, null, 3L, List.of("MANAGER"), Map.of("MANAGER", 7L)));

        assertThat(verified.userId()).isEqualTo(userId);
        assertThat(verified.sessionId()).isEqualTo(sessionId);
        assertThat(verified.tenantId()).isEqualTo(tenantId);
        verify(sessionRepository, times(1)).findAccessState(sessionId, userId);
        verify(accessStateCacheService, times(1)).put(eq(sessionId), eq(userId), any(), eq(writeToken));
        verifyNoInteractions(userRepository);
    }

    @Test
    void rejectsRevokedSession() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        when(row.getRevoked()).thenReturn(true);
        when(sessionRepository.findAccessState(sessionId, userId)).thenReturn(List.of(row));

        assertStale(jwt(userId, sessionId, tenantId, null, 3L, List.of("MANAGER"), Map.of("MANAGER", 7L)));
    }

    @Test
    void rejectsExpiredSession() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        when(row.getRevoked()).thenReturn(false);
        when(row.getExpiresAt()).thenReturn(LocalDateTime.now().minusSeconds(1));
        when(sessionRepository.findAccessState(sessionId, userId)).thenReturn(List.of(row));

        assertStale(jwt(userId, sessionId, tenantId, null, 3L, List.of("MANAGER"), Map.of("MANAGER", 7L)));
    }

    @Test
    void rejectsDisabledUser() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        when(row.getRevoked()).thenReturn(false);
        when(row.getExpiresAt()).thenReturn(LocalDateTime.now().plusMinutes(5));
        when(row.getUserStatus()).thenReturn("DISABLED");
        when(sessionRepository.findAccessState(sessionId, userId)).thenReturn(List.of(row));

        assertStale(jwt(userId, sessionId, tenantId, null, 3L, List.of("MANAGER"), Map.of("MANAGER", 7L)));
    }

    @Test
    void rejectsStaleAuthorizationVersion() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        when(row.getRevoked()).thenReturn(false);
        when(row.getExpiresAt()).thenReturn(LocalDateTime.now().plusMinutes(5));
        when(row.getUserStatus()).thenReturn("ACTIVE");
        when(row.getAuthorizationVersion()).thenReturn(4L);
        when(sessionRepository.findAccessState(sessionId, userId)).thenReturn(List.of(row));

        assertStale(jwt(userId, sessionId, tenantId, null, 3L, List.of("MANAGER"), Map.of("MANAGER", 7L)));
    }

    @Test
    void rejectsCrossTenantMismatch() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID sessionTenantId = UUID.randomUUID();
        UUID tokenTenantId = UUID.randomUUID();
        when(row.getRevoked()).thenReturn(false);
        when(row.getExpiresAt()).thenReturn(LocalDateTime.now().plusMinutes(5));
        when(row.getUserStatus()).thenReturn("ACTIVE");
        when(row.getAuthorizationVersion()).thenReturn(3L);
        when(row.getTenantId()).thenReturn(sessionTenantId);
        when(sessionRepository.findAccessState(sessionId, userId)).thenReturn(List.of(row));

        assertStale(jwt(userId, sessionId, tokenTenantId, null, 3L, List.of("MANAGER"), Map.of("MANAGER", 7L)));
    }

    @Test
    void rejectsDisabledTenant() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        when(row.getRevoked()).thenReturn(false);
        when(row.getExpiresAt()).thenReturn(LocalDateTime.now().plusMinutes(5));
        when(row.getUserStatus()).thenReturn("ACTIVE");
        when(row.getAuthorizationVersion()).thenReturn(3L);
        when(row.getTenantId()).thenReturn(tenantId);
        when(row.getTenantStatus()).thenReturn("SUSPENDED");
        when(sessionRepository.findAccessState(sessionId, userId)).thenReturn(List.of(row));

        assertStale(jwt(userId, sessionId, tenantId, null, 3L, List.of("MANAGER"), Map.of("MANAGER", 7L)));
    }

    @Test
    void rejectsInvalidMembership() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        when(row.getRevoked()).thenReturn(false);
        when(row.getExpiresAt()).thenReturn(LocalDateTime.now().plusMinutes(5));
        when(row.getUserStatus()).thenReturn("ACTIVE");
        when(row.getAuthorizationVersion()).thenReturn(3L);
        when(row.getTenantId()).thenReturn(tenantId);
        when(row.getTenantStatus()).thenReturn("ACTIVE");
        when(row.getMembershipStatus()).thenReturn("REVOKED");
        when(sessionRepository.findAccessState(sessionId, userId)).thenReturn(List.of(row));

        assertStale(jwt(userId, sessionId, tenantId, null, 3L, List.of("MANAGER"), Map.of("MANAGER", 7L)));
    }

    @Test
    void rejectsStaleRolePermissionVersion() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        stubValidRow(tenantId);
        when(row.getPermissionVersion()).thenReturn(8L);
        when(sessionRepository.findAccessState(sessionId, userId)).thenReturn(List.of(row));

        assertStale(jwt(userId, sessionId, tenantId, null, 3L, List.of("MANAGER"), Map.of("MANAGER", 7L)));
    }

    @Test
    void rejectsActiveUserPersonMismatchAndDisabledPerson() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        UUID activePersonCtx = UUID.randomUUID();
        UUID otherPersonCtx = UUID.randomUUID();

        stubValidRow(tenantId);
        when(row.getActiveUserPersonId()).thenReturn(activePersonCtx);
        when(sessionRepository.findAccessState(sessionId, userId)).thenReturn(List.of(row));

        assertStale(jwt(userId, sessionId, tenantId, otherPersonCtx, 3L, List.of("MANAGER"), Map.of("MANAGER", 7L)));

        when(row.getActiveUserPersonActive()).thenReturn(false);
        assertStale(jwt(userId, sessionId, tenantId, activePersonCtx, 3L, List.of("MANAGER"), Map.of("MANAGER", 7L)));
    }

    private void stubValidRow(UUID tenantId) {
        when(row.getRevoked()).thenReturn(false);
        when(row.getExpiresAt()).thenReturn(LocalDateTime.now().plusMinutes(5));
        when(row.getUserStatus()).thenReturn("ACTIVE");
        when(row.getAuthorizationVersion()).thenReturn(3L);
        when(row.getTenantId()).thenReturn(tenantId);
        when(row.getTenantStatus()).thenReturn("ACTIVE");
        when(row.getMembershipStatus()).thenReturn("ACTIVE");
        when(row.getRoleCode()).thenReturn("MANAGER");
        when(row.getPermissionVersion()).thenReturn(7L);
        lenient().when(row.getActiveUserPersonId()).thenReturn(null);
    }

    private void assertStale(Jwt token) {
        assertThatThrownBy(() -> service.validateAccessToken(token))
                .isInstanceOf(AuthorizationService.StaleAccessTokenException.class);
    }

    private Jwt jwt(UUID userId, UUID sessionId, UUID tenantId, UUID activeUserPersonId,
                    long authVersion, List<String> roles, Map<String, Long> versions) {
        Instant now = Instant.now();
        Jwt.Builder builder = Jwt.withTokenValue("token").header("alg", "none")
                .subject(userId.toString()).issuedAt(now).expiresAt(now.plusSeconds(60))
                .claim("authSessionId", sessionId.toString())
                .claim("tenantId", tenantId.toString())
                .claim("authorizationVersion", authVersion)
                .claim("roles", roles)
                .claim("rolePermissionVersions", versions);
        if (activeUserPersonId != null) {
            builder.claim("activeUserPersonId", activeUserPersonId.toString());
        }
        return builder.build();
    }
}
