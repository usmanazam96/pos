package com.pos.catalog.domain;

import com.pos.catalog.domain.ConversionPolicy.QuantitySnapshot;
import com.pos.catalog.domain.ConversionPolicy.UnitMapping;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Actual mass in the owner's base unit; package counts never become fixed mass conversions. */
public final class VariableWeightCapture {

  private VariableWeightCapture() {
  }

  /**
   * Both the mass policy and identity base mapping must be owner-loaded. The owner verifies source,
   * operator and capture time, including configured label/scale parsing, before posting atomically.
   * This arithmetic boundary authenticates neither a device nor an operator and creates no stock.
   */
  public static WeightSnapshot capture(UUID businessId, UUID variantId, TrackingPolicy policy,
      UnitMapping baseMapping, Measurement measurement) {
    if (policy == null || baseMapping == null || measurement == null) {
      throw invalid();
    }
    policy.requireScope(businessId, variantId);
    if (!policy.variableWeight() || !businessId.equals(baseMapping.businessId())
        || !variantId.equals(baseMapping.variantId())
        || !baseMapping.unitId().equals(baseMapping.baseUnitId()) || baseMapping.wholePackOnly()
        || !baseMapping.basePrecision().equals(policy.basePrecision())
        || measurement.gross() == null || measurement.gross().signum() <= 0
        || measurement.tare() == null || measurement.tare().signum() < 0
        || measurement.net() == null || measurement.net().signum() <= 0
        || measurement.source() == null || measurement.capturedAt() == null
        || measurement.operatorId() == null) {
      throw invalid();
    }
    policy.requireBaseQuantity(measurement.gross());
    policy.requireBaseQuantity(measurement.net());
    if (measurement.tare().signum() > 0) {
      policy.requireBaseQuantity(measurement.tare());
    }
    if (measurement.packageCount() != null) {
      new UnitPrecision(0, false).requireQuantity(measurement.packageCount());
    }
    if (measurement.gross().stripTrailingZeros().subtract(measurement.tare().stripTrailingZeros())
        .compareTo(measurement.net()) != 0) {
      throw invalid();
    }
    var quantity = ConversionPolicy.toBase(businessId, variantId, baseMapping, measurement.net());
    return new WeightSnapshot(policy.policyId(), policy.version(), quantity, measurement);
  }

  private static CatalogValidationException invalid() {
    return new CatalogValidationException("INVALID_WEIGHT_CAPTURE");
  }

  public enum Source {
    SCALE, MANUAL, LABEL
  }

  /** Untrusted reading until capture validates it; weight values share the exact base mass unit. */
  public record Measurement(BigDecimal gross, BigDecimal tare, BigDecimal net, Source source,
      Instant capturedAt, UUID operatorId, BigDecimal packageCount) {

    @Override
    public String toString() {
      return "Measurement[redacted]";
    }
  }

  public record WeightSnapshot(UUID policyId, long policyVersion, QuantitySnapshot quantity,
      Measurement measurement) {

    @Override
    public String toString() {
      return "WeightSnapshot[redacted]";
    }
  }
}