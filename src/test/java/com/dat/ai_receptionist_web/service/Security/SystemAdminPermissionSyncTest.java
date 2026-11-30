package com.dat.ai_receptionist_web.service.Security;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Security.*;
import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import com.dat.ai_receptionist_web.repository.Security.*;
import org.junit.jupiter.api.*;
import java.util.*;
import java.util.stream.Collectors;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class SystemAdminPermissionSyncTest {
    private final RoleRepository roles = mock(RoleRepository.class);
    private final PermissionRepository permissions = mock(PermissionRepository.class);
    private final RolePermissionRepository grants = mock(RolePermissionRepository.class);
    private final RolePermissionService service = new RolePermissionService(roles, permissions, grants,
            mock(com.dat.ai_receptionist_web.mapper.Security.RolePermissionMapper.class), mock(PlatformOwnerService.class));
    private final UUID tenantId = UUID.randomUUID();
    private final Set<String> allCodes = Arrays.stream(PermissionDefinition.values()).map(PermissionDefinition::getCode).collect(Collectors.toSet());

    @BeforeEach void setup() { TenantContext.setTenantId(tenantId); }
    @AfterEach void cleanup() { TenantContext.clear(); }

    @Test void missingSystemAdminRoleIsNotCreatedOrAssignedToAnyone() {
        assertThat(service.syncSystemAdminIfPresent(allCodes)).isEqualTo(new RolePermissionService.BulkSyncResult(0, 0));
        verifyNoInteractions(grants, permissions);
        verify(roles).existsByTenantIdAndCode(tenantId, "SYSTEM_ADMIN");
        verifyNoMoreInteractions(roles);
    }

    @Test void alreadyCompleteRoleDoesNotIncrementPermissionVersion() {
        var role = Role.builder().tenantId(tenantId).code("SYSTEM_ADMIN").permissionVersion(7).build();
        when(roles.existsByTenantIdAndCode(tenantId, "SYSTEM_ADMIN")).thenReturn(true);
        when(roles.findByTenantIdAndCode(tenantId, "SYSTEM_ADMIN")).thenReturn(Optional.of(role));
        when(grants.findPermissionCodes(tenantId, "SYSTEM_ADMIN")).thenReturn(new TreeSet<>(allCodes));
        assertThat(service.syncSystemAdminIfPresent(allCodes)).isEqualTo(new RolePermissionService.BulkSyncResult(0, 0));
        verify(roles, never()).incrementPermissionVersion(any(), any());
        verify(grants, never()).saveAll(any());
    }

    @Test void incompleteRoleReceivesEveryMissingPermissionAndInvalidatesOldTokenVersion() {
        var role = Role.builder().tenantId(tenantId).code("SYSTEM_ADMIN").permissionVersion(7).build();
        when(roles.existsByTenantIdAndCode(tenantId, "SYSTEM_ADMIN")).thenReturn(true);
        when(roles.findByTenantIdAndCode(tenantId, "SYSTEM_ADMIN")).thenReturn(Optional.of(role));
        when(roles.findByTenantIdAndCodeForUpdate(tenantId, "SYSTEM_ADMIN")).thenReturn(Optional.of(role));
        when(grants.findPermissionCodes(tenantId, "SYSTEM_ADMIN")).thenReturn(new TreeSet<>());
        List<Permission> defined = new ArrayList<>();
        int id = 1;
        for (var definition : PermissionDefinition.values()) {
            defined.add(Permission.builder().permissionId(id++).code(definition.getCode()).build());
        }
        when(permissions.findAllByCodeIn(allCodes)).thenReturn(defined);
        var result = service.syncSystemAdminIfPresent(allCodes);
        assertThat(result.addedCount()).isEqualTo(allCodes.size());
        assertThat(result.removedCount()).isZero();
        verify(roles).incrementPermissionVersion(tenantId, "SYSTEM_ADMIN");
        verify(grants).saveAll(argThat(rows -> {
            Set<String> codes = new HashSet<>();
            rows.forEach(row -> { assertThat(row.getId().getTenantId()).isEqualTo(tenantId); codes.add(row.getPermission().getCode()); });
            return codes.equals(allCodes);
        }));
    }
}
