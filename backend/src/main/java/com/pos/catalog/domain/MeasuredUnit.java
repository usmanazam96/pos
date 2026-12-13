package com.pos.catalog.domain;

import java.math.BigDecimal;
import java.math.MathContext;

/** Global physical conversions only; pack/count mappings belong to an individual variant. */
public enum MeasuredUnit {
  KILOGRAM(Dimension.MASS, "1", 3),
  GRAM(Dimension.MASS, "0.001", 0),
  LITRE(Dimension.VOLUME, "1", 3),
  MILLILITRE(Dimension.VOLUME, "0.001", 0),
  METRE(Dimension.LENGTH, "1", 3),
  CENTIMETRE(Dimension.LENGTH, "0.01", 1);

  private final Dimension dimension;
  private final BigDecimal canonicalFactor;
  private final UnitPrecision defaultPrecision;

  MeasuredUnit(Dimension dimension, String canonicalFactor, int precision) {
    this.dimension = dimension;
    this.canonicalFactor = new BigDecimal(canonicalFactor);
    this.defaultPrecision = new UnitPrecision(precision, true);
  }

  public BigDecimal convert(BigDecimal quantity, MeasuredUnit target) {
    if (target == null || dimension != target.dimension) {
      throw new CatalogValidationException("INCOMPATIBLE_DIMENSION");
    }
    defaultPrecision.requireQuantity(quantity);
    var converted = quantity.multiply(canonicalFactor).divide(target.canonicalFactor, MathContext.UNLIMITED);
    return target.defaultPrecision.requireQuantity(converted);
  }

  public enum Dimension { MASS, VOLUME, LENGTH }
}