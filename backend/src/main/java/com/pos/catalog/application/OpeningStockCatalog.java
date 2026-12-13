package com.pos.catalog.application;

import java.math.BigDecimal;
import java.util.UUID;

/** Owner-validated base-unit capture. This is not catalog activation or trading authority. */
public interface OpeningStockCatalog {
  Capture capture(UUID variantId, BigDecimal baseQuantity);
  /** Caller holds the local command tenant mutex; joins and rolls back with the stock transaction. */
  void pin(Capture expected, BigDecimal baseQuantity);

  record Capture(UUID variantId, UUID productId, UUID baseUnitId, long productVersion,
      long unitVersion, UUID trackingPolicyId, long trackingVersion, String baseKind) {}
}
