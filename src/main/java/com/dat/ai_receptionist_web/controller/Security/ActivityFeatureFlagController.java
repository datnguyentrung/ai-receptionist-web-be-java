package com.dat.ai_receptionist_web.controller.Security;

import com.dat.ai_receptionist_web.service.Security.ActivityFeatureFlagService;
import com.dat.ai_receptionist_web.service.Security.PlatformOwnerService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.util.Map;
import com.dat.ai_receptionist_web.service.Security.ActivityFeatureSnapshot;
import com.dat.ai_receptionist_web.service.Security.ActivityFeatureStream;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/v1/activity-features")
@RequiredArgsConstructor
public class ActivityFeatureFlagController {
    private final ActivityFeatureFlagService activityFeatureFlagService;
    private final PlatformOwnerService platformOwnerService;
    private final ActivityFeatureStream stream;

    @GetMapping
    public Map<String, Boolean> list() {
        return activityFeatureFlagService.listAll();
    }

    @PutMapping("/{featureId}")
    public ActivityFeatureSnapshot update(@PathVariable String featureId, @Valid @RequestBody UpdateFlag request) {
        platformOwnerService.requirePlatformOwner();
        if (!featureId.matches("[a-z0-9-]{1,100}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid feature ID");
        }
        return activityFeatureFlagService.upsert(featureId, request.enabled());
    }

    @GetMapping("/snapshot")
    public ResponseEntity<ActivityFeatureSnapshot> snapshot(@RequestHeader(value="If-None-Match", required=false) String etag) {
        var value=activityFeatureFlagService.snapshot();
        String tag="\"activity-features-"+value.version()+"\"";
        boolean unchanged=etag!=null && java.util.Arrays.stream(etag.split(","))
                .map(String::trim).anyMatch(candidate -> candidate.equals(tag) || candidate.equals("W/"+tag) || candidate.equals("*"));
        return ResponseEntity.status(unchanged?304:200).eTag("W/"+tag).header("Cache-Control","private, no-cache")
                .body(unchanged?null:value);
    }

    @GetMapping(value="/events", produces="text/event-stream")
    public ResponseEntity<SseEmitter> events(@AuthenticationPrincipal Jwt jwt) {
        if(jwt==null || jwt.getExpiresAt()==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return ResponseEntity.ok().header("Cache-Control","no-cache, no-transform")
                .header("X-Accel-Buffering","no").body(stream.connect(jwt.getSubject(),jwt.getExpiresAt()));
    }

    public record UpdateFlag(@NotNull Boolean enabled) {}
}
