package com.pos.catalog.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class MeasuredUnitTest {

  @ParameterizedTest
  @CsvSource({"GRAM, 750, KILOGRAM, 0.750", "KILOGRAM, 0.750, GRAM, 750",
      "MILLILITRE, 250, LITRE, 0.250", "LITRE, 0.250, MILLILITRE, 250",
      "CENTIMETRE, 12.5, METRE, 0.125", "METRE, 0.125, CENTIMETRE, 12.5",
      "KILOGRAM, 1.000, KILOGRAM, 1"})
  void convertsExactly(String source, String quantity, String target, String expected) {
    var result = MeasuredUnit.valueOf(source).convert(new BigDecimal(quantity), MeasuredUnit.valueOf(target));
    assertEquals(0, result.compareTo(new BigDecimal(expected)));
  }

  @ParameterizedTest
  @CsvSource({"KILOGRAM, LITRE", "GRAM, METRE", "LITRE, CENTIMETRE"})
  void rejectsCrossDimensionConversion(String source, String target) {
    var failure = assertThrows(CatalogValidationException.class,
        () -> MeasuredUnit.valueOf(source).convert(BigDecimal.ONE, MeasuredUnit.valueOf(target)));
    assertEquals("INCOMPATIBLE_DIMENSION", failure.code());
  }

  @Test
  void equivalentRiceEntriesRetainExactQuantity() {
    var kg = MeasuredUnit.GRAM.convert(new BigDecimal("750"), MeasuredUnit.KILOGRAM);
    assertEquals(0, kg.compareTo(new BigDecimal("0.750")));
    assertEquals(0, kg.multiply(new BigDecimal("320")).compareTo(new BigDecimal("240")));
  }

  @Test
  void rejectsMissingUnitAndExcessPrecision() {
    assertThrows(CatalogValidationException.class, () -> MeasuredUnit.GRAM.convert(BigDecimal.ONE, null));
    assertThrows(CatalogValidationException.class,
        () -> MeasuredUnit.KILOGRAM.convert(new BigDecimal("0.0001"), MeasuredUnit.GRAM));
  }
}