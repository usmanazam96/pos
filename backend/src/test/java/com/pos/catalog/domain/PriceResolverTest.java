package com.pos.catalog.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pos.catalog.domain.ConversionPolicy.UnitMapping;
import com.pos.catalog.domain.PriceResolver.Source;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PriceResolverTest {

  private static final UUID BUSINESS = new UUID(0, 1);
  private static final UUID VARIANT = new UUID(0, 2);
  private static final UUID KG = new UUID(0, 3);
  private static final UUID GRAM = new UUID(0, 4);
  private static final UUID TIER = new UUID(0, 5);
  private static final UUID BRANCH = new UUID(0, 6);
  private static final Instant AT = Instant.parse("2026-10-01T00:00:00Z");
  private static final UnitMapping MAPPING = new UnitMapping(BUSINESS, VARIANT, GRAM, 3,
      GRAM, KG, new UnitPrecision(0, false), new UnitPrecision(3, true),
      new BigDecimal("0.001"), false);

  @Test
  void explicitUnitWinsBeforeBaseDerivationAndBranchWinsWithinThatUnit() {
    var baseBranch = price(1, KG, BRANCH, "320", AT, null);
    var unitDefault = price(2, GRAM, null, "0.40", AT, null);
    var unitBranch = price(3, GRAM, BRANCH, "0.35", AT, null);
    assertEquals(unitDefault.priceId(), resolve(baseBranch, unitDefault).priceId());
    assertEquals(unitBranch.priceId(), resolve(baseBranch, unitDefault, unitBranch).priceId());
    assertEquals(Source.EXPLICIT_UNIT, resolve(baseBranch, unitDefault).source());
    assertEquals(new BigDecimal("0.40"), resolve(baseBranch, unitDefault).unitPrice());
  }

  @Test
  void exactGramAndKgPricesProduceEquivalentUnroundedRiceValue() {
    var baseDefault = price(1, KG, null, "300", AT, null);
    var baseBranch = price(2, KG, BRANCH, "320", AT, null);
    var result = resolve(baseDefault, baseBranch);
    assertEquals(Source.DERIVED_BASE, result.source());
    assertEquals(0, new BigDecimal("240").compareTo(result.unitPrice().multiply(new BigDecimal("750"))));
    assertEquals(baseBranch.priceId(), result.priceId());
    assertEquals(2, result.priceVersion());
    assertEquals(KG, result.priceUnitId());
    assertEquals(GRAM, result.unitId());
    assertEquals(KG, result.baseUnitId());
    assertEquals(MAPPING.mappingId(), result.mappingId());
    assertEquals(3, result.mappingVersion());
    assertEquals(MAPPING.baseFactor(), result.factor());
    assertTrue(result.taxInclusive());
    assertNull(result.validUntil());
  }

  @Test
  void exactEndBoundaryExpiresBranchPriceAndAdjacentScheduleStarts() {
    var ending = price(1, GRAM, BRANCH, "0.30", AT.minusSeconds(60), AT);
    var starting = price(2, GRAM, BRANCH, "0.31", AT, AT.plusSeconds(60));
    assertEquals(starting.priceId(), resolve(ending, starting).priceId());
    assertEquals(AT.plusSeconds(60), resolve(ending, starting).validUntil());
    assertTrue(PriceResolver.resolve(BUSINESS, VARIANT, BRANCH, TIER, MAPPING, AT,
        List.of(ending)).isEmpty());
  }

  @Test
  void resolutionExpiresWhenAFutureHigherPriorityPriceCouldStart() {
    var base = price(1, KG, null, "320", AT, null);
    var futureDefault = price(2, GRAM, null, "0.4", AT.plusNanos(1), null);
    assertEquals(AT.plusNanos(1), resolve(base, futureDefault).validUntil());
    var unit = price(3, GRAM, null, "0.4", AT, AT.plusSeconds(60));
    var futureBranch = price(4, GRAM, BRANCH, "0.5", AT.plusSeconds(1), null);
    assertEquals(AT.plusSeconds(1), resolve(unit, futureBranch).validUntil());
  }

  @Test
  void missingPriceIsNotZeroButExplicitFreePriceIsValid() {
    assertTrue(PriceResolver.resolve(BUSINESS, VARIANT, BRANCH, TIER, MAPPING, AT,
        List.of()).isEmpty());
    assertEquals(0, resolve(price(1, GRAM, null, "0", AT, null)).unitPrice().signum());
    assertTrue(PriceResolver.resolve(BUSINESS, VARIANT, BRANCH, TIER, MAPPING, AT,
        List.of(price(1, KG, null, "320", AT.plusNanos(1), null))).isEmpty());
  }

  @Test
  void ambiguousActiveSchedulesNeverUseInputOrderAsATieBreaker() {
    var one = price(1, GRAM, null, "0.3", AT, null);
    var two = price(2, GRAM, null, "0.4", AT, null);
    failure("PRICE_PERIOD_OVERLAP", () -> resolve(one, two));
    failure("PRICE_PERIOD_OVERLAP", () -> resolve(two, one));
    failure("INVALID_PRICE", () -> resolve(one, one));
    failure("PRICE_PERIOD_OVERLAP", () -> resolve(one, two,
        price(3, GRAM, BRANCH, "0.5", AT, null)));
  }

  @Test
  void rejectsCrossScopeCandidatesInsteadOfUsingThemOrFallingBack() {
    for (PricePeriod bad : List.of(
        new PricePeriod(KG, VARIANT, GRAM, TIER, null, KG, 0, BigDecimal.ONE, false, AT, null),
        new PricePeriod(BUSINESS, KG, GRAM, TIER, null, KG, 0, BigDecimal.ONE, false, AT, null),
        new PricePeriod(BUSINESS, VARIANT, GRAM, KG, null, KG, 0, BigDecimal.ONE, false, AT, null),
        price(9, GRAM, KG, "1", AT, null), price(9, TIER, null, "1", AT, null))) {
      failure("INVALID_PRICE", () -> resolve(price(1, KG, null, "320", AT, null), bad));
    }
    failure("INVALID_PRICE", () -> PriceResolver.resolve(KG, VARIANT, BRANCH, TIER,
        MAPPING, AT, List.of()));
    failure("INVALID_PRICE", () -> PriceResolver.resolve(BUSINESS, KG, BRANCH, TIER,
        MAPPING, AT, List.of()));
    failure("INVALID_PRICE", () -> PriceResolver.resolve(BUSINESS, VARIANT, null, TIER,
        MAPPING, AT, List.of()));
    failure("INVALID_PRICE", () -> PriceResolver.resolve(BUSINESS, VARIANT, BRANCH, null,
        MAPPING, AT, List.of()));
    failure("INVALID_PRICE", () -> PriceResolver.resolve(BUSINESS, VARIANT, BRANCH, TIER,
        MAPPING, null, List.of()));
    failure("INVALID_PRICE", () -> PriceResolver.resolve(BUSINESS, VARIANT, BRANCH, TIER,
        null, AT, List.of()));
  }

  @Test
  void invalidOrUnboundedCandidateSetsFailClosed() {
    failure("INVALID_PRICE", () -> PriceResolver.resolve(BUSINESS, VARIANT, BRANCH, TIER,
        MAPPING, AT, null));
    failure("INVALID_PRICE", () -> PriceResolver.resolve(BUSINESS, VARIANT, BRANCH, TIER,
        MAPPING, AT, Arrays.asList((PricePeriod) null)));
    failure("INVALID_PRICE", () -> PriceResolver.resolve(BUSINESS, VARIANT, BRANCH, TIER,
        MAPPING, AT, Collections.nCopies(PriceResolver.MAX_CANDIDATES + 1,
            price(1, KG, null, "1", AT, null))));
  }

  @Test
  void snapshotsStayIndependentOfLaterScheduleAndMappingChanges() {
    var candidates = new ArrayList<>(List.of(price(1, KG, null, "320", AT, null)));
    var result = PriceResolver.resolve(BUSINESS, VARIANT, BRANCH, TIER, MAPPING, AT,
        candidates).orElseThrow();
    candidates.clear();
    assertEquals(new BigDecimal("0.320"), result.unitPrice());
    assertEquals(BUSINESS, result.businessId());
    assertEquals(VARIANT, result.variantId());
    assertEquals(BRANCH, result.branchId());
    assertEquals(TIER, result.tierId());
    assertEquals(AT, result.resolvedAt());
    assertEquals("ResolvedPrice[redacted]", result.toString());
  }

  @Test
  void baseIdentityMappingIsExplicitAndDoesNotMultiplyTwice() {
    var identity = new UnitMapping(BUSINESS, VARIANT, KG, 0, KG, KG,
        new UnitPrecision(3, true), new UnitPrecision(3, true), BigDecimal.ONE, false);
    var result = PriceResolver.resolve(BUSINESS, VARIANT, BRANCH, TIER, identity, AT,
        List.of(price(1, KG, null, "320", AT, null))).orElseThrow();
    assertEquals(Source.EXPLICIT_UNIT, result.source());
    assertEquals(new BigDecimal("320"), result.unitPrice());
  }

  @Test
  void derivedPricesRejectOverflowAndExcessPrecisionInsteadOfRounding() {
    var precise = new UnitMapping(BUSINESS, VARIANT, GRAM, 0, GRAM, KG,
        new UnitPrecision(6, true), new UnitPrecision(6, true), new BigDecimal("0.12345678"), false);
    failure("EXCESS_PRICE_PRECISION", () -> PriceResolver.resolve(BUSINESS, VARIANT, BRANCH,
        TIER, precise, AT, List.of(price(1, KG, null, "0.12345678", AT, null))));
    var large = new UnitMapping(BUSINESS, VARIANT, GRAM, 0, GRAM, KG,
        new UnitPrecision(0, false), new UnitPrecision(0, false), new BigDecimal("2"), false);
    failure("PRICE_OUT_OF_RANGE", () -> PriceResolver.resolve(BUSINESS, VARIANT, BRANCH,
        TIER, large, AT, List.of(price(1, KG, null, "9999999999999999", AT, null))));
  }

  @Test
  void candidateOrderDoesNotChangeTheResult() {
    var defaultPrice = price(1, KG, null, "320", AT, null);
    var branchPrice = price(2, KG, BRANCH, "300", AT, null);
    var future = price(3, GRAM, null, "0.4", AT.plusSeconds(60), null);
    assertEquals(resolve(defaultPrice, branchPrice, future), resolve(future, branchPrice, defaultPrice));
    assertFalse(resolve(defaultPrice).priceId().equals(resolve(branchPrice).priceId()));
  }

  @Test
  void explicitPackPriceNeedNotEqualTheSumOfPiecePrices() {
    var pack = new UnitMapping(BUSINESS, VARIANT, GRAM, 3, GRAM, KG,
        new UnitPrecision(0, false), new UnitPrecision(0, false), new BigDecimal("6"), true);
    var piecePrice = price(1, KG, null, "10", AT, null);
    var packPrice = price(2, GRAM, null, "50", AT, null);
    var explicit = PriceResolver.resolve(BUSINESS, VARIANT, BRANCH, TIER, pack, AT,
        List.of(piecePrice, packPrice)).orElseThrow();
    assertEquals(new BigDecimal("50"), explicit.unitPrice());
    assertEquals(Source.EXPLICIT_UNIT, explicit.source());
    var derived = PriceResolver.resolve(BUSINESS, VARIANT, BRANCH, TIER, pack, AT,
        List.of(piecePrice)).orElseThrow();
    assertEquals(new BigDecimal("60"), derived.unitPrice());
    assertEquals(Source.DERIVED_BASE, derived.source());
  }

  @Test
  void laterPricesAndMappingsCannotReinterpretACapturedResolution() {
    var first = price(1, KG, null, "320", AT, AT.plusSeconds(1));
    var next = price(2, KG, null, "400", AT.plusSeconds(1), null);
    var original = resolve(first, next);
    var changed = new UnitMapping(BUSINESS, VARIANT, GRAM, 4, GRAM, KG,
        new UnitPrecision(0, false), new UnitPrecision(3, true), new BigDecimal("0.002"), false);
    var later = PriceResolver.resolve(BUSINESS, VARIANT, BRANCH, TIER, changed,
        AT.plusSeconds(1), List.of(first, next)).orElseThrow();
    assertEquals(new BigDecimal("0.800"), later.unitPrice());
    assertEquals(new BigDecimal("0.320"), original.unitPrice());
    assertEquals(MAPPING.baseFactor(), original.factor());
    assertEquals(3, original.mappingVersion());
    assertEquals(first.priceId(), original.priceId());
    assertEquals(AT.plusSeconds(1), original.validUntil());
  }

  @Test
  void acceptsTheExactCandidateBoundWithoutSilentlyTruncating() {
    var candidates = new ArrayList<PricePeriod>();
    candidates.add(price(1, KG, null, "320", AT, null));
    for (int index = 1; index < PriceResolver.MAX_CANDIDATES; index++) {
      candidates.add(price(index + 1, GRAM, null, "0.4", AT.plusSeconds(index),
          AT.plusSeconds(index + 1)));
    }
    var result = PriceResolver.resolve(BUSINESS, VARIANT, BRANCH, TIER, MAPPING,
        AT, candidates).orElseThrow();
    assertEquals(Source.DERIVED_BASE, result.source());
    assertEquals(AT.plusSeconds(1), result.validUntil());
  }

  @Test
  void aFreeBasePriceDoesNotOverflowScaleWhileDerivingAUnitPrice() {
    var zero = new PricePeriod(BUSINESS, VARIANT, KG, TIER, null, KG, 0,
        new BigDecimal("0E-2147483647"), false, AT, null);
    var result = resolve(zero);
    assertEquals(0, result.unitPrice().signum());
    assertEquals(Source.DERIVED_BASE, result.source());
    assertFalse(result.taxInclusive());
  }

  private static PricePeriod price(long id, UUID unit, UUID branch, String amount,
      Instant from, Instant until) {
    return new PricePeriod(BUSINESS, VARIANT, unit, TIER, branch, new UUID(0, id + 100), id,
        new BigDecimal(amount), true, from, until);
  }

  private static PriceResolver.ResolvedPrice resolve(PricePeriod... candidates) {
    return PriceResolver.resolve(BUSINESS, VARIANT, BRANCH, TIER, MAPPING, AT,
        List.of(candidates)).orElseThrow();
  }

  private static void failure(String code, Runnable action) {
    var error = assertThrows(CatalogValidationException.class, action::run);
    assertEquals(code, error.code());
    assertNull(error.getCause());
  }
}