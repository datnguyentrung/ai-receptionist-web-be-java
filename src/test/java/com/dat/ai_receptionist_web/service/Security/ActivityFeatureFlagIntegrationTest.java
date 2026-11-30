package com.dat.ai_receptionist_web.service.Security;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;

/** Requires a disposable empty PostgreSQL database and a dedicated Redis instance. */
@EnabledIfEnvironmentVariable(named="FEATURE_FLAG_TEST_JDBC_URL",matches=".+")
class ActivityFeatureFlagIntegrationTest {
 @Test void realDatabaseRedisAndTwoSubscribersRecoverAndKeepVersionsMonotonic() throws Exception {
  var source=new DriverManagerDataSource(System.getenv("FEATURE_FLAG_TEST_JDBC_URL"),
   System.getenv("FEATURE_FLAG_TEST_DB_USER"),System.getenv("FEATURE_FLAG_TEST_DB_PASSWORD"));
  var jdbc=new JdbcTemplate(source);
  // Intentionally no DROP/TRUNCATE: an already-initialized database fails instead of destroying data.
  jdbc.execute("CREATE SCHEMA IF NOT EXISTS security");
  jdbc.execute(Files.readString(Path.of("src/main/resources/db/migration/V48__activity_feature_flags.sql")));
  for(String sql:Files.readString(Path.of("src/main/resources/db/migration/V49__activity_feature_snapshot_version.sql")).split(";"))
   if(!sql.isBlank())jdbc.execute(sql);
  var connection=new LettuceConnectionFactory(
   System.getenv().getOrDefault("FEATURE_FLAG_TEST_REDIS_HOST","localhost"),
   Integer.parseInt(System.getenv().getOrDefault("FEATURE_FLAG_TEST_REDIS_PORT","6379")));
  connection.afterPropertiesSet(); connection.start();
  var redis=new StringRedisTemplate(connection);
  redis.delete(ActivityFeatureFlagService.KEY);
  var transactions=new DataSourceTransactionManager(source);
  var first=new ActivityFeatureFlagService(jdbc,redis,transactions,new SimpleMeterRegistry());
  var second=new ActivityFeatureFlagService(jdbc,redis,transactions,new SimpleMeterRegistry());
  try {
   first.start(); second.start();
   CountDownLatch delivered=new CountDownLatch(1);
   AtomicReference<ActivityFeatureSnapshot> remote=new AtomicReference<>();
   second.onSnapshot(snapshot->{ if(snapshot.features().get("sparring")==Boolean.FALSE) { remote.set(snapshot); delivered.countDown(); } });
   assertThat(first.snapshot().version()).isEqualTo("0");
   assertThat(first.upsert("absent",true).version()).isEqualTo("0");
   assertThat(first.upsert("sparring",false).version()).isEqualTo("1");
   assertThat(delivered.await(5,TimeUnit.SECONDS)).isTrue();
   assertThat(remote.get().version()).isEqualTo("1");
   assertThat(second.isEnabled("sparring")).isFalse();
   // Simulate commit with no publisher, then verify reconciliation repairs Redis and subscribers.
   jdbc.update("UPDATE security.activity_feature_flag SET enabled=true WHERE feature_id='sparring'");
   jdbc.update("UPDATE security.activity_feature_revision SET version=version+1 WHERE scope='GLOBAL'");
   first.reconcile();
   assertThat(second.snapshot().version()).isEqualTo("2");
   assertThat(second.isEnabled("sparring")).isTrue();
   redis.delete(ActivityFeatureFlagService.KEY);
   var pool=Executors.newFixedThreadPool(8);
   try {
    var futures=new java.util.ArrayList<Future<ActivityFeatureSnapshot>>();
    for(int i=0;i<20;i++)futures.add(pool.submit(first::snapshot));
    for(var future:futures)assertThat(future.get(10,TimeUnit.SECONDS).version()).isEqualTo("2");
   }finally { pool.shutdownNow(); }
   // A delayed old publisher cannot overwrite a newer cache revision.
   second.upsert("sparring",false);
   first.reconcile();
   assertThat(first.snapshot().version()).isEqualTo("3");
   var writers=Executors.newFixedThreadPool(8);
   try {
    var changes=new java.util.ArrayList<Future<ActivityFeatureSnapshot>>();
    for(int i=0;i<20;i++) {
     final int index=i;
     changes.add(writers.submit(()->(index%2==0?first:second).upsert("parallel-"+index,false)));
    }
    var versions=new java.util.HashSet<String>();
    for(var change:changes)versions.add(change.get(15,TimeUnit.SECONDS).version());
    assertThat(versions).hasSize(20);
    assertThat(first.snapshot().version()).isEqualTo("23");
   }finally { writers.shutdownNow(); }
  }finally { first.stop(); second.stop(); redis.delete(ActivityFeatureFlagService.KEY); connection.destroy(); }
 }
}
