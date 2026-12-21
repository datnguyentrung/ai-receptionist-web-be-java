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
import com.dat.ai_receptionist_web.error.ApiErrorResponseFactory;
import com.dat.ai_receptionist_web.service.Security.ActivityFeatureSnapshot;
import org.springframework.http.ResponseEntity;

@RestController
@RequestMapping("/api/v1/activity-features")
@RequiredArgsConstructor
public class ActivityFeatureFlagController {
    private final ActivityFeatureFlagService activityFeatureFlagService;
    private final PlatformOwnerService platformOwnerService;

    @GetMapping
    public Map<String, Boolean> list() {
        return activityFeatureFlagService.listAll();
    }

    @PutMapping("/{featureId}")
    public ResponseEntity<ActivityFeatureSnapshot> update(@PathVariable String featureId, @Valid @RequestBody UpdateFlag request) {
        platformOwnerService.requirePlatformOwner();
        if (!featureId.matches("[a-z0-9-]{1,100}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid feature ID");
        }
        var updated = activityFeatureFlagService.upsert(featureId, request.enabled());
        return ResponseEntity.ok()
                .header(ApiErrorResponseFactory.FEATURE_FLAGS_VERSION_HEADER, updated.version())
                .body(updated);
    }

    @GetMapping("/snapshot")
    public ResponseEntity<ActivityFeatureSnapshot> snapshot(@RequestHeader(value="If-None-Match", required=false) String etag) {
        var value=activityFeatureFlagService.snapshot();
        String tag="\"activity-features-"+value.version()+"\"";
        boolean unchanged=etag!=null && java.util.Arrays.stream(etag.split(","))
                .map(String::trim).anyMatch(candidate -> candidate.equals(tag) || candidate.equals("W/"+tag) || candidate.equals("*"));
        return ResponseEntity.status(unchanged?304:200).eTag("W/"+tag).header("Cache-Control","private, no-cache")
                .header(ApiErrorResponseFactory.FEATURE_FLAGS_VERSION_HEADER, value.version())
                .body(unchanged?null:value);
    }

    public record UpdateFlag(@NotNull Boolean enabled) {}
}
