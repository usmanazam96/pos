package com.pos.catalog.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class UnitPrecisionTest {

  @ParameterizedTest
  @ValueSource(ints = {-1, 7, Integer.MAX_VALUE})
  void rejectsUnsupportedPrecision(int precision) {
    assertThrows(CatalogValidationException.class, () -> new UnitPrecision(precision, true));
  }

  @ParameterizedTest
  @CsvSource({"0, INVALID_CONVERSION", "-1, INVALID_CONVERSION",
      "0.0001, EXCESS_QUANTITY_PRECISION", "100000000000000, QUANTITY_OUT_OF_RANGE",
      "1E+100, QUANTITY_OUT_OF_RANGE"})
  void rejectsInvalidQuantityWithoutRounding(String quantity, String code) {
    var failure = assertThrows(CatalogValidationException.class,
        () -> new UnitPrecision(3, true).requireQuantity(new BigDecimal(quantity)));
    assertEquals(code, failure.code());
  }

  @Test
  void rejectsMissingQuantity() {
    assertThrows(CatalogValidationException.class, () -> new UnitPrecision(3, true).requireQuantity(null));
  }

  @Test
  void preservesEnteredScaleAndAcceptsTrailingZeros() {
    var entered = new BigDecimal("0.7500000");
    assertSame(entered, new UnitPrecision(3, true).requireQuantity(entered));
    assertEquals(new BigDecimal("2.000"),
        new UnitPrecision(0, false).requireQuantity(new BigDecimal("2.000")));
  }

  @Test
  void fractionalFlagOverridesPrecision() {
    assertThrows(CatalogValidationException.class,
        () -> new UnitPrecision(6, false).requireQuantity(new BigDecimal("0.5")));
  }

  @Test
  void acceptsExactStorageBoundaryAndSmallestQuantity() {
    var policy = new UnitPrecision(6, true);
    policy.requireQuantity(new BigDecimal("99999999999999.999999"));
    policy.requireQuantity(new BigDecimal("0.000001"));
    assertThrows(CatalogValidationException.class,
        () -> policy.requireQuantity(new BigDecimal("0.0000001")));
  }
}