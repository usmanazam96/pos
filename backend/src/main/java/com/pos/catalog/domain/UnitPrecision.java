package com.pos.catalog.domain;

import java.math.BigDecimal;

/** Positive document quantities, not signed inventory movements; validation never rounds. */
public record UnitPrecision(int precision, boolean fractionalAllowed) {

  public UnitPrecision {
    if (precision < 0 || precision > 6) {
      throw new CatalogValidationException("INVALID_CONVERSION");
    }
  }

  public BigDecimal requireQuantity(BigDecimal quantity) {
    if (quantity == null || quantity.signum() <= 0) {
      throw new CatalogValidationException("INVALID_CONVERSION");
    }
    var significant = quantity.stripTrailingZeros();
    if (significant.scale() > (fractionalAllowed ? precision : 0)) {
      throw new CatalogValidationException("EXCESS_QUANTITY_PRECISION");
    }
    if ((long) significant.precision() - significant.scale() > 14) {
      throw new CatalogValidationException("QUANTITY_OUT_OF_RANGE");
    }
    return quantity;
  }
}