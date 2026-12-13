package com.pos.tax.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class TaxAssignmentModels {
  private TaxAssignmentModels() {}
  public record Input(UUID productId,UUID policyId,
      @JsonDeserialize(using=TaxValueDeserializer.VersionValue.class) Long productVersion,
      @JsonDeserialize(using=TaxValueDeserializer.VersionValue.class) Long policyVersion,
      @JsonDeserialize(using=TaxValueDeserializer.InstantValue.class) Instant validFrom,
      @JsonDeserialize(using=TaxValueDeserializer.InstantValue.class) Instant validUntil,
      @JsonDeserialize(using=TaxStringDeserializer.class) String evidenceRef,
      @JsonDeserialize(using=TaxStringDeserializer.class) String reason) {}
  public record Assignment(UUID id,UUID branchId,Input source,String configurationDigest,UUID createdBy,Instant createdAt,String status,long version) {}
  public record Result(UUID id,long version,String status) {}
  public record Event(UUID id,UUID assignmentId,String action,long fromVersion,long toVersion,UUID actorId,String reason,Instant occurredAt) {}
  public record Page(List<Assignment> items,UUID nextCursor){public Page{items=List.copyOf(items);}}
  public record Inspection(UUID assignmentId,long assignmentVersion,UUID branchId,UUID productId,UUID policyId,long policyVersion,
      long currentProductVersion,String configurationDigest,String currencyCode,String mode,String basis,Instant asOf,Instant validUntil,String scope) {}
}
