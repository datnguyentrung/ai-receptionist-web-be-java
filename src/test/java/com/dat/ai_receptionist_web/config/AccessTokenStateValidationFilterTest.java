package com.dat.ai_receptionist_web.config;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.error.ApiErrorResponseFactory;
import com.dat.ai_receptionist_web.error.code.SecurityErrorCode;
import com.dat.ai_receptionist_web.service.Security.AuthorizationService;
import com.dat.ai_receptionist_web.service.Security.access.VerifiedAccessState;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AccessTokenStateValidationFilterTest {
    @Mock AuthorizationService authorizationService;
    @Mock ApiErrorResponseFactory errorResponseFactory;
    @Mock FilterChain filterChain;
    @InjectMocks AccessTokenStateValidationFilter filter;

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        TenantContext.clear();
    }

    @Test
    void storesVerifiedAccessStateAndContinuesWhenValid() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        Jwt jwt = jwt(userId, tenantId);
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));

        VerifiedAccessState state = new VerifiedAccessState(
                userId, sessionId, tenantId, UUID.randomUUID(), UUID.randomUUID(), "STAFF"
        );
        when(authorizationService.validateAccessToken(jwt)).thenReturn(state);

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/courses");
        MockHttpServletResponse response = new MockHttpServletResponse();

        doAnswer(invocation -> {
            assertThat(request.getAttribute(VerifiedAccessState.REQUEST_ATTRIBUTE)).isSameAs(state);
            return null;
        }).when(filterChain).doFilter(request, response);

        filter.doFilter(request, response, filterChain);

        assertThat(request.getAttribute(VerifiedAccessState.REQUEST_ATTRIBUTE)).isNull();
        verify(filterChain, times(1)).doFilter(request, response);
        verifyNoInteractions(errorResponseFactory);
    }

    @Test
    void returnsTokenStaleOnStaleAccessTokenException() throws Exception {
        Jwt jwt = jwt(UUID.randomUUID(), UUID.randomUUID());
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
        when(authorizationService.validateAccessToken(jwt))
                .thenThrow(new AuthorizationService.StaleAccessTokenException("revoked"));

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/courses");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(errorResponseFactory).write(response, SecurityErrorCode.TOKEN_STALE, request);
        verifyNoInteractions(filterChain);
    }

    @Test
    void returnsAuthStateUnavailableOnDataAccessException() throws Exception {
        Jwt jwt = jwt(UUID.randomUUID(), UUID.randomUUID());
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
        when(authorizationService.validateAccessToken(jwt))
                .thenThrow(new QueryTimeoutException("DB timeout"));

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/courses");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(errorResponseFactory).write(response, SecurityErrorCode.AUTH_STATE_UNAVAILABLE, request);
        verifyNoInteractions(filterChain);
    }

    private Jwt jwt(UUID userId, UUID tenantId) {
        Instant now = Instant.now();
        return Jwt.withTokenValue("token")
                .header("alg", "none")
                .subject(userId.toString())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(60))
                .claim("tenantId", tenantId.toString())
                .build();
    }
}
