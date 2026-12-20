package com.dat.ai_receptionist_web.service.Security;

import com.dat.ai_receptionist_web.enums.Security.PermissionClassification;
import com.dat.ai_receptionist_web.enums.Security.SystemRoleDefinition;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.SecurityErrorCode;
import com.dat.ai_receptionist_web.util.SecurityUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * Chính sách kiểm tra quyền gán/thu hồi permission cho vai trò:
 * - Chặn chỉnh sửa SUPER_ADMIN và giới hạn SYSTEM_ADMIN cho Platform Owner.
 * - Chặn gán quyền INTERNAL trong quản trị thông thường; PLATFORM_ONLY chỉ dành cho SYSTEM_ADMIN + Platform Owner.
 * - Chống leo thang đặc quyền (non-escalation): người dùng không thể gán quyền mà chính mình không sở hữu
 *   (trừ Platform Owner hoặc các tài khoản hệ thống/bối cảnh test không có JWT).
 */
@Service
@RequiredArgsConstructor
public class PermissionAssignmentPolicy {
    private final PermissionCatalog catalog;
    private final PlatformOwnerService platformOwnerService;

    public boolean isProtectedRole(String roleCode) {
        if (roleCode == null) {
            return false;
        }
        String norm = roleCode.trim().toUpperCase(Locale.ROOT);
        return SystemRoleDefinition.SUPER_ADMIN.getCode().equals(norm)
                || PlatformOwnerService.SYSTEM_ADMIN_ROLE_CODE.equals(norm);
    }

    public void assertCanMutateRole(String roleCode) {
        if (roleCode == null) {
            return;
        }
        String norm = roleCode.trim().toUpperCase(Locale.ROOT);
        if (SystemRoleDefinition.SUPER_ADMIN.getCode().equals(norm)) {
            throw new ApiException(SecurityErrorCode.ACCESS_DENIED, "SUPER_ADMIN permissions are system-managed");
        }
        if (PlatformOwnerService.SYSTEM_ADMIN_ROLE_CODE.equals(norm)
                && !platformOwnerService.isCurrentUserPlatformOwner()) {
            throw new ApiException(
                    SecurityErrorCode.ACCESS_DENIED,
                    "SYSTEM_ADMIN permissions can only be modified by the platform owner"
            );
        }
    }

    /**
     * Kiểm tra một quyền có được phép hiển thị/gán trong ngữ cảnh role và caller hiện tại hay không.
     */
    public boolean isAssignable(
            PermissionCatalog.PermissionMeta meta,
            String targetRoleCode,
            boolean isPlatformOwner,
            Set<String> callerPermissions
    ) {
        if (meta == null) {
            return false;
        }
        if (meta.classification() == PermissionClassification.INTERNAL) {
            return false;
        }
        boolean targetIsSystemAdmin = targetRoleCode != null
                && PlatformOwnerService.SYSTEM_ADMIN_ROLE_CODE.equalsIgnoreCase(targetRoleCode.trim());
        if (meta.classification() == PermissionClassification.PLATFORM_ONLY) {
            if (!isPlatformOwner || !targetIsSystemAdmin) {
                return false;
            }
        }
        if (isPlatformOwner) {
            return true;
        }
        if (callerPermissions == null) {
            return true;
        }
        return callerPermissions.contains(meta.code());
    }

    /**
     * Kiểm tra từng quyền được yêu cầu gán mới/thay thế cho vai trò.
     */
    public void validateAssignableForRole(String roleCode, Collection<String> permissionCodes) {
        if (permissionCodes == null || permissionCodes.isEmpty()) {
            return;
        }
        boolean isOwner = platformOwnerService.isCurrentUserPlatformOwner();
        boolean isSystemAdminRole = roleCode != null
                && PlatformOwnerService.SYSTEM_ADMIN_ROLE_CODE.equalsIgnoreCase(roleCode.trim());
        Set<String> callerPermissions = currentCallerPermissionsOrNull();

        for (String raw : permissionCodes) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String code = raw.trim().toUpperCase(Locale.ROOT);
            PermissionCatalog.PermissionMeta meta = catalog.findPermission(code)
                    .orElseThrow(() -> new ApiException(
                            SecurityErrorCode.PERMISSION_CODES_UNDEFINED,
                            "Unknown permission code: " + code));

            if (meta.classification() == PermissionClassification.INTERNAL) {
                throw new ApiException(
                        SecurityErrorCode.PERMISSION_NOT_ASSIGNABLE,
                        "Internal permission cannot be assigned via role management: " + code);
            }
            if (meta.classification() == PermissionClassification.PLATFORM_ONLY) {
                if (!isSystemAdminRole || !isOwner) {
                    throw new ApiException(
                            SecurityErrorCode.ACCESS_DENIED,
                            "Tenant admin permissions are reserved for SYSTEM_ADMIN");
                }
            }
            if (!isOwner && callerPermissions != null && !callerPermissions.contains(code)) {
                throw new ApiException(
                        SecurityErrorCode.ACCESS_DENIED,
                        "Cannot assign permission you do not hold: " + code);
            }
        }
    }

    public boolean isManageableInTenantUi(PermissionCatalog.PermissionMeta meta, String targetRoleCode) {
        if (meta.classification() == PermissionClassification.BUSINESS) {
            return true;
        }
        if (meta.classification() == PermissionClassification.PLATFORM_ONLY) {
            return platformOwnerService.isCurrentUserPlatformOwner()
                    && targetRoleCode != null
                    && PlatformOwnerService.SYSTEM_ADMIN_ROLE_CODE.equalsIgnoreCase(targetRoleCode.trim());
        }
        return false;
    }

    public Set<String> currentCallerPermissionsOrNull() {
        return SecurityUtil.getJwt()
                .map(jwt -> jwt.getClaimAsStringList("permissions"))
                .map(list -> (Set<String>) new HashSet<>(list))
                .orElse(null);
    }
}
