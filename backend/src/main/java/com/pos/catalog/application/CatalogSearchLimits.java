package com.pos.catalog.application;

import java.time.Clock;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public final class CatalogSearchLimits {

  private final Clock clock;
  private final int burst;
  private final int stateLimit;
  private final long stateExpiryMillis;
  private final double tokenRefillMillis;
  private final Semaphore processPermits;
  private final int concurrentPerTenant;
  private final Object bucketsLock = new Object();
  private final Map<PrincipalKey, Bucket> buckets = new LinkedHashMap<>(16, 0.75f, true);
  private final Object tenantsLock = new Object();
  private final Map<UUID, Integer> activeTenants = new java.util.HashMap<>();

  @Autowired
  public CatalogSearchLimits(
      @Value("${catalog.search.requests-per-minute:60}") int requestsPerMinute,
      @Value("${catalog.search.burst:10}") int burst,
      @Value("${catalog.search.max-concurrent:2}") int maxConcurrent,
      @Value("${catalog.search.max-concurrent-per-tenant:1}") int concurrentPerTenant,
      @Value("${catalog.search.limiter-max-entries:10000}") int stateLimit,
      @Value("${catalog.search.limiter-expiry-seconds:300}") long stateExpirySeconds) {
    this(Clock.systemUTC(), requestsPerMinute, burst, maxConcurrent, concurrentPerTenant,
        stateLimit, stateExpirySeconds);
  }

  CatalogSearchLimits(Clock clock, int requestsPerMinute, int burst, int maxConcurrent,
      int concurrentPerTenant, int stateLimit, long stateExpirySeconds) {
    if (requestsPerMinute < 1 || burst < 1 || maxConcurrent < 1 || concurrentPerTenant < 1
        || stateLimit < 1 || stateExpirySeconds < 1) {
      throw new IllegalArgumentException("Catalog search limits must be positive");
    }
    this.clock = clock;
    this.burst = burst;
    this.stateLimit = stateLimit;
    this.stateExpiryMillis = stateExpirySeconds * 1000;
    this.tokenRefillMillis = 60_000.0 / requestsPerMinute;
    this.processPermits = new Semaphore(maxConcurrent);
    this.concurrentPerTenant = concurrentPerTenant;
  }

  public Permit acquire(UUID tenantId, UUID principalId) {
    var now = clock.millis();
    var retryAfter = consumeToken(new PrincipalKey(tenantId, principalId), now);
    if (retryAfter > 0) { throw new SearchThrottledException(retryAfter); }
    if (!processPermits.tryAcquire()) { throw new SearchThrottledException(1); }
    synchronized (tenantsLock) {
      var active = activeTenants.getOrDefault(tenantId, 0);
      if (active >= concurrentPerTenant) {
        processPermits.release();
        throw new SearchThrottledException(1);
      }
      activeTenants.put(tenantId, active + 1);
    }
    return new Permit(tenantId);
  }

  int trackedPrincipals() {
    synchronized (bucketsLock) { return buckets.size(); }
  }

  private int consumeToken(PrincipalKey key, long now) {
    synchronized (bucketsLock) {
      evictExpired(now);
      var bucket = buckets.get(key);
      if (bucket == null) {
        while (buckets.size() >= stateLimit) {
          Iterator<PrincipalKey> keys = buckets.keySet().iterator();
          if (!keys.hasNext()) { break; }
          keys.next();
          keys.remove();
        }
        bucket = new Bucket(burst, now, now);
        buckets.put(key, bucket);
      }
      var elapsed = Math.max(0, now - bucket.refilledAt);
      bucket.tokens = Math.min(burst, bucket.tokens + elapsed / tokenRefillMillis);
      bucket.refilledAt = now;
      bucket.lastSeen = now;
      if (bucket.tokens < 1) {
        return Math.max(1, (int) Math.ceil((1 - bucket.tokens) * tokenRefillMillis / 1000.0));
      }
      bucket.tokens -= 1;
      return 0;
    }
  }

  private void evictExpired(long now) {
    var entries = buckets.entrySet().iterator();
    while (entries.hasNext()) {
      var entry = entries.next();
      if (now - entry.getValue().lastSeen >= stateExpiryMillis) { entries.remove(); }
    }
  }

  public final class Permit implements AutoCloseable {

    private final UUID tenantId;
    private final AtomicBoolean closed = new AtomicBoolean();

    private Permit(UUID tenantId) { this.tenantId = tenantId; }

    @Override
    public void close() {
      if (!closed.compareAndSet(false, true)) { return; }
      synchronized (tenantsLock) {
        var active = activeTenants.getOrDefault(tenantId, 0);
        if (active <= 1) { activeTenants.remove(tenantId); }
        else { activeTenants.put(tenantId, active - 1); }
      }
      processPermits.release();
    }
  }

  public static final class SearchThrottledException extends RuntimeException {

    private final int retryAfterSeconds;

    public SearchThrottledException(int retryAfterSeconds) {
      super("Catalog search capacity is temporarily exhausted");
      this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
    }

    public int retryAfterSeconds() { return retryAfterSeconds; }
  }

  private record PrincipalKey(UUID tenantId, UUID principalId) {}

  private static final class Bucket {
    private double tokens;
    private long refilledAt;
    private long lastSeen;

    private Bucket(double tokens, long refilledAt, long lastSeen) {
      this.tokens = tokens;
      this.refilledAt = refilledAt;
      this.lastSeen = lastSeen;
    }
  }
}
