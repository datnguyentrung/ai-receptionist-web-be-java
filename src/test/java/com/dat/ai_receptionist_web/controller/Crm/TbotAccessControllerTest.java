package com.dat.ai_receptionist_web.controller.Crm;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.service.Security.ActivityFeatureAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import java.util.List;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class TbotAccessControllerTest {
    @AfterEach void clear() { TenantContext.clear(); SecurityContextHolder.clearContext(); }

    @Test void returnsValidatedPrincipalAndFeatureAvailability() {
        var tenant = UUID.randomUUID();
        var features = mock(ActivityFeatureAccess.class);
        when(features.isEnabled("marketing-enrollment")).thenReturn(true);
        TenantContext.setTenantId(tenant);
        var jwt = Jwt.withTokenValue("test").header("alg", "HS512").subject("verified-user")
                .claim("tenantId", tenant.toString()).claim("roles", List.of("STAFF"))
                .claim("permissions", List.of("LEAD_CREATE")).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
        var response = new TbotAccessController(features).current();
        assertThat(response.userId()).isEqualTo("verified-user");
        assertThat(response.permissions()).containsExactly("LEAD_CREATE");
        assertThat(response.enabledFeatures()).containsExactly("marketing-enrollment");
    }

    @Test void rejectsMissingJwtAndMismatchedTenant() {
        var controller = new TbotAccessController(mock(ActivityFeatureAccess.class));
        assertThatThrownBy(controller::current).isInstanceOf(AccessDeniedException.class);
        TenantContext.setTenantId(UUID.randomUUID());
        var jwt = Jwt.withTokenValue("test").header("alg", "HS512").subject("user")
                .claim("tenantId", UUID.randomUUID().toString()).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
        assertThatThrownBy(controller::current).isInstanceOf(AccessDeniedException.class);
    }
}
