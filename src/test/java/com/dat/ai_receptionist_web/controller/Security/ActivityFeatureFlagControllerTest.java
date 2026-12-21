package com.dat.ai_receptionist_web.controller.Security;
import com.dat.ai_receptionist_web.error.ApiErrorResponseFactory;
import com.dat.ai_receptionist_web.service.Security.*;
import org.junit.jupiter.api.Test;
import java.util.Arrays;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class ActivityFeatureFlagControllerTest {
 @Test void snapshotSupportsWeakAndListedEtagsWithoutChangingLegacyResponse() {
  var flags=mock(ActivityFeatureFlagService.class);
  var snapshot=new ActivityFeatureSnapshot("GLOBAL","42","now",Map.of("sparring",false),System.currentTimeMillis());
  when(flags.snapshot()).thenReturn(snapshot); when(flags.listAll()).thenReturn(snapshot.features());
  var controller=new ActivityFeatureFlagController(flags,mock(PlatformOwnerService.class));
  assertThat(controller.list()).isEqualTo(snapshot.features());
  var notModified = controller.snapshot("W/\"activity-features-42\", \"other\"");
  assertThat(notModified.getStatusCode().value()).isEqualTo(304);
  assertThat(notModified.getHeaders().getFirst(ApiErrorResponseFactory.FEATURE_FLAGS_VERSION_HEADER)).isEqualTo("42");
  var ok = controller.snapshot(null);
  assertThat(ok.getBody()).isEqualTo(snapshot);
  assertThat(ok.getHeaders().getFirst(ApiErrorResponseFactory.FEATURE_FLAGS_VERSION_HEADER)).isEqualTo("42");
 }
 @Test void updateStillRequiresPlatformOwnerAndReturnsVersionHeader() {
  var owner=mock(PlatformOwnerService.class); doThrow(new IllegalStateException("denied")).when(owner).requirePlatformOwner();
  var flags=mock(ActivityFeatureFlagService.class);
  var controller=new ActivityFeatureFlagController(flags,owner);
  assertThatThrownBy(()->controller.update("sparring",new ActivityFeatureFlagController.UpdateFlag(false))).isInstanceOf(IllegalStateException.class);
  verifyNoInteractions(flags);

  reset(owner);
  var updated=new ActivityFeatureSnapshot("GLOBAL","43","now",Map.of("sparring",false),System.currentTimeMillis());
  when(flags.upsert("sparring", false)).thenReturn(updated);
  var response = controller.update("sparring", new ActivityFeatureFlagController.UpdateFlag(false));
  assertThat(response.getStatusCode().value()).isEqualTo(200);
  assertThat(response.getHeaders().getFirst(ApiErrorResponseFactory.FEATURE_FLAGS_VERSION_HEADER)).isEqualTo("43");
  assertThat(response.getBody()).isEqualTo(updated);
 }
 @Test void sseEndpointAndStreamAreRemoved() {
  assertThat(Arrays.stream(ActivityFeatureFlagController.class.getDeclaredMethods())
   .map(java.lang.reflect.Method::getName)).doesNotContain("events");
  assertThatThrownBy(() -> Class.forName("com.dat.ai_receptionist_web.service.Security.ActivityFeatureStream"))
   .isInstanceOf(ClassNotFoundException.class);
 }
}
