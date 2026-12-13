package com.pos.pricing.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Deterministic advisory pricing. It never grants checkout, coupon, tax, or inventory authority. */
public final class PricingEngine {

  private static final BigDecimal HUNDRED = new BigDecimal("100");
  private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);
  private static final Comparator<Rule> RULE_ORDER = Comparator.comparingInt(Rule::priority).reversed()
      .thenComparing(rule -> rule.id().toString());

  private PricingEngine() {}

  public static Evaluation evaluate(Instant businessTime, List<Rule> rules, List<PricedLine> lines) {
    if (businessTime == null || rules == null || rules.size() > 500 || lines == null
        || lines.isEmpty() || lines.size() > 100) {
      throw invalid("INVALID_PRICING_INPUT");
    }
    var orderedRules = rules.stream().filter(Rule::enabled).sorted(RULE_ORDER).toList();
    var seenLines = new HashSet<UUID>();
    var lineResults = new ArrayList<LineAllocation>(lines.size());
    for (var line : lines) {
      if (line == null || !seenLines.add(line.lineId())) { throw invalid("INVALID_PRICING_LINE"); }
      lineResults.add(evaluateLine(line, orderedRules));
    }
    var subtotal = lineResults.stream().map(LineAllocation::grossAmount).reduce(ZERO, BigDecimal::add);
    var discount = lineResults.stream().map(LineAllocation::discountAmount).reduce(ZERO, BigDecimal::add);
    var total = subtotal.subtract(discount).setScale(2, RoundingMode.UNNECESSARY);
    return new Evaluation(businessTime, lineResults, subtotal, discount, total);
  }

  private static LineAllocation evaluateLine(PricedLine line, List<Rule> rules) {
    validateMoney(line.unitPrice(), "INVALID_UNIT_PRICE");
    validateQuantity(line.quantity());
    var gross = line.unitPrice().multiply(line.quantity()).setScale(2, RoundingMode.HALF_UP);
    var remaining = gross;
    var eligible = new ArrayList<Rule>();
    var occupiedGroups = new HashSet<String>();
    for (var rule : rules) {
      if (!rule.appliesTo(line.variantId(), line.quantity())) { continue; }
      var group = rule.stackingGroup();
      if (group != null && !occupiedGroups.add(group)) { continue; }
      eligible.add(rule);
    }
    var raw = new LinkedHashMap<UUID, BigDecimal>();
    for (var rule : eligible) {
      var value = rule.type() == RuleType.PERCENTAGE
          ? remaining.multiply(rule.value()).divide(HUNDRED, 12, RoundingMode.HALF_UP)
          : rule.value().multiply(line.quantity());
      value = value.min(remaining).max(BigDecimal.ZERO);
      if (value.signum() > 0) {
        raw.put(rule.id(), value);
        remaining = remaining.subtract(value);
      }
    }
    var totalRaw = raw.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    var target = totalRaw.setScale(2, RoundingMode.HALF_UP);
    var byRule = largestRemainder(raw, target);
    var discount = byRule.values().stream().reduce(ZERO, BigDecimal::add);
    return new LineAllocation(line.lineId(), line.variantId(), line.quantity(), line.unitPrice(), gross,
        byRule, discount, gross.subtract(discount).setScale(2, RoundingMode.UNNECESSARY));
  }

  private static Map<UUID, BigDecimal> largestRemainder(Map<UUID, BigDecimal> raw, BigDecimal target) {
    if (raw.isEmpty()) { return Map.of(); }
    var floors = new LinkedHashMap<UUID, BigDecimal>();
    raw.entrySet().stream().sorted(Map.Entry.comparingByKey(Comparator.comparing(UUID::toString)))
        .forEach(entry -> floors.put(entry.getKey(), entry.getValue().setScale(2, RoundingMode.DOWN)));
    var remainderCents = target.subtract(floors.values().stream().reduce(ZERO, BigDecimal::add))
        .movePointRight(2).intValueExact();
    var recipients = raw.entrySet().stream().sorted(Comparator
        .<Map.Entry<UUID, BigDecimal>, BigDecimal>comparing(entry -> entry.getValue()
            .subtract(entry.getValue().setScale(2, RoundingMode.DOWN))).reversed()
        .thenComparing(entry -> entry.getKey().toString())).toList();
    for (int index = 0; index < remainderCents; index++) {
      var id = recipients.get(index % recipients.size()).getKey();
      floors.put(id, floors.get(id).add(new BigDecimal("0.01")));
    }
    return Collections.unmodifiableMap(new LinkedHashMap<>(floors));
  }

  /** Returns this split's share; the final split receives all remaining cents. */
  public static BigDecimal allocateCumulative(BigDecimal originalAmount, BigDecimal originalQuantity,
      BigDecimal previouslyAllocatedQuantity, BigDecimal previouslyAllocatedAmount, BigDecimal quantity) {
    validateMoney(originalAmount, "INVALID_ALLOCATION");
    validateQuantity(originalQuantity);
    validateNonNegativeQuantity(previouslyAllocatedQuantity);
    validateMoney(previouslyAllocatedAmount, "INVALID_ALLOCATION");
    validateQuantity(quantity);
    if (originalAmount.stripTrailingZeros().scale() > 2
        || previouslyAllocatedAmount.stripTrailingZeros().scale() > 2) {
      throw invalid("INVALID_ALLOCATION");
    }
    if (previouslyAllocatedQuantity.add(quantity).compareTo(originalQuantity) > 0
        || previouslyAllocatedAmount.compareTo(originalAmount) > 0) {
      throw invalid("ALLOCATION_EXCEEDS_ORIGINAL");
    }
    var expectedPreviousAmount = previouslyAllocatedQuantity.compareTo(originalQuantity) == 0 ? originalAmount
        : originalAmount.multiply(previouslyAllocatedQuantity).divide(originalQuantity, 2, RoundingMode.HALF_UP);
    if (previouslyAllocatedAmount.compareTo(expectedPreviousAmount) != 0) {
      throw invalid("INVALID_ALLOCATION");
    }
    var newQuantity = previouslyAllocatedQuantity.add(quantity);
    var cumulative = newQuantity.compareTo(originalQuantity) == 0 ? originalAmount
        : originalAmount.multiply(newQuantity).divide(originalQuantity, 2, RoundingMode.HALF_UP);
    var result = cumulative.subtract(previouslyAllocatedAmount).setScale(2, RoundingMode.UNNECESSARY);
    if (result.signum() < 0) { throw invalid("INVALID_ALLOCATION"); }
    return result;
  }

  private static void validateMoney(BigDecimal value, String code) {
    if (value == null || value.signum() < 0 || value.stripTrailingZeros().scale() > 8
        || (long) value.stripTrailingZeros().precision() - value.stripTrailingZeros().scale() > 16) {
      throw invalid(code);
    }
  }

  private static void validateQuantity(BigDecimal value) {
    if (value == null || value.signum() <= 0 || value.stripTrailingZeros().scale() > 6
        || value.precision() > 18) { throw invalid("INVALID_QUANTITY"); }
  }

  private static void validateNonNegativeQuantity(BigDecimal value) {
    if (value == null || value.signum() < 0 || value.stripTrailingZeros().scale() > 6
        || value.precision() > 18) { throw invalid("INVALID_ALLOCATION"); }
  }

  private static PricingValidationException invalid(String code) { return new PricingValidationException(code); }

  public enum RuleType { PERCENTAGE, FIXED_PER_UNIT }

  public record Rule(UUID id, long revision, String name, RuleType type, BigDecimal value,
      int priority, String stackingGroup, BigDecimal minimumQuantity, Set<UUID> includedVariantIds,
      Set<UUID> excludedVariantIds, boolean enabled) {
    public Rule {
      if (id == null || revision < 0 || name == null || name.isBlank() || name.length() > 120
          || type == null || value == null || value.signum() <= 0 || value.stripTrailingZeros().scale() > 8
          || priority < 0 || priority > 1000 || minimumQuantity == null || minimumQuantity.signum() < 0
          || minimumQuantity.stripTrailingZeros().scale() > 6 || includedVariantIds == null
          || excludedVariantIds == null || includedVariantIds.size() > 500 || excludedVariantIds.size() > 500
          || includedVariantIds.stream().anyMatch(Objects::isNull)
          || excludedVariantIds.stream().anyMatch(Objects::isNull)) {
        throw invalid("INVALID_PRICING_RULE");
      }
      if (type == RuleType.PERCENTAGE && value.compareTo(HUNDRED) > 0) {
        throw invalid("PERCENTAGE_OUT_OF_RANGE");
      }
      if (stackingGroup != null && (stackingGroup.isBlank() || stackingGroup.length() > 80)) {
        throw invalid("INVALID_STACKING_GROUP");
      }
      includedVariantIds = Set.copyOf(includedVariantIds);
      excludedVariantIds = Set.copyOf(excludedVariantIds);
      stackingGroup = stackingGroup == null ? null : stackingGroup.trim();
    }

    boolean appliesTo(UUID variantId, BigDecimal quantity) {
      return !excludedVariantIds.contains(variantId)
          && (includedVariantIds.isEmpty() || includedVariantIds.contains(variantId))
          && quantity.compareTo(minimumQuantity) >= 0;
    }
  }

  public record PricedLine(UUID lineId, UUID variantId, UUID unitId, BigDecimal quantity,
      BigDecimal unitPrice, UUID priceId, long priceVersion, UUID mappingId, long mappingVersion) {
    public PricedLine {
      if (lineId == null || variantId == null || unitId == null || priceId == null || mappingId == null
          || priceVersion < 0 || mappingVersion < 0) { throw invalid("INVALID_PRICING_LINE"); }
      Objects.requireNonNull(quantity);
      Objects.requireNonNull(unitPrice);
    }
  }

  public record LineAllocation(UUID lineId, UUID variantId, BigDecimal quantity, BigDecimal unitPrice,
      BigDecimal grossAmount, Map<UUID, BigDecimal> ruleDiscounts, BigDecimal discountAmount,
      BigDecimal payableBeforeTax) {
    public LineAllocation { ruleDiscounts = Collections.unmodifiableMap(new LinkedHashMap<>(ruleDiscounts)); }
  }

  public record Evaluation(Instant businessTime, List<LineAllocation> lines, BigDecimal subtotal,
      BigDecimal discountTotal, BigDecimal payableBeforeTax) {
    public Evaluation { lines = List.copyOf(lines); }
  }
}