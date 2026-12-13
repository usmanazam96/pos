package com.pos.catalog.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Owner-loaded selling-unit price; null branch means default and null end means unbounded. */
public record PricePeriod(
    UUID businessId,
    UUID variantId,
    UUID unitId,
    UUID tierId,
    UUID branchId,
    UUID priceId,
    long version,
    BigDecimal unitPrice,
    boolean taxInclusive,
    Instant validFrom,
    Instant validUntil) {

  public PricePeriod {
    if (businessId == null || variantId == null || unitId == null || tierId == null
        || priceId == null || version < 0) {
      throw new CatalogValidationException("INVALID_PRICE");
    }
    requireUnitPrice(unitPrice);
    if (validFrom == null || (validUntil != null && !validUntil.isAfter(validFrom))) {
      throw new CatalogValidationException("INVALID_PRICE_PERIOD");
    }
  }

  public boolean activeAt(Instant at) {
    Objects.requireNonNull(at, "at");
    return !at.isBefore(validFrom) && (validUntil == null || at.isBefore(validUntil));
  }

  /** Pure half-open range check, not a replacement for serialized writes and DB exclusions. */
  public boolean overlaps(PricePeriod other) {
    Objects.requireNonNull(other, "other");
    return businessId.equals(other.businessId) && variantId.equals(other.variantId)
        && unitId.equals(other.unitId) && tierId.equals(other.tierId)
        && Objects.equals(branchId, other.branchId)
        && (validUntil == null || other.validFrom.isBefore(validUntil))
        && (other.validUntil == null || validFrom.isBefore(other.validUntil));
  }

  static BigDecimal requireUnitPrice(BigDecimal price) {
    if (price == null) {
      throw new CatalogValidationException("INVALID_PRICE");
    }
    if (price.signum() < 0) {
      throw new CatalogValidationException("NEGATIVE_PRICE");
    }
    var significant = price.stripTrailingZeros();
    if (significant.scale() > 8) {
      throw new CatalogValidationException("EXCESS_PRICE_PRECISION");
    }
    if ((long) significant.precision() - significant.scale() > 16) {
      throw new CatalogValidationException("PRICE_OUT_OF_RANGE");
    }
    return price;
  }

  @Override
  public String toString() {
    return "PricePeriod[redacted]";
  }
}