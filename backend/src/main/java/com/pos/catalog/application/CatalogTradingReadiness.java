package com.pos.catalog.application;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Internal owner decisions only. No HTTP body, role grant or catalog flag can manufacture these proofs. */
public final class CatalogTradingReadiness {
  private CatalogTradingReadiness() {}
  public record Subject(UUID tenantId, UUID productId, long activationVersion, String configurationDigest, Instant at) {
    public Subject {
      Objects.requireNonNull(tenantId); Objects.requireNonNull(productId); Objects.requireNonNull(at);
      if (configurationDigest == null || !configurationDigest.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Configuration digest required");
    }
  }
  public record Proof(UUID tenantId, UUID productId, long activationVersion, String configurationDigest, UUID decisionId,
      long decisionVersion, Instant validFrom, Instant validUntil) {
    public void requireBound(Subject subject, String failureCode) {
      if (!Objects.equals(tenantId, subject.tenantId()) || !Objects.equals(productId, subject.productId())
          || activationVersion != subject.activationVersion() || !Objects.equals(configurationDigest,subject.configurationDigest())
          || decisionId == null || decisionVersion < 0
          || validFrom == null || validFrom.isAfter(subject.at()) || (validUntil != null && !subject.at().isBefore(validUntil)))
        throw new CatalogException(failureCode, 409);
    }
  }
  public interface TaxOwner { Proof requireReady(Subject subject); }
  public interface ComplianceOwner { Proof requireReady(Subject subject); }
}
