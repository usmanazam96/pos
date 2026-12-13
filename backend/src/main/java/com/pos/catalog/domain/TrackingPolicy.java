package com.pos.catalog.domain;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Immutable owner-loaded policy snapshot, not an authorization or stock eligibility decision.
 * The owner supplies verified product type, base-unit semantics and precision; UUIDs do not imply
 * unit semantics. Capture the policy identity and version with the owning document rather than
 * reinterpreting history from a newer policy.
 *
 * <p>Shelf life is advisory only and never generates a real expiry date. Actual lot/serial identity,
 * manufacture/expiry dates and receipt provenance remain batch-owner gates. Historical tracking-mode
 * changes require owner-approved migration and allocations, not construction of a new snapshot.
 * Actual variable-weight capture and stock movements also remain owner responsibilities.
 */
public record TrackingPolicy(
    UUID businessId,
    UUID variantId,
    UUID policyId,
    long version,
    ProductType productType,
    TrackingMode trackingMode,
    BaseKind baseKind,
    UnitPrecision basePrecision,
    boolean expiryRequired,
    Integer shelfLifeDays,
    int minimumRemainingDays,
    int nearExpiryDays,
    boolean variableWeight) {

  /** Advisory configuration default; the constructor never substitutes it for an explicit value. */
  public static final int DEFAULT_NEAR_EXPIRY_DAYS = 30;

  public TrackingPolicy {
    if (businessId == null || variantId == null || policyId == null || version < 0
        || productType == null || trackingMode == null || baseKind == null || basePrecision == null
        || (shelfLifeDays != null && shelfLifeDays <= 0)
        || minimumRemainingDays < 0 || nearExpiryDays < 0) {
      throw invalid();
    }
    if (expiryRequired && !trackingMode.tracksLots()) {
      throw invalid();
    }
    if (productType == ProductType.NON_STOCK_SERVICE
        && (trackingMode != TrackingMode.NONE || expiryRequired || shelfLifeDays != null
            || minimumRemainingDays != 0 || nearExpiryDays != 0 || variableWeight)) {
      throw invalid();
    }
    if (trackingMode.tracksSerials()
        && (baseKind != BaseKind.PIECE || basePrecision.fractionalAllowed())) {
      throw invalid();
    }
    if (variableWeight
        && (productType != ProductType.STOCKED_GOOD || baseKind != BaseKind.MASS
            || !basePrecision.fractionalAllowed() || basePrecision.precision() <= 0)) {
      throw invalid();
    }
  }

  /** Checks owner-loaded scope against the caller's expected scope; does not grant authorization. */
  public void requireScope(UUID expectedBusiness, UUID expectedVariant) {
    if (!businessId.equals(expectedBusiness) || !variantId.equals(expectedVariant)) {
      throw invalid();
    }
  }

  /**
   * Validates a positive base quantity without rounding, retaining {@link UnitPrecision} error codes.
   * The caller must first check scope with {@link #requireScope(UUID, UUID)}; serial allocation and
   * actual weight evidence are not established by quantity validation.
   */
  public void requireBaseQuantity(BigDecimal quantity) {
    basePrecision.requireQuantity(quantity);
  }

  public boolean tracksLots() {
    return trackingMode.tracksLots();
  }

  public boolean tracksSerials() {
    return trackingMode.tracksSerials();
  }

  @Override
  public String toString() {
    return "TrackingPolicy[redacted]";
  }

  private static CatalogValidationException invalid() {
    return new CatalogValidationException("INVALID_TRACKING_POLICY");
  }

  public enum ProductType {
    STOCKED_GOOD, NON_STOCK_SERVICE
  }

  public enum TrackingMode {
    NONE, LOT, SERIAL, LOT_AND_SERIAL;

    public boolean tracksLots() {
      return this == LOT || this == LOT_AND_SERIAL;
    }

    public boolean tracksSerials() {
      return this == SERIAL || this == LOT_AND_SERIAL;
    }
  }

  /** Explicit base-unit classification supplied by the catalog owner, never inferred from an ID. */
  public enum BaseKind {
    PIECE, MASS, VOLUME, LENGTH, PACK
  }
}