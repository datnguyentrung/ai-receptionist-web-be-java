package com.dat.ai_receptionist_web.service.Security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

@Slf4j
@Service
public class ActivityFeatureFlagService {
 static final String KEY = "activity-feature-flags:global:snapshot";
 static final String CHANNEL = "activity-feature-flags:global:events";
 private static final String LOCK = KEY + ":lock";
 private static final DefaultRedisScript<Long> STORE = new DefaultRedisScript<>("""
  if ARGV[4] ~= '' and redis.call('GET',KEYS[2]) ~= ARGV[4] then return 0 end
  local old = redis.call('GET', KEYS[1])
  if old then
   local ok, data = pcall(cjson.decode,old)
   if ok and type(data)=='table' and type(data.version)=='string' and data.scope=='GLOBAL' and type(data.features)=='table' and type(data.verifiedAt)=='number' then
    local v=data.version
    if #v > #ARGV[2] or (#v == #ARGV[2] and v > ARGV[2]) then return 0 end
   end
  end
  redis.call('SET', KEYS[1], ARGV[1], 'PX', ARGV[3])
  return 1
  """, Long.class);
 private static final DefaultRedisScript<Long> UNLOCK = new DefaultRedisScript<>(
  "if redis.call('GET',KEYS[1]) == ARGV[1] then return redis.call('DEL',KEYS[1]) else return 0 end", Long.class);
 private final io.micrometer.core.instrument.MeterRegistry metrics;
 private final JdbcTemplate jdbc;
 private final StringRedisTemplate redis;
 private final TransactionTemplate transactions;
 private final ObjectMapper json = new ObjectMapper();
 private final Semaphore fill = new Semaphore(1);
 private final RedisMessageListenerContainer listener;
 private volatile Consumer<ActivityFeatureSnapshot> events = ignored -> {};
 private volatile ActivityFeatureSnapshot lastLoad;
 private volatile ActivityFeatureSnapshot cachedSnapshot;
 public ActivityFeatureFlagService(JdbcTemplate jdbc, StringRedisTemplate redis, PlatformTransactionManager manager, io.micrometer.core.instrument.MeterRegistry metrics) {
  this.metrics=metrics;
  this.jdbc=jdbc; this.redis=redis;
  transactions=new TransactionTemplate(manager); transactions.setTimeout(5);
  transactions.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  listener=new RedisMessageListenerContainer();
  listener.setConnectionFactory(Objects.requireNonNull(redis.getConnectionFactory()));
  listener.addMessageListener((message,pattern)-> {
   try {
    var snapshot = json.readValue(message.getBody(), ActivityFeatureSnapshot.class);
    remember(snapshot);
    events.accept(snapshot);
   }
   catch(Exception e) { log.warn("Invalid feature flag notification",e); }
  },new ChannelTopic(CHANNEL));
 }
 @PostConstruct void start() {
  listener.afterPropertiesSet();
  try { listener.start(); } catch(RuntimeException e) { log.warn("Feature subscriber unavailable",e); }
 }
 @PreDestroy void stop() throws Exception { listener.destroy(); }
 public void onSnapshot(Consumer<ActivityFeatureSnapshot> consumer) { events=consumer; }
 public String currentVersion() {
  var snapshot = cachedSnapshot;
  return snapshot != null ? snapshot.version() : null;
 }
 public Map<String,Boolean> listAll() { return snapshot().features(); }
 public boolean isEnabled(String id) { return snapshot().features().getOrDefault(id,true); }
 private void remember(ActivityFeatureSnapshot candidate) {
  if (candidate == null || candidate.version() == null || !candidate.version().matches("0|[1-9][0-9]*")) return;
  var current = cachedSnapshot;
  if (current == null || compareVersions(candidate.version(), current.version()) >= 0) {
   cachedSnapshot = candidate;
  }
 }
 private static int compareVersions(String left, String right) {
  if (left.length() != right.length()) return Integer.compare(left.length(), right.length());
  return left.compareTo(right);
 }
 private ActivityFeatureSnapshot cached() {
  try {
   String value=redis.opsForValue().get(KEY);
   if(value==null)return null;
   var result=json.readValue(value,ActivityFeatureSnapshot.class);
   long age=System.currentTimeMillis()-result.verifiedAt();
   if ("GLOBAL".equals(result.scope()) && result.version()!=null && result.version().matches("0|[1-9][0-9]*") && age>=-5000 && age<60000) {
    remember(result);
    return result;
   }
   return null;
  } catch(Exception e) { return null; }
 }
 public ActivityFeatureSnapshot snapshot() {
  var hit=cached(); if(hit!=null) { metrics.counter("activity.features.cache.hit").increment(); return hit; }
  long began=System.currentTimeMillis(); boolean acquired=false, distributed=false;
  String owner=UUID.randomUUID().toString();
  try {
   acquired=fill.tryAcquire(5,TimeUnit.SECONDS); if(!acquired)throw unavailable();
   hit=cached(); if(hit!=null)return hit;
   var loaded=lastLoad;
   if(loaded!=null && loaded.verifiedAt()>=began)return loaded;
   metrics.counter("activity.features.cache.miss").increment();
   boolean redisAvailable=true;
   try { distributed=Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(LOCK,owner,Duration.ofSeconds(10))); }
   catch(org.springframework.dao.DataAccessException e) { redisAvailable=false; metrics.counter("activity.features.redis.fallback").increment(); }
   if(redisAvailable && !distributed) {
    for(int i=0;i<20;i++) { Thread.sleep(50); hit=cached(); if(hit!=null)return hit; }
    throw unavailable();
   }
   loaded=readDatabase(null,null); lastLoad=loaded; remember(loaded);
   if(distributed)store(loaded,owner);
   return loaded;
  } catch(InterruptedException e) { Thread.currentThread().interrupt(); throw unavailable(); }
  catch(ResponseStatusException e) { throw e; }
  catch(RuntimeException e) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Feature state unavailable",e); }
  finally {
   if(distributed)try { redis.execute(UNLOCK,List.of(LOCK),owner); }catch(RuntimeException ignored) { }
   if(acquired)fill.release();
  }
 }
 private ResponseStatusException unavailable() { return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Feature state unavailable"); }
 private record Loaded(ActivityFeatureSnapshot snapshot, boolean changed) {}
 private Loaded load(String id,Boolean enabled) {
  metrics.counter("activity.features.database.snapshot").increment();
  return transactions.execute(status-> {
   var row=jdbc.queryForMap("SELECT version,updated_at FROM security.activity_feature_revision WHERE scope='GLOBAL' FOR UPDATE");
   boolean changed=false;
   if(id!=null) {
    var values=jdbc.queryForList("SELECT enabled FROM security.activity_feature_flag WHERE feature_id=?",Boolean.class,id);
    boolean previous=values.isEmpty()||values.getFirst();
    if(previous!=enabled) {
     changed=true;
     jdbc.update("INSERT INTO security.activity_feature_flag(feature_id,enabled,updated_at) VALUES (?,?,CURRENT_TIMESTAMP) ON CONFLICT(feature_id) DO UPDATE SET enabled=EXCLUDED.enabled,updated_at=EXCLUDED.updated_at",id,enabled);
     jdbc.update("UPDATE security.activity_feature_revision SET version=version+1,updated_at=CURRENT_TIMESTAMP WHERE scope='GLOBAL'");
     row=jdbc.queryForMap("SELECT version,updated_at FROM security.activity_feature_revision WHERE scope='GLOBAL'");
    }
   }
   Map<String,Boolean> flags=new TreeMap<>();
   jdbc.query("SELECT feature_id,enabled FROM security.activity_feature_flag",rs->{ flags.put(rs.getString(1),rs.getBoolean(2)); });
   return new Loaded(new ActivityFeatureSnapshot("GLOBAL",row.get("version").toString(),(row.get("updated_at") instanceof java.sql.Timestamp time ? time.toInstant().toString() : row.get("updated_at").toString()),flags,System.currentTimeMillis()),changed);
  });
 }
 private ActivityFeatureSnapshot readDatabase(String id,Boolean enabled) { return load(id,enabled).snapshot(); }
 private void store(ActivityFeatureSnapshot value) { store(value, ""); }
 private void store(ActivityFeatureSnapshot value,String owner) {
  try {
   long ttl=60000-(System.currentTimeMillis()-value.verifiedAt());
   if(ttl>0)redis.execute(STORE,List.of(KEY,LOCK),json.writeValueAsString(value),value.version(),Long.toString(ttl),owner);
  }catch(Exception e) { metrics.counter("activity.features.cache.write.failure").increment(); log.warn("Feature cache write failed: {}",e.toString()); log.debug("Feature cache write failure detail",e); }
 }
 public ActivityFeatureSnapshot upsert(String id,boolean enabled) {
  var result=load(id,enabled); // TransactionTemplate returns after commit.
  remember(result.snapshot());
  if(result.changed())publish(result.snapshot());
  return result.snapshot();
 }
 private void publish(ActivityFeatureSnapshot value) {
  remember(value);
  store(value); events.accept(value);
  try { redis.convertAndSend(CHANNEL,json.writeValueAsString(value)); }
  catch(Exception e) { metrics.counter("activity.features.publish.failure").increment(); log.warn("Feature publish failed; reconciliation will retry: {}",e.toString()); log.debug("Feature publish failure detail",e); }
 }
 @Scheduled(fixedDelayString = "${app.background.feature-reconcile-delay-ms:30000}",
            initialDelayString = "${app.background.feature-reconcile-delay-ms:30000}")
 public void reconcile() {
  try { if(!listener.isRunning())listener.start(); publish(readDatabase(null,null)); }
  catch(RuntimeException e) { metrics.counter("activity.features.reconcile.failure").increment(); log.warn("Feature reconciliation failed: {}",e.toString()); log.debug("Feature reconciliation failure detail",e); }
 }
}
