package com.pos.catalog.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class VariantUnitPolicyTest {

  @ParameterizedTest
  @CsvSource({"0.00000001, 0.00000001", "9999999999999999.99999999, 9999999999999999.99999999",
      "1.23000000, 1.23", "1000, 1000", "0000000000000001.00000000, 1",
      "0000000000000000.00000001, 0.00000001"})
  void acceptsBoundariesAndNormalizesFactors(String input, String expected) {
    assertEquals(new BigDecimal(expected).stripTrailingZeros(), VariantUnitPolicy.factor(input));
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"", "0", "0.00000000", "-1", "+1", "1e3", "1E+3", " 1", "1 ",
      "1\n", "1\r\n", "1\t", ".1", "1.", "1,5", "1_000", "NaN", "Infinity", "\u0661", "\uff11",
      "10000000000000000", "00000000000000001", "0.000000001", "1.000000000",
      "9999999999999999.999999999", "99999999999999999.9999999"})
  void rejectsMalformedZeroOverflowAndExcessPrecision(String input) {
    var failure = assertThrows(CatalogValidationException.class, () -> VariantUnitPolicy.factor(input));
    assertEquals("INVALID_CONVERSION", failure.code());
  }

  @ParameterizedTest
  @ValueSource(strings = {"COUNT", "MASS", "VOLUME", "LENGTH"})
  void acceptsMatchingKnownDimensions(String dimension) {
    VariantUnitPolicy.requireDimensions(dimension, dimension, false);
    VariantUnitPolicy.requireDimensions(dimension, dimension, true);
  }

  @ParameterizedTest
  @ValueSource(strings = {"MASS", "VOLUME", "LENGTH"})
  void countPackagingRequiresWholePacksAndCannotBeReversed(String dimension) {
    VariantUnitPolicy.requireDimensions("COUNT", dimension, true);
    var fractionalPack = assertThrows(CatalogValidationException.class,
        () -> VariantUnitPolicy.requireDimensions("COUNT", dimension, false));
    assertEquals("INCOMPATIBLE_DIMENSION", fractionalPack.code());
    for (var wholePackOnly : new boolean[] {false, true}) {
      var reversed = assertThrows(CatalogValidationException.class,
          () -> VariantUnitPolicy.requireDimensions(dimension, "COUNT", wholePackOnly));
      assertEquals("INCOMPATIBLE_DIMENSION", reversed.code());
    }
  }

  @ParameterizedTest
  @CsvSource({"MASS, VOLUME", "VOLUME, MASS", "MASS, LENGTH", "LENGTH, MASS",
      "VOLUME, LENGTH", "LENGTH, VOLUME", "OTHER, OTHER", "mass, mass", "COUNT, OTHER",
      "OTHER, COUNT", ", MASS", "MASS,", ","})
  void rejectsMixedPhysicalUnknownAndMissingDimensions(String unit, String base) {
    for (var wholePackOnly : new boolean[] {false, true}) {
      var failure = assertThrows(CatalogValidationException.class,
          () -> VariantUnitPolicy.requireDimensions(unit, base, wholePackOnly));
      assertEquals("INCOMPATIBLE_DIMENSION", failure.code());
    }
  }

  @ParameterizedTest
  @CsvSource({"KG, MASS", "G, MASS", "L, VOLUME", "ML, VOLUME", "M, LENGTH", "CM, LENGTH"})
  void acceptsCanonicalPhysicalDimensions(String code, String dimension) {
    VariantUnitPolicy.requireCanonicalDimension(code, dimension);
  }

  @ParameterizedTest
  @CsvSource({"KG, MASS", "G, MASS", "L, VOLUME", "ML, VOLUME", "M, LENGTH", "CM, LENGTH"})
  void rejectsIncorrectAndMissingCanonicalDimensions(String code, String canonicalDimension) {
    for (var dimension : new String[] {"COUNT", "MASS", "VOLUME", "LENGTH", "OTHER", "mass", "", null}) {
      if (!canonicalDimension.equals(dimension)) {
        var failure = assertThrows(CatalogValidationException.class,
            () -> VariantUnitPolicy.requireCanonicalDimension(code, dimension));
        assertEquals("INCOMPATIBLE_DIMENSION", failure.code());
      }
    }
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = {"BAG", "BOX", "CUSTOM", "kg", "g", "l", "ml", "m", "cm", "KILOGRAM", ""})
  void doesNotInferCanonicalDimensionsForUnknownCodes(String code) {
    for (var dimension : new String[] {"COUNT", "MASS", "VOLUME", "LENGTH", "OTHER", "", null}) {
      VariantUnitPolicy.requireCanonicalDimension(code, dimension);
    }
  }

  @ParameterizedTest
  @CsvSource({"G, KG, 0.001", "KG, G, 1000", "ML, L, 0.001", "L, ML, 1000",
      "CM, M, 0.01", "M, CM, 100", "KG, KG, 1.000", "G, G, 1", "L, L, 1",
      "ML, ML, 1", "M, M, 1", "CM, CM, 1"})
  void requiresExactCanonicalFactorsIgnoringScale(String unit, String base, String factor) {
    VariantUnitPolicy.requireMeasuredFactor(unit, base, new BigDecimal(factor));
  }

  @ParameterizedTest
  @CsvSource({"G, KG, 1000", "KG, G, 0.001", "ML, L, 0.01", "L, ML, 100",
      "CM, M, 0.001", "M, CM, 1000", "KG, KG, 2", "G, KG, 0.00100001",
      "G, KG, 0", "G, KG, -0.001"})
  void rejectsWrongPhysicalFactors(String unit, String base, String factor) {
    var failure = assertThrows(CatalogValidationException.class,
        () -> VariantUnitPolicy.requireMeasuredFactor(unit, base, new BigDecimal(factor)));
    assertEquals("INVALID_CONVERSION", failure.code());
  }

  @Test
  void rejectsMissingKnownPhysicalFactor() {
    var failure = assertThrows(CatalogValidationException.class,
        () -> VariantUnitPolicy.requireMeasuredFactor("G", "KG", null));
    assertEquals("INVALID_CONVERSION", failure.code());
  }

  @ParameterizedTest
  @CsvSource({"KG, L", "ML, G", "M, KG", "G, CM", "L, M", "CM, ML"})
  void rejectsKnownIncompatiblePhysicalCodes(String unit, String base) {
    var failure = assertThrows(CatalogValidationException.class,
        () -> VariantUnitPolicy.requireMeasuredFactor(unit, base, BigDecimal.ONE));
    assertEquals("INCOMPATIBLE_DIMENSION", failure.code());
  }

  @ParameterizedTest
  @CsvSource({"BAG, KG", "KG, BAG", "BOX, BAG", "CUSTOM, CUSTOM", "kg, G", "G, kg",
      "KILOGRAM, G", ", KG", "KG,"})
  void doesNotInferGlobalFactorsForUnknownCodes(String unit, String base) {
    VariantUnitPolicy.requireMeasuredFactor(unit, base, new BigDecimal("12.5"));
  }

  @Test
  void customPackagingStillRequiresSeparateDimensionChecks() {
    var factor = VariantUnitPolicy.factor("25");
    VariantUnitPolicy.requireMeasuredFactor("BAG", "KG", factor);
    VariantUnitPolicy.requireDimensions("COUNT", "MASS", true);
    var failure = assertThrows(CatalogValidationException.class,
        () -> VariantUnitPolicy.requireDimensions("COUNT", "MASS", false));
    assertEquals("INCOMPATIBLE_DIMENSION", failure.code());
    VariantUnitPolicy.requireMeasuredFactor("SCOOP", "ML", factor);
    var mixed = assertThrows(CatalogValidationException.class,
        () -> VariantUnitPolicy.requireDimensions("MASS", "VOLUME", true));
    assertEquals("INCOMPATIBLE_DIMENSION", mixed.code());
  }

  @ParameterizedTest
  @CsvSource({"0, 0", "0.00000000, 0", "-0.00, 0", "0E+8, 0", "1E+3, 1000",
      "1E-8, 0.00000001", "1.230000, 1.23", "-12.500, -12.5",
      "9999999999999999.99999999, 9999999999999999.99999999"})
  void formatsNormalizedPlainDecimals(String input, String expected) {
    assertEquals(expected, VariantUnitPolicy.decimal(new BigDecimal(input)));
  }
}