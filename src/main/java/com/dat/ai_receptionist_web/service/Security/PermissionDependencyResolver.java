package com.dat.ai_receptionist_web.service.Security;

import com.dat.ai_receptionist_web.enums.Security.PermissionClassification;
import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * Bộ giải quyết và kiểm tra tính toàn vẹn phụ thuộc giữa các quyền dựa trên {@link PermissionCatalog}.
 */
@Service
@RequiredArgsConstructor
public class PermissionDependencyResolver {
    private final PermissionCatalog catalog;

    @PostConstruct
    public void validateCatalogIntegrity() {
        Map<String, PermissionCatalog.PermissionMeta> byCode = catalog.getPermissionsByCode();

        // 1. Mọi PermissionDefinition phải có mặt trong catalog
        for (PermissionDefinition def : PermissionDefinition.values()) {
            if (!byCode.containsKey(def.getCode())) {
                throw new IllegalStateException("PermissionCatalog missing definition: " + def.getCode());
            }
        }

        // 2. Mọi mã requires / recommended phải tồn tại và BUSINESS không được phụ thuộc INTERNAL/PLATFORM_ONLY
        for (PermissionCatalog.PermissionMeta meta : byCode.values()) {
            for (String req : meta.requires()) {
                PermissionCatalog.PermissionMeta reqMeta = byCode.get(req);
                if (reqMeta == null) {
                    throw new IllegalStateException("Unknown required permission '" + req + "' for " + meta.code());
                }
                if (req.equals(meta.code())) {
                    throw new IllegalStateException("Self-dependency detected on " + meta.code());
                }
                if (meta.classification() == PermissionClassification.BUSINESS
                        && reqMeta.classification() != PermissionClassification.BUSINESS) {
                    throw new IllegalStateException(
                            "BUSINESS permission " + meta.code() + " cannot require non-BUSINESS " + req);
                }
            }
            for (String rec : meta.recommended()) {
                if (!byCode.containsKey(rec)) {
                    throw new IllegalStateException("Unknown recommended permission '" + rec + "' for " + meta.code());
                }
            }
        }

        // 3. Kiểm tra không có chu trình (cycle) trong đồ thị requires
        Map<String, Integer> state = new HashMap<>(); // 0=unvisited, 1=visiting, 2=visited
        for (String code : byCode.keySet()) {
            if (state.getOrDefault(code, 0) == 0) {
                detectCycle(code, byCode, state);
            }
        }
    }

    private void detectCycle(
            String code,
            Map<String, PermissionCatalog.PermissionMeta> byCode,
            Map<String, Integer> state
    ) {
        state.put(code, 1);
        for (String req : byCode.get(code).requires()) {
            int s = state.getOrDefault(req, 0);
            if (s == 1) {
                throw new IllegalStateException("Dependency cycle detected involving " + code + " -> " + req);
            }
            if (s == 0) {
                detectCycle(req, byCode, state);
            }
        }
        state.put(code, 2);
    }

    /**
     * Mở rộng tập quyền đầu vào kèm toàn bộ quyền cha bắt buộc (transitive closure).
     */
    public SortedSet<String> expandRequiredPermissions(Collection<String> selectedCodes) {
        SortedSet<String> expanded = new TreeSet<>();
        if (selectedCodes == null || selectedCodes.isEmpty()) {
            return expanded;
        }
        Deque<String> queue = new ArrayDeque<>();
        for (String raw : selectedCodes) {
            String code = normalize(raw);
            if (code != null && expanded.add(code)) {
                queue.add(code);
            }
        }
        while (!queue.isEmpty()) {
            String current = queue.poll();
            catalog.findPermission(current).ifPresent(meta -> {
                for (String req : meta.requires()) {
                    if (expanded.add(req)) {
                        queue.add(req);
                    }
                }
            });
        }
        return expanded;
    }

    /**
     * Tìm các quyền đang có trong {@code currentCodes} phụ thuộc (trực tiếp hoặc bắc cầu) vào {@code targetCode}.
     */
    public SortedSet<String> findDependentPermissions(String targetCode, Collection<String> currentCodes) {
        String target = normalize(targetCode);
        if (target == null || currentCodes == null || currentCodes.isEmpty()) {
            return Collections.emptySortedSet();
        }
        Set<String> currentSet = new LinkedHashSet<>();
        for (String raw : currentCodes) {
            String norm = normalize(raw);
            if (norm != null) {
                currentSet.add(norm);
            }
        }
        SortedSet<String> dependents = new TreeSet<>();
        for (String candidate : currentSet) {
            if (candidate.equals(target)) {
                continue;
            }
            SortedSet<String> reqs = expandRequiredPermissions(List.of(candidate));
            if (reqs.contains(target)) {
                dependents.add(candidate);
            }
        }
        return dependents;
    }

    /**
     * Kiểm tra tính hợp lệ của tập quyền: mọi quyền được chọn đều phải có đủ quyền cha bắt buộc trong chính tập đó.
     */
    public ValidationResult validatePermissionSet(Collection<String> codes) {
        Set<String> present = new LinkedHashSet<>();
        if (codes != null) {
            for (String raw : codes) {
                String norm = normalize(raw);
                if (norm != null) {
                    present.add(norm);
                }
            }
        }
        Map<String, Set<String>> missingByPermission = new LinkedHashMap<>();
        SortedSet<String> missingAll = new TreeSet<>();
        for (String code : present) {
            catalog.findPermission(code).ifPresent(meta -> {
                Set<String> missingForCode = new TreeSet<>();
                for (String req : meta.requires()) {
                    if (!present.contains(req)) {
                        missingForCode.add(req);
                        missingAll.add(req);
                    }
                }
                if (!missingForCode.isEmpty()) {
                    missingByPermission.put(code, Collections.unmodifiableSet(missingForCode));
                }
            });
        }
        return new ValidationResult(missingAll.isEmpty(), Collections.unmodifiableMap(missingByPermission),
                Collections.unmodifiableSortedSet(missingAll));
    }

    private static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return raw.trim().toUpperCase(Locale.ROOT);
    }

    public record ValidationResult(
            boolean valid,
            Map<String, Set<String>> missingByPermission,
            SortedSet<String> missingAll
    ) {
        public String formatDetail() {
            if (valid) {
                return "";
            }
            List<String> parts = new ArrayList<>();
            missingByPermission.forEach((perm, missing) ->
                    parts.add(perm + " requires " + String.join(", ", missing)));
            return "Missing required permission dependencies: " + String.join("; ", parts);
        }
    }
}
