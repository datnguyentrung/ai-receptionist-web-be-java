package com.dat.ai_receptionist_web.service.Security;

import com.dat.ai_receptionist_web.domain.Security.Permission;
import com.dat.ai_receptionist_web.domain.Security.Role;
import com.dat.ai_receptionist_web.domain.Security.RolePermission;
import com.dat.ai_receptionist_web.dto.Security.RoleDTO;
import com.dat.ai_receptionist_web.dto.Security.RolePermissionDTO;
import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.SecurityErrorCode;
import com.dat.ai_receptionist_web.mapper.Security.RoleMapper;
import com.dat.ai_receptionist_web.mapper.Security.RolePermissionMapper;
import com.dat.ai_receptionist_web.repository.Security.PermissionRepository;
import com.dat.ai_receptionist_web.repository.Security.RolePermissionRepository;
import com.dat.ai_receptionist_web.repository.Security.RoleRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(com.dat.ai_receptionist_web.testing.TenantTestExtension.class)
class RolePermissionPolicyAndConcurrencyTest {

    private final RoleRepository roleRepository = mock(RoleRepository.class);
    private final PermissionRepository permissionRepository = mock(PermissionRepository.class);
    private final RolePermissionRepository rolePermissionRepository = mock(RolePermissionRepository.class);
    private final PlatformOwnerService platformOwnerService = mock(PlatformOwnerService.class);
    private final RolePermissionMapper rolePermissionMapper = new RolePermissionMapper() {
        @Override
        public RolePermissionDTO.ItemResponse toResponse(RolePermission entity) {
            return new RolePermissionDTO.ItemResponse(
                    entity.getId().getRoleId(),
                    entity.getPermission().getPermissionId(),
                    entity.getPermission().getCode());
        }

        @Override
        public RolePermissionDTO.SimpleResponse toSimpleResponse(RolePermission entity) {
            return new RolePermissionDTO.SimpleResponse(
                    entity.getId().getRoleId(),
                    entity.getPermission().getPermissionId(),
                    entity.getPermission().getCode());
        }
    };

    private final RolePermissionService service = new RolePermissionService(
            roleRepository, permissionRepository, rolePermissionRepository,
            rolePermissionMapper, platformOwnerService);

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void replaceRejectsInternalPermission() {
        Role role = new Role(UUID.randomUUID(), "COACH", "Coach", "Coach", 1L);
        when(roleRepository.findByTenantIdAndCode(any(), eq("COACH"))).thenReturn(Optional.of(role));
        when(rolePermissionRepository.findPermissionCodes(any(), eq("COACH")))
                .thenReturn(new TreeSet<>());

        assertThatThrownBy(() -> service.replace("COACH", Set.of("AUTH_SESSION_READ")))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(SecurityErrorCode.PERMISSION_NOT_ASSIGNABLE);
    }

    @Test
    void replacePreservesEchoedAlreadyHeldInternalPermissionWhileRejectingNewInternal() {
        when(platformOwnerService.isCurrentUserPlatformOwner()).thenReturn(true);
        Role role = new Role(UUID.randomUUID(), "GUARDIAN", "Guardian", "Guardian", 2L);
        when(roleRepository.findByTenantIdAndCode(any(), eq("GUARDIAN"))).thenReturn(Optional.of(role));
        when(roleRepository.findByTenantIdAndCodeForUpdate(any(), eq("GUARDIAN"))).thenReturn(Optional.of(role));
        when(rolePermissionRepository.findPermissionCodes(any(), eq("GUARDIAN")))
                .thenReturn(new TreeSet<>(Set.of("CLASS_SCHEDULE_READ", "BRANCH_READ")))
                .thenReturn(new TreeSet<>(Set.of("CLASS_SCHEDULE_READ", "BRANCH_READ")));

        // Echoing already-held CLASS_SCHEDULE_READ alongside BRANCH_READ succeeds & preserves it
        RolePermissionDTO.Response response = service.replace(
                "GUARDIAN", Set.of("CLASS_SCHEDULE_READ", "BRANCH_READ"), 2L);
        assertThat(response.permissionCodes()).containsExactly("BRANCH_READ", "CLASS_SCHEDULE_READ");

        // Adding a new INTERNAL permission that GUARDIAN does NOT hold still fails with 400
        assertThatThrownBy(() -> service.replace(
                "GUARDIAN", Set.of("CLASS_SCHEDULE_READ", "AUTH_SESSION_READ"), 2L))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(SecurityErrorCode.PERMISSION_NOT_ASSIGNABLE);
    }

    @Test
    void replaceRejectsPlatformOnlyPermissionOnNormalRole() {
        when(platformOwnerService.isCurrentUserPlatformOwner()).thenReturn(true);
        Role role = new Role(UUID.randomUUID(), "COACH", "Coach", "Coach", 1L);
        when(roleRepository.findByTenantIdAndCode(any(), eq("COACH"))).thenReturn(Optional.of(role));
        when(rolePermissionRepository.findPermissionCodes(any(), eq("COACH")))
                .thenReturn(new TreeSet<>());

        assertThatThrownBy(() -> service.replace("COACH", Set.of("TENANT_CREATE")))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(SecurityErrorCode.ACCESS_DENIED);
    }

    @Test
    void replaceRejectsSelfEscalationWhenCallerLacksPermission() {
        when(platformOwnerService.isCurrentUserPlatformOwner()).thenReturn(false);
        setJwtPermissions(List.of("ROLE_PERMISSION_UPDATE", "BRANCH_READ"));
        Role role = new Role(UUID.randomUUID(), "COACH", "Coach", "Coach", 1L);
        when(roleRepository.findByTenantIdAndCode(any(), eq("COACH"))).thenReturn(Optional.of(role));
        when(rolePermissionRepository.findPermissionCodes(any(), eq("COACH")))
                .thenReturn(new TreeSet<>());

        assertThatThrownBy(() -> service.replace("COACH", Set.of("BRANCH_READ", "COURSE_READ")))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(SecurityErrorCode.ACCESS_DENIED);
    }

    @Test
    void replaceRejectsMissingRequiredDependencyWithoutAutoAdding() {
        when(platformOwnerService.isCurrentUserPlatformOwner()).thenReturn(true);
        Role role = new Role(UUID.randomUUID(), "COACH", "Coach", "Coach", 1L);
        when(roleRepository.findByTenantIdAndCode(any(), eq("COACH"))).thenReturn(Optional.of(role));
        when(rolePermissionRepository.findPermissionCodes(any(), eq("COACH")))
                .thenReturn(new TreeSet<>());

        assertThatThrownBy(() -> service.replace("COACH", Set.of("COURSE_CREATE", "COURSE_READ")))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(SecurityErrorCode.PERMISSION_DEPENDENCY_MISSING);
    }

    @Test
    void replacePreservesHiddenInternalPermissionsAndSupportsEmptyManageableSet() {
        when(platformOwnerService.isCurrentUserPlatformOwner()).thenReturn(false);
        Role role = new Role(UUID.randomUUID(), "COACH", "Coach", "Coach", 3L);
        when(roleRepository.findByTenantIdAndCode(any(), eq("COACH"))).thenReturn(Optional.of(role));
        when(roleRepository.findByTenantIdAndCodeForUpdate(any(), eq("COACH"))).thenReturn(Optional.of(role));
        when(rolePermissionRepository.findPermissionCodes(any(), eq("COACH")))
                .thenReturn(new TreeSet<>(Set.of("BRANCH_READ", "AUTH_SESSION_READ")))
                .thenReturn(new TreeSet<>(Set.of("BRANCH_READ", "AUTH_SESSION_READ")));

        // Clear all manageable permissions -> BRANCH_READ is removed, AUTH_SESSION_READ is preserved!
        RolePermissionDTO.Response response = service.replace("COACH", Set.of(), 3L);

        assertThat(response.permissionVersion()).isEqualTo(4L);
        assertThat(response.permissionCodes()).containsExactly("AUTH_SESSION_READ");
        verify(rolePermissionRepository).deleteByTenantIdAndRoleCodeAndPermissionCodeIn(
                any(), eq("COACH"), eq(Set.of("BRANCH_READ")));
        verify(roleRepository).incrementPermissionVersion(any(), eq("COACH"));
    }

    @Test
    void replaceRejectsStaleExpectedPermissionVersionWith409() {
        when(platformOwnerService.isCurrentUserPlatformOwner()).thenReturn(true);
        Role role = new Role(UUID.randomUUID(), "COACH", "Coach", "Coach", 5L);
        when(roleRepository.findByTenantIdAndCode(any(), eq("COACH"))).thenReturn(Optional.of(role));

        assertThatThrownBy(() -> service.replace("COACH", Set.of("BRANCH_READ"), 4L))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(SecurityErrorCode.PERMISSION_VERSION_CONFLICT);
    }

