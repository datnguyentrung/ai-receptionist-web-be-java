package com.dat.ai_receptionist_web.config;

import com.dat.ai_receptionist_web.error.ApiErrorResponseFactory;
import com.dat.ai_receptionist_web.service.Security.ActivityFeatureAccess;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
@RequiredArgsConstructor
public class ActivityFeatureFilter extends OncePerRequestFilter {
    private record Route(String prefix, String feature) {}
    private static final List<Route> ROUTES = List.of(
            new Route("/api/v1/sparring", "sparring"),
            new Route("/ws/sparring", "sparring"),
            new Route("/ws/sparring-practice", "sparring"),
            new Route("/api/v1/courses", "course-list"),
            new Route("/api/v1/course-schedules", "course-list"),
            new Route("/api/v1/course-prices", "course-list"),
            new Route("/api/v1/training-plans", "training-plan-list"),
            new Route("/api/v1/training-plan-addons", "training-plan-list"),
            new Route("/api/v1/training-plan-requirements", "training-plan-list"),
            new Route("/api/v1/training-plan-access-rules", "training-plan-list"),
            new Route("/api/v1/roles", "role-permission-admin"),
            new Route("/api/v1/permissions", "role-permission-admin"),
            new Route("/api/v1/role-permissions", "role-permission-admin"),
            new Route("/api/v1/user-roles", "role-permission-admin"),
            new Route("/api/v1/positions", "position-admin"),
            new Route("/api/v1/users", "user-admin"),
            new Route("/api/v1/devices", "device-management"),
            new Route("/api/v1/device-events", "device-management"),
            new Route("/api/v1/branches", "branch-list"),
            new Route("/api/v1/marketing/dashboard", "marketing-overview"),
            new Route("/api/v1/marketing/contents", "marketing-content"),
            new Route("/api/v1/marketing/social-accounts", "marketing-content"),
            new Route("/api/v1/marketing/teams", "marketing-team"),
            new Route("/api/v1/marketing/members", "marketing-team"),
            new Route("/api/v1/marketing/performance", "marketing-team"),
            new Route("/api/v1/marketing/targets", "marketing-settings"),
            new Route("/api/v1/marketing/alert-rules", "marketing-settings"),
            new Route("/api/v1/marketing/referrals", "marketing-enrollment"),
            new Route("/api/v1/leads", "marketing-enrollment"),
            new Route("/api/v1/trial-registrations", "marketing-enrollment")
    );

    private final ActivityFeatureAccess access;
    private final ApiErrorResponseFactory errors;

    static String featureFor(String path, String method) {
        // Self-service profile/password is independent of user administration.
        if (path.equals("/api/v1/users/me") || path.startsWith("/api/v1/users/me/")) return null;
        if (("GET".equals(method) || "HEAD".equals(method))
                && (path.equals("/api/v1/session-attendances")
                    || path.startsWith("/api/v1/session-attendances/")
                    || path.equals("/api/v1/coach-timesheets")
                    || path.startsWith("/api/v1/coach-timesheets/"))) return "attendance-history";
        return ROUTES.stream().filter(route -> path.equals(route.prefix()) || path.startsWith(route.prefix() + "/"))
                .map(Route::feature).findFirst().orElse(null);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            chain.doFilter(request, response);
            return;
        }
        String path = request.getRequestURI().substring(request.getContextPath().length());
        String feature = featureFor(path, request.getMethod());
        boolean enabled = true;
        if (feature != null) {
            try { enabled = access.isEnabled(feature); }
            catch (org.springframework.web.server.ResponseStatusException unavailable) {
                setFeatureVersionHeader(response);
                var error = errors.legacy("FEATURE_STATE_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE,
                        "Feature state unavailable", "Feature state cannot be verified. Please retry.");
                errors.write(response, errors.problem(error, error.defaultDetail(), request));
                return;
            }
        }
        setFeatureVersionHeader(response);
        if (!enabled) {
            var error = errors.legacy("FEATURE_DISABLED", HttpStatus.FORBIDDEN,
                    "Feature unavailable", "This feature is currently unavailable");
            var problem = errors.problem(error, error.defaultDetail(), request);
            problem.setProperty("featureId", feature);
            errors.write(response, problem);
            return;
        }
        chain.doFilter(request, response);
    }

    private void setFeatureVersionHeader(HttpServletResponse response) {
        String version = access.currentVersion();
        if (version != null && !version.isBlank()) {
            response.setHeader(ApiErrorResponseFactory.FEATURE_FLAGS_VERSION_HEADER, version);
        }
    }
}
