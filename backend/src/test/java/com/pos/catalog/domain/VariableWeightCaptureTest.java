package com.pos.catalog.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.pos.catalog.domain.ConversionPolicy.UnitMapping;
import com.pos.catalog.domain.TrackingPolicy.BaseKind;
import com.pos.catalog.domain.TrackingPolicy.ProductType;
import com.pos.catalog.domain.TrackingPolicy.TrackingMode;
import com.pos.catalog.domain.VariableWeightCapture.Measurement;
import com.pos.catalog.domain.VariableWeightCapture.Source;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class VariableWeightCaptureTest {

  private static final UUID BUSINESS = new UUID(0, 1);
  private static final UUID VARIANT = new UUID(0, 2);
  private static final UUID KG = new UUID(0, 3);
  private static final UUID OPERATOR = new UUID(0, 4);
  private static final Instant AT = Instant.parse("2026-10-01T00:00:00Z");
  private static final UnitPrecision PRECISION = new UnitPrecision(3, true);
  private static final TrackingPolicy POLICY = new TrackingPolicy(BUSINESS, VARIANT, KG, 7,
      ProductType.STOCKED_GOOD, TrackingMode.LOT, BaseKind.MASS, PRECISION,
      true, null, 0, 30, true);
  private static final UnitMapping MAPPING = new UnitMapping(BUSINESS, VARIANT, KG, 2,
      KG, KG, PRECISION, PRECISION, BigDecimal.ONE, false);

  @Test
  void capturesActualNetWeightAndItsProvenanceForEverySource() {
    for (var source : Source.values()) {
      var reading = reading("1.250", "0.050", "1.200", "2", source);
      var captured = VariableWeightCapture.capture(BUSINESS, VARIANT, POLICY, MAPPING, reading);
      assertEquals(reading, captured.measurement());
      assertEquals(POLICY.policyId(), captured.policyId());
      assertEquals(7, captured.policyVersion());
      assertEquals(KG, captured.quantity().unitId());
      assertEquals(KG, captured.quantity().baseUnitId());
      assertEquals(new BigDecimal("1.200"), captured.quantity().baseQuantity());
      assertEquals(OPERATOR, captured.measurement().operatorId());
      assertEquals(AT, captured.measurement().capturedAt());
      assertEquals("Measurement[redacted]", reading.toString());
      assertEquals("WeightSnapshot[redacted]", captured.toString());
    }
  }

  @Test
  void packageCountIsOptionalSupplementaryAndCannotDetermineNetWeight() {
    var withoutCount = VariableWeightCapture.capture(BUSINESS, VARIANT, POLICY, MAPPING,
        reading("0.750", "0", "0.750", null, Source.MANUAL));
    var manyPackages = VariableWeightCapture.capture(BUSINESS, VARIANT, POLICY, MAPPING,
        reading("0.750", "0", "0.750", "100", Source.LABEL));
    assertNull(withoutCount.measurement().packageCount());
    assertEquals(withoutCount.quantity(), manyPackages.quantity());
    failure("INVALID_WEIGHT_CAPTURE", () -> capture("1", "0", null, "2"));
    for (String count : new String[] {"0", "-1", "0.5", "100000000000000"}) {
      assertThrows(CatalogValidationException.class, () -> capture("1", "0", "1", count));
    }
  }

  @Test
  void grossMinusTareMustEqualPositiveNetExactly() {
    for (String[] values : new String[][] {
        {"1", "0.1", "0.8"}, {"1", "1", "0"}, {"1", "2", "1"},
        {"-1", "0", "1"}, {"1", "-0.1", "1.1"}, {null, "0", "1"}, {"1", null, "1"}}) {
      failure("INVALID_WEIGHT_CAPTURE", () -> capture(values[0], values[1], values[2], null));
    }
    capture("1.2000", "0.200", "1.000", "1.00");
  }

  @Test
  void zeroTareAndStorageBoundariesAreValidatedWithoutRounding() {
    capture("99999999999999.999", "0", "99999999999999.999", null);
    failure("EXCESS_QUANTITY_PRECISION", () -> capture("1.0001", "0", "1.0001", null));
    failure("EXCESS_QUANTITY_PRECISION", () -> capture("1.000", "0.0001", "1.000", null));
    failure("QUANTITY_OUT_OF_RANGE", () -> capture("100000000000000", "0", "100000000000000", null));
  }

  @Test
  void incompleteCaptureProvenanceIsNotAccepted() {
    for (Measurement bad : new Measurement[] {
        new Measurement(BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ONE, null, AT, OPERATOR, null),
        new Measurement(BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ONE, Source.SCALE, null, OPERATOR, null),
        new Measurement(BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ONE, Source.SCALE, AT, null, null)}) {
      failure("INVALID_WEIGHT_CAPTURE", () -> VariableWeightCapture.capture(BUSINESS, VARIANT,
          POLICY, MAPPING, bad));
    }
    failure("INVALID_WEIGHT_CAPTURE", () -> VariableWeightCapture.capture(BUSINESS, VARIANT,
        POLICY, MAPPING, null));
  }

  @Test
  void fixedPackagingOrAnotherScopeCannotMasqueradeAsActualWeight() {
    var reading = reading("1", "0", "1", "1", Source.SCALE);
    var fixed = new TrackingPolicy(BUSINESS, VARIANT, KG, 8, ProductType.STOCKED_GOOD,
        TrackingMode.LOT, BaseKind.MASS, PRECISION, true, null, 0, 30, false);
    failure("INVALID_WEIGHT_CAPTURE", () -> VariableWeightCapture.capture(BUSINESS, VARIANT,
        fixed, MAPPING, reading));
    failure("INVALID_TRACKING_POLICY", () -> VariableWeightCapture.capture(KG, VARIANT,
        POLICY, MAPPING, reading));
    failure("INVALID_TRACKING_POLICY", () -> VariableWeightCapture.capture(BUSINESS, KG,
        POLICY, MAPPING, reading));
    failure("INVALID_WEIGHT_CAPTURE", () -> VariableWeightCapture.capture(BUSINESS, VARIANT,
        null, MAPPING, reading));
    failure("INVALID_WEIGHT_CAPTURE", () -> VariableWeightCapture.capture(BUSINESS, VARIANT,
        POLICY, null, reading));
    for (UnitMapping bad : new UnitMapping[] {
        new UnitMapping(BUSINESS, VARIANT, OPERATOR, 0, OPERATOR, KG, PRECISION, PRECISION,
            new BigDecimal("25"), true),
        new UnitMapping(KG, VARIANT, KG, 0, KG, KG, PRECISION, PRECISION, BigDecimal.ONE, false),
        new UnitMapping(BUSINESS, KG, KG, 0, KG, KG, PRECISION, PRECISION, BigDecimal.ONE, false),
        new UnitMapping(BUSINESS, VARIANT, KG, 0, KG, KG, PRECISION, PRECISION, BigDecimal.ONE, true),
        new UnitMapping(BUSINESS, VARIANT, KG, 0, KG, KG, new UnitPrecision(2, true),
            new UnitPrecision(2, true), BigDecimal.ONE, false)}) {
      failure("INVALID_WEIGHT_CAPTURE", () -> VariableWeightCapture.capture(BUSINESS, VARIANT,
          POLICY, bad, reading));
    }
  }

  private static void capture(String gross, String tare, String net, String count) {
    VariableWeightCapture.capture(BUSINESS, VARIANT, POLICY, MAPPING,
        reading(gross, tare, net, count, Source.SCALE));
  }

  private static Measurement reading(String gross, String tare, String net, String count, Source source) {
    return new Measurement(decimal(gross), decimal(tare), decimal(net), source, AT, OPERATOR,
        decimal(count));
  }

  private static BigDecimal decimal(String value) {
    return value == null ? null : new BigDecimal(value);
  }

  private static void failure(String code, Runnable action) {
    var error = assertThrows(CatalogValidationException.class, action::run);
    assertEquals(code, error.code());
    assertNull(error.getCause());
  }
}