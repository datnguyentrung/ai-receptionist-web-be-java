package com.dat.ai_receptionist_web.service.Security;

import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import com.dat.ai_receptionist_web.enums.Security.SystemRoleDefinition;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.*;

class SystemRolePermissionSynchronizerTest {
    private final RolePermissionService rolePermissionService = mock(RolePermissionService.class);
    private final com.dat.ai_receptionist_web.repository.Core.TenantRepository tenantRepository = mock(com.dat.ai_receptionist_web.repository.Core.TenantRepository.class);
    private final SystemRolePermissionSynchronizer synchronizer =
            new SystemRolePermissionSynchronizer(rolePermissionService, tenantRepository);

    @Test
    void superAdminRetainsBusinessPermissionsWithoutPlatformTenantAdministration() {
        Set<String> allPermissions = Arrays.stream(PermissionDefinition.values())
                .map(PermissionDefinition::getCode)
                .filter(code -> !PermissionDefinition.TENANT_ADMIN_CODES.contains(code))
                .collect(Collectors.toSet());

        assertThat(synchronizer.getPermissionsForRole(SystemRoleDefinition.SUPER_ADMIN))
                .containsExactlyInAnyOrderElementsOf(allPermissions);
    }

    @Test
    void systemAdminReceivesEveryDefinedPermissionWithoutExceptions() {
        Set<String> allPermissions = Arrays.stream(PermissionDefinition.values())
                .map(PermissionDefinition::getCode).collect(Collectors.toSet());
        assertThat(synchronizer.getPermissionsForRole(SystemRoleDefinition.SYSTEM_ADMIN))
                .containsExactlyInAnyOrderElementsOf(allPermissions)
                .contains("WALLET_READ", "WALLET_CREATE", "WALLET_UPDATE", "WALLET_DELETE",
                        "WALLET_TRANSACTION_READ", "WALLET_TRANSACTION_CREATE", "WALLET_TRANSACTION_UPDATE",
                        "WALLET_TRANSACTION_DELETE", "WALLET_TOP_UP_REQUEST_READ", "WALLET_TOP_UP_REQUEST_CREATE",
                        "WALLET_TOP_UP_REVIEW", "WALLET_TOP_UP_DIRECT_CREATE", "WALLET_REFUND_CREATE");
    }

    @Test
    void guardianReceivesOnlyDependentStudentPermissions() {
        Set<String> permissions = synchronizer.getPermissionsForRole(SystemRoleDefinition.GUARDIAN);

        assertThat(permissions).containsExactlyInAnyOrder(
                PermissionDefinition.STUDENT_ENROLLMENT_READ.getCode(),
                PermissionDefinition.SESSION_ATTENDANCE_READ.getCode(),
                PermissionDefinition.CLASS_SESSION_READ.getCode(),
                PermissionDefinition.CLASS_SCHEDULE_READ.getCode(),
                PermissionDefinition.COURSE_READ.getCode(),
                PermissionDefinition.BELT_EXAM_READ.getCode(),
                PermissionDefinition.FITNESS_READ.getCode(),
                PermissionDefinition.FITNESS_RECORD_READ.getCode(),
                PermissionDefinition.WALLET_READ.getCode(),
                PermissionDefinition.WALLET_TRANSACTION_READ.getCode(),
                PermissionDefinition.COURSE_PURCHASE_READ.getCode(),
                PermissionDefinition.COURSE_PURCHASE_CREATE.getCode(),
                PermissionDefinition.WALLET_TOP_UP_REQUEST_READ.getCode(),
                PermissionDefinition.WALLET_TOP_UP_REQUEST_CREATE.getCode()
        );
        assertThat(permissions).doesNotContain(
                PermissionDefinition.LEAVE_REQUEST_CREATE.getCode(),
                PermissionDefinition.LEAVE_REQUEST_UPDATE.getCode(),
                PermissionDefinition.AUTH_SESSION_READ.getCode(),
                PermissionDefinition.AUTH_SESSION_CREATE.getCode(),
                PermissionDefinition.AUTH_SESSION_UPDATE.getCode(),
                PermissionDefinition.AUTH_SESSION_DELETE.getCode(),
                PermissionDefinition.PERMISSION_READ.getCode(),
                PermissionDefinition.ROLE_READ.getCode(),
                PermissionDefinition.ROLE_PERMISSION_READ.getCode(),
                PermissionDefinition.USER_ROLE_READ.getCode(),
                PermissionDefinition.USER_READ.getCode()
        );
    }

    @Test
    void financeStaffReceivesOnlyWalletReviewPermissions() {
        assertThat(synchronizer.getPermissionsForRole(SystemRoleDefinition.FINANCE_STAFF))
                .containsExactlyInAnyOrder(
                        PermissionDefinition.PERSON_READ.getCode(),
                        PermissionDefinition.WALLET_READ.getCode(),
                        PermissionDefinition.WALLET_TRANSACTION_READ.getCode(),
                        PermissionDefinition.WALLET_TOP_UP_REQUEST_READ.getCode(),
                        PermissionDefinition.WALLET_TOP_UP_REVIEW.getCode(),
                        PermissionDefinition.WALLET_TOP_UP_DIRECT_CREATE.getCode())
                .doesNotContain(PermissionDefinition.WALLET_UPDATE.getCode());
    }

    @Test
    void runReplacesAllSystemRolePermissionsInOneBulkCall() {
        java.util.UUID otherTenantId = java.util.UUID.randomUUID();
        var tenant = com.dat.ai_receptionist_web.domain.Core.Tenant.builder().tenantId(otherTenantId).build();
        when(tenantRepository.findAll()).thenReturn(java.util.List.of(tenant));
        when(rolePermissionService.syncSystemAdminIfPresent(anySet())).thenAnswer(invocation -> {
            assertThat(com.dat.ai_receptionist_web.context.TenantContext.requireTenantId()).isEqualTo(otherTenantId);
            assertThat((Set<String>) invocation.getArgument(0)).containsExactlyInAnyOrderElementsOf(
                    Arrays.stream(PermissionDefinition.values()).map(PermissionDefinition::getCode).collect(Collectors.toSet()));
            return new RolePermissionService.BulkSyncResult(0, 0);
        });
        when(rolePermissionService.replaceAllInternal(anyMap()))
                .thenReturn(new RolePermissionService.BulkSyncResult(0, 0));

        synchronizer.run(mock(org.springframework.boot.ApplicationArguments.class));

        @SuppressWarnings("unchecked")
        var desired = ArgumentCaptor.forClass(Map.class);
        verify(rolePermissionService).replaceAllInternal(desired.capture());
        verify(rolePermissionService).syncSystemAdminIfPresent(anySet());
        assertThat(desired.getValue().keySet()).containsExactlyInAnyOrder(
                SystemRoleDefinition.SUPER_ADMIN.getCode(),
                SystemRoleDefinition.SYSTEM_ADMIN.getCode(),
                SystemRoleDefinition.GUARDIAN.getCode(),
                SystemRoleDefinition.FINANCE_STAFF.getCode()
        );
    }
}
