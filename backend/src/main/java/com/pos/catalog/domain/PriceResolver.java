package com.pos.catalog.domain;

import com.pos.catalog.domain.ConversionPolicy.UnitMapping;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Pure resolution of a complete, owner-loaded candidate set, not tier or branch authorization. */
public final class PriceResolver {

  public static final int MAX_CANDIDATES = 1024;

  private PriceResolver() {
  }

  /**
   * Caller supplies an authorized exact tier and target branch, plus only that scope's default and
   * branch schedules for the requested/base units. Missing data must not be supplied as an empty
   * successful query. Recheck live prices at posting; these snapshots are not cache capabilities.
   */
  public static Optional<ResolvedPrice> resolve(UUID businessId, UUID variantId, UUID branchId,
      UUID tierId, UnitMapping mapping, Instant at, List<PricePeriod> candidates) {
    if (businessId == null || variantId == null || branchId == null || tierId == null || at == null
        || mapping == null || !businessId.equals(mapping.businessId())
        || !variantId.equals(mapping.variantId()) || candidates == null
        || candidates.size() > MAX_CANDIDATES) {
      throw invalid();
    }
    var active = new HashMap<Key, PricePeriod>();
    var identities = new HashSet<UUID>();
    Instant nextStart = null;
    for (var price : candidates) {
      if (price == null || !businessId.equals(price.businessId())
          || !variantId.equals(price.variantId()) || !tierId.equals(price.tierId())
          || (price.branchId() != null && !branchId.equals(price.branchId()))
          || (!mapping.unitId().equals(price.unitId()) && !mapping.baseUnitId().equals(price.unitId()))
          || !identities.add(price.priceId())) {
        throw invalid();
      }
      if (price.activeAt(at)
          && active.putIfAbsent(new Key(price.unitId(), price.branchId()), price) != null) {
        throw new CatalogValidationException("PRICE_PERIOD_OVERLAP");
      }
      if (price.validFrom().isAfter(at)
          && (nextStart == null || price.validFrom().isBefore(nextStart))) {
        nextStart = price.validFrom();
      }
    }
    var selected = active.get(new Key(mapping.unitId(), branchId));
    if (selected == null) {
      selected = active.get(new Key(mapping.unitId(), null));
    }
    var source = Source.EXPLICIT_UNIT;
    if (selected == null) {
      source = Source.DERIVED_BASE;
      selected = active.get(new Key(mapping.baseUnitId(), branchId));
      if (selected == null) {
        selected = active.get(new Key(mapping.baseUnitId(), null));
      }
    }
    if (selected == null) {
      return Optional.empty();
    }
    var amount = selected.unitPrice();
    if (source == Source.DERIVED_BASE) {
      amount = PricePeriod.requireUnitPrice(amount.signum() == 0 ? BigDecimal.ZERO
          : amount.multiply(mapping.baseFactor()));
    }
    var validUntil = selected.validUntil();
    if (nextStart != null && (validUntil == null || nextStart.isBefore(validUntil))) {
      validUntil = nextStart;
    }
    return Optional.of(new ResolvedPrice(businessId, variantId, branchId, tierId,
        selected.priceId(), selected.version(), selected.branchId(), selected.unitId(),
        mapping.unitId(), mapping.baseUnitId(), mapping.mappingId(), mapping.version(), mapping.baseFactor(),
        amount, selected.taxInclusive(), source, at, validUntil));
  }

  private static CatalogValidationException invalid() {
    return new CatalogValidationException("INVALID_PRICE");
  }

  private record Key(UUID unitId, UUID branchId) {
  }

  public enum Source {
    EXPLICIT_UNIT, DERIVED_BASE
  }

  /** Capture with the document; source branch null denotes a default price, not wildcard access. */
  public record ResolvedPrice(
      UUID businessId,
      UUID variantId,
      UUID branchId,
      UUID tierId,
      UUID priceId,
      long priceVersion,
      UUID priceBranchId,
      UUID priceUnitId,
      UUID unitId,
      UUID baseUnitId,
      UUID mappingId,
      long mappingVersion,
      BigDecimal factor,
      BigDecimal unitPrice,
      boolean taxInclusive,
      Source source,
      Instant resolvedAt,
      Instant validUntil) {

    @Override
    public String toString() {
      return "ResolvedPrice[redacted]";
    }
  }
}