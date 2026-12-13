package com.pos.catalog.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pos.catalog.domain.TrackingPolicy.BaseKind;
import com.pos.catalog.domain.TrackingPolicy.ProductType;
import com.pos.catalog.domain.TrackingPolicy.TrackingMode;
import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class TrackingPolicyTest {

  private static final UUID BUSINESS = UUID.fromString("00000000-0000-0000-0000-000000000001");
  private static final UUID VARIANT = UUID.fromString("00000000-0000-0000-0000-000000000002");
  private static final UUID POLICY = UUID.fromString("00000000-0000-0000-0000-000000000003");
  private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000004");
  private static final UnitPrecision INTEGER = new UnitPrecision(0, false);
  private static final UnitPrecision FRACTIONAL = new UnitPrecision(6, true);

  @ParameterizedTest
  @CsvSource({"NONE, false, false", "LOT, true, false", "SERIAL, false, true",
      "LOT_AND_SERIAL, true, true"})
  void trackingModesExposeIndependentCapabilities(TrackingMode mode, boolean lots, boolean serials) {
    var policy = policy(ProductType.STOCKED_GOOD, mode, BaseKind.PIECE, INTEGER,
        false, null, 0, 30, false);
    assertEquals(lots, mode.tracksLots());
    assertEquals(serials, mode.tracksSerials());
    assertEquals(lots, policy.tracksLots());
    assertEquals(serials, policy.tracksSerials());
  }

  @ParameterizedTest
  @EnumSource(BaseKind.class)
  void acceptsExplicitOwnerSuppliedBaseKind(BaseKind kind) {
    var policy = policy(ProductType.STOCKED_GOOD, TrackingMode.NONE, kind, INTEGER,
        false, null, 0, 0, false);
    assertEquals(kind, policy.baseKind());
    policy.requireBaseQuantity(BigDecimal.ONE);
  }

  @Test
  void requiresCompleteIdentity() {
    assertInvalid(() -> new TrackingPolicy(null, VARIANT, POLICY, 0, ProductType.STOCKED_GOOD,
        TrackingMode.NONE, BaseKind.PIECE, INTEGER, false, null, 0, 0, false));
    assertInvalid(() -> new TrackingPolicy(BUSINESS, null, POLICY, 0, ProductType.STOCKED_GOOD,
        TrackingMode.NONE, BaseKind.PIECE, INTEGER, false, null, 0, 0, false));
    assertInvalid(() -> new TrackingPolicy(BUSINESS, VARIANT, null, 0, ProductType.STOCKED_GOOD,
        TrackingMode.NONE, BaseKind.PIECE, INTEGER, false, null, 0, 0, false));
  }

  @ParameterizedTest
  @ValueSource(longs = {-1, Long.MIN_VALUE})
  void rejectsNegativeVersion(long version) {
    assertInvalid(() -> new TrackingPolicy(BUSINESS, VARIANT, POLICY, version,
        ProductType.STOCKED_GOOD, TrackingMode.NONE, BaseKind.PIECE, INTEGER,
        false, null, 0, 0, false));
  }

  @ParameterizedTest
  @ValueSource(longs = {0, Long.MAX_VALUE})
  void acceptsNaturalVersionBounds(long version) {
    var policy = new TrackingPolicy(BUSINESS, VARIANT, POLICY, version,
        ProductType.STOCKED_GOOD, TrackingMode.NONE, BaseKind.PIECE, INTEGER,
        false, null, 0, 0, false);
    assertEquals(version, policy.version());
  }

  @Test
  void requiresTypeModeKindAndPrecision() {
    assertInvalid(() -> policy(null, TrackingMode.NONE, BaseKind.PIECE, INTEGER,
        false, null, 0, 0, false));
    assertInvalid(() -> policy(ProductType.STOCKED_GOOD, null, BaseKind.PIECE, INTEGER,
        false, null, 0, 0, false));
    assertInvalid(() -> policy(ProductType.STOCKED_GOOD, TrackingMode.NONE, null, INTEGER,
        false, null, 0, 0, false));
    assertInvalid(() -> policy(ProductType.STOCKED_GOOD, TrackingMode.NONE, BaseKind.PIECE, null,
        false, null, 0, 0, false));
  }

  @ParameterizedTest
  @ValueSource(ints = {-1, Integer.MIN_VALUE})
  void rejectsNegativeDaySettings(int days) {
    assertInvalid(() -> policy(ProductType.STOCKED_GOOD, TrackingMode.LOT, BaseKind.MASS, FRACTIONAL,
        true, null, days, 0, false));
    assertInvalid(() -> policy(ProductType.STOCKED_GOOD, TrackingMode.LOT, BaseKind.MASS, FRACTIONAL,
        true, null, 0, days, false));
  }

  @ParameterizedTest
  @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
  void rejectsNonpositiveOptionalShelfLife(int days) {
    assertInvalid(() -> policy(ProductType.STOCKED_GOOD, TrackingMode.LOT, BaseKind.MASS, FRACTIONAL,
        false, days, 0, 0, false));
  }

  @Test
  void shelfLifeIsOptionalAdvisoryWithoutRelationshipLimits() {
    var withoutShelfLife = policy(ProductType.STOCKED_GOOD, TrackingMode.LOT, BaseKind.MASS,
        FRACTIONAL, true, null, Integer.MAX_VALUE, Integer.MAX_VALUE, false);
    assertNull(withoutShelfLife.shelfLifeDays());
    var shortShelfLife = policy(ProductType.STOCKED_GOOD, TrackingMode.LOT, BaseKind.MASS,
        FRACTIONAL, true, 1, Integer.MAX_VALUE, Integer.MAX_VALUE, false);
    assertEquals(Integer.valueOf(1), shortShelfLife.shelfLifeDays());
    assertEquals(Integer.MAX_VALUE, shortShelfLife.minimumRemainingDays());
    assertEquals(Integer.MAX_VALUE, shortShelfLife.nearExpiryDays());
    var longShelfLife = policy(ProductType.STOCKED_GOOD, TrackingMode.LOT, BaseKind.MASS,
        FRACTIONAL, false, Integer.MAX_VALUE, 0, 0, false);
    assertEquals(Integer.valueOf(Integer.MAX_VALUE), longShelfLife.shelfLifeDays());
  }

  @Test
  void advisorySettingsDoNotImplicitlyEnableExpiryOrLots() {
    var policy = policy(ProductType.STOCKED_GOOD, TrackingMode.NONE, BaseKind.MASS,
        FRACTIONAL, false, 7, 14, 30, false);
    assertFalse(policy.expiryRequired());
    assertFalse(policy.tracksLots());
  }

  @ParameterizedTest
  @EnumSource(value = TrackingMode.class, names = {"NONE", "SERIAL"})
  void expiryRequiresLots(TrackingMode mode) {
    assertInvalid(() -> policy(ProductType.STOCKED_GOOD, mode, BaseKind.PIECE, INTEGER,
        true, null, 0, 30, false));
  }

  @Test
  void lotTrackedMeasuredMassAllowsExpiryAndVariableWeight() {
    var policy = policy(ProductType.STOCKED_GOOD, TrackingMode.LOT, BaseKind.MASS,
        new UnitPrecision(3, true), true, 90, 7, 30, true);
    policy.requireScope(BUSINESS, VARIANT);
    policy.requireBaseQuantity(new BigDecimal("0.750000"));
    assertCode("EXCESS_QUANTITY_PRECISION",
        () -> policy.requireBaseQuantity(new BigDecimal("0.7501")));
    assertTrue(policy.tracksLots());
    assertFalse(policy.tracksSerials());
    assertTrue(policy.expiryRequired());
    assertTrue(policy.variableWeight());
  }

  @Test
  void serviceHasNoStockTrackingSettings() {
    var policy = policy(ProductType.NON_STOCK_SERVICE, TrackingMode.NONE, BaseKind.PIECE,
        INTEGER, false, null, 0, 0, false);
    assertEquals(ProductType.NON_STOCK_SERVICE, policy.productType());
    assertFalse(policy.tracksLots());
    assertFalse(policy.tracksSerials());
    assertFalse(policy.variableWeight());
    policy.requireBaseQuantity(BigDecimal.ONE);
  }

  @ParameterizedTest
  @EnumSource(value = TrackingMode.class, names = "NONE", mode = EnumSource.Mode.EXCLUDE)
  void serviceRejectsEveryStockTrackingMode(TrackingMode mode) {
    assertInvalid(() -> policy(ProductType.NON_STOCK_SERVICE, mode, BaseKind.PIECE, INTEGER,
        false, null, 0, 0, false));
  }

  @Test
  void serviceRejectsExpiryAdvisoryAndWarningSettings() {
    assertInvalid(() -> policy(ProductType.NON_STOCK_SERVICE, TrackingMode.NONE, BaseKind.PIECE,
        INTEGER, true, null, 0, 0, false));
    assertInvalid(() -> policy(ProductType.NON_STOCK_SERVICE, TrackingMode.NONE, BaseKind.PIECE,
        INTEGER, false, 1, 0, 0, false));
    assertInvalid(() -> policy(ProductType.NON_STOCK_SERVICE, TrackingMode.NONE, BaseKind.PIECE,
        INTEGER, false, null, 1, 0, false));
    assertInvalid(() -> policy(ProductType.NON_STOCK_SERVICE, TrackingMode.NONE, BaseKind.PIECE,
        INTEGER, false, null, 0, 30, false));
  }

  @Test
  void serviceRejectsOtherwiseValidVariableWeightConfiguration() {
    assertInvalid(() -> policy(ProductType.NON_STOCK_SERVICE, TrackingMode.NONE, BaseKind.MASS,
        FRACTIONAL, false, null, 0, 0, true));
  }

  @ParameterizedTest
  @EnumSource(value = TrackingMode.class, names = {"SERIAL", "LOT_AND_SERIAL"})
  void serialModesRequireExplicitIntegerEntryEvenAtZeroPrecision(TrackingMode mode) {
    assertInvalid(() -> policy(ProductType.STOCKED_GOOD, mode, BaseKind.PIECE,
        new UnitPrecision(0, true), false, null, 0, 30, false));
    assertInvalid(() -> policy(ProductType.STOCKED_GOOD, mode, BaseKind.PIECE,
        FRACTIONAL, false, null, 0, 30, false));
  }

  @ParameterizedTest
  @EnumSource(value = BaseKind.class, names = "PIECE", mode = EnumSource.Mode.EXCLUDE)
  void serialModesRejectNonPieceBaseKinds(BaseKind kind) {
    for (var mode : new TrackingMode[] {TrackingMode.SERIAL, TrackingMode.LOT_AND_SERIAL}) {
      assertInvalid(() -> policy(ProductType.STOCKED_GOOD, mode, kind, INTEGER,
          false, null, 0, 30, false));
    }
  }

  @ParameterizedTest
  @EnumSource(value = TrackingMode.class, names = {"SERIAL", "LOT_AND_SERIAL"})
  void serialModesAcceptIntegerEntryWithNonzeroStoredPrecision(TrackingMode mode) {
    var policy = policy(ProductType.STOCKED_GOOD, mode, BaseKind.PIECE,
        new UnitPrecision(6, false), mode.tracksLots(), null, 0, 30, false);
    policy.requireBaseQuantity(new BigDecimal("2.0000000"));
    policy.requireBaseQuantity(new BigDecimal("99999999999999"));
    assertCode("EXCESS_QUANTITY_PRECISION",
        () -> policy.requireBaseQuantity(new BigDecimal("1.5")));
    assertCode("QUANTITY_OUT_OF_RANGE",
        () -> policy.requireBaseQuantity(new BigDecimal("100000000000000")));
  }

  @ParameterizedTest
  @EnumSource(value = BaseKind.class, names = "MASS", mode = EnumSource.Mode.EXCLUDE)
  void variableWeightRejectsNonMassIncludingPiecesAndFixedPacks(BaseKind kind) {
    assertInvalid(() -> policy(ProductType.STOCKED_GOOD, TrackingMode.NONE, kind, FRACTIONAL,
        false, null, 0, 0, true));
  }

  @Test
  void variableWeightRequiresPositiveFractionalPrecision() {
    assertInvalid(() -> policy(ProductType.STOCKED_GOOD, TrackingMode.NONE, BaseKind.MASS,
        new UnitPrecision(0, true), false, null, 0, 0, true));
    assertInvalid(() -> policy(ProductType.STOCKED_GOOD, TrackingMode.NONE, BaseKind.MASS,
        INTEGER, false, null, 0, 0, true));
    assertInvalid(() -> policy(ProductType.STOCKED_GOOD, TrackingMode.NONE, BaseKind.MASS,
        new UnitPrecision(6, false), false, null, 0, 0, true));
    var policy = policy(ProductType.STOCKED_GOOD, TrackingMode.NONE, BaseKind.MASS,
        new UnitPrecision(1, true), false, null, 0, 0, true);
    policy.requireBaseQuantity(new BigDecimal("0.1"));
  }

  @Test
  void scopeCheckRejectsSubstitutedAndMissingScope() {
    var policy = policy(ProductType.STOCKED_GOOD, TrackingMode.NONE, BaseKind.PIECE,
        INTEGER, false, null, 0, 0, false);
    policy.requireScope(UUID.fromString(BUSINESS.toString()), UUID.fromString(VARIANT.toString()));
    assertInvalid(() -> policy.requireScope(OTHER, VARIANT));
    assertInvalid(() -> policy.requireScope(BUSINESS, OTHER));
    assertInvalid(() -> policy.requireScope(VARIANT, BUSINESS));
    assertInvalid(() -> policy.requireScope(null, VARIANT));
    assertInvalid(() -> policy.requireScope(BUSINESS, null));
    assertInvalid(() -> policy.requireScope(null, null));
  }

  @ParameterizedTest
  @CsvSource({"0, INVALID_CONVERSION", "-1, INVALID_CONVERSION",
      "0.0000001, EXCESS_QUANTITY_PRECISION", "100000000000000, QUANTITY_OUT_OF_RANGE",
      "1E+100, QUANTITY_OUT_OF_RANGE"})
  void delegatesQuantityFailuresWithoutReplacingCodes(String quantity, String code) {
    var policy = policy(ProductType.STOCKED_GOOD, TrackingMode.LOT, BaseKind.MASS,
        FRACTIONAL, true, null, 0, 30, false);
    assertCode(code, () -> policy.requireBaseQuantity(new BigDecimal(quantity)));
  }

  @Test
  void delegatesMissingQuantityValidation() {
    var policy = policy(ProductType.STOCKED_GOOD, TrackingMode.LOT, BaseKind.MASS,
        FRACTIONAL, true, null, 0, 30, false);
    assertCode("INVALID_CONVERSION", () -> policy.requireBaseQuantity(null));
  }

  @Test
  void acceptsExactQuantityStorageBoundsAndPreservesInput() {
    var policy = policy(ProductType.STOCKED_GOOD, TrackingMode.LOT, BaseKind.MASS,
        FRACTIONAL, true, null, 0, 30, false);
    policy.requireBaseQuantity(new BigDecimal("99999999999999.999999"));
    policy.requireBaseQuantity(new BigDecimal("0.000001"));
    var entered = new BigDecimal("0.7500000");
    policy.requireBaseQuantity(entered);
    assertEquals(new BigDecimal("0.7500000"), entered);
    assertEquals(7, entered.scale());
  }

  @Test
  void defaultWarningIsExplicitNotAnImplicitConstructorOverride() {
    assertEquals(30, TrackingPolicy.DEFAULT_NEAR_EXPIRY_DAYS);
    var policy = policy(ProductType.STOCKED_GOOD, TrackingMode.LOT, BaseKind.PIECE,
        INTEGER, true, null, 0, 0, false);
    assertEquals(0, policy.nearExpiryDays());
  }

  @Test
  void immutableSnapshotKeepsCapturedIdentityVersionAndSettings() {
    var captured = policy(ProductType.STOCKED_GOOD, TrackingMode.LOT, BaseKind.MASS,
        FRACTIONAL, true, 90, 7, 30, true);
    var later = new TrackingPolicy(BUSINESS, VARIANT, POLICY, 4, ProductType.STOCKED_GOOD,
        TrackingMode.NONE, BaseKind.MASS, FRACTIONAL, false, null, 0, 0, false);
    assertEquals(BUSINESS, captured.businessId());
    assertEquals(VARIANT, captured.variantId());
    assertEquals(POLICY, captured.policyId());
    assertEquals(3, captured.version());
    assertEquals(TrackingMode.LOT, captured.trackingMode());
    assertEquals(FRACTIONAL, captured.basePrecision());
    assertEquals(Integer.valueOf(90), captured.shelfLifeDays());
    assertEquals(7, captured.minimumRemainingDays());
    assertEquals(30, captured.nearExpiryDays());
    assertTrue(captured.expiryRequired());
    assertTrue(captured.variableWeight());
    assertEquals(4, later.version());
    assertEquals(TrackingMode.NONE, later.trackingMode());
    assertFalse(later.variableWeight());
  }

  @Test
  void stringRepresentationIsRedacted() {
    var policy = policy(ProductType.STOCKED_GOOD, TrackingMode.LOT, BaseKind.MASS,
        FRACTIONAL, true, 90, 7, 30, true);
    assertEquals("TrackingPolicy[redacted]", policy.toString());
  }

  private static TrackingPolicy policy(ProductType productType, TrackingMode trackingMode,
      BaseKind baseKind, UnitPrecision basePrecision, boolean expiryRequired, Integer shelfLifeDays,
      int minimumRemainingDays, int nearExpiryDays, boolean variableWeight) {
    return new TrackingPolicy(BUSINESS, VARIANT, POLICY, 3, productType, trackingMode,
        baseKind, basePrecision, expiryRequired, shelfLifeDays, minimumRemainingDays,
        nearExpiryDays, variableWeight);
  }

  private static void assertInvalid(Executable action) {
    assertCode("INVALID_TRACKING_POLICY", action);
  }

  private static void assertCode(String code, Executable action) {
    var failure = assertThrows(CatalogValidationException.class, action);
    assertEquals(code, failure.code());
  }
}