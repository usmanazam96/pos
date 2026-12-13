package com.pos.compliance.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class ComplianceClassificationModels {
  private ComplianceClassificationModels() {}
  public enum Applicability { NOT_APPLICABLE, APPLICABLE }
  public record Input(UUID productId,
      @JsonDeserialize(using=ClassificationValueDeserializer.VersionValue.class) Long productVersion,
      @JsonDeserialize(using=ClassificationValueDeserializer.TextValue.class) String jurisdiction,
      @JsonDeserialize(using=ClassificationValueDeserializer.ApplicabilityValue.class) Applicability applicability,
      @JsonDeserialize(using=ClassificationValueDeserializer.TextValue.class) String classificationCode,
      @JsonDeserialize(using=ClassificationValueDeserializer.InstantValue.class) Instant validFrom,
      @JsonDeserialize(using=ClassificationValueDeserializer.InstantValue.class) Instant validUntil,
      @JsonDeserialize(using=ClassificationValueDeserializer.InstantValue.class) Instant nextReviewAt,
      @JsonDeserialize(using=ClassificationValueDeserializer.TextValue.class) String authorityRef,
      @JsonDeserialize(using=ClassificationValueDeserializer.TextValue.class) String evidenceRef,
      @JsonDeserialize(using=ClassificationValueDeserializer.TextValue.class) String reason) {}
  public record Reason(@JsonDeserialize(using=ClassificationValueDeserializer.TextValue.class) String reason) {}
  public record Classification(UUID id,UUID branchId,Input source,String configurationDigest,UUID createdBy,Instant createdAt,String status,long version) {}
  public record Result(UUID id,long version,String status) {}
  public record Event(UUID id,UUID classificationId,String action,long fromVersion,long toVersion,UUID actorId,String reason,Instant occurredAt) {}
  public record Page(List<Classification> items,UUID nextCursor){public Page{items=List.copyOf(items);}}
  public record Inspection(UUID classificationId,long classificationVersion,UUID branchId,UUID productId,long currentProductVersion,
      String configurationDigest,String jurisdiction,Applicability applicability,String classificationCode,String requirementsState,Instant asOf,Instant validUntil,String scope) {}
}
