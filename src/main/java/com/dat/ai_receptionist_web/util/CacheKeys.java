package com.dat.ai_receptionist_web.util;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.TenantCacheEpoch;
import com.dat.ai_receptionist_web.context.TenantContext;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

public final class CacheKeys {
    public static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final String ARG_SEPARATOR = "\u001F";

    private CacheKeys() {
    }

    public static LocalDate businessToday() {
        return LocalDate.now(BUSINESS_ZONE);
    }

    public static String tenantPrefix() {
        return "tenant:" + TenantContext.requireTenantId();
    }

    public static String pageable(Pageable pageable) {
        return formatPageable(tenantPrefix(), pageable);
    }

    public static String globalPageable(Pageable pageable) {
        return formatPageable("global", pageable);
    }

    public static String hash(Object... args) {
        MessageDigest digest = sha256();
        if (args != null && args.length > 0) {
            for (int i = 0; i < args.length; i++) {
                if (i > 0) {
                    digest.update(ARG_SEPARATOR.getBytes(StandardCharsets.UTF_8));
                }
                Object arg = args[i];
                String token = arg == null ? "<null>" : String.valueOf(arg);
                digest.update(token.getBytes(StandardCharsets.UTF_8));
            }
        }
        return HexFormat.of().formatHex(digest.digest()).substring(0, 32);
    }

    public static String epochKey(UUID tenantId, CacheDomain domain, long epoch, String op, String argsHash) {
        Objects.requireNonNull(tenantId, "tenantId must not be null");
        Objects.requireNonNull(domain, "domain must not be null");
        String safeOp = (op == null || op.isBlank()) ? "list" : op.trim();
        String safeHash = (argsHash == null || argsHash.isBlank()) ? "none" : argsHash.trim();
        String epochSegment = epoch < 0L ? TenantCacheEpoch.UNAVAILABLE_TOKEN : "e" + epoch;
        return "tenant:%s:%s:%s:%s:%s".formatted(tenantId, domain.key(), epochSegment, safeOp, safeHash);
    }

    public static String detailKey(UUID tenantId, CacheDomain domain, Object id) {
        Objects.requireNonNull(tenantId, "tenantId must not be null");
        Objects.requireNonNull(domain, "domain must not be null");
        return "tenant:%s:%s:id:%s".formatted(tenantId, domain.key(), id);
    }

    private static String formatPageable(String prefix, Pageable pageable) {
        if (pageable == null || pageable.isUnpaged()) {
            return "%s:unpaged".formatted(prefix);
        }

        return "%s:page:%d:size:%d:sort:%s".formatted(
                prefix,
                pageable.getPageNumber(),
                pageable.getPageSize(),
                sort(pageable.getSort())
        );
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }

    private static String sort(Sort sort) {
        if (sort == null || sort.isUnsorted()) {
            return "unsorted";
        }

        return sort.stream()
                .map(order -> "%s,%s,%s,%s".formatted(
                        order.getProperty(),
                        order.getDirection(),
                        order.getNullHandling(),
                        order.isIgnoreCase()
                ))
                .collect(Collectors.joining("|"));
    }
}
