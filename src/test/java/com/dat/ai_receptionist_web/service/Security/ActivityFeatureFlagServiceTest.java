package com.dat.ai_receptionist_web.service.Security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ActivityFeatureFlagServiceTest {
 private JdbcTemplate jdbc;
 private StringRedisTemplate redis;
 private ValueOperations<String,String> values;
 private PlatformTransactionManager manager;
 private ActivityFeatureFlagService flags;
 @BeforeEach @SuppressWarnings("unchecked") void setup() {
  jdbc=mock(JdbcTemplate.class); redis=mock(StringRedisTemplate.class); values=mock(ValueOperations.class);
  when(redis.getConnectionFactory()).thenReturn(mock(RedisConnectionFactory.class));
  when(redis.opsForValue()).thenReturn(values);
  manager=mock(PlatformTransactionManager.class);
  when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
  flags=new ActivityFeatureFlagService(jdbc,redis,manager,new io.micrometer.core.instrument.simple.SimpleMeterRegistry());
 }
 @Test void cacheHitNeverReadsPostgresAndAbsentFlagRemainsEnabled() throws Exception {
  var snapshot=new ActivityFeatureSnapshot("GLOBAL","9007199254740993","now",Map.of("sparring",false),System.currentTimeMillis());
  when(values.get(ActivityFeatureFlagService.KEY)).thenReturn(new ObjectMapper().writeValueAsString(snapshot));
  assertThat(flags.isEnabled("sparring")).isFalse();
  assertThat(flags.isEnabled("absent")).isTrue();
  verifyNoInteractions(jdbc,manager);
 }
 @Test void redisFailureFallsBackToDatabase() {
  when(values.get(anyString())).thenThrow(new org.springframework.data.redis.RedisConnectionFailureException("offline"));
  when(values.setIfAbsent(anyString(),anyString(),any(java.time.Duration.class))).thenThrow(new org.springframework.data.redis.RedisConnectionFailureException("offline"));
  when(jdbc.queryForMap(anyString())).thenReturn(Map.of("version",4L,"updated_at","now"));
  assertThat(flags.snapshot().version()).isEqualTo("4");
  verify(manager).commit(any());
 }
 @Test void noOpDoesNotWriteVersionOrPublish() {
  when(jdbc.queryForMap(anyString())).thenReturn(Map.of("version",4L,"updated_at","now"));
  when(jdbc.queryForList(anyString(),eq(Boolean.class),eq("sparring"))).thenReturn(List.of(true));
  AtomicInteger events=new AtomicInteger(); flags.onSnapshot(value->events.incrementAndGet());
  assertThat(flags.upsert("sparring",true).version()).isEqualTo("4");
  verify(jdbc,never()).update(anyString());
  verify(redis,never()).convertAndSend(anyString(),any());
  assertThat(events).hasValue(0);
 }
 @Test void changedSnapshotPublishesOnlyAfterCommit() {
  when(jdbc.queryForMap(anyString())).thenReturn(Map.of("version",4L,"updated_at","now"),Map.of("version",5L,"updated_at","later"));
  when(jdbc.queryForList(anyString(),eq(Boolean.class),eq("sparring"))).thenReturn(List.of(true));
  flags.upsert("sparring",false);
  var order=inOrder(manager,redis);
  order.verify(manager).commit(any());
  order.verify(redis).convertAndSend(eq(ActivityFeatureFlagService.CHANNEL),any());
 }
 @Test void databaseFailureNeverDefaultsToEnabled() {
  when(values.setIfAbsent(anyString(),anyString(),any(java.time.Duration.class))).thenReturn(true);
  when(jdbc.queryForMap(anyString())).thenThrow(new IllegalStateException("database unavailable"));
  assertThatThrownBy(()->flags.isEnabled("sparring"))
   .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
  verify(redis,never()).convertAndSend(anyString(),any());
 }
 @Test void currentVersionReadsInMemoryCacheWithoutExtraQueriesAndTracksUpserts() throws Exception {
  assertThat(flags.currentVersion()).isNull();
  var snapshot=new ActivityFeatureSnapshot("GLOBAL","7","now",Map.of("sparring",false),System.currentTimeMillis());
  when(values.get(ActivityFeatureFlagService.KEY)).thenReturn(new ObjectMapper().writeValueAsString(snapshot));
  assertThat(flags.isEnabled("sparring")).isFalse();
  assertThat(flags.currentVersion()).isEqualTo("7");
  verify(values,times(1)).get(ActivityFeatureFlagService.KEY);
  verifyNoInteractions(jdbc);

  when(jdbc.queryForMap(anyString())).thenReturn(Map.of("version",7L,"updated_at","now"),Map.of("version",8L,"updated_at","later"));
  when(jdbc.queryForList(anyString(),eq(Boolean.class),eq("sparring"))).thenReturn(List.of(false));
  flags.upsert("sparring",true);
  assertThat(flags.currentVersion()).isEqualTo("8");
 }
}
