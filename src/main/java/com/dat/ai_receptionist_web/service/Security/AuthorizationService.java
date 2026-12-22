package com.dat.ai_receptionist_web.service.Security;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.enums.Core.TenantMembershipStatus;
import com.dat.ai_receptionist_web.enums.Core.TenantStatus;
import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import com.dat.ai_receptionist_web.enums.Security.UserStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.SecurityErrorCode;
import com.dat.ai_receptionist_web.repository.Security.AuthSessionRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.service.Security.access.VerifiedAccessState;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AuthorizationService {
    private static final Set<String> DEFINED_PERMISSIONS = Arrays.stream(PermissionDefinition.values())
            .map(PermissionDefinition::getCode)
            .collect(Collectors.toUnmodifiableSet());

    private final UserRepository userRepository;
    private final AuthSessionRepository authSessionRepository;
    @Autowired(required = false)
    private AuthAccessStateCacheService accessStateCacheService;
    @Autowired(required = false)
    private PlatformTransactionManager transactionManager;

    public AuthorizationSnapshot loadSnapshot(UUID userId, UUID tenantId) {
        List<UserRepository.AuthorizationRow> rows = tenantId != null
                ? TenantContext.runWithTenant(tenantId, () -> readRows(userId, tenantId))
                : TenantContext.runWithPreauthUser(userId, () -> readRows(userId, null));
        if (rows.isEmpty()) {
            throw new ApiException(SecurityErrorCode.USER_NOT_FOUND);
        }

        UserRepository.AuthorizationRow head = rows.getFirst();
        SortedSet<String> roles = new TreeSet<>();
        SortedMap<String, Long> versions = new TreeMap<>();
        SortedSet<String> permissions = new TreeSet<>();
        if (tenantId != null) {
            for (UserRepository.AuthorizationRow row : rows) {
                if (row.getRoleCode() != null) {
                    roles.add(row.getRoleCode());
                    versions.put(row.getRoleCode(), row.getPermissionVersion());
                }
                if (row.getPermissionCode() != null && DEFINED_PERMISSIONS.contains(row.getPermissionCode())) {
                    permissions.add(row.getPermissionCode());
                }
            }
        }
        return new AuthorizationSnapshot(
                head.getUserId(),
                head.getPhoneNumber(),
                UserStatus.valueOf(head.getUserStatus()),
                head.getAuthorizationVersion(),
                tenantId,
                Collections.unmodifiableSortedSet(roles),
                Collections.unmodifiableSortedMap(versions),
                Collections.unmodifiableSortedSet(permissions)
        );
    }

    private List<UserRepository.AuthorizationRow> readRows(UUID userId, UUID tenantId) {
        if (transactionManager == null) {
            return userRepository.findAuthorizationRows(userId, tenantId);
        }
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setReadOnly(true);
        return tx.execute(status -> userRepository.findAuthorizationRows(userId, tenantId));
    }

    public VerifiedAccessState validateAccessToken(Jwt jwt) {
        UUID userId = UUID.fromString(jwt.getSubject());
        UUID sessionId = UUID.fromString(jwt.getClaimAsString("authSessionId"));
        UUID tokenTenantId = optionalUuid(jwt.getClaimAsString("tenantId"));

        AuthAccessStateCacheService.CachedAccessState state = accessStateCacheService != null
                ? accessStateCacheService.get(sessionId, userId).orElse(null)
                : null;
        if (state == null) {
            state = tokenTenantId != null
                    ? TenantContext.runWithTenant(tokenTenantId, () -> loadAndCacheAccessState(sessionId, userId))
                    : TenantContext.runWithPreauthUser(userId, () -> loadAndCacheAccessState(sessionId, userId));
        }

        if (state.revoked() || !state.expiresAt().isAfter(LocalDateTime.now())) {
            throw new StaleAccessTokenException("Session is revoked or expired");
        }
        if (!UserStatus.ACTIVE.name().equals(state.userStatus())) {
            throw new StaleAccessTokenException("User is not active");
        }
        if (numberClaim(jwt, "authorizationVersion") != state.authorizationVersion()) {
            throw new StaleAccessTokenException("User authorization version changed");
        }

        if (!Objects.equals(tokenTenantId, state.tenantId())) {
            throw new StaleAccessTokenException("Session tenant changed");
        }

        if (tokenTenantId != null) {
            if (!TenantStatus.ACTIVE.name().equals(state.tenantStatus())) {
                throw new StaleAccessTokenException("Tenant is not active");
            }
            if (!TenantMembershipStatus.ACTIVE.name().equals(state.membershipStatus())) {
                throw new StaleAccessTokenException("Tenant membership is not active");
            }

            Map<String, Long> currentVersions = state.rolePermissionVersions() == null
                    ? Map.of()
                    : state.rolePermissionVersions();
            Set<String> currentRoles = new TreeSet<>(currentVersions.keySet());
            Set<String> tokenRoles = new TreeSet<>(Optional.ofNullable(jwt.getClaimAsStringList("roles")).orElse(List.of()));
            if (!currentRoles.equals(tokenRoles) || !currentVersions.equals(versionClaim(jwt))) {
                throw new StaleAccessTokenException("Role permission version changed");
            }

            UUID tokenContext = optionalUuid(jwt.getClaimAsString("activeUserPersonId"));
            if (!Objects.equals(tokenContext, state.activeUserPersonId())) {
                throw new StaleAccessTokenException("Active person context changed");
            }
            if (state.activeUserPersonId() != null && !state.activeUserPersonActive()) {
                throw new StaleAccessTokenException("Active person context is disabled");
            }
        }
        return new VerifiedAccessState(
                userId,
                sessionId,
                state.tenantId(),
                state.activeUserPersonId(),
                state.activePersonId(),
                state.activeRelationshipType()
        );
    }

    private AuthAccessStateCacheService.CachedAccessState loadAndCacheAccessState(UUID sessionId, UUID userId) {
        AuthAccessStateCacheService.WriteToken writeToken = accessStateCacheService != null
                ? accessStateCacheService.captureWriteToken(sessionId, userId)
                : null;
        List<AuthSessionRepository.AccessStateRow> rows = authSessionRepository.findAccessState(sessionId, userId);
        if (rows.isEmpty()) {
            throw new StaleAccessTokenException("Session does not exist");
        }
        AuthSessionRepository.AccessStateRow head = rows.getFirst();
        Map<String, Long> roleVersions = new TreeMap<>();
        for (AuthSessionRepository.AccessStateRow row : rows) {
            if (row.getRoleCode() != null) {
                roleVersions.put(row.getRoleCode(), row.getPermissionVersion());
            }
        }
        AuthAccessStateCacheService.CachedAccessState state = new AuthAccessStateCacheService.CachedAccessState(
                head.getRevoked(),
                head.getExpiresAt(),
                head.getTenantId(),
                head.getTenantStatus(),
                head.getMembershipStatus(),
                head.getActiveUserPersonId(),
                head.getActivePersonId(),
                head.getActiveRelationshipType(),
                head.getActiveUserPersonActive(),
                head.getUserStatus(),
                head.getAuthorizationVersion(),
                Collections.unmodifiableMap(roleVersions)
        );
        if (accessStateCacheService != null && writeToken != null
                && !state.revoked() && state.expiresAt().isAfter(LocalDateTime.now())) {
            accessStateCacheService.put(sessionId, userId, state, writeToken);
        }
        return state;
    }

    private long numberClaim(Jwt jwt, String name) {
        Number value = jwt.getClaim(name);
        if (value == null) {
            throw new StaleAccessTokenException("Missing " + name);
        }
        return value.longValue();
    }

    private Map<String, Long> versionClaim(Jwt jwt) {
        Map<String, Object> raw = jwt.getClaimAsMap("rolePermissionVersions");
        if (raw == null) {
            return Map.of();
        }
        Map<String, Long> result = new TreeMap<>();
        raw.forEach((key, value) -> {
            if (value instanceof Number number) {
                result.put(key, number.longValue());
            }
        });
        return result;
    }

    private UUID optionalUuid(String raw) {
        return raw == null || raw.isBlank() ? null : UUID.fromString(raw);
    }

    public static class StaleAccessTokenException extends RuntimeException {
        public StaleAccessTokenException(String message) {
            super(message);
        }
    }
}
