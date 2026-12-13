package com.pos.catalog.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.pos.catalog.domain.ConversionPolicy.UnitMapping;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ConversionPolicyTest {

  private static final UUID BUSINESS = UUID.fromString("00000000-0000-0000-0000-000000000001");
  private static final UUID VARIANT = UUID.fromString("00000000-0000-0000-0000-000000000002");
  private static final UUID BASE_UNIT = UUID.fromString("00000000-0000-0000-0000-000000000003");
  private static final UUID PACK = UUID.fromString("00000000-0000-0000-0000-000000000004");
  private static final UUID CARTON = UUID.fromString("00000000-0000-0000-0000-000000000005");
  private static final UnitPrecision INTEGER = new UnitPrecision(0, false);
  private static final UnitPrecision FRACTIONAL = new UnitPrecision(6, true);

  @Test
  void convertsCartonsToPacksExactlyThroughOneBase() {
    var carton = mapping(BUSINESS, VARIANT, CARTON, "72", INTEGER, INTEGER, true);
    var pack = mapping(BUSINESS, VARIANT, PACK, "6", INTEGER, INTEGER, true);
    var result = ConversionPolicy.betweenUnits(BUSINESS, VARIANT, carton, pack, new BigDecimal("2"));
    assertEquals(0, new BigDecimal("24").compareTo(result.quantity()));
    assertEquals(0, new BigDecimal("144").compareTo(result.baseQuantity()));
  }

  @Test
  void rejectsNonTerminatingOrForbiddenFractionalTargetsWithoutRounding() {
    var piece = mapping(BUSINESS, VARIANT, PACK, "1", INTEGER, INTEGER, false);
    var thirds = mapping(BUSINESS, VARIANT, CARTON, "3", FRACTIONAL, INTEGER, false);
    assertEquals("EXCESS_QUANTITY_PRECISION", assertThrows(CatalogValidationException.class,
        () -> ConversionPolicy.betweenUnits(BUSINESS, VARIANT, piece, thirds, BigDecimal.ONE)).code());
    var whole = mapping(BUSINESS, VARIANT, CARTON, "2", FRACTIONAL, INTEGER, true);
    assertEquals("EXCESS_QUANTITY_PRECISION", assertThrows(CatalogValidationException.class,
        () -> ConversionPolicy.betweenUnits(BUSINESS, VARIANT, piece, whole, BigDecimal.ONE)).code());
    var halves = mapping(BUSINESS, VARIANT, CARTON, "2", FRACTIONAL, INTEGER, false);
    assertEquals(0, new BigDecimal("0.5").compareTo(ConversionPolicy.betweenUnits(BUSINESS, VARIANT, piece, halves, BigDecimal.ONE).quantity()));
    assertThrows(CatalogValidationException.class, () -> ConversionPolicy.betweenUnits(BUSINESS, VARIANT, piece,
        mapping(UUID.randomUUID(), VARIANT, CARTON, "2", INTEGER, INTEGER, false), BigDecimal.ONE));
  }

  @Test
  void cartonAndPacksUseOneBaseQuantityPool() {
    var carton = mapping(BUSINESS, VARIANT, CARTON, "72", INTEGER, INTEGER, false);
    var pack = mapping(BUSINESS, VARIANT, PACK, "6", INTEGER, INTEGER, false);
    ConversionPolicy.requirePackEdge(carton, pack, new BigDecimal("12"));
    var received = ConversionPolicy.toBase(BUSINESS, VARIANT, carton, BigDecimal.ONE);
    var sold = ConversionPolicy.toBase(BUSINESS, VARIANT, pack, new BigDecimal("2"));
    assertEquals(0, received.baseQuantity().compareTo(new BigDecimal("72")));
    assertEquals(0, received.baseQuantity().subtract(sold.baseQuantity()).subtract(new BigDecimal("3"))
        .compareTo(new BigDecimal("57")));
  }

  @Test
  void rejectsFractionalSealedPacksEvenWithFractionalUnit() {
    var pack = mapping(BUSINESS, VARIANT, PACK, "6", FRACTIONAL, INTEGER, true);
    assertThrows(CatalogValidationException.class,
        () -> ConversionPolicy.toBase(BUSINESS, VARIANT, pack, new BigDecimal("0.5")));
    ConversionPolicy.toBase(BUSINESS, VARIANT, pack, new BigDecimal("2.000"));
  }

  @Test
  void validatesConvertedBasePrecisionAndOverflow() {
    var fractionalPieces = mapping(BUSINESS, VARIANT, PACK, "0.5", INTEGER, INTEGER, false);
    assertThrows(CatalogValidationException.class,
        () -> ConversionPolicy.toBase(BUSINESS, VARIANT, fractionalPieces, BigDecimal.ONE));
    ConversionPolicy.toBase(BUSINESS, VARIANT, fractionalPieces, new BigDecimal("2"));
    var largeFactor = mapping(BUSINESS, VARIANT, PACK, "100000000000000", INTEGER, INTEGER, false);
    var failure = assertThrows(CatalogValidationException.class,
        () -> ConversionPolicy.toBase(BUSINESS, VARIANT, largeFactor, BigDecimal.ONE));
    assertEquals("QUANTITY_OUT_OF_RANGE", failure.code());
  }

  @ParameterizedTest
  @ValueSource(strings = {"0", "-1", "0.000000001", "10000000000000000"})
  void rejectsInvalidFactors(String factor) {
    assertThrows(CatalogValidationException.class,
        () -> mapping(BUSINESS, VARIANT, PACK, factor, INTEGER, INTEGER, false));
  }

  @Test
  void acceptsFactorStorageBoundaryWithoutRounding() {
    mapping(BUSINESS, VARIANT, PACK, "9999999999999999.99999999", INTEGER, INTEGER, false);
    mapping(BUSINESS, VARIANT, PACK, "0.0000000100", INTEGER, FRACTIONAL, false);
  }

  @Test
  void rejectsScopeSubstitutionAndMissingMapping() {
    var mapping = mapping(BUSINESS, VARIANT, PACK, "6", INTEGER, INTEGER, false);
    assertThrows(CatalogValidationException.class,
        () -> ConversionPolicy.toBase(PACK, VARIANT, mapping, BigDecimal.ONE));
    assertThrows(CatalogValidationException.class,
        () -> ConversionPolicy.toBase(BUSINESS, PACK, mapping, BigDecimal.ONE));
    assertThrows(CatalogValidationException.class,
        () -> ConversionPolicy.toBase(BUSINESS, VARIANT, null, BigDecimal.ONE));
  }

  @Test
  void rejectsMismatchedPackHierarchy() {
    var carton = mapping(BUSINESS, VARIANT, CARTON, "72", INTEGER, INTEGER, false);
    var pack = mapping(BUSINESS, VARIANT, PACK, "6", INTEGER, INTEGER, false);
    assertThrows(CatalogValidationException.class,
        () -> ConversionPolicy.requirePackEdge(carton, pack, new BigDecimal("10")));
    assertThrows(CatalogValidationException.class,
        () -> ConversionPolicy.requirePackEdge(carton, pack, new BigDecimal("12.5")));
    assertThrows(CatalogValidationException.class,
        () -> ConversionPolicy.requirePackEdge(carton, carton, BigDecimal.ONE));
    var otherVariant = mapping(BUSINESS, PACK, PACK, "6", INTEGER, INTEGER, false);
    assertThrows(CatalogValidationException.class,
        () -> ConversionPolicy.requirePackEdge(carton, otherVariant, new BigDecimal("12")));
    var otherBusiness = mapping(PACK, VARIANT, PACK, "6", INTEGER, INTEGER, false);
    assertThrows(CatalogValidationException.class,
        () -> ConversionPolicy.requirePackEdge(carton, otherBusiness, new BigDecimal("12")));
  }

  @Test
  void baseUnitMappingMustBeIdentity() {
    assertThrows(CatalogValidationException.class,
        () -> mapping(BUSINESS, VARIANT, BASE_UNIT, "2", INTEGER, INTEGER, false));
    assertThrows(CatalogValidationException.class,
        () -> mapping(BUSINESS, VARIANT, BASE_UNIT, "1", FRACTIONAL, INTEGER, false));
    mapping(BUSINESS, VARIANT, BASE_UNIT, "1.000", INTEGER, INTEGER, false);
  }

  @Test
  void requiresCompleteMappingIdentityAndVersion() {
    assertThrows(CatalogValidationException.class,
        () -> mapping(null, VARIANT, PACK, "6", INTEGER, INTEGER, false));
    assertThrows(CatalogValidationException.class,
        () -> new UnitMapping(BUSINESS, VARIANT, null, 0, PACK, BASE_UNIT,
            INTEGER, INTEGER, BigDecimal.ONE, false));
    assertThrows(CatalogValidationException.class,
        () -> new UnitMapping(BUSINESS, VARIANT, PACK, -1, PACK, BASE_UNIT,
            INTEGER, INTEGER, BigDecimal.ONE, false));
  }

  @Test
  void snapshotPreservesOriginalInputAndCapturedMapping() {
    var original = mapping(BUSINESS, VARIANT, PACK, "6.000", INTEGER, INTEGER, false);
    var captured = ConversionPolicy.toBase(BUSINESS, VARIANT, original, new BigDecimal("2.00"));
    var later = new UnitMapping(BUSINESS, VARIANT, CARTON, 4, PACK, BASE_UNIT,
        INTEGER, INTEGER, new BigDecimal("12"), false);
    ConversionPolicy.toBase(BUSINESS, VARIANT, later, new BigDecimal("2"));
    assertEquals(BUSINESS, captured.businessId());
    assertEquals(VARIANT, captured.variantId());
    assertEquals(PACK, captured.mappingId());
    assertEquals(3, captured.mappingVersion());
    assertEquals(PACK, captured.unitId());
    assertEquals(BASE_UNIT, captured.baseUnitId());
    assertEquals(new BigDecimal("2.00"), captured.quantity());
    assertEquals(new BigDecimal("6.000"), captured.baseFactor());
    assertEquals(0, captured.baseQuantity().compareTo(new BigDecimal("12")));
  }

  private static UnitMapping mapping(UUID business, UUID variant, UUID unit, String factor,
      UnitPrecision precision, UnitPrecision basePrecision, boolean wholePackOnly) {
    return new UnitMapping(business, variant, unit, 3, unit, BASE_UNIT, precision, basePrecision,
        new BigDecimal(factor), wholePackOnly);
  }
}