    @Test
    void singleCreateExpandsRequiredDependenciesAndSingleDeleteRejectsWhenDependentsExist() {
        when(platformOwnerService.isCurrentUserPlatformOwner()).thenReturn(true);
        Role role = new Role(UUID.randomUUID(), "COACH", "Coach", "Coach", 1L);
        Permission courseCreate = perm(10, PermissionDefinition.COURSE_CREATE);
        Permission courseRead = perm(11, PermissionDefinition.COURSE_READ);
        Permission branchRead = perm(12, PermissionDefinition.BRANCH_READ);

        when(roleRepository.findByTenantIdAndCode(any(), eq("COACH"))).thenReturn(Optional.of(role));
        when(roleRepository.findByTenantIdAndCodeForUpdate(any(), eq("COACH"))).thenReturn(Optional.of(role));
        when(permissionRepository.findById(10)).thenReturn(Optional.of(courseCreate));
        when(rolePermissionRepository.findPermissionCodes(any(), eq("COACH")))
                .thenReturn(new TreeSet<>())
                .thenReturn(new TreeSet<>());
        when(permissionRepository.findAllByCodeIn(Set.of("BRANCH_READ", "COURSE_CREATE", "COURSE_READ")))
                .thenReturn(List.of(branchRead, courseRead, courseCreate));
        when(rolePermissionRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        service.create(new RolePermissionDTO.CreateRequest("COACH", 10));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<RolePermission>> captor = ArgumentCaptor.forClass(List.class);
        verify(rolePermissionRepository).saveAll(captor.capture());
        assertThat(captor.getValue())
                .extracting(rp -> rp.getPermission().getCode())
                .containsExactlyInAnyOrder("BRANCH_READ", "COURSE_READ", "COURSE_CREATE");

        // Now try deleting BRANCH_READ while COURSE_CREATE is assigned -> must reject
        RolePermission branchGrant = new RolePermission(
                new RolePermission.Key(role.getTenantId(), "COACH", 12), role, branchRead);
        when(rolePermissionRepository.findById(argThat(k -> k != null && "COACH".equals(k.getRoleId()) && k.getPermissionId() == 12)))
                .thenReturn(Optional.of(branchGrant));
        when(rolePermissionRepository.findPermissionCodes(any(), eq("COACH")))
                .thenReturn(new TreeSet<>(Set.of("BRANCH_READ", "COURSE_READ", "COURSE_CREATE")));

        assertThatThrownBy(() -> service.delete("COACH", 12))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(SecurityErrorCode.PERMISSION_HAS_DEPENDENTS);
    }

    @Test
    void roleServiceProtectsSuperAdminAndSupportsStarterPermissionsOnCreate() {
        RoleMapper roleMapper = mock(RoleMapper.class);
        RoleService roleService = new RoleService(roleRepository, roleMapper, service, platformOwnerService);

        assertThatThrownBy(() -> roleService.update("SUPER_ADMIN", new RoleDTO.UpdateRequest("x", "y", 1)))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(SecurityErrorCode.ACCESS_DENIED);
        assertThatThrownBy(() -> roleService.delete("SUPER_ADMIN"))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(SecurityErrorCode.ACCESS_DENIED);

        when(platformOwnerService.isCurrentUserPlatformOwner()).thenReturn(true);
        Role saved = new Role(UUID.randomUUID(), "CUSTOM_COACH", "Custom Coach", "Desc", 0L);
        when(roleRepository.existsByTenantIdAndCode(any(), eq("CUSTOM_COACH"))).thenReturn(false);
        when(roleRepository.save(any(Role.class))).thenReturn(saved);
        when(roleRepository.findByTenantIdAndCode(any(), eq("CUSTOM_COACH"))).thenReturn(Optional.of(saved));
        when(roleRepository.findByTenantIdAndCodeForUpdate(any(), eq("CUSTOM_COACH"))).thenReturn(Optional.of(saved));
        when(rolePermissionRepository.findPermissionCodes(any(), eq("CUSTOM_COACH")))
                .thenReturn(new TreeSet<>())
                .thenReturn(new TreeSet<>());
        when(permissionRepository.findAllByCodeIn(Set.of("BRANCH_READ")))
                .thenReturn(List.of(perm(1, PermissionDefinition.BRANCH_READ)));
        when(rolePermissionRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));
        when(roleMapper.toResponse(any(Role.class), anyList()))
                .thenReturn(new RoleDTO.Response("CUSTOM_COACH", "Custom Coach", "Desc", 1L, List.of()));

        RoleDTO.Response res = roleService.create(new RoleDTO.CreateRequest(
                "custom_coach", "Custom Coach", "Desc", 0L, Set.of("BRANCH_READ")));
        assertThat(res.code()).isEqualTo("CUSTOM_COACH");
        verify(roleRepository).incrementPermissionVersion(any(), eq("CUSTOM_COACH"));
    }

    private static Permission perm(int id, PermissionDefinition def) {
        return Permission.builder()
                .permissionId(id)
                .code(def.getCode())
                .model(def.getModel())
                .action(def.getAction())
                .description(def.getDescription())
                .build();
    }

    private static void setJwtPermissions(List<String> permissions) {
        Jwt jwt = Jwt.withTokenValue("test-token")
                .header("alg", "HS256")
                .subject(UUID.randomUUID().toString())
                .claim("permissions", permissions)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(300))
                .build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }
}
