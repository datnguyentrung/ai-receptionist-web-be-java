package com.dat.ai_receptionist_web.service.Security;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.math.BigInteger;

@Service
public class ActivityFeatureStream {
 private final ActivityFeatureFlagService flags;
 private final Map<SseEmitter,Client> clients=new ConcurrentHashMap<>();
 private final ThreadPoolExecutor sends=new ThreadPoolExecutor(2,8,30,TimeUnit.SECONDS,new ArrayBlockingQueue<>(256),new ThreadPoolExecutor.AbortPolicy());
 private static class Client {
  final String user; final AtomicBoolean busy=new AtomicBoolean();
  final java.util.concurrent.atomic.AtomicReference<ActivityFeatureSnapshot> pending = new java.util.concurrent.atomic.AtomicReference<>();
  BigInteger version=BigInteger.valueOf(-1); long verifiedAt; volatile long sendingSince;
  Client(String user) { this.user=user; }
 }
 public ActivityFeatureStream(ActivityFeatureFlagService flags, io.micrometer.core.instrument.MeterRegistry metrics) {
  this.flags=flags;
  metrics.gauge("activity.features.sse.connections",clients,Map::size);
  metrics.gauge("activity.features.sse.queue",sends,pool->pool.getQueue().size());
 }
 @PostConstruct void initialize() { flags.onSnapshot(this::broadcast); }
 @PreDestroy void close() { clients.keySet().forEach(this::remove); sends.shutdownNow(); }
 public synchronized SseEmitter connect(String user,Instant expiresAt) {
  if(clients.size()>=10000 || clients.values().stream().filter(c->c.user.equals(user)).count()>=3)
   throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Feature stream limit reached");
  long lifetime=Math.min(300000,expiresAt.toEpochMilli()-System.currentTimeMillis());
  if(lifetime<=0)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
  var emitter=new SseEmitter(lifetime); var client=new Client(user);
  clients.put(emitter,client);
  emitter.onCompletion(()->clients.remove(emitter));
  emitter.onTimeout(()->remove(emitter)); emitter.onError(error->remove(emitter));
  try { send(emitter,client,flags.snapshot()); }
  catch(RuntimeException e) { remove(emitter); throw e; }
  return emitter;
 }
 private void remove(SseEmitter emitter) { if(clients.remove(emitter)!=null)emitter.complete(); }
 private void send(SseEmitter emitter,Client client,ActivityFeatureSnapshot snapshot) {
  client.pending.accumulateAndGet(snapshot,(old,next)-> {
   if(old==null)return next;
   int order=new BigInteger(next.version()).compareTo(new BigInteger(old.version()));
   return order>0 || (order==0 && next.verifiedAt()>old.verifiedAt())?next:old;
  });
  drain(emitter,client);
 }
 private void drain(SseEmitter emitter,Client client) {
  if(!clients.containsKey(emitter) || !client.busy.compareAndSet(false,true))return;
  client.sendingSince=System.currentTimeMillis();
  try { sends.execute(()-> {
   try {
    ActivityFeatureSnapshot snapshot;
    while((snapshot=client.pending.getAndSet(null))!=null && clients.containsKey(emitter)) {
     var version=new BigInteger(snapshot.version());
     int order=version.compareTo(client.version);
     if(order<0 || (order==0 && snapshot.verifiedAt()<client.verifiedAt))continue;
     emitter.send(SseEmitter.event().name("feature-flags").id(snapshot.version()).data(snapshot));
     client.version=version; client.verifiedAt=snapshot.verifiedAt();
    }
   }catch(Exception e) { remove(emitter); }
   finally {
    client.busy.set(false);
    if(client.pending.get()!=null)drain(emitter,client);
   }
  }); }catch(RejectedExecutionException e) { client.busy.set(false); remove(emitter); }
 }
 private void broadcast(ActivityFeatureSnapshot snapshot) { clients.forEach((emitter,client)->send(emitter,client,snapshot)); }
 @Scheduled(fixedDelayString = "${app.background.feature-heartbeat-delay-ms:20000}",
            initialDelayString = "${app.background.feature-heartbeat-delay-ms:20000}")
 public void heartbeat() {
  if(clients.isEmpty())return;
  clients.forEach((emitter,client)-> { if(client.busy.get() && System.currentTimeMillis()-client.sendingSince>10000)remove(emitter); });
  try { broadcast(flags.snapshot()); }catch(RuntimeException ignored) { /* Never confirm stale data. */ }
 }
}
