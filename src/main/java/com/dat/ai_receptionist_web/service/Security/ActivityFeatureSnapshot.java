package com.dat.ai_receptionist_web.service.Security;
import java.util.Map;
@com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
public record ActivityFeatureSnapshot(String scope, String version, String updatedAt,
 Map<String, Boolean> features, long verifiedAt) {
 public long getServerTime() { return System.currentTimeMillis(); }
 public ActivityFeatureSnapshot { features = Map.copyOf(features); }
}
