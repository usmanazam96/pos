package com.pos.pricing.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PricingEngineTest {

  private static final UUID VARIANT = id(1);
  private static final Instant NOW = Instant.parse("2026-10-01T00:00:00Z");

  @Test
  void appliesPriorityStackingExclusionsAndDeterministicLineOrder() {
    var first = rule(1, PricingEngine.RuleType.PERCENTAGE, "10", 10, "promo", Set.of(), Set.of());
    var lower = rule(2, PricingEngine.RuleType.FIXED_PER_UNIT, "1", 5, "promo", Set.of(), Set.of());
    var outsideGroup = rule(3, PricingEngine.RuleType.FIXED_PER_UNIT, "2", 4, null, Set.of(), Set.of(id(2)));
    var line = line(id(20), VARIANT, "2", "10");
    var result = PricingEngine.evaluate(NOW, List.of(lower, outsideGroup, first), List.of(line));
    var reversed = PricingEngine.evaluate(NOW, List.of(first, outsideGroup, lower), List.of(line));
    assertEquals(new BigDecimal("20.00"), result.subtotal());
    assertEquals(new BigDecimal("6.00"), result.discountTotal());
    assertEquals(new BigDecimal("14.00"), result.payableBeforeTax());
    assertEquals(result, reversed);
  }

  @Test
  void largestRemainderKeepsFractionalQuantityDiscountsExactToCents() {
    var one = rule(1, PricingEngine.RuleType.PERCENTAGE, "10", 10, null, Set.of(), Set.of());
    var two = rule(2, PricingEngine.RuleType.PERCENTAGE, "10", 9, null, Set.of(), Set.of());
    var result = PricingEngine.evaluate(NOW, List.of(one, two), List.of(line(id(20), VARIANT, "0.5", "0.05")));
    assertEquals(new BigDecimal("0.03"), result.subtotal());
    assertEquals(new BigDecimal("0.01"), result.discountTotal());
    assertEquals(new BigDecimal("0.02"), result.payableBeforeTax());
    assertEquals(new BigDecimal("0.01"), result.lines().getFirst().ruleDiscounts().values().stream()
        .reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add));
  }

  @Test
  void partialAllocationUsesFinalResidualAndRejectsExcess() {
    var total = new BigDecimal("1.00");
    var first = PricingEngine.allocateCumulative(total, new BigDecimal("3"), BigDecimal.ZERO,
        BigDecimal.ZERO.setScale(2), BigDecimal.ONE);
    var second = PricingEngine.allocateCumulative(total, new BigDecimal("3"), BigDecimal.ONE,
        first, BigDecimal.ONE);
    var last = PricingEngine.allocateCumulative(total, new BigDecimal("3"), new BigDecimal("2"),
        first.add(second), BigDecimal.ONE);
    assertEquals(new BigDecimal("0.33"), first);
    assertEquals(new BigDecimal("0.34"), second);
    assertEquals(new BigDecimal("0.33"), last);
    assertEquals(total, first.add(second).add(last));
    assertThrows(PricingValidationException.class, () -> PricingEngine.allocateCumulative(total,
        new BigDecimal("3"), new BigDecimal("3"), total, BigDecimal.ONE));
    assertThrows(PricingValidationException.class, () -> PricingEngine.allocateCumulative(
        new BigDecimal("1.001"), new BigDecimal("3"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ONE));
  }

  @Test
  void validatesPercentageQuantityAndMoneyBounds() {
    assertThrows(PricingValidationException.class,
        () -> rule(1, PricingEngine.RuleType.PERCENTAGE, "100.01", 1, null, Set.of(), Set.of()));
    assertThrows(PricingValidationException.class,
        () -> PricingEngine.evaluate(NOW, List.of(), List.of(line(id(20), VARIANT, "0", "1"))));
    assertThrows(PricingValidationException.class,
        () -> PricingEngine.evaluate(NOW, List.of(), List.of(line(id(20), VARIANT, "1", "-1"))));
  }

  @Test
  void equalPriorityTieUsesStableRuleIdentityAndClampsDiscountToLineAmount() {
    var lowerId = rule(1, PricingEngine.RuleType.FIXED_PER_UNIT, "100", 20, null, Set.of(), Set.of());
    var higherId = rule(2, PricingEngine.RuleType.FIXED_PER_UNIT, "100", 20, null, Set.of(), Set.of());
    var result = PricingEngine.evaluate(NOW, List.of(higherId, lowerId),
        List.of(line(id(20), VARIANT, "1", "5")));
    assertEquals(new BigDecimal("5.00"), result.discountTotal());
    assertEquals(new BigDecimal("0.00"), result.payableBeforeTax());
    assertEquals(Set.of(id(1)), result.lines().getFirst().ruleDiscounts().keySet());
  }

  private static PricingEngine.Rule rule(long id, PricingEngine.RuleType type, String value, int priority,
      String group, Set<UUID> included, Set<UUID> excluded) {
    return new PricingEngine.Rule(id(id), 0, "Rule " + id, type, new BigDecimal(value), priority,
        group, BigDecimal.ZERO, included, excluded, true);
  }

  private static PricingEngine.PricedLine line(UUID lineId, UUID variantId, String quantity, String price) {
    return new PricingEngine.PricedLine(lineId, variantId, id(90), new BigDecimal(quantity),
        new BigDecimal(price), id(91), 0, id(92), 0);
  }

  private static UUID id(long value) { return new UUID(0, value); }
}