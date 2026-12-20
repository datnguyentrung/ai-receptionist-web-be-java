package com.dat.ai_receptionist_web.service.Security;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Security.Permission;
import com.dat.ai_receptionist_web.domain.Security.Role;
import com.dat.ai_receptionist_web.domain.Security.RolePermission;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.dto.Security.RolePermissionDTO;
import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.SecurityErrorCode;
import com.dat.ai_receptionist_web.mapper.Security.RolePermissionMapper;
import com.dat.ai_receptionist_web.repository.Security.PermissionRepository;
import com.dat.ai_receptionist_web.repository.Security.RolePermissionRepository;
import com.dat.ai_receptionist_web.repository.Security.RoleRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.util.SecurityUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
public class RolePermissionService {
    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final RolePermissionRepository rolePermissionRepository;
    private final RolePermissionMapper rolePermissionMapper;
    private final PlatformOwnerService platformOwnerService;
    private final PermissionCatalog permissionCatalog;
    private final PermissionDependencyResolver dependencyResolver;
    private final PermissionAssignmentPolicy assignmentPolicy;

    @Autowired(required = false)
    private UserRepository userRepository;
    @Autowired(required = false)
    private AuthAccessStateCacheService authAccessStateCacheService;

    public RolePermissionService(
            RoleRepository roleRepository,
            PermissionRepository permissionRepository,
            RolePermissionRepository rolePermissionRepository,
            RolePermissionMapper rolePermissionMapper,
            PlatformOwnerService platformOwnerService
    ) {
        this(
                roleRepository,
                permissionRepository,
                rolePermissionRepository,
                rolePermissionMapper,
                platformOwnerService,
                new PermissionCatalog(),
                null,
                null
        );
    }

    @Autowired
    public RolePermissionService(
            RoleRepository roleRepository,
            PermissionRepository permissionRepository,
            RolePermissionRepository rolePermissionRepository,
            RolePermissionMapper rolePermissionMapper,
            PlatformOwnerService platformOwnerService,
            PermissionCatalog permissionCatalog,
            PermissionDependencyResolver dependencyResolver,
            PermissionAssignmentPolicy assignmentPolicy
    ) {
        this.roleRepository = roleRepository;
        this.permissionRepository = permissionRepository;
        this.rolePermissionRepository = rolePermissionRepository;
        this.rolePermissionMapper = rolePermissionMapper;
        this.platformOwnerService = platformOwnerService;
        this.permissionCatalog = permissionCatalog != null ? permissionCatalog : new PermissionCatalog();
        this.dependencyResolver = dependencyResolver != null
                ? dependencyResolver
                : new PermissionDependencyResolver(this.permissionCatalog);
        this.assignmentPolicy = assignmentPolicy != null
                ? assignmentPolicy
                : new PermissionAssignmentPolicy(this.permissionCatalog, platformOwnerService);
    }

    @Transactional(readOnly = true)
    public PageResponse<RolePermissionDTO.SimpleResponse> list(Pageable pageable) {
        UUID tenantId = TenantContext.requireTenantId();
        var page = platformOwnerService.isCurrentUserPlatformOwner()
                ? rolePermissionRepository.findAllDetailedByTenantId(tenantId, pageable)
                : rolePermissionRepository.findAllDetailedByTenantIdAndRoleCodeNot(
                        tenantId, PlatformOwnerService.SYSTEM_ADMIN_ROLE_CODE, pageable);
        return PageResponse.of(page, rolePermissionMapper::toSimpleResponse);
    }

    @Transactional(readOnly = true)
    public RolePermissionDTO.ItemResponse get(String roleCode, Integer permissionId) {
        if (!platformOwnerService.isCurrentUserPlatformOwner()
                && PlatformOwnerService.SYSTEM_ADMIN_ROLE_CODE.equalsIgnoreCase(roleCode)) {
            throw new ApiException(SecurityErrorCode.ROLE_PERMISSION_NOT_FOUND);
        }
        return rolePermissionMapper.toResponse(find(roleCode, permissionId));
    }

    @Transactional
    @CacheEvict(value = "roleList", allEntries = true, cacheManager = "redisCacheManager")
    public RolePermissionDTO.ItemResponse create(RolePermissionDTO.CreateRequest request) {
        assignmentPolicy.assertCanMutateRole(request.roleCode());
        UUID tenantId = TenantContext.requireTenantId();
        String normalizedRoleCode = normalizeRoleCode(request.roleCode());
        Role role = roleRepository.findByTenantIdAndCode(tenantId, normalizedRoleCode)
                .orElseThrow(() -> new ApiException(SecurityErrorCode.ROLE_NOT_FOUND));
        Permission permission = permissionRepository.findById(request.permissionId())
                .orElseThrow(() -> new ApiException(SecurityErrorCode.PERMISSION_NOT_FOUND));

        SortedSet<String> expanded = dependencyResolver.expandRequiredPermissions(List.of(permission.getCode()));
        assignmentPolicy.validateAssignableForRole(normalizedRoleCode, expanded);

        SortedSet<String> current = rolePermissionRepository.findPermissionCodes(tenantId, normalizedRoleCode);
        Set<String> toAdd = new TreeSet<>(expanded);
        toAdd.removeAll(current);

        RolePermission targetEntity = null;
        if (!toAdd.isEmpty()) {
            Role lockedRole = roleRepository.findByTenantIdAndCodeForUpdate(tenantId, normalizedRoleCode)
                    .orElse(role);
            SortedSet<String> currentAfterLock = rolePermissionRepository.findPermissionCodes(tenantId, normalizedRoleCode);
            Set<String> toAddAfterLock = new TreeSet<>(expanded);
            toAddAfterLock.removeAll(currentAfterLock);

            if (!toAddAfterLock.isEmpty()) {
                if (toAddAfterLock.size() == 1 && toAddAfterLock.contains(permission.getCode())) {
                    targetEntity = rolePermissionRepository.save(new RolePermission(
                            new RolePermission.Key(tenantId, normalizedRoleCode, permission.getPermissionId()),
                            lockedRole,
                            permission));
                } else {
                    List<Permission> permsToSave = permissionRepository.findAllByCodeIn(toAddAfterLock);
                    if (permsToSave.size() != toAddAfterLock.size()) {
                        throw new ApiException(SecurityErrorCode.PERMISSIONS_NOT_FOUND);
                    }
                    List<RolePermission> rolePermissions = permsToSave.stream()
                            .map(p -> new RolePermission(
                                    new RolePermission.Key(tenantId, normalizedRoleCode, p.getPermissionId()),
                                    lockedRole,
                                    p))
                            .toList();
                    List<RolePermission> savedList = rolePermissionRepository.saveAll(rolePermissions);
                    targetEntity = savedList.stream()
                            .filter(rp -> Objects.equals(rp.getPermission().getPermissionId(), permission.getPermissionId()))
                            .findFirst()
                            .orElse(null);
                }
                roleRepository.incrementPermissionVersion(tenantId, normalizedRoleCode);
                evictRoleUsersAfterCommit(tenantId, normalizedRoleCode);
                auditChange(tenantId, normalizedRoleCode, toAddAfterLock, Set.of(), lockedRole.getPermissionVersion() + 1);
            }
        }
        if (targetEntity == null) {
            targetEntity = rolePermissionRepository
                    .findById(new RolePermission.Key(tenantId, normalizedRoleCode, permission.getPermissionId()))
                    .orElse(new RolePermission(
                            new RolePermission.Key(tenantId, normalizedRoleCode, permission.getPermissionId()),
                            role,
                            permission));
        }
        return rolePermissionMapper.toResponse(targetEntity);
    }

    @Transactional
    @CacheEvict(value = "roleList", allEntries = true, cacheManager = "redisCacheManager")
    public void delete(String roleCode, Integer permissionId) {
        assignmentPolicy.assertCanMutateRole(roleCode);
        UUID tenantId = TenantContext.requireTenantId();
        String normalizedRoleCode = normalizeRoleCode(roleCode);
        RolePermission existing = find(normalizedRoleCode, permissionId);
        String targetCode = existing.getPermission().getCode();

        SortedSet<String> current = rolePermissionRepository.findPermissionCodes(tenantId, normalizedRoleCode);
        SortedSet<String> dependents = dependencyResolver.findDependentPermissions(targetCode, current);
        if (!dependents.isEmpty()) {
            throw new ApiException(
                    SecurityErrorCode.PERMISSION_HAS_DEPENDENTS,
                    "Cannot remove " + targetCode + " while dependent permissions are assigned: "
                            + String.join(", ", dependents));
        }

        rolePermissionRepository.delete(existing);
        roleRepository.incrementPermissionVersion(tenantId, normalizedRoleCode);
        evictRoleUsersAfterCommit(tenantId, normalizedRoleCode);
        auditChange(tenantId, normalizedRoleCode, Set.of(), Set.of(targetCode), -1L);
    }

    @Transactional
    @CacheEvict(value = "roleList", allEntries = true, cacheManager = "redisCacheManager")
    public RolePermissionDTO.Response replace(String roleCode, Set<String> requestedCodes) {
        return replace(roleCode, requestedCodes, null);
    }

    @Transactional
    @CacheEvict(value = "roleList", allEntries = true, cacheManager = "redisCacheManager")
    public RolePermissionDTO.Response replace(
            String roleCode,
            Set<String> requestedCodes,
            Long expectedPermissionVersion
    ) {
        assignmentPolicy.assertCanMutateRole(roleCode);
        SortedSet<String> desiredManageable = normalizeAndValidate(requestedCodes);

        UUID tenantId = TenantContext.requireTenantId();
        String normalizedRoleCode = normalizeRoleCode(roleCode);
        Role existingRole = roleRepository.findByTenantIdAndCode(tenantId, normalizedRoleCode)
                .orElseThrow(() -> new ApiException(
                        SecurityErrorCode.ROLE_NOT_FOUND,
                        "Role not found: " + normalizedRoleCode));

        if (expectedPermissionVersion != null && existingRole.getPermissionVersion() != expectedPermissionVersion) {
            throw new ApiException(
                    SecurityErrorCode.PERMISSION_VERSION_CONFLICT,
                    "Expected permissionVersion " + expectedPermissionVersion
                            + " but was " + existingRole.getPermissionVersion());
        }

        SortedSet<String> current = rolePermissionRepository.findPermissionCodes(tenantId, normalizedRoleCode);
        SortedSet<String> preservedUnmanageable = partitionPreservedUnmanageable(current, normalizedRoleCode);
        desiredManageable.removeAll(preservedUnmanageable);

        assignmentPolicy.validateAssignableForRole(normalizedRoleCode, desiredManageable);

        PermissionDependencyResolver.ValidationResult validation =
                dependencyResolver.validatePermissionSet(desiredManageable);
        if (!validation.valid()) {
            throw new ApiException(SecurityErrorCode.PERMISSION_DEPENDENCY_MISSING, validation.formatDetail());
        }

        SyncResult result = replaceManageableInternal(
                normalizedRoleCode,
                existingRole,
                current,
                preservedUnmanageable,
                desiredManageable,
                expectedPermissionVersion
        );
        return rolePermissionMapper.toResponse(
                result.roleCode(),
                result.permissionVersion(),
                result.permissionCodes()
        );
    }

    private SyncResult replaceManageableInternal(
            String normalizedRoleCode,
            Role existingRole,
            SortedSet<String> current,
            SortedSet<String> preservedUnmanageable,
            SortedSet<String> desiredManageable,
            Long expectedPermissionVersion
    ) {
        UUID tenantId = TenantContext.requireTenantId();
        SortedSet<String> desiredCombined = new TreeSet<>(desiredManageable);
        desiredCombined.addAll(preservedUnmanageable);

        Diff diff = diff(desiredCombined, current);
        if (!diff.changed()) {
            return new SyncResult(
                    normalizedRoleCode,
                    existingRole.getPermissionVersion(),
                    Collections.unmodifiableSortedSet(desiredCombined),
                    0,
                    0
            );
        }

        Role lockedRole = roleRepository.findByTenantIdAndCodeForUpdate(tenantId, normalizedRoleCode)
                .orElseThrow(() -> new ApiException(
                        SecurityErrorCode.ROLE_NOT_FOUND,
                        "Role not found: " + normalizedRoleCode));
        if (expectedPermissionVersion != null && lockedRole.getPermissionVersion() != expectedPermissionVersion) {
            throw new ApiException(
                    SecurityErrorCode.PERMISSION_VERSION_CONFLICT,
                    "Expected permissionVersion " + expectedPermissionVersion
                            + " but was " + lockedRole.getPermissionVersion());
        }

        SortedSet<String> currentAfterLock = rolePermissionRepository.findPermissionCodes(tenantId, normalizedRoleCode);
        SortedSet<String> preservedAfterLock = partitionPreservedUnmanageable(currentAfterLock, normalizedRoleCode);
        SortedSet<String> desiredAfterLock = new TreeSet<>(desiredManageable);
        desiredAfterLock.addAll(preservedAfterLock);
        Diff diffAfterLock = diff(desiredAfterLock, currentAfterLock);

        applyDiff(tenantId, normalizedRoleCode, lockedRole, diffAfterLock);

        long permissionVersion = lockedRole.getPermissionVersion();
        if (diffAfterLock.changed()) {
            roleRepository.incrementPermissionVersion(tenantId, normalizedRoleCode);
            permissionVersion++;
            lockedRole.setPermissionVersion(permissionVersion);
            evictRoleUsersAfterCommit(tenantId, normalizedRoleCode);
            auditChange(tenantId, normalizedRoleCode, diffAfterLock.toAdd(), diffAfterLock.toRemove(), permissionVersion);
        }

        return new SyncResult(
                normalizedRoleCode,
                permissionVersion,
                Collections.unmodifiableSortedSet(desiredAfterLock),
                diffAfterLock.toAdd().size(),
                diffAfterLock.toRemove().size()
        );
    }

    private SortedSet<String> partitionPreservedUnmanageable(SortedSet<String> current, String roleCode) {
        SortedSet<String> preserved = new TreeSet<>();
        for (String code : current) {
            boolean manageable = permissionCatalog.findPermission(code)
                    .map(meta -> assignmentPolicy.isManageableInTenantUi(meta, roleCode))
                    .orElse(false);
            if (!manageable) {
                preserved.add(code);
            }
        }
        return preserved;
    }

    @Transactional
    @CacheEvict(value = "roleList", allEntries = true, cacheManager = "redisCacheManager")
    public SyncResult replaceInternal(String roleCode, Set<String> requestedCodes) {
        UUID tenantId = TenantContext.requireTenantId();
        String normalizedRoleCode = normalizeRoleCode(roleCode);
        SortedSet<String> desired = normalizeAndValidate(requestedCodes);
        Role existingRole = roleRepository.findByTenantIdAndCode(tenantId, normalizedRoleCode)
                .orElseThrow(() -> new ApiException(
                        SecurityErrorCode.ROLE_NOT_FOUND,
                        "Role not found: " + normalizedRoleCode));
        SortedSet<String> current = rolePermissionRepository.findPermissionCodes(tenantId, normalizedRoleCode);

        Diff diff = diff(desired, current);
        if (!diff.changed()) {
            return new SyncResult(
                    normalizedRoleCode,
                    existingRole.getPermissionVersion(),
                    Collections.unmodifiableSortedSet(desired),
                    0,
                    0
            );
        }

        Role lockedRole = roleRepository.findByTenantIdAndCodeForUpdate(tenantId, normalizedRoleCode)
                .orElseThrow(() -> new ApiException(
                        SecurityErrorCode.ROLE_NOT_FOUND,
                        "Role not found: " + normalizedRoleCode));
        SortedSet<String> currentAfterLock = rolePermissionRepository.findPermissionCodes(tenantId, normalizedRoleCode);
        Diff diffAfterLock = diff(desired, currentAfterLock);

        applyDiff(tenantId, normalizedRoleCode, lockedRole, diffAfterLock);

        long permissionVersion = lockedRole.getPermissionVersion();
        if (diffAfterLock.changed()) {
            roleRepository.incrementPermissionVersion(tenantId, normalizedRoleCode);
            permissionVersion++;
            lockedRole.setPermissionVersion(permissionVersion);
            evictRoleUsersAfterCommit(tenantId, normalizedRoleCode);
        }

        return new SyncResult(
                normalizedRoleCode,
                permissionVersion,
                Collections.unmodifiableSortedSet(desired),
                diffAfterLock.toAdd().size(),
                diffAfterLock.toRemove().size()
        );
    }

    @Transactional
    @CacheEvict(value = "roleList", allEntries = true, cacheManager = "redisCacheManager")
    public BulkSyncResult replaceAll(Map<String, Set<String>> requestedCodesByRole) {
        if (requestedCodesByRole != null) {
            requestedCodesByRole.keySet().forEach(assignmentPolicy::assertCanMutateRole);
            boolean hasTenantPerm = requestedCodesByRole.values().stream()
                    .filter(Objects::nonNull)
                    .flatMap(Set::stream)
                    .filter(Objects::nonNull)
                    .map(c -> c.trim().toUpperCase(Locale.ROOT))
                    .anyMatch(PermissionDefinition.TENANT_ADMIN_CODES::contains);
            if (hasTenantPerm) {
                throw new ApiException(SecurityErrorCode.ACCESS_DENIED, "Tenant admin permissions are reserved for SYSTEM_ADMIN");
            }
        }
        return replaceAllInternal(requestedCodesByRole);
    }

    @Transactional
    @CacheEvict(value = "roleList", allEntries = true, cacheManager = "redisCacheManager")
    public BulkSyncResult replaceAllInternal(Map<String, Set<String>> requestedCodesByRole) {
        UUID tenantId = TenantContext.requireTenantId();
        if (requestedCodesByRole == null) {
            throw new ApiException(SecurityErrorCode.ROLE_PERMISSIONS_REQUIRED);
        }

        Map<String, SortedSet<String>> desiredByRole = requestedCodesByRole.entrySet().stream()
                .collect(Collectors.toMap(
                        entry -> normalizeRoleCode(entry.getKey()),
                        entry -> normalizeAndValidate(entry.getValue()),
                        (left, right) -> {
                            throw new ApiException(SecurityErrorCode.DUPLICATE_ROLE_CODE);
                        },
                        TreeMap::new
                ));

        if (desiredByRole.isEmpty()) {
            return new BulkSyncResult(0, 0);
        }

        Map<String, SortedSet<String>> currentByRole = findCurrentPermissionsByRole(tenantId, desiredByRole.keySet());
        Map<String, Diff> changedDiffs = changedDiffs(desiredByRole, currentByRole);
        if (changedDiffs.isEmpty()) {
            return new BulkSyncResult(0, 0);
        }

        Map<String, Role> lockedRoles = changedDiffs.keySet().stream()
                .map(code -> roleRepository.findByTenantIdAndCodeForUpdate(tenantId, code)
                        .orElseThrow(() -> new ApiException(
                                SecurityErrorCode.ROLE_NOT_FOUND,
                                "Role not found: " + code)))
                .collect(Collectors.toMap(Role::getCode, role -> role));

        Map<String, SortedSet<String>> affectedDesiredByRole = desiredByRole.entrySet().stream()
                .filter(entry -> changedDiffs.containsKey(entry.getKey()))
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        Map.Entry::getValue,
                        (left, right) -> right,
                        TreeMap::new
                ));
        Map<String, SortedSet<String>> currentAfterLock = findCurrentPermissionsByRole(tenantId, changedDiffs.keySet());
        Map<String, Diff> diffsAfterLock = changedDiffs(affectedDesiredByRole, currentAfterLock);

        int added = 0;
        int removed = 0;
        for (Map.Entry<String, Diff> entry : diffsAfterLock.entrySet()) {
            String code = entry.getKey();
            Diff diff = entry.getValue();
            applyDiff(tenantId, code, lockedRoles.get(code), diff);
            if (diff.changed()) {
                roleRepository.incrementPermissionVersion(tenantId, code);
                evictRoleUsersAfterCommit(tenantId, code);
                added += diff.toAdd().size();
                removed += diff.toRemove().size();
            }
        }

        return new BulkSyncResult(added, removed);
    }

    /** Called inside the tenant context; each tenant receives its own transaction and cache eviction. */
    @Transactional
    @CacheEvict(value = "roleList", allEntries = true, cacheManager = "redisCacheManager")
    public BulkSyncResult syncSystemAdminIfPresent(Set<String> permissionCodes) {
        UUID tenantId = TenantContext.requireTenantId();
        String roleCode = PlatformOwnerService.SYSTEM_ADMIN_ROLE_CODE;
        if (!roleRepository.existsByTenantIdAndCode(tenantId, roleCode)) {
            return new BulkSyncResult(0, 0);
        }
        SyncResult result = replaceInternal(roleCode, permissionCodes);
        return new BulkSyncResult(result.addedCount(), result.removedCount());
    }

    private void auditChange(
            UUID tenantId,
            String roleCode,
            Set<String> added,
            Set<String> removed,
            long permissionVersion
    ) {
        UUID actorUserId = SecurityUtil.getCurrentUserId().orElse(null);
        log.info("AUDIT_RBAC event=ROLE_PERMISSION_CHANGED actorUserId={} tenantId={} roleCode={} permissionVersion={} added={} removed={} timestamp={}",
                actorUserId, tenantId, roleCode, permissionVersion, added, removed, Instant.now());
    }

    private void evictRoleUsersAfterCommit(UUID tenantId, String roleCode) {
        if (authAccessStateCacheService == null || userRepository == null) {
            return;
        }
        userRepository.findUserIdsByRoleCode(tenantId, roleCode)
                .forEach(authAccessStateCacheService::evictUserSessionsAfterCommit);
    }

    private RolePermission find(String roleCode, Integer permissionId) {
        UUID tenantId = TenantContext.requireTenantId();
        return rolePermissionRepository.findById(new RolePermission.Key(tenantId, roleCode, permissionId))
                .orElseThrow(() -> new ApiException(SecurityErrorCode.ROLE_PERMISSION_NOT_FOUND));
    }

    private Map<String, SortedSet<String>> findCurrentPermissionsByRole(UUID tenantId, Set<String> roleCodes) {
        Map<String, SortedSet<String>> currentByRole = new TreeMap<>();
        roleCodes.forEach(code -> currentByRole.put(code, new TreeSet<>()));
        rolePermissionRepository.findPermissionCodeRowsByRoleCodeIn(tenantId, roleCodes)
                .forEach(row -> currentByRole
                        .computeIfAbsent(row.getRoleCode(), ignored -> new TreeSet<>())
                        .add(row.getPermissionCode()));
        return currentByRole;
    }

    private Map<String, Diff> changedDiffs(
            Map<String, SortedSet<String>> desiredByRole,
            Map<String, SortedSet<String>> currentByRole
    ) {
        Map<String, Diff> diffs = new TreeMap<>();
        desiredByRole.forEach((code, desired) -> {
            Diff diff = diff(desired, currentByRole.getOrDefault(code, new TreeSet<>()));
            if (diff.changed()) {
                diffs.put(code, diff);
            }
        });
        return diffs;
    }

    private Diff diff(SortedSet<String> desired, SortedSet<String> current) {
        Set<String> toAdd = new TreeSet<>(desired);
        toAdd.removeAll(current);

        Set<String> toRemove = new TreeSet<>(current);
        toRemove.removeAll(desired);

        return new Diff(toAdd, toRemove);
    }

    private void applyDiff(UUID tenantId, String roleCode, Role role, Diff diff) {
        if (!diff.toRemove().isEmpty()) {
            rolePermissionRepository.deleteByTenantIdAndRoleCodeAndPermissionCodeIn(tenantId, roleCode, diff.toRemove());
        }

        if (!diff.toAdd().isEmpty()) {
            List<Permission> permissions = permissionRepository.findAllByCodeIn(diff.toAdd());
            if (permissions.size() != diff.toAdd().size()) {
                throw new ApiException(SecurityErrorCode.PERMISSIONS_NOT_FOUND);
            }

            List<RolePermission> rolePermissions = permissions.stream()
                    .map(permission -> new RolePermission(
                            new RolePermission.Key(tenantId, roleCode, permission.getPermissionId()),
                            role,
                            permission
                    ))
                    .toList();
            rolePermissionRepository.saveAll(rolePermissions);
        }
    }

    private String normalizeRoleCode(String roleCode) {
        if (roleCode == null || roleCode.isBlank()) {
            throw new ApiException(SecurityErrorCode.ROLE_CODE_REQUIRED);
        }
        return roleCode.trim().toUpperCase(Locale.ROOT);
    }

    private SortedSet<String> normalizeAndValidate(Set<String> requestedCodes) {
        if (requestedCodes == null) {
            throw new ApiException(SecurityErrorCode.PERMISSION_CODES_REQUIRED);
        }

        SortedSet<String> normalized = requestedCodes.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .map(code -> code.toUpperCase(Locale.ROOT))
                .filter(code -> !code.isBlank())
                .collect(Collectors.toCollection(TreeSet::new));

        Set<String> definedCodes = Arrays.stream(PermissionDefinition.values())
                .map(PermissionDefinition::getCode)
                .collect(Collectors.toSet());

        if (!definedCodes.containsAll(normalized)) {
            throw new ApiException(SecurityErrorCode.PERMISSION_CODES_UNDEFINED);
        }

        return normalized;
    }

    public record SyncResult(
            String roleCode,
            long permissionVersion,
            SortedSet<String> permissionCodes,
            int addedCount,
            int removedCount
    ) {
    }

    public record BulkSyncResult(int addedCount, int removedCount) {
    }

    private record Diff(Set<String> toAdd, Set<String> toRemove) {
        boolean changed() {
            return !toAdd.isEmpty() || !toRemove.isEmpty();
        }
    }
}
