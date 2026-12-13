package com.pos.recovery.application;

import com.pos.recovery.application.BackupObjectVerifier.StoredArchive;
import com.pos.recovery.application.BackupObjectVerifier.VerifiedObject;
import java.time.Instant;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** Non-destructive shared-set retention assessment. No deletion or reusable deletion authorization. */
public final class RecoveryRetention {

  private RecoveryRetention() {
  }

  public static Decision assess(VerifiedObject candidate, Snapshot records, Instant now) {
    Objects.requireNonNull(candidate, "candidate");
    Objects.requireNonNull(records, "records");
    Objects.requireNonNull(now, "now");
    var blocked = EnumSet.noneOf(Blocker.class);
    var source = candidate.source();
    var manifest = candidate.manifest().manifest();
    if (!source.equals(records.source())) {
      blocked.add(Blocker.EVIDENCE_MISMATCH);
    }
    if (now.isBefore(records.checkedAt()) || !now.isBefore(records.validUntil())) {
      blocked.add(Blocker.EVIDENCE_STALE);
    }
    if (!records.complete()) {
      blocked.add(Blocker.NOT_COMPLETE);
    }
    if (source.reference().recoverySetId().equals(records.lastValidSetId())) {
      blocked.add(Blocker.LAST_VALID_SET);
    }
    if (records.dependencyExists()) {
      blocked.add(Blocker.DEPENDENCY_EXISTS);
    }
    var expected = manifest.coverage().stream().map(BackupManifestSigner.TenantCoverage::tenantId)
        .collect(Collectors.toSet());
    var observed = records.tenants().stream().map(TenantProtection::tenantId).collect(Collectors.toSet());
    if (!expected.equals(observed)) {
      blocked.add(Blocker.COVERAGE_INCOMPLETE);
    }
    if (now.isBefore(manifest.snapshot().expiresAt())
        || records.tenants().stream().anyMatch(tenant -> now.isBefore(tenant.retainUntil()))) {
      blocked.add(Blocker.RETENTION_ACTIVE);
    }
    if (records.tenants().stream().anyMatch(TenantProtection::held)) {
      blocked.add(Blocker.LEGAL_HOLD);
    }
    if (records.approval().isEmpty()) {
      blocked.add(Blocker.APPROVAL_REQUIRED);
    } else {
      var approval = records.approval().orElseThrow();
      if (!source.equals(approval.source())) {
        blocked.add(Blocker.APPROVAL_MISMATCH);
      }
      if (now.isBefore(approval.approvedAt()) || !now.isBefore(approval.validUntil())) {
        blocked.add(Blocker.APPROVAL_EXPIRED);
      }
    }
    return new Decision(source, records.catalogVersion(), now, Set.copyOf(blocked));
  }

  public record TenantProtection(UUID tenantId, Instant retainUntil, boolean held) {

    public TenantProtection {
      Objects.requireNonNull(tenantId, "tenantId");
      Objects.requireNonNull(retainUntil, "retainUntil");
    }
  }

  /** Already authorized elevated approval from trusted records; not a client-supplied assertion. */
  public record Approval(UUID approvalId, UUID approvedBy, StoredArchive source, Instant approvedAt,
      Instant validUntil) {

    public Approval {
      Objects.requireNonNull(approvalId, "approvalId");
      Objects.requireNonNull(approvedBy, "approvedBy");
      Objects.requireNonNull(source, "source");
      Objects.requireNonNull(approvedAt, "approvedAt");
      Objects.requireNonNull(validUntil, "validUntil");
      if (!validUntil.isAfter(approvedAt)) {
        throw new IllegalArgumentException("Invalid retention approval interval");
      }
    }

    @Override
    public String toString() {
      return "Approval[redacted]";
    }
  }

  /** Complete coherent catalog/hold/dependency snapshot; no unknown state may be defaulted to false. */
  public record Snapshot(StoredArchive source, long catalogVersion, Instant checkedAt,
      Instant validUntil, UUID lastValidSetId, boolean complete, List<TenantProtection> tenants,
      boolean dependencyExists, Optional<Approval> approval) {

    public Snapshot {
      Objects.requireNonNull(source, "source");
      Objects.requireNonNull(checkedAt, "checkedAt");
      Objects.requireNonNull(validUntil, "validUntil");
      Objects.requireNonNull(lastValidSetId, "lastValidSetId");
      Objects.requireNonNull(approval, "approval");
      tenants = List.copyOf(tenants);
      var ids = new HashSet<UUID>();
      if (catalogVersion < 1 || !validUntil.isAfter(checkedAt)
          || tenants.size() > BackupManifestSigner.MAX_TENANTS
          || tenants.stream().anyMatch(tenant -> !ids.add(tenant.tenantId()))) {
        throw new IllegalArgumentException("Invalid retention evidence snapshot");
      }
    }

    @Override
    public String toString() {
      return "Snapshot[redacted]";
    }
  }

  public enum Blocker {
    EVIDENCE_MISMATCH, EVIDENCE_STALE, NOT_COMPLETE, LAST_VALID_SET, DEPENDENCY_EXISTS,
    COVERAGE_INCOMPLETE, RETENTION_ACTIVE, LEGAL_HOLD, APPROVAL_REQUIRED, APPROVAL_MISMATCH,
    APPROVAL_EXPIRED
  }

  /** Executor must reauthorize and recheck under the same catalog/hold fencing protocol, not trust this. */
  public record Decision(StoredArchive source, long catalogVersion, Instant evaluatedAt,
      Set<Blocker> blockers) {

    public Decision {
      Objects.requireNonNull(source, "source");
      Objects.requireNonNull(evaluatedAt, "evaluatedAt");
      if (catalogVersion < 1) {
        throw new IllegalArgumentException("Invalid retention decision revision");
      }
      blockers = Set.copyOf(blockers);
    }

    public boolean eligible() {
      return blockers.isEmpty();
    }

    @Override
    public String toString() {
      return "Decision[redacted]";
    }
  }
}