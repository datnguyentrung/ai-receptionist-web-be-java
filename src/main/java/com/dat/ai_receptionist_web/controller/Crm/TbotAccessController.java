package com.dat.ai_receptionist_web.controller.Crm;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.util.SecurityUtil;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import com.dat.ai_receptionist_web.service.Security.ActivityFeatureAccess;

/** Uses the same JWT/session/tenant security filters as TBot Lead writes. */
@RestController
@RequiredArgsConstructor
public class TbotAccessController {
    private final ActivityFeatureAccess features;
    public record Access(UUID tenantId, String userId, List<String> roles, List<String> permissions,
                         List<String> enabledFeatures) {}

    @GetMapping("/api/v1/tbot/access")
    @PreAuthorize("isAuthenticated()")
    public Access current() {
        var jwt = SecurityUtil.getJwt().orElseThrow(() -> new AccessDeniedException("JWT required"));
        var tenant = TenantContext.requireTenantId();
        if (!tenant.toString().equals(jwt.getClaimAsString("tenantId"))) {
            throw new AccessDeniedException("Tenant mismatch");
        }
        var roles = jwt.getClaimAsStringList("roles");
        var permissions = jwt.getClaimAsStringList("permissions");
        return new Access(tenant, jwt.getSubject(), roles == null ? List.of() : roles,
                permissions == null ? List.of() : permissions,
                features.isEnabled("marketing-enrollment") ? List.of("marketing-enrollment") : List.of());
    }
}
