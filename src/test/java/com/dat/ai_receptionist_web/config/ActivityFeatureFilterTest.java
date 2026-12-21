package com.dat.ai_receptionist_web.config;

import com.dat.ai_receptionist_web.error.ApiErrorResponseFactory;
import com.dat.ai_receptionist_web.service.Security.ActivityFeatureAccess;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class ActivityFeatureFilterTest {
    private boolean enabled;
    private final ActivityFeatureAccess access = new ActivityFeatureAccess(null) {
        @Override public boolean isEnabled(String featureId) { return enabled; }
        @Override public String currentVersion() { return "42"; }
    };
    private final ActivityFeatureFilter filter = new ActivityFeatureFilter(access, new ApiErrorResponseFactory(new ObjectMapper()));

    @Test void disabledFeatureRejectsDirectApiRequests() throws Exception {
        enabled = false;
        var request = new MockHttpServletRequest("GET", "/api/v1/courses/123");
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getHeader(ApiErrorResponseFactory.FEATURE_FLAGS_VERSION_HEADER)).isEqualTo("42");
        assertThat(response.getContentAsString()).contains("FEATURE_DISABLED");
        assertThat(response.getContentAsString()).contains("\"featureId\":\"course-list\"");
        assertThat(chain.getRequest()).isNull();
    }

    @Test void enabledAndUnrelatedRequestsContinue() throws Exception {
        enabled = true;
        var chain = new MockFilterChain();
        var response = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("POST", "/api/v1/courses"), response, chain);
        assertThat(chain.getRequest()).isNotNull();
        assertThat(response.getHeader(ApiErrorResponseFactory.FEATURE_FLAGS_VERSION_HEADER)).isEqualTo("42");
        assertThat(ActivityFeatureFilter.featureFor("/api/v1/activity-features/course-list", "PUT")).isNull();
        assertThat(ActivityFeatureFilter.featureFor("/api/v1/users/me/change-password", "POST")).isNull();
        assertThat(ActivityFeatureFilter.featureFor("/api/v1/courses-other", "GET")).isNull();
        assertThat(ActivityFeatureFilter.featureFor("/ws/sparring-practice", "GET")).isEqualTo("sparring");
        assertThat(ActivityFeatureFilter.featureFor("/api/v1/session-attendances/with-stats", "GET")).isEqualTo("attendance-history");
        assertThat(ActivityFeatureFilter.featureFor("/api/v1/session-attendances/123", "HEAD")).isEqualTo("attendance-history");
        assertThat(ActivityFeatureFilter.featureFor("/api/v1/coach-timesheets/123", "GET")).isEqualTo("attendance-history");
        assertThat(ActivityFeatureFilter.featureFor("/api/v1/session-attendances", "POST")).isNull();
    }
    @Test void unavailableStateIsFailClosedAndUsesTheStandardErrorBody() throws Exception {
        var unavailable = new ActivityFeatureAccess(null) {
            @Override public boolean isEnabled(String id) {
                throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
            }
        };
        var guarded = new ActivityFeatureFilter(unavailable, new ApiErrorResponseFactory(new ObjectMapper()));
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        guarded.doFilter(new MockHttpServletRequest("GET", "/api/v1/courses"), response, chain);
        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getContentAsString()).contains("FEATURE_STATE_UNAVAILABLE");
        assertThat(chain.getRequest()).isNull();
    }
}
