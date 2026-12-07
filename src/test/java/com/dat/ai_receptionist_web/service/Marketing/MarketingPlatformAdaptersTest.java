package com.dat.ai_receptionist_web.service.Marketing;
import com.dat.ai_receptionist_web.service.SocialPlatform.*;
import com.dat.ai_receptionist_web.service.SocialPlatform.facebook.*;
import com.dat.ai_receptionist_web.service.SocialPlatform.instagram.*;
import com.dat.ai_receptionist_web.service.SocialPlatform.tiktok.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.assertj.core.api.Assertions.*;
class MarketingPlatformAdaptersTest {
 private final ObjectMapper mapper=new ObjectMapper();
 @Test void facebookResolvesPostsAndVideosDifferentlyAndRejectsWrongOwner() throws Exception {
  var graph=mock(MetaGraph.class);var provider=new FacebookPlatformProvider(graph);
  when(graph.get("me?fields=id","token")).thenReturn(mapper.readTree("{\"id\":\"123\"}"));
  when(graph.get("123_456?fields=id,from,created_time,message","token")).thenReturn(mapper.readTree("{\"id\":\"123_456\",\"from\":{\"id\":\"123\"},\"message\":\"Post\",\"created_time\":\"2026-01-01T00:00:00+0000\"}"));
  assertThat(provider.resolve("https://www.facebook.com/page/posts/456","456","123","token").externalPostId()).isEqualTo("123_456");
  when(graph.get("789?fields=id,from,created_time,description","token")).thenReturn(mapper.readTree("{\"id\":\"789\",\"from\":{\"id\":\"999\"}}"));
  assertThatThrownBy(()->provider.resolve("https://www.facebook.com/reel/789","789","123","token")).hasMessage("ACCOUNT_MISMATCH");
 }
 @Test void instagramResolvesShortcodeFromBoundedOwnedMedia() throws Exception {
  var graph=mock(MetaGraph.class);var provider=new InstagramPlatformProvider(graph);
  when(graph.get("123?fields=id,username","token")).thenReturn(mapper.readTree("{\"id\":\"123\"}"));
  when(graph.get("123/media?fields=id,permalink&limit=100","token")).thenReturn(mapper.readTree("{\"data\":[{\"id\":\"456\",\"permalink\":\"https://www.instagram.com/p/abc/\"}]}"));
  when(graph.get(startsWith("456?"),eq("token"))).thenReturn(mapper.readTree("{\"id\":\"456\",\"owner\":{\"id\":\"123\"},\"permalink\":\"https://www.instagram.com/p/abc/\",\"timestamp\":\"2026-01-01T00:00:00Z\"}"));
  assertThat(provider.resolve("https://www.instagram.com/p/abc","abc","123","token").externalPostId()).isEqualTo("456");
 }
 @Test void tiktokChecksTokenAccountBeforeQueryingVideo() throws Exception {
  var http=mock(SocialPlatformHttpClient.class);var provider=new TikTokPlatformProvider(http);
  when(http.request(anyString(),eq("GET"),isNull(),eq("token"),eq(false))).thenReturn(mapper.readTree("{\"data\":{\"user\":{\"open_id\":\"other\"}}}"));
  assertThatThrownBy(()->provider.fetch("123","owner","token")).hasMessage("ACCOUNT_MISMATCH");
  verify(http,never()).request(anyString(),eq("POST"),anyString(),anyString(),anyBoolean());
 }
 @Test void facebookInspectTokenReturnsAllScopesFromMetaGraph() throws Exception {
  var graph=mock(MetaGraph.class);var provider=new FacebookPlatformProvider(graph);
  when(graph.get("me?fields=id,name,picture.type(large)","token")).thenReturn(mapper.readTree("{\"id\":\"144\",\"name\":\"TaekLink\",\"picture\":{\"data\":{\"url\":\"https://img\"}}}"));
  when(graph.optionalTokenScopes("token")).thenReturn(java.util.List.of("read_insights","pages_show_list","pages_read_engagement","pages_manage_metadata","pages_read_user_content","public_profile"));
  var profile=provider.inspectToken(null,"token");
  assertThat(profile.permissions()).containsExactly("read_insights","pages_show_list","pages_read_engagement","pages_manage_metadata","pages_read_user_content","public_profile");
 }
}
