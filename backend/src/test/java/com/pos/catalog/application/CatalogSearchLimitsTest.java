package com.pos.catalog.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CatalogSearchLimitsTest {

  @Test
  void refillsBurstBucketsAndEvictsExpiredPrincipalState() {
    var clock = new MutableClock(Instant.parse("2026-10-31T12:00:00Z"));
    var limits = new CatalogSearchLimits(clock, 60, 2, 2, 1, 2, 30);
    var tenant = UUID.randomUUID();
    var user = UUID.randomUUID();
    for (var request = 0; request < 2; request++) {
      try (var ignored = limits.acquire(tenant, user)) { assertEquals(1, limits.trackedPrincipals()); }
    }
    var throttled = assertThrows(CatalogSearchLimits.SearchThrottledException.class,
        () -> limits.acquire(tenant, user));
    assertEquals(1, throttled.retryAfterSeconds());
    clock.advanceSeconds(1);
    try (var ignored = limits.acquire(tenant, user)) { assertEquals(1, limits.trackedPrincipals()); }
    clock.advanceSeconds(31);
    try (var ignored = limits.acquire(tenant, UUID.randomUUID())) { assertEquals(1, limits.trackedPrincipals()); }
  }

  @Test
  void enforcesProcessAndPerTenantPermitsAndReleasesOnClose() {
    var limits = new CatalogSearchLimits(Clock.systemUTC(), 60, 10, 2, 1, 10, 300);
    var firstTenant = UUID.randomUUID();
    var first = limits.acquire(firstTenant, UUID.randomUUID());
    assertThrows(CatalogSearchLimits.SearchThrottledException.class,
        () -> limits.acquire(firstTenant, UUID.randomUUID()));
    var second = limits.acquire(UUID.randomUUID(), UUID.randomUUID());
    assertThrows(CatalogSearchLimits.SearchThrottledException.class,
        () -> limits.acquire(UUID.randomUUID(), UUID.randomUUID()));
    first.close();
    first.close();
    try (var released = limits.acquire(firstTenant, UUID.randomUUID())) { assertEquals(5, limits.trackedPrincipals()); }
    second.close();
    try (var released = limits.acquire(UUID.randomUUID(), UUID.randomUUID())) { assertEquals(6, limits.trackedPrincipals()); }
  }

  @Test
  void boundsLimiterEntriesEvenWhenManyPrincipalsArrive() {
    var limits = new CatalogSearchLimits(Clock.systemUTC(), 60, 2, 1, 1, 3, 300);
    for (var index = 0; index < 20; index++) {
      try (var ignored = limits.acquire(UUID.randomUUID(), UUID.randomUUID())) {
        assertEquals(Math.min(index + 1, 3), limits.trackedPrincipals());
      }
    }
  }

  private static final class MutableClock extends Clock {
    private Instant instant;

    private MutableClock(Instant instant) { this.instant = instant; }

    void advanceSeconds(long seconds) { instant = instant.plusSeconds(seconds); }

    @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
    @Override public Clock withZone(ZoneId zone) { return this; }
    @Override public Instant instant() { return instant; }
  }
}
