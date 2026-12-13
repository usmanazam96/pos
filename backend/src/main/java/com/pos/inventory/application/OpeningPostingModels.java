package com.pos.inventory.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class OpeningPostingModels {
  private OpeningPostingModels() {}
  public record PolicyInput(
      @JsonDeserialize(using = OpeningStringDeserializer.class) String maximumBranchValuePkr, String reason) {}
  public record Policy(UUID id, UUID branchId, String maximumBranchValuePkr, String reason, UUID actorId, Instant createdAt) {}
  public record PostInput(String reason) {}
  public record Posting(UUID id, UUID sourceId, UUID approvalId, UUID policyId, UUID actorId, String reason, Instant postedAt) {}
  public record PostResult(UUID sourceId, UUID postingId, UUID movementId, UUID costEventId, long version, String status) {}
  /** Quantity-only projection; neither location type nor quantity promises trading eligibility. */
  public record Balance(UUID locationId, UUID variantId, UUID baseUnitId, String segmentKey, String onHand, long version) {}
  public record Valuation(UUID branchId, UUID variantId, String ownedQuantity, String carryingValuePkr,
      String averageBaseCostPkr, String averageResidualPkr, long version) {}
  /** Source reference is a linkage, not permission to read the cost-bearing source document. */
  public record Movement(UUID id, UUID sourceId, UUID postingId, UUID locationId, UUID variantId, UUID baseUnitId,
      String baseQuantity, String baseFactor, long unitVersion, long trackingVersion,
      LocalDate businessDate, String timezone, Instant occurredAt, UUID actorId, String reason) {}
}
