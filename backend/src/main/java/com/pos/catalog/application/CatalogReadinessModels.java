package com.pos.catalog.application;
import java.time.Instant;
import java.util.*;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class CatalogReadinessModels {
  private CatalogReadinessModels() {}
  public enum Intent { ACTIVATE, REACTIVATE, CURRENT }
  public record CoverageInput(List<UUID> branchIds,@JsonDeserialize(using=ReadinessValueDeserializer.InstantValue.class) Instant validFrom,@JsonDeserialize(using=ReadinessValueDeserializer.InstantValue.class) Instant validUntil,@JsonDeserialize(using=ReadinessValueDeserializer.InstantValue.class) Instant nextReviewAt,@JsonDeserialize(using=ReadinessValueDeserializer.TextValue.class) String authorityRef,@JsonDeserialize(using=ReadinessValueDeserializer.TextValue.class) String evidenceRef,@JsonDeserialize(using=ReadinessValueDeserializer.TextValue.class) String reason) { public CoverageInput { if(branchIds!=null)branchIds=Collections.unmodifiableList(new ArrayList<>(branchIds)); } }
  public record Reason(@JsonDeserialize(using=ReadinessValueDeserializer.TextValue.class) String reason) {}
  public record Coverage(UUID id,UUID productId,long productVersion,CoverageInput source,UUID createdBy,Instant createdAt,String status,long version) {}
  public record Event(UUID id,UUID coverageId,String action,long fromVersion,long toVersion,UUID actorId,String reason,Instant occurredAt) {}
  public record CoveragePage(List<Coverage> items,UUID nextCursor){public CoveragePage{items=List.copyOf(items);}}
  public record IssueInput(UUID coverageId,@JsonDeserialize(using=ReadinessValueDeserializer.VersionValue.class) Long coverageVersion,@JsonDeserialize(using=ReadinessIntentDeserializer.class) Intent intent) {}
  public record Result(UUID id,long version,String status) {}
  public record Scope(UUID tenantId,UUID coverageId,UUID productId,long coverageVersion,List<UUID> branchIds,Instant validFrom,Instant validUntil){public Scope{branchIds=List.copyOf(branchIds);}}
  /** Source IDs/versions and immutable windows, never caller-submitted approval facts. */
  public record Evidence(UUID branchId,UUID contextId,long contextVersion,UUID sourceId,long sourceVersion,UUID policyId,Long policyVersion,
      String sourceDigest,String jurisdiction,String currencyCode,int currencyScale,Instant validFrom,Instant validUntil) {}
  public record Evaluation(String kind,List<Evidence> branches){public Evaluation{branches=List.copyOf(branches);}}
  public record Bundle(UUID id,UUID productId,UUID coverageId,long coverageVersion,long targetVersion,String configurationDigest,Intent intent,
      UUID taxDecisionId,UUID complianceDecisionId,UUID issuedBy,Instant issuedAt,Instant validUntil,String scope) {}
  public record Decision(UUID id,String kind,Bundle bundle,Scope coverage,Instant validFrom,Instant validUntil,Evaluation evaluation) {}
  public static Instant earliest(Instant... values){Instant result=null;for(var v:values)if(v!=null&&(result==null||v.isBefore(result)))result=v;return result;}
  public static Instant latest(Instant... values){Instant result=null;for(var v:values)if(v!=null&&(result==null||v.isAfter(result)))result=v;return result;}
}
