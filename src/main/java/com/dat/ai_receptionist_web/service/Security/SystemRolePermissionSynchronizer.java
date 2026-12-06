package com.dat.ai_receptionist_web.service.Security;

import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import com.dat.ai_receptionist_web.enums.Security.SystemRoleDefinition;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
@Order(3)
public class SystemRolePermissionSynchronizer implements ApplicationRunner {
    public static final Set<String> GUARDIAN_INITIAL_PERMISSIONS = Set.of(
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
            PermissionDefinition.WALLET_TOP_UP_REQUEST_CREATE.getCode(),
            PermissionDefinition.LEAVE_REQUEST_CREATE.getCode()
    );

    private static final Set<String> FINANCE_STAFF_PERMISSIONS = Set.of(
            PermissionDefinition.PERSON_READ.getCode(),
            PermissionDefinition.WALLET_READ.getCode(),
            PermissionDefinition.WALLET_TRANSACTION_READ.getCode(),
            PermissionDefinition.WALLET_TOP_UP_REQUEST_READ.getCode(),
            PermissionDefinition.WALLET_TOP_UP_REVIEW.getCode(),
            PermissionDefinition.WALLET_TOP_UP_DIRECT_CREATE.getCode()
    );

    private final RolePermissionService rolePermissionService;
    private final com.dat.ai_receptionist_web.repository.Core.TenantRepository tenantRepository;

    /**
     * Tác dụng: Chạy tác vụ khởi động hoặc đồng bộ dữ liệu theo ngữ cảnh của lớp.
     * Input: Nhận ApplicationArguments args từ caller hoặc request.
     * Output: Không trả về dữ liệu; cập nhật trạng thái hoặc ném lỗi khi xử lý thất bại.
     */
    @Override
    public void run(ApplicationArguments args) {
        Map<String, Set<String>> desiredByRole = Arrays.stream(SystemRoleDefinition.values())
                .filter(role -> role != SystemRoleDefinition.GUARDIAN)
                .collect(Collectors.toMap(
                        SystemRoleDefinition::getCode,
                        this::getPermissionsForRole,
                        (left, right) -> {
                            throw new IllegalStateException("Duplicate system role");
                        },
                        TreeMap::new
                ));

        RolePermissionService.BulkSyncResult result =
                com.dat.ai_receptionist_web.context.TenantContext.runWithTenant(
                        com.dat.ai_receptionist_web.context.TenantContext.DEFAULT_TENANT_ID,
                        () -> rolePermissionService.replaceAllInternal(desiredByRole));

        Set<String> systemAdminPermissions = getPermissionsForRole(SystemRoleDefinition.SYSTEM_ADMIN);
        for (var tenant : tenantRepository.findAll()) {
            if (com.dat.ai_receptionist_web.context.TenantContext.DEFAULT_TENANT_ID.equals(tenant.getTenantId())) continue;
            var tenantResult = com.dat.ai_receptionist_web.context.TenantContext.runWithTenant(
                    tenant.getTenantId(),
                    () -> rolePermissionService.syncSystemAdminIfPresent(systemAdminPermissions));
            log.info("SYSTEM_ADMIN permission sync tenant={} added={} removed={}",
                    tenant.getTenantId(), tenantResult.addedCount(), tenantResult.removedCount());
        }

        log.info(
                "System role-permission sync completed: roles={}, added={}, removed={}",
                SystemRoleDefinition.values().length,
                result.addedCount(),
                result.removedCount()
        );
    }

    Set<String> getPermissionsForRole(SystemRoleDefinition role) {
        if (role == SystemRoleDefinition.GUARDIAN) {
            return Collections.unmodifiableSet(new TreeSet<>(GUARDIAN_INITIAL_PERMISSIONS));
        }
        if (role == SystemRoleDefinition.FINANCE_STAFF) {
            return Collections.unmodifiableSet(new TreeSet<>(FINANCE_STAFF_PERMISSIONS));
        }

        Set<String> permissionCodes = allPermissionCodes();
        if (role != SystemRoleDefinition.SYSTEM_ADMIN) {
            permissionCodes.removeAll(PermissionDefinition.TENANT_ADMIN_CODES);
        }
        return Collections.unmodifiableSet(permissionCodes);
    }

    /**
     * Tác dụng: Thực hiện logic allPermissionCodes của lớp hiện tại.
     * Input: Không có tham số đầu vào.
     * Output: Trả về Set<String> theo kết quả xử lý.
     */
    private Set<String> allPermissionCodes() {
        return Arrays.stream(PermissionDefinition.values())
                .map(PermissionDefinition::getCode)
                .collect(Collectors.toCollection(TreeSet::new));
    }
}


