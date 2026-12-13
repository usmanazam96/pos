package com.pos.catalog.domain;

import java.math.BigDecimal;
import java.util.regex.Pattern;

/** Variant-local fixed packaging factors, never actual variable-weight conversions. */
public final class VariantUnitPolicy {

  private static final Pattern FACTOR = Pattern.compile("[0-9]{1,16}(\\.[0-9]{1,8})?");

  private VariantUnitPolicy() {
  }

  /** Validates the decimal string without trimming, coercion or rounding. */
  public static BigDecimal factor(String input) {
    if (input == null || input.length() > 25 || !FACTOR.matcher(input).matches()) {
      throw new CatalogValidationException("INVALID_CONVERSION");
    }
    var value = new BigDecimal(input);
    if (value.signum() <= 0) {
      throw new CatalogValidationException("INVALID_CONVERSION");
    }
    return value.stripTrailingZeros();
  }

  /** COUNT packaging may target a physical base only as a fixed whole-pack mapping. */
  public static void requireDimensions(
      String unitDimension, String baseDimension, boolean wholePackOnly) {
    var sameDimension = ("COUNT".equals(unitDimension) || isMeasuredDimension(unitDimension))
        && unitDimension.equals(baseDimension);
    var fixedPack = "COUNT".equals(unitDimension) && wholePackOnly
        && isMeasuredDimension(baseDimension);
    if (!sameDimension && !fixedPack) {
      throw new CatalogValidationException("INCOMPATIBLE_DIMENSION");
    }
  }

  /** Known uppercase physical codes require their canonical dimension; unknown codes imply none. */
  public static void requireCanonicalDimension(String code, String dimension) {
    var unit = measuredUnit(code);
    if (unit == null) {
      return;
    }
    var canonicalDimension = switch (unit) {
      case KILOGRAM, GRAM -> "MASS";
      case LITRE, MILLILITRE -> "VOLUME";
      case METRE, CENTIMETRE -> "LENGTH";
    };
    if (!canonicalDimension.equals(dimension)) {
      throw new CatalogValidationException("INCOMPATIBLE_DIMENSION");
    }
  }

  /** Checks canonical physical codes only; custom mappings still need separate dimension checks. */
  public static void requireMeasuredFactor(String unitCode, String baseCode, BigDecimal factor) {
    var unit = measuredUnit(unitCode);
    var base = measuredUnit(baseCode);
    if (unit == null || base == null) {
      return;
    }
    var expected = unit.convert(BigDecimal.ONE, base);
    if (factor == null || expected.compareTo(factor) != 0) {
      throw new CatalogValidationException("INVALID_CONVERSION");
    }
  }

  /** Normalized decimal output, including zero, without exponent notation. */
  public static String decimal(BigDecimal value) {
    return value.stripTrailingZeros().toPlainString();
  }

  private static boolean isMeasuredDimension(String dimension) {
    return "MASS".equals(dimension) || "VOLUME".equals(dimension) || "LENGTH".equals(dimension);
  }

  private static MeasuredUnit measuredUnit(String code) {
    if (code == null) {
      return null;
    }
    return switch (code) {
      case "KG" -> MeasuredUnit.KILOGRAM;
      case "G" -> MeasuredUnit.GRAM;
      case "L" -> MeasuredUnit.LITRE;
      case "ML" -> MeasuredUnit.MILLILITRE;
      case "M" -> MeasuredUnit.METRE;
      case "CM" -> MeasuredUnit.CENTIMETRE;
      default -> null;
    };
  }
}