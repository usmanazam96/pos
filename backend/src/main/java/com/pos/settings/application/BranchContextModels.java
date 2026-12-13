package com.pos.settings.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class BranchContextModels {
  private BranchContextModels() {}
  public record Input(@JsonDeserialize(using=BranchContextValueDeserializer.TextValue.class) String jurisdiction,
      @JsonDeserialize(using=BranchContextValueDeserializer.TextValue.class) String currencyCode,
      @JsonDeserialize(using=BranchContextValueDeserializer.ScaleValue.class) Integer currencyScale,
      @JsonDeserialize(using=BranchContextValueDeserializer.InstantValue.class) Instant validFrom,
      @JsonDeserialize(using=BranchContextValueDeserializer.InstantValue.class) Instant validUntil,
      @JsonDeserialize(using=BranchContextValueDeserializer.InstantValue.class) Instant nextReviewAt,
      @JsonDeserialize(using=BranchContextValueDeserializer.TextValue.class) String authorityRef,
      @JsonDeserialize(using=BranchContextValueDeserializer.TextValue.class) String evidenceRef,
      @JsonDeserialize(using=BranchContextValueDeserializer.TextValue.class) String reason) {}
  public record Reason(@JsonDeserialize(using=BranchContextValueDeserializer.TextValue.class) String reason) {}
  public record Context(UUID id,UUID branchId,Input source,UUID regionId,long regionVersion,String timezone,UUID createdBy,Instant createdAt,String status,long version) {}
  public record Result(UUID id,long version,String status) {}
  public record Event(UUID id,UUID contextId,String action,long fromVersion,long toVersion,UUID actorId,String reason,Instant occurredAt) {}
  public record Page(List<Context> items,UUID nextCursor){public Page{items=List.copyOf(items);}}
  public record Snapshot(UUID contextId,long contextVersion,UUID branchId,String jurisdiction,String currencyCode,int currencyScale,
      UUID regionId,long regionVersion,String timezone,Instant validFrom,Instant asOf,Instant validUntil,String scope) {}
}
