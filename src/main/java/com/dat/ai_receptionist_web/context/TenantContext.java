package com.dat.ai_receptionist_web.context;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * ThreadLocal giữ tenantId hiện hành cho HTTP request, worker, scheduler hoặc consumer.
 * Fail-closed: requireTenantId() ném IllegalStateException nếu thiếu tenant context.
 */
public final class TenantContext {
    public static final UUID DEFAULT_TENANT_ID = UUID.fromString("00000000-0000-4000-8000-000000000001");

    private static final ThreadLocal<UUID> CURRENT_TENANT = new ThreadLocal<>();
    private static final ThreadLocal<UUID> CURRENT_PREAUTH_USER = new ThreadLocal<>();
    private static final ThreadLocal<String> CURRENT_PREAUTH_TOKEN_HASH = new ThreadLocal<>();
    private static final ThreadLocal<String> CURRENT_PREAUTH_NEXT_TOKEN_HASH = new ThreadLocal<>();

    private TenantContext() {
    }

    public static void setTenantId(UUID tenantId) {
        if (tenantId == null) {
            CURRENT_TENANT.remove();
        } else {
            CURRENT_TENANT.set(tenantId);
        }
    }

    public static Optional<UUID> getTenantId() {
        return Optional.ofNullable(CURRENT_TENANT.get());
    }

    public static UUID getTenantIdOrNull() {
        return CURRENT_TENANT.get();
    }

    public static UUID requireTenantId() {
        UUID tenantId = CURRENT_TENANT.get();
        if (tenantId == null) {
            throw new IllegalStateException("Tenant context is required but missing");
        }
        return tenantId;
    }

    public static void clear() {
        CURRENT_TENANT.remove();
        CURRENT_PREAUTH_USER.remove();
        CURRENT_PREAUTH_TOKEN_HASH.remove();
        CURRENT_PREAUTH_NEXT_TOKEN_HASH.remove();
    }

    public static UUID getPreauthUserIdOrNull() {
        return CURRENT_PREAUTH_USER.get();
    }

    public static String getPreauthTokenHashOrNull() {
        return CURRENT_PREAUTH_TOKEN_HASH.get();
    }

    public static String getPreauthNextTokenHashOrNull() {
        return CURRENT_PREAUTH_NEXT_TOKEN_HASH.get();
    }

    public static <T> T runWithPreauthUser(UUID userId, Supplier<T> action) {
        UUID previous = CURRENT_PREAUTH_USER.get();
        try {
            if (userId == null) {
                CURRENT_PREAUTH_USER.remove();
            } else {
                CURRENT_PREAUTH_USER.set(userId);
            }
            return action.get();
        } finally {
            if (previous == null) {
                CURRENT_PREAUTH_USER.remove();
            } else {
                CURRENT_PREAUTH_USER.set(previous);
            }
        }
    }

    public static void runWithPreauthUser(UUID userId, Runnable action) {
        runWithPreauthUser(userId, () -> {
            action.run();
            return null;
        });
    }

    public static <T> T runWithPreauthTokenHashes(String tokenHash, String nextTokenHash, Supplier<T> action) {
        String prevHash = CURRENT_PREAUTH_TOKEN_HASH.get();
        String prevNext = CURRENT_PREAUTH_NEXT_TOKEN_HASH.get();
        try {
            if (tokenHash == null || tokenHash.isBlank()) {
                CURRENT_PREAUTH_TOKEN_HASH.remove();
            } else {
                CURRENT_PREAUTH_TOKEN_HASH.set(tokenHash);
            }
            if (nextTokenHash == null || nextTokenHash.isBlank()) {
                CURRENT_PREAUTH_NEXT_TOKEN_HASH.remove();
            } else {
                CURRENT_PREAUTH_NEXT_TOKEN_HASH.set(nextTokenHash);
            }
            return action.get();
        } finally {
            if (prevHash == null) {
                CURRENT_PREAUTH_TOKEN_HASH.remove();
            } else {
                CURRENT_PREAUTH_TOKEN_HASH.set(prevHash);
            }
            if (prevNext == null) {
                CURRENT_PREAUTH_NEXT_TOKEN_HASH.remove();
            } else {
                CURRENT_PREAUTH_NEXT_TOKEN_HASH.set(prevNext);
            }
        }
    }

    public static void runWithPreauthTokenHashes(String tokenHash, String nextTokenHash, Runnable action) {
        runWithPreauthTokenHashes(tokenHash, nextTokenHash, () -> {
            action.run();
            return null;
        });
    }

    public static <T> T runWithTenant(UUID tenantId, Supplier<T> action) {
        UUID previous = CURRENT_TENANT.get();
        try {
            setTenantId(tenantId);
            return action.get();
        } finally {
            setTenantId(previous);
        }
    }

    public static void runWithTenant(UUID tenantId, Runnable action) {
        UUID previous = CURRENT_TENANT.get();
        try {
            setTenantId(tenantId);
            action.run();
        } finally {
            setTenantId(previous);
        }
    }
}
