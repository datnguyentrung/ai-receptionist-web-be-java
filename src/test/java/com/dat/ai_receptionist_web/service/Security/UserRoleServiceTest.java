package com.dat.ai_receptionist_web.service.Security;

import com.dat.ai_receptionist_web.domain.Security.Role;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.domain.Security.UserRole;
import com.dat.ai_receptionist_web.mapper.Security.UserRoleMapper;
import com.dat.ai_receptionist_web.repository.Security.RoleRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRoleRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@org.junit.jupiter.api.extension.ExtendWith(com.dat.ai_receptionist_web.testing.TenantTestExtension.class)
class UserRoleServiceTest {
    private final UserRepository userRepository = mock(UserRepository.class);
    private final RoleRepository roleRepository = mock(RoleRepository.class);
    private final UserRoleRepository userRoleRepository = mock(UserRoleRepository.class);
    private final com.dat.ai_receptionist_web.repository.Core.TenantMembershipRepository memberships = mock(com.dat.ai_receptionist_web.repository.Core.TenantMembershipRepository.class);
    private final UserRoleService service = new UserRoleService(
            userRepository,
            roleRepository,
            userRoleRepository,
            memberships,
            mock(UserRoleMapper.class),
            mock(PlatformOwnerService.class)
    );

    @Test
    void assignRolesIfMissingDoesNotLockOrWriteWhenAssignmentsExist() {
        UUID userId = UUID.randomUUID();
        UserRoleRepository.UserRoleRow row = mock(UserRoleRepository.UserRoleRow.class);
        when(row.getUserId()).thenReturn(userId);
        when(row.getRoleCode()).thenReturn("SUPER_ADMIN");
        when(userRoleRepository.findAllByTenantIdAndUserIdIn(any(), eq(Set.of(userId)))).thenReturn(List.of(row));

        int created = service.assignRolesIfMissing(Map.of(userId, Set.of("SUPER_ADMIN")));

        assertThat(created).isZero();
        verify(userRepository, never()).findAllByUserIdInForUpdate(anySet());
        verify(roleRepository, never()).findAllById(any());
        verify(userRoleRepository, never()).saveAll(any());
        verify(userRepository, never()).incrementAuthorizationVersion(any());
    }

    @Test
    void assignRolesIfMissingLocksAfterDiffRechecksAndIncrementsOnce() {
        UUID userId = UUID.randomUUID();
        User user = User.builder().userId(userId).phoneNumber("0900000001").build();
        Role role = Role.builder().code("SUPER_ADMIN").name("Super Administrator").description("Has all permissions").permissionVersion(0).build();
        when(userRoleRepository.findAllByTenantIdAndUserIdIn(any(), eq(Set.of(userId))))
                .thenReturn(List.of())
                .thenReturn(List.of());
        when(userRepository.findAllByUserIdInForUpdate(Set.of(userId))).thenReturn(List.of(user));
        when(roleRepository.findAllByTenantIdAndCodeIn(any(), any())).thenReturn(List.of(role));

        when(memberships.existsByTenantIdAndUser_UserIdAndStatus(any(), eq(userId), eq(com.dat.ai_receptionist_web.enums.Core.TenantMembershipStatus.ACTIVE))).thenReturn(true);
        int created = service.assignRolesIfMissing(Map.of(userId, Set.of("super_admin")));

        assertThat(created).isEqualTo(1);
        verify(userRepository).findAllByUserIdInForUpdate(Set.of(userId));
        verify(userRepository).incrementAuthorizationVersion(userId);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<UserRole>> saved = ArgumentCaptor.forClass(List.class);
        verify(userRoleRepository).saveAll(saved.capture());
        assertThat(saved.getValue()).hasSize(1);
        assertThat(saved.getValue().getFirst().getId().getUserId()).isEqualTo(userId);
        assertThat(saved.getValue().getFirst().getId().getRoleId()).isEqualTo("SUPER_ADMIN");
    }
}
