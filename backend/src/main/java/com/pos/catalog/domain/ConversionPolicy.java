package com.pos.catalog.domain;

import java.math.BigDecimal;
import java.util.UUID;

public final class ConversionPolicy {

  private ConversionPolicy() {
  }

  /** Owner-loaded mapping and expected scope are required; this is not an authorization gate. */
  public static QuantitySnapshot toBase(
      UUID businessId, UUID variantId, UnitMapping mapping, BigDecimal quantity) {
    if (mapping == null || !mapping.businessId().equals(businessId)
        || !mapping.variantId().equals(variantId)) {
      throw invalid();
    }
    mapping.unitPrecision().requireQuantity(quantity);
    if (mapping.wholePackOnly() && quantity.stripTrailingZeros().scale() > 0) {
      throw new CatalogValidationException("EXCESS_QUANTITY_PRECISION");
    }
    var baseQuantity = mapping.basePrecision().requireQuantity(quantity.multiply(mapping.baseFactor()));
    return new QuantitySnapshot(mapping.businessId(), mapping.variantId(), mapping.mappingId(),
        mapping.version(), mapping.unitId(), mapping.baseUnitId(), quantity,
        mapping.baseFactor(), baseQuantity);
  }

  /** Converts through the shared base without rounding, enforcing both unit precision policies. */
  public static QuantitySnapshot betweenUnits(UUID businessId, UUID variantId, UnitMapping source,
      UnitMapping target, BigDecimal quantity) {
    var original = toBase(businessId, variantId, source, quantity);
    if (target == null || !target.businessId().equals(businessId) || !target.variantId().equals(variantId)
        || !source.baseUnitId().equals(target.baseUnitId()) || !source.basePrecision().equals(target.basePrecision())) throw invalid();
    final BigDecimal converted;
    try { converted = original.baseQuantity().divide(target.baseFactor()); }
    catch (ArithmeticException error) { throw new CatalogValidationException("EXCESS_QUANTITY_PRECISION"); }
    return toBase(businessId, variantId, target, converted);
  }

  /** Checks a displayed edge only; persisted hierarchy cycle detection remains an owner gate. */
  public static void requirePackEdge(UnitMapping parent, UnitMapping child, BigDecimal childCount) {
    new UnitPrecision(0, false).requireQuantity(childCount);
    if (parent == null || child == null || !parent.businessId().equals(child.businessId())
        || !parent.variantId().equals(child.variantId())
        || !parent.baseUnitId().equals(child.baseUnitId())
        || !parent.basePrecision().equals(child.basePrecision())
        || parent.unitId().equals(child.unitId())
        || parent.baseFactor().compareTo(child.baseFactor().multiply(childCount)) != 0) {
      throw invalid();
    }
  }

  private static CatalogValidationException invalid() {
    return new CatalogValidationException("INVALID_CONVERSION");
  }

  public record UnitMapping(
      UUID businessId,
      UUID variantId,
      UUID mappingId,
      long version,
      UUID unitId,
      UUID baseUnitId,
      UnitPrecision unitPrecision,
      UnitPrecision basePrecision,
      BigDecimal baseFactor,
      boolean wholePackOnly) {

    public UnitMapping {
      if (businessId == null || variantId == null || mappingId == null || version < 0
          || unitId == null || baseUnitId == null || unitPrecision == null || basePrecision == null
          || baseFactor == null || baseFactor.signum() <= 0) {
        throw invalid();
      }
      var significant = baseFactor.stripTrailingZeros();
      if (significant.scale() > 8 || (long) significant.precision() - significant.scale() > 16
          || (unitId.equals(baseUnitId)
              && (baseFactor.compareTo(BigDecimal.ONE) != 0 || !unitPrecision.equals(basePrecision)))) {
        throw invalid();
      }
    }
  }

  /** Capture this with the owning document; never recalculate history from a newer mapping. */
  public record QuantitySnapshot(
      UUID businessId,
      UUID variantId,
      UUID mappingId,
      long mappingVersion,
      UUID unitId,
      UUID baseUnitId,
      BigDecimal quantity,
      BigDecimal baseFactor,
      BigDecimal baseQuantity) {
  }
}
