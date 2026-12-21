package com.dat.ai_receptionist_web.service.Core;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.repository.Core.PositionRepository;
import com.dat.ai_receptionist_web.domain.Core.Position;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.dat.ai_receptionist_web.context.TenantContext;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Ensures system-owned business positions are restored after data resets. */
@Slf4j
@Component
@Order(4)
public class SystemPositionSynchronizer implements ApplicationRunner {
    static final UUID STUDENT_POSITION_ID = UUID.fromString("00000000-0000-0000-0000-000000090000");
    static final String STUDENT_CODE = "STUDENT";
    private static final String STUDENT_NAME = "Học viên";
    private static final String STUDENT_DESCRIPTION = "Student business position";

    static final UUID SYSTEM_ADMIN_POSITION_ID = UUID.fromString("00000000-0000-0000-0000-000000090001");
    static final String SYSTEM_ADMIN_CODE = "SYSTEM_ADMIN";
    private static final String SYSTEM_ADMIN_NAME = "Quản trị viên Hệ thống";
    private static final String SYSTEM_ADMIN_DESCRIPTION = "System administrator business position";

    static final UUID SUPER_ADMIN_POSITION_ID = UUID.fromString("00000000-0000-0000-0000-000000090002");
    static final String SUPER_ADMIN_CODE = "SUPER_ADMIN";
    private static final String SUPER_ADMIN_NAME = "Siêu quản trị viên";
    private static final String SUPER_ADMIN_DESCRIPTION = "Super administrator business position";

    private record SystemPositionSpec(UUID id, String code, String name, String description) {}

    private static final List<SystemPositionSpec> SYSTEM_POSITIONS = List.of(
            new SystemPositionSpec(STUDENT_POSITION_ID, STUDENT_CODE, STUDENT_NAME, STUDENT_DESCRIPTION),
            new SystemPositionSpec(SYSTEM_ADMIN_POSITION_ID, SYSTEM_ADMIN_CODE, SYSTEM_ADMIN_NAME, SYSTEM_ADMIN_DESCRIPTION),
            new SystemPositionSpec(SUPER_ADMIN_POSITION_ID, SUPER_ADMIN_CODE, SUPER_ADMIN_NAME, SUPER_ADMIN_DESCRIPTION)
    );

    private final PositionRepository positionRepository;
    private final TransactionTemplate transactionTemplate;
    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    public SystemPositionSynchronizer(PositionRepository positionRepository) {
        this(positionRepository, null);
    }

    @Autowired
    public SystemPositionSynchronizer(PositionRepository positionRepository, TransactionTemplate transactionTemplate) {
        this.positionRepository = positionRepository;
        this.transactionTemplate = transactionTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        int createdCount = Objects.requireNonNullElse(
                TenantContext.runWithTenant(
                        TenantContext.DEFAULT_TENANT_ID,
                        () -> transactionTemplate != null
                                ? transactionTemplate.execute(status -> syncSystemPositions())
                                : syncSystemPositions()),
                0);
        log.info("System position sync completed: total={}, created={}", SYSTEM_POSITIONS.size(), createdCount);
    }

    int syncSystemPositions() {
        UUID tenantId = com.dat.ai_receptionist_web.context.TenantContext.requireTenantId();
        List<Position> positions = positionRepository.findByUpperCodes(
                SYSTEM_POSITIONS.stream().map(SystemPositionSpec::code).toList());
        int createdCount = 0;
        boolean upserted = false;
        for (SystemPositionSpec spec : SYSTEM_POSITIONS) {
            if (positions.stream().noneMatch(p -> spec.code().equalsIgnoreCase(p.getCode()))) {
                createdCount++;
            }
            if (positions.stream().anyMatch(p -> spec.code().equals(p.getCode())
                    && spec.name().equals(p.getName()) && Objects.equals(spec.description(), p.getDescription())
                    && p.isActive())) {
                continue;
            }
            // Fixed legacy ids are only meaningful for the default tenant; other tenants get fresh ids
            // (position_id is globally unique and RLS hides other tenants' rows from the SQL guard).
            UUID positionId = TenantContext.DEFAULT_TENANT_ID.equals(tenantId) ? spec.id() : UUID.randomUUID();
            positionRepository.upsertSystemPosition(
                    positionId,
                    tenantId,
                    spec.code(),
                    spec.name(),
                    spec.description());
            upserted = true;
        }
        if (upserted && cacheInvalidator != null) {
            cacheInvalidator.bumpEpochAfterCommit(tenantId, CacheDomain.POSITION);
        }
        return createdCount;
    }
}
