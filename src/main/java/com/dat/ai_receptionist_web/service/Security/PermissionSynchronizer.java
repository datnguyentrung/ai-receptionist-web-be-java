package com.dat.ai_receptionist_web.service.Security;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Security.Permission;
import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import com.dat.ai_receptionist_web.repository.Core.TenantRepository;
import com.dat.ai_receptionist_web.repository.Security.PermissionRepository;
import com.dat.ai_receptionist_web.repository.Security.RolePermissionRepository;
import com.dat.ai_receptionist_web.repository.Security.RoleRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Component
@Order(1)
public class PermissionSynchronizer implements ApplicationRunner {

    private final PermissionRepository permissionRepository;
    private final RolePermissionRepository rolePermissionRepository;
    private final RoleRepository roleRepository;
    private final TenantRepository tenantRepository;
    private final TransactionTemplate transactionTemplate;
    @Autowired(required = false)
    private CacheManager cacheManager;

    public PermissionSynchronizer(
            PermissionRepository permissionRepository,
            RolePermissionRepository rolePermissionRepository,
            RoleRepository roleRepository) {
        this(permissionRepository, rolePermissionRepository, roleRepository, null, null);
    }

    @Autowired
    public PermissionSynchronizer(
            PermissionRepository permissionRepository,
            RolePermissionRepository rolePermissionRepository,
            RoleRepository roleRepository,
            TenantRepository tenantRepository,
            TransactionTemplate transactionTemplate) {
        this.permissionRepository = permissionRepository;
        this.rolePermissionRepository = rolePermissionRepository;
        this.roleRepository = roleRepository;
        this.tenantRepository = tenantRepository;
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * Tác dụng: Chạy tác vụ khởi động hoặc đồng bộ dữ liệu theo ngữ cảnh của lớp.
     * Input: Nhận ApplicationArguments args từ caller hoặc request.
     * Output: Không trả về dữ liệu; cập nhật trạng thái hoặc ném lỗi khi xử lý thất bại.
     */
    @Override
    public void run(ApplicationArguments args) {
        if (transactionTemplate != null) {
            Set<String> obsoleteCodes = transactionTemplate.execute(status -> syncDefinitions());
            if (obsoleteCodes != null && !obsoleteCodes.isEmpty()) {
                deleteObsoletePermissions(obsoleteCodes);
            }
            evictPermissionListCache();
            return;
        }
        Set<String> obsoleteCodes = syncDefinitions();
        if (!obsoleteCodes.isEmpty()) {
            deleteObsoletePermissions(obsoleteCodes);
        }
        evictPermissionListCache();
    }

    private void evictPermissionListCache() {
        if (cacheManager == null) {
            return;
        }
        Cache cache = cacheManager.getCache("permissionList");
        if (cache != null) {
            cache.clear();
        }
    }

    private Set<String> syncDefinitions() {

        Map<String, Permission> dbPermissions =
                permissionRepository.findAll().stream()
                        .collect(Collectors.toMap(
                                Permission::getCode,
                                Function.identity()
                        ));

        Map<String, PermissionDefinition> definitions =
                Arrays.stream(PermissionDefinition.values())
                        .collect(Collectors.toMap(
                                PermissionDefinition::getCode,
                                Function.identity()
                        ));

        List<Permission> toSave = new ArrayList<>();

        int inserted = 0;
        int updated = 0;

        // INSERT + UPDATE
        for (PermissionDefinition definition : PermissionDefinition.values()) {

            Permission existing = dbPermissions.get(definition.getCode());

            if (existing == null) {
                toSave.add(
                        Permission.builder()
                                .code(definition.getCode())
                                .model(definition.getModel())
                                .action(definition.getAction())
                                .description(definition.getDescription())
                                .build()
                );

                inserted++;
                continue;
            }

            boolean changed =
                    !Objects.equals(existing.getModel(), definition.getModel())
                            || !Objects.equals(existing.getAction(), definition.getAction())
                            || !Objects.equals(existing.getDescription(), definition.getDescription());

            if (changed) {
                existing.setModel(definition.getModel());
                existing.setAction(definition.getAction());
                existing.setDescription(definition.getDescription());

                toSave.add(existing);
                updated++;
            }
        }

        if (!toSave.isEmpty()) {
            permissionRepository.saveAll(toSave);
        }

        // DELETE permission không còn trong enum
        Set<String> obsoleteCodes = dbPermissions.keySet().stream()
                .filter(code -> !definitions.containsKey(code))
                .collect(Collectors.toSet());

        if (obsoleteCodes.isEmpty()) {
            log.info(
                    "Permission sync completed: total={}, inserted={}, updated={}, deleted=0",
                    definitions.size(),
                    inserted,
                    updated
            );
        } else {
            log.info(
                    "Permission upsert completed: total={}, inserted={}, updated={}, obsolete={}",
                    definitions.size(),
                    inserted,
                    updated,
                    obsoleteCodes.size()
            );
        }
        return obsoleteCodes;
    }

    private void deleteObsoletePermissions(Set<String> obsoleteCodes) {
        if (tenantRepository != null && transactionTemplate != null) {
            for (var tenant : tenantRepository.findAll()) {
                TenantContext.runWithTenant(tenant.getTenantId(), () ->
                        transactionTemplate.executeWithoutResult(status -> {
                            rolePermissionRepository.incrementAffectedRoleVersionsByPermissionCodeIn(obsoleteCodes);
                            rolePermissionRepository.deleteByPermissionCodeIn(obsoleteCodes);
                        }));
            }
            int deleted = Objects.requireNonNullElse(
                    transactionTemplate.execute(status -> permissionRepository.deleteByCodes(obsoleteCodes)),
                    0);
            log.info("Permission obsolete cleanup completed: deleted={}", deleted);
            return;
        }
        rolePermissionRepository.incrementAffectedRoleVersionsByPermissionCodeIn(obsoleteCodes);
        rolePermissionRepository.deleteByPermissionCodeIn(obsoleteCodes);
        int deleted = permissionRepository.deleteByCodes(obsoleteCodes);
        log.info("Permission obsolete cleanup completed: deleted={}", deleted);
    }
}


