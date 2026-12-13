package com.pos.catalog.application;

import java.time.Instant;
import java.util.UUID;

public final class CatalogPriceModels {

  private CatalogPriceModels() {}

  public record PriceScheduleInput(UUID variantId, UUID unitId, UUID branchId, String unitPrice,
      Boolean taxInclusive, Instant validFrom, Instant validUntil) {}

  public record PriceSchedule(UUID id, UUID variantId, UUID unitId, UUID branchId, long version,
      String unitPrice, boolean taxInclusive, Instant validFrom, Instant validUntil, Instant createdAt) {}

  public record PriceMutation(UUID id, long version, String status) {}
}