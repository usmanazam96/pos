package com.pos.catalog.application;
import java.time.Instant;
import java.util.UUID;
/** Live, active, untracked catalog readiness. Joins the inventory caller's transaction. */
public interface OperationalCatalog {
  void requireQuantity(UUID variantId,java.math.BigDecimal baseQuantity);
  Snapshot requireOperational(UUID variantId, Instant at);
  record Snapshot(UUID productId,UUID variantId,UUID baseUnitId,long productVersion,String configurationDigest,UUID taxDecisionId,UUID complianceDecisionId,Instant validUntil,UUID priceId,long priceVersion,String unitPrice,boolean taxInclusive) {}
}
