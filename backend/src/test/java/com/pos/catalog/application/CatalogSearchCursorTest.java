package com.pos.catalog.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.pos.access.application.BrowserActor;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CatalogSearchCursorTest {

  private static final Instant NOW = Instant.parse("2026-10-31T12:00:00Z");
  private static final String BINDING = CatalogSearchCursor.binding("name | اردو", null, "name | اردو", null, null, null, 20);

  @Test
  void roundTripsStructuredTupleAndBindsTenantUserBranchEpochAndQuery() {
    var cursor = cursor(new MutableClock(NOW));
    var actor = actor(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 5);
    var tuple = new CatalogSearchCursor.SortTuple(6, 712345, "item | اردو\u200cنام", UUID.randomUUID(),
        UUID.randomUUID(), "VARIANT");
    var token = cursor.write(actor, BINDING, tuple);
    assertEquals(tuple, cursor.read(token, actor, BINDING));
    assertInvalid(cursor, token, actor(UUID.randomUUID(), actor.businessId(), actor.activeBranchId(), 5), BINDING);
    assertInvalid(cursor, token, actor(actor.userId(), actor.businessId(), UUID.randomUUID(), 5), BINDING);
    assertInvalid(cursor, token, actor(actor.userId(), actor.businessId(), actor.activeBranchId(), 6), BINDING);
    assertInvalid(cursor, token, actor, CatalogSearchCursor.binding("changed", null, "changed", null, null, null, 20));
    assertInvalid(cursor, token, actor,
        CatalogSearchCursor.binding("name | اردو", null, "name | اردو", UUID.randomUUID(), null, null, 20));
    assertInvalid(cursor, token, actor, CatalogSearchCursor.binding("name | اردو", null, "name | اردو", null, null, null, 21));
  }

  @Test
  void bindsLiteralPartNumberCasePunctuationAndSpacesIndependentlyOfNameOrSkuNormalization() {
    var cursor = cursor(new MutableClock(NOW));
    var actor = actor(UUID.randomUUID(), UUID.randomUUID(), null, 0);
    var first = CatalogSearchCursor.binding("part", "PART", "Part-001", null, null, null, 20);
    var token = cursor.write(actor, first, new CatalogSearchCursor.SortTuple(3,0,"Part-001",UUID.randomUUID(),UUID.randomUUID(),"VARIANT"));
    for (var changed : List.of("part-001", "Part001", "Part -001")) {
      assertInvalid(cursor, token, actor, CatalogSearchCursor.binding("part","PART",changed,null,null,null,20));
    }
  }

  @Test
  void rejectsModifiedExpiredAndOversizedTokens() {
    var clock = new MutableClock(NOW);
    var cursor = cursor(clock);
    var actor = actor(UUID.randomUUID(), UUID.randomUUID(), null, 0);
    var token = cursor.write(actor, BINDING, new CatalogSearchCursor.SortTuple(1, 0, "root", UUID.randomUUID(),
        UUID.randomUUID(), "PRODUCT"));
    var first = token.charAt(0) == 'A' ? 'B' : 'A';
    assertInvalid(cursor, first + token.substring(1), actor, BINDING);
    assertInvalid(cursor, "x".repeat(4097), actor, BINDING);
    clock.advanceSeconds(1801);
    assertInvalid(cursor, token, actor, BINDING);
  }

  private static CatalogSearchCursor cursor(MutableClock clock) {
    return new CatalogSearchCursor(clock, new byte[32]);
  }

  private static BrowserActor actor(UUID user, UUID tenant, UUID branch, long epoch) {
    return new BrowserActor(user, tenant, branch, "Operator", epoch, List.of(), List.of());
  }

  private static void assertInvalid(CatalogSearchCursor cursor, String token, BrowserActor actor, String binding) {
    assertEquals("INVALID_CURSOR", assertThrows(CatalogException.class, () -> cursor.read(token, actor, binding)).code());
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
