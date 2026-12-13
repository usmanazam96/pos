package com.pos.inventory.application;
import java.time.Instant;
import java.util.*;
import tools.jackson.databind.annotation.JsonDeserialize;
import com.pos.catalog.application.ReadinessValueDeserializer;
public final class OperationalEligibilityModels {
  private OperationalEligibilityModels() {}
  public record Input(@JsonDeserialize(using=ReadinessValueDeserializer.InstantValue.class) Instant validUntil,@JsonDeserialize(using=ReadinessValueDeserializer.InstantValue.class) Instant nextReviewAt,@JsonDeserialize(using=ReadinessValueDeserializer.TextValue.class) String authorityRef,@JsonDeserialize(using=ReadinessValueDeserializer.TextValue.class) String evidenceRef,@JsonDeserialize(using=ReadinessValueDeserializer.TextValue.class) String reason) {}
  public record Reason(@JsonDeserialize(using=ReadinessValueDeserializer.TextValue.class) String reason) {}
  public record Stock(UUID poolId,UUID locationId,UUID variantId,UUID baseUnitId,long poolVersion,long balanceVersion,String physicalOnHand,long movementCount,String movementQuantity) {}
  public record Review(UUID id,UUID branchId,Stock stock,long productVersion,String catalogDigest,Input source,UUID createdBy,Instant createdAt,String status,long version) {}
  public record Result(UUID id,long version,String status) {}
  public record Event(UUID id,UUID reviewId,String action,long fromVersion,long toVersion,UUID actorId,String reason,Instant occurredAt) {}
  public record Availability(UUID branchId,UUID locationId,UUID variantId,UUID baseUnitId,String physicalOnHand,String eligibleOnHand,String activeCommitments,String availableToSell,String confirmedIncoming,String unreservedDemand,String projectedAvailable,String status,List<String> reasonCodes,Instant asOf,Instant validUntil,Stock source,UUID eligibilityReviewId,Long eligibilityVersion,UUID taxDecisionId,UUID complianceDecisionId,String completeness,String scope) { public Availability {reasonCodes=List.copyOf(reasonCodes);} }
}
