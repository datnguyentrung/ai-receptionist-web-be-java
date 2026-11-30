package com.dat.ai_receptionist_web.controller.Security;
import com.dat.ai_receptionist_web.service.Security.*;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class ActivityFeatureFlagControllerTest {
 @Test void snapshotSupportsWeakAndListedEtagsWithoutChangingLegacyResponse() {
  var flags=mock(ActivityFeatureFlagService.class);
  var snapshot=new ActivityFeatureSnapshot("GLOBAL","42","now",Map.of("sparring",false),System.currentTimeMillis());
  when(flags.snapshot()).thenReturn(snapshot); when(flags.listAll()).thenReturn(snapshot.features());
  var controller=new ActivityFeatureFlagController(flags,mock(PlatformOwnerService.class),mock(ActivityFeatureStream.class));
  assertThat(controller.list()).isEqualTo(snapshot.features());
  assertThat(controller.snapshot("W/\"activity-features-42\", \"other\"").getStatusCode().value()).isEqualTo(304);
  assertThat(controller.snapshot(null).getBody()).isEqualTo(snapshot);
 }
 @Test void updateStillRequiresPlatformOwner() {
  var owner=mock(PlatformOwnerService.class); doThrow(new IllegalStateException("denied")).when(owner).requirePlatformOwner();
  var flags=mock(ActivityFeatureFlagService.class);
  var controller=new ActivityFeatureFlagController(flags,owner,mock(ActivityFeatureStream.class));
  assertThatThrownBy(()->controller.update("sparring",new ActivityFeatureFlagController.UpdateFlag(false))).isInstanceOf(IllegalStateException.class);
  verifyNoInteractions(flags);
 }
}
