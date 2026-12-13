package com.pos.tax.application;

import com.pos.tax.domain.TaxPolicy.*;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class TaxPolicyModels {
  private TaxPolicyModels() {}
  public record Input(@JsonDeserialize(using=TaxStringDeserializer.class) String jurisdiction,
      @JsonDeserialize(using=TaxStringDeserializer.class) String scopeKey, @JsonDeserialize(using=TaxStringDeserializer.class) String currencyCode,
      @JsonDeserialize(using=TaxValueDeserializer.ModeValue.class) Mode mode, @JsonDeserialize(using=TaxValueDeserializer.BasisValue.class) Basis basis,
      @JsonDeserialize(using=TaxValueDeserializer.ScaleValue.class) Integer currencyScale, @JsonDeserialize(using=TaxValueDeserializer.RoundingValue.class) RoundingMode rounding,
      @JsonDeserialize(using=TaxStringDeserializer.class) String cashRate,
      @JsonDeserialize(using=TaxStringDeserializer.class) String cardRate,
      @JsonDeserialize(using=TaxStringDeserializer.class) String onlineRate,
      @JsonDeserialize(using=TaxValueDeserializer.InstantValue.class) Instant validFrom, @JsonDeserialize(using=TaxValueDeserializer.InstantValue.class) Instant validUntil,
      @JsonDeserialize(using=TaxStringDeserializer.class) String evidenceRef, @JsonDeserialize(using=TaxStringDeserializer.class) String reason) {}
  public record Reason(@JsonDeserialize(using=TaxStringDeserializer.class) String reason) {}
  public record Policy(UUID id, Input configuration, UUID createdBy, Instant createdAt, String status, long version) {}
  public record Result(UUID id, long version, String status) {}
  public record Event(UUID id, UUID policyId, String action, long fromVersion, long toVersion, UUID actorId, String reason, Instant occurredAt) {}
  public record Page(List<Policy> items, UUID nextCursor) { public Page { items=List.copyOf(items); } }
}
