package com.pos.pricing.application;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.UUID;

public final class PricingModels {

  private PricingModels() {}

  public record RuleInput(String name, String type, String value, Integer priority, String stackingGroup,
      String minimumQuantity, List<UUID> includedVariantIds, List<UUID> excludedVariantIds, Boolean enabled) {
    public RuleInput {
      includedVariantIds = includedVariantIds == null ? List.of() : List.copyOf(includedVariantIds);
      excludedVariantIds = excludedVariantIds == null ? List.of() : List.copyOf(excludedVariantIds);
    }
  }

  public record RuleRevision(UUID id, long revision, String name, String type, String value, int priority,
      String stackingGroup, String minimumQuantity, List<UUID> includedVariantIds,
      List<UUID> excludedVariantIds, boolean enabled, Instant createdAt) {
    public RuleRevision {
      includedVariantIds = List.copyOf(includedVariantIds);
      excludedVariantIds = List.copyOf(excludedVariantIds);
    }
  }

  public record EvaluationInput(String sourceType, UUID sourceId, Long sourceVersion, String basis,
      Instant businessTime, List<EvaluationLine> lines) {
    public EvaluationInput { lines = lines == null ? null : List.copyOf(lines); }
  }

  public record EvaluationLine(UUID lineId, UUID variantId, UUID unitId, String quantity) {}

  public record PriceCapture(UUID lineId, UUID priceId, long priceVersion, String unitPrice,
      boolean taxInclusive, Instant priceValidUntil, UUID mappingId, long mappingVersion) {}

  public record RuleReference(UUID id, long revision) {}

  public record LineAllocation(UUID lineId, UUID variantId, String quantity, String unitPrice,
      String grossAmount, Map<UUID, String> ruleDiscounts, String discountAmount, String discountedSubtotal) {
    public LineAllocation { ruleDiscounts = Collections.unmodifiableMap(new LinkedHashMap<>(ruleDiscounts)); }
  }

  public record EvaluationSnapshot(Instant businessTime, List<LineAllocation> lines,
      String subtotal, String discountTotal, String discountedSubtotal) {
    public EvaluationSnapshot { lines = List.copyOf(lines); }
  }

  public record SavedEvaluation(UUID id, String sourceType, UUID sourceId, long sourceVersion,
      String basis, UUID branchId, Instant businessTime, Instant createdAt, Instant expiresAt,
      String digest, List<RuleReference> ruleRevisionIds, List<PriceCapture> prices,
      EvaluationSnapshot evaluation, String authority) {
    public SavedEvaluation {
      ruleRevisionIds = List.copyOf(ruleRevisionIds);
      prices = List.copyOf(prices);
    }
  }

  public record MutationResult(UUID id, long version, String status) {}

}