package com.pos.catalog.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PricePeriodTest {

  private static final UUID BUSINESS = new UUID(0, 1);
  private static final UUID VARIANT = new UUID(0, 2);
  private static final UUID UNIT = new UUID(0, 3);
  private static final UUID TIER = new UUID(0, 4);
  private static final UUID BRANCH = new UUID(0, 5);
  private static final Instant START = Instant.parse("2026-10-01T00:00:00Z");
  private static final Instant END = START.plusSeconds(60);

  @Test
  void periodsAreHalfOpenWithNanosecondBoundaries() {
    var period = period(null, START, END);
    assertFalse(period.activeAt(START.minusNanos(1)));
    assertTrue(period.activeAt(START));
    assertTrue(period.activeAt(END.minusNanos(1)));
    assertFalse(period.activeAt(END));
    assertTrue(period(null, START, null).activeAt(Instant.MAX));
  }

  @Test
  void adjacentPeriodsDoNotOverlapButOneNanosecondDoes() {
    var first = period(null, START, END);
    assertFalse(first.overlaps(period(null, END, null)));
    assertFalse(period(null, END, null).overlaps(first));
    assertTrue(first.overlaps(period(null, END.minusNanos(1), null)));
    assertTrue(first.overlaps(period(null, START.plusSeconds(1), END.minusSeconds(1))));
    assertTrue(period(null, START, null).overlaps(period(null, END, null)));
  }

  @Test
  void overlapRequiresTheSameCompletePriceKey() {
    var first = period(null, START, null);
    assertFalse(first.overlaps(period(BRANCH, START, null)));
    assertFalse(first.overlaps(new PricePeriod(new UUID(0, 10), VARIANT, UNIT, TIER,
        null, UNIT, 1, BigDecimal.ONE, false, START, null)));
    assertFalse(first.overlaps(new PricePeriod(BUSINESS, UNIT, UNIT, TIER,
        null, UNIT, 1, BigDecimal.ONE, false, START, null)));
    assertFalse(first.overlaps(new PricePeriod(BUSINESS, VARIANT, VARIANT, TIER,
        null, UNIT, 1, BigDecimal.ONE, false, START, null)));
    assertFalse(first.overlaps(new PricePeriod(BUSINESS, VARIANT, UNIT, UNIT,
        null, UNIT, 1, BigDecimal.ONE, false, START, null)));
    assertFalse(period(BRANCH, START, null).overlaps(period(UNIT, START, null)));
  }

  @Test
  void validatesCompleteIdentityAndStrictlyIncreasingPeriods() {
    for (Instant end : new Instant[] {START, START.minusNanos(1)}) {
      invalid("INVALID_PRICE_PERIOD", () -> period(null, START, end));
    }
    invalid("INVALID_PRICE_PERIOD", () -> period(null, null, END));
    invalid("INVALID_PRICE", () -> new PricePeriod(null, VARIANT, UNIT, TIER,
        null, UNIT, 1, BigDecimal.ONE, false, START, END));
    invalid("INVALID_PRICE", () -> new PricePeriod(BUSINESS, null, UNIT, TIER,
        null, UNIT, 1, BigDecimal.ONE, false, START, END));
    invalid("INVALID_PRICE", () -> new PricePeriod(BUSINESS, VARIANT, null, TIER,
        null, UNIT, 1, BigDecimal.ONE, false, START, END));
    invalid("INVALID_PRICE", () -> new PricePeriod(BUSINESS, VARIANT, UNIT, null,
        null, UNIT, 1, BigDecimal.ONE, false, START, END));
    invalid("INVALID_PRICE", () -> new PricePeriod(BUSINESS, VARIANT, UNIT, TIER,
        null, null, 1, BigDecimal.ONE, false, START, END));
    invalid("INVALID_PRICE", () -> new PricePeriod(BUSINESS, VARIANT, UNIT, TIER,
        null, UNIT, -1, BigDecimal.ONE, false, START, END));
  }

  @Test
  void unitPriceUsesExactNumeric24By8WithoutRounding() {
    for (String accepted : new String[] {"0", "0.0000000100", "9999999999999999.99999999"}) {
      var amount = new BigDecimal(accepted);
      assertEquals(amount, priced(amount).unitPrice());
    }
    invalid("NEGATIVE_PRICE", () -> priced(new BigDecimal("-0.01")));
    invalid("INVALID_PRICE", () -> priced(null));
    invalid("EXCESS_PRICE_PRECISION", () -> priced(new BigDecimal("0.000000001")));
    invalid("PRICE_OUT_OF_RANGE", () -> priced(new BigDecimal("10000000000000000")));
    assertEquals("PricePeriod[redacted]", priced(BigDecimal.ONE).toString());
  }

  private static PricePeriod period(UUID branch, Instant start, Instant end) {
    return new PricePeriod(BUSINESS, VARIANT, UNIT, TIER, branch, UNIT, 1,
        BigDecimal.ONE, false, start, end);
  }

  private static PricePeriod priced(BigDecimal price) {
    return new PricePeriod(BUSINESS, VARIANT, UNIT, TIER, null, UNIT, 1,
        price, false, START, END);
  }

  private static void invalid(String code, Runnable action) {
    assertEquals(code, assertThrows(CatalogValidationException.class, action::run).code());
  }
}