package com.dat.ai_receptionist_web.service.Security;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Security.Role;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.dto.Security.RoleDTO;
import com.dat.ai_receptionist_web.enums.Security.SystemRoleDefinition;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.SecurityErrorCode;
import com.dat.ai_receptionist_web.mapper.Security.RoleMapper;
import com.dat.ai_receptionist_web.repository.Security.RoleRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class RoleService {
    private final RoleRepository roleRepository;
    private final RoleMapper roleMapper;
    private final RolePermissionService rolePermissionService;
    private final PlatformOwnerService platformOwnerService;
    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;
    @Autowired(required = false)
    private UserRepository userRepository;
    @Autowired(required = false)
    private AuthAccessStateCacheService authAccessStateCacheService;

    @Transactional(readOnly = true)
    @Cacheable(
            value = "roleList",
            key = "@cacheEpoch.compositeEpochWithGlobal(T(com.dat.ai_receptionist_web.context.TenantContext).requireTenantId(), new com.dat.ai_receptionist_web.cache.CacheDomain[]{T(com.dat.ai_receptionist_web.cache.CacheDomain).RBAC}, new com.dat.ai_receptionist_web.cache.CacheDomain[]{T(com.dat.ai_receptionist_web.cache.CacheDomain).RBAC}) + ':' + T(com.dat.ai_receptionist_web.util.CacheKeys).pageable(#pageable) + ':' + (@platformOwnerService.isCurrentUserPlatformOwner() ? 'owner' : 'std')",
            cacheManager = "redisCacheManager")
    public PageResponse<RoleDTO.SimpleResponse> list(Pageable pageable) {
        UUID tenantId = TenantContext.requireTenantId();
        boolean isOwner = platformOwnerService.isCurrentUserPlatformOwner();
        var roles = isOwner
                ? roleRepository.findAllByTenantId(tenantId, pageable)
                : roleRepository.findAllByTenantIdAndCodeNot(tenantId, PlatformOwnerService.SYSTEM_ADMIN_ROLE_CODE, pageable);
        Map<String, List<RoleRepository.RolePermissionRow>> permissionsByRole =
                permissionRowsByRoleCode(tenantId, roleCodes(roles.getContent()));

        return PageResponse.of(roles, role -> roleMapper.toSimpleResponse(
                role,
                permissionsByRole.getOrDefault(role.getCode(), List.of())
        ));
    }

    @Transactional(readOnly = true)
    public RoleDTO.Response get(String id) {
        if (!platformOwnerService.isCurrentUserPlatformOwner()
                && PlatformOwnerService.SYSTEM_ADMIN_ROLE_CODE.equalsIgnoreCase(id)) {
            throw new ApiException(SecurityErrorCode.ROLE_NOT_FOUND, "Role not found: " + id);
        }
        UUID tenantId = TenantContext.requireTenantId();
        Role role = getRole(tenantId, id);
        return roleMapper.toResponse(
                role,
                permissionRowsByRoleCode(tenantId, Set.of(role.getCode())).getOrDefault(role.getCode(), List.of())
        );
    }

    @Transactional
    public RoleDTO.Response create(RoleDTO.CreateRequest request) {
        String normalizedCode = normalizeRoleCode(request.code());
        rejectProtectedRoleMutation(normalizedCode);
        UUID tenantId = TenantContext.requireTenantId();
        if (roleRepository.existsByTenantIdAndCode(tenantId, normalizedCode)) {
            throw new ApiException(SecurityErrorCode.ROLE_ALREADY_EXISTS, "Role already exists: " + normalizedCode);
        }
        Role role = new Role();
        role.setTenantId(tenantId);
        role.setCode(normalizedCode);
        role.setName(request.name());
        role.setDescription(request.description());
        role.setPermissionVersion(0L);
        Role saved = roleRepository.save(role);
        bumpRbacEpoch(tenantId);

        if (request.permissionCodes() != null && !request.permissionCodes().isEmpty()) {
            rolePermissionService.replace(saved.getCode(), request.permissionCodes());
            Role refreshed = roleRepository.findByTenantIdAndCode(tenantId, saved.getCode()).orElse(saved);
            return roleMapper.toResponse(
                    refreshed,
                    permissionRowsByRoleCode(tenantId, Set.of(refreshed.getCode())).getOrDefault(refreshed.getCode(), List.of())
            );
        }
        return roleMapper.toResponse(saved, List.of());
    }

    @Transactional
    public RoleDTO.Response update(String id, RoleDTO.UpdateRequest request) {
        rejectProtectedRoleMutation(id);
        UUID tenantId = TenantContext.requireTenantId();
        Role role = getRole(tenantId, id);
        roleMapper.updateEntity(request, role);
        Role saved = roleRepository.save(role);
        bumpRbacEpoch(tenantId);
        return roleMapper.toResponse(
                saved,
                permissionRowsByRoleCode(tenantId, Set.of(saved.getCode())).getOrDefault(saved.getCode(), List.of())
        );
    }

    @Transactional
    public void delete(String id) {
        rejectProtectedRoleMutation(id);
        UUID tenantId = TenantContext.requireTenantId();
        Role role = getRole(tenantId, id);
        List<UUID> affectedUserIds = userRepository != null
                ? userRepository.findUserIdsByRoleCode(tenantId, role.getCode())
                : List.of();
        roleRepository.delete(role);
        bumpRbacEpoch(tenantId);
        revokeRoleUsers(affectedUserIds);
    }

    private void revokeRoleUsers(List<UUID> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return;
        }
        for (UUID userId : userIds) {
            if (userId == null) {
                continue;
            }
            if (userRepository != null) {
                userRepository.incrementAuthorizationVersion(userId);
            }
            if (authAccessStateCacheService != null) {
                authAccessStateCacheService.evictUserSessionsAfterCommit(userId);
            }
        }
    }

    private void bumpRbacEpoch(UUID tenantId) {
        if (cacheInvalidator != null) {
            cacheInvalidator.bumpEpochAfterCommit(tenantId, CacheDomain.RBAC);
        }
    }

    private void rejectProtectedRoleMutation(String code) {
        if (code == null) {
            return;
        }
        String trimmed = code.trim();
        if (PlatformOwnerService.SYSTEM_ADMIN_ROLE_CODE.equalsIgnoreCase(trimmed)
                || SystemRoleDefinition.SUPER_ADMIN.getCode().equalsIgnoreCase(trimmed)) {
            throw new ApiException(SecurityErrorCode.ACCESS_DENIED, trimmed + " role is system-managed");
        }
    }

    private String normalizeRoleCode(String code) {
        if (code == null || code.isBlank()) {
            throw new ApiException(SecurityErrorCode.ROLE_CODE_REQUIRED);
        }
        return code.trim().toUpperCase(Locale.ROOT);
    }

    public Role getRole(String code) {
        return getRole(TenantContext.requireTenantId(), code);
    }

    public Role getRole(UUID tenantId, String code) {
        return roleRepository.findByTenantIdAndCode(tenantId, code)
                .orElseThrow(() -> new ApiException(
                        SecurityErrorCode.ROLE_NOT_FOUND,
                        "Role not found: " + code));
    }

    public boolean exists(String code) {
        return roleRepository.existsByTenantIdAndCode(TenantContext.requireTenantId(), code);
    }

    private Set<String> roleCodes(List<Role> roles) {
        return roles.stream()
                .map(Role::getCode)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private Map<String, List<RoleRepository.RolePermissionRow>> permissionRowsByRoleCode(
            UUID tenantId, Set<String> roleCodes) {
        if (roleCodes == null || roleCodes.isEmpty()) {
            return Map.of();
        }

        return roleMapper.groupPermissionRowsByRoleCode(
                roleRepository.findPermissionsByTenantIdAndRoleCodeIn(tenantId, roleCodes)
        );
    }
}
