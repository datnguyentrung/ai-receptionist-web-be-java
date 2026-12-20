package com.dat.ai_receptionist_web.service.Security;

import com.dat.ai_receptionist_web.domain.Security.Permission;
import com.dat.ai_receptionist_web.dto.Security.PermissionDTO;
import com.dat.ai_receptionist_web.enums.Security.PermissionClassification;
import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import com.dat.ai_receptionist_web.mapper.Security.PermissionMapper;
import com.dat.ai_receptionist_web.repository.Security.PermissionRepository;
import com.dat.ai_receptionist_web.repository.Security.RolePermissionRepository;
import com.dat.ai_receptionist_web.repository.Security.RoleRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PermissionCatalogAndDependencyTest {

    private final PermissionCatalog catalog = new PermissionCatalog();
    private final PermissionDependencyResolver resolver = new PermissionDependencyResolver(catalog);

    @Test
    void catalogCoversAll169PermissionsAnd47ModelsWithExactClassificationCounts() {
        resolver.validateCatalogIntegrity();

        assertThat(catalog.getAllPermissions()).hasSize(169);
        assertThat(catalog.getAllModels()).hasSize(47);

        long businessCount = catalog.getAllPermissions().stream()
                .filter(p -> p.classification() == PermissionClassification.BUSINESS)
                .count();
        long internalCount = catalog.getAllPermissions().stream()
                .filter(p -> p.classification() == PermissionClassification.INTERNAL)
                .count();
        long platformCount = catalog.getAllPermissions().stream()
                .filter(p -> p.classification() == PermissionClassification.PLATFORM_ONLY)
                .count();

        assertThat(businessCount).isEqualTo(139);
        assertThat(internalCount).isEqualTo(27);
        assertThat(platformCount).isEqualTo(3);

        // NOTIFICATION_READ & NOTIFICATION_UPDATE must remain BUSINESS for NotificationPolicyController
        assertThat(catalog.getPermission("NOTIFICATION_READ").classification())
                .isEqualTo(PermissionClassification.BUSINESS);
        assertThat(catalog.getPermission("NOTIFICATION_UPDATE").classification())
                .isEqualTo(PermissionClassification.BUSINESS);
        assertThat(catalog.getPermission("NOTIFICATION_CREATE").classification())
                .isEqualTo(PermissionClassification.INTERNAL);
    }

    @Test
    void dependencyRulesMatchVerifiedContractsWithoutOverGranting() {
        assertThat(catalog.getPermission("COURSE_CREATE").requires())
                .containsExactlyInAnyOrder("COURSE_READ", "BRANCH_READ");
        assertThat(catalog.getPermission("CLASS_SESSION_CREATE").requires())
                .containsExactlyInAnyOrder("CLASS_SESSION_READ", "COURSE_READ", "BRANCH_READ");
        assertThat(catalog.getPermission("SESSION_ATTENDANCE_CREATE").requires())
                .containsExactlyInAnyOrder("SESSION_ATTENDANCE_READ", "CLASS_SESSION_READ");
        assertThat(catalog.getPermission("ANNOUNCEMENT_SEND_ASSIGNED").requires())
                .containsExactly("ANNOUNCEMENT_READ_ASSIGNED");
        assertThat(catalog.getPermission("ANNOUNCEMENT_SEND_TENANT").requires())
                .containsExactly("ANNOUNCEMENT_READ_ALL");
        assertThat(catalog.getPermission("ANNOUNCEMENT_SEND_URGENT").requires()).isEmpty();
        assertThat(catalog.getPermission("ANNOUNCEMENT_SEND_URGENT").recommended())
                .containsExactly("ANNOUNCEMENT_SEND_ASSIGNED");
        assertThat(catalog.getPermission("KNOWLEDGE_WRITE").requires())
                .containsExactly("KNOWLEDGE_READ");
        assertThat(catalog.getPermission("KNOWLEDGE_REVIEW").requires()).isEmpty();
        assertThat(catalog.getPermission("KNOWLEDGE_PUBLISH").requires()).isEmpty();
        assertThat(catalog.getPermission("LEAVE_REQUEST_CREATE").requires()).isEmpty();
        assertThat(catalog.getPermission("LEAVE_REQUEST_CREATE").recommended())
                .containsExactly("LEAVE_REQUEST_READ");
        assertThat(catalog.getPermission("ROLE_UPDATE").requires())
                .containsExactly("ROLE_READ");
        assertThat(catalog.getPermission("SPARRING_OPERATE").requires()).isEmpty();

        // Transitive expansion: SESSION_ATTENDANCE_CREATE -> SESSION_ATTENDANCE_READ, CLASS_SESSION_READ
        assertThat(resolver.expandRequiredPermissions(List.of("SESSION_ATTENDANCE_CREATE")))
                .containsExactly("CLASS_SESSION_READ", "SESSION_ATTENDANCE_CREATE", "SESSION_ATTENDANCE_READ");

        // Validation detects missing required parent without auto-adding
        var invalid = resolver.validatePermissionSet(Set.of("COURSE_CREATE", "COURSE_READ"));
        assertThat(invalid.valid()).isFalse();
        assertThat(invalid.missingAll()).containsExactly("BRANCH_READ");

        // Dependent lookup finds active dependents
        assertThat(resolver.findDependentPermissions("BRANCH_READ", Set.of("BRANCH_READ", "COURSE_CREATE", "ROLE_READ")))
                .containsExactly("COURSE_CREATE");
    }

    @Test
    void catalogEndpointHidesInternalAndFiltersPlatformOnlyForNonOwner() {
        PermissionRepository repo = mock(PermissionRepository.class);
        List<Permission> allEntities = new ArrayList<>();
        int id = 1;
        for (PermissionDefinition def : PermissionDefinition.values()) {
            allEntities.add(Permission.builder()
                    .permissionId(id++)
                    .code(def.getCode())
                    .model(def.getModel())
                    .action(def.getAction())
                    .description(def.getDescription())
                    .build());
        }
        when(repo.findAll(any(Sort.class))).thenReturn(allEntities);

        PlatformOwnerService ownerService = mock(PlatformOwnerService.class);
        PermissionAssignmentPolicy policy = new PermissionAssignmentPolicy(catalog, ownerService);
        PermissionMapper mapper = new PermissionMapper() {
            @Override
            public void updateEntity(PermissionDTO.UpdateRequest request, Permission entity) {
            }
        };
        PermissionService service = new PermissionService(repo, mapper, catalog, policy, ownerService);

        when(ownerService.isCurrentUserPlatformOwner()).thenReturn(false);
        List<PermissionDTO.Response> stdCatalog = service.catalog("COACH");
        assertThat(stdCatalog).hasSize(139);
        assertThat(stdCatalog).noneMatch(p -> p.classification() != PermissionClassification.BUSINESS);
        assertThat(stdCatalog).allSatisfy(p -> {
            assertThat(p.label()).isNotBlank();
            assertThat(p.category()).isNotBlank();
            assertThat(p.modelLabel()).isNotBlank();
        });

        when(ownerService.isCurrentUserPlatformOwner()).thenReturn(true);
        List<PermissionDTO.Response> ownerCatalog = service.catalog("SYSTEM_ADMIN");
        assertThat(ownerCatalog).hasSize(142); // 139 BUSINESS + 3 PLATFORM_ONLY
    }

    @Test
    void permissionSynchronizerEvictsPermissionListCacheOnStartup() {
        PermissionRepository permissionRepo = mock(PermissionRepository.class);
        when(permissionRepo.findAll()).thenReturn(List.of());
        PermissionSynchronizer sync = new PermissionSynchronizer(
                permissionRepo, mock(RolePermissionRepository.class), mock(RoleRepository.class));
        CacheManager cacheManager = new ConcurrentMapCacheManager("permissionList");
        Cache cache = Objects.requireNonNull(cacheManager.getCache("permissionList"));
        cache.put("stale-key", "stale-val");
        ReflectionTestUtils.setField(sync, "cacheManager", cacheManager);

        sync.run(new DefaultApplicationArguments());

        assertThat(cache.get("stale-key")).isNull();
    }
}
