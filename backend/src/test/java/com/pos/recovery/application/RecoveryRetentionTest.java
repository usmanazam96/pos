package com.pos.recovery.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pos.recovery.application.BackupManifestSigner.TenantCoverage;
import com.pos.recovery.application.BackupObjectVerifier.StoredArchive;
import com.pos.recovery.application.RecoveryRetention.Approval;
import com.pos.recovery.application.RecoveryRetention.Blocker;
import com.pos.recovery.application.RecoveryRetention.Snapshot;
import com.pos.recovery.application.RecoveryRetention.TenantProtection;
import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RecoveryRetentionTest {

  private final UUID first = BackupRecoveryFixture.TENANT;
  private final UUID second = new UUID(0, 11);
  private final BackupRecoveryFixture fixture = new BackupRecoveryFixture(List.of(
      new TenantCoverage(first, List.of()), new TenantCoverage(second, List.of(new UUID(0, 12)))));
  private final StoredArchive source = new StoredArchive(new BackupObjectStore.Version("remote",
      new UUID(0, 70), "v1"), fixture.reference, fixture.pin);
  private final BackupObjectVerifier.VerifiedObject verified = new BackupObjectVerifier(version ->
      new ByteArrayInputStream(fixture.bytes), fixture.archive).verify(source);
  private final Instant now = BackupRecoveryFixture.SNAPSHOT.plusSeconds(86400);
  private final List<TenantProtection> protections = List.of(new TenantProtection(first, now, false),
      new TenantProtection(second, now, false));
  private final Approval approval = new Approval(new UUID(0, 71), new UUID(0, 72), source,
      now.minusSeconds(1), now.plusSeconds(60));

  @Test
  void exactExpiryWithEveryTenantExpiredAndApprovedIsEligibleButPerformsNoDeletion() {
    var decision = assess(snapshot(protections, Optional.of(approval)));
    assertTrue(decision.eligible());
    assertEquals(Set.of(), decision.blockers());
    assertEquals(source, decision.source());
    assertEquals(7, decision.catalogVersion());
    assertEquals(now, decision.evaluatedAt());
    assertEquals("Decision[redacted]", decision.toString());
  }

  @Test
  void anyCoveredTenantHoldOrLongerRetentionProtectsTheEntireSharedSet() {
    for (var tenant : List.of(first, second)) {
      var held = protections.stream().map(item -> new TenantProtection(item.tenantId(), now,
          item.tenantId().equals(tenant))).toList();
      assertEquals(Set.of(Blocker.LEGAL_HOLD), assess(snapshot(held, Optional.of(approval))).blockers());
      var retained = protections.stream().map(item -> new TenantProtection(item.tenantId(),
          item.tenantId().equals(tenant) ? now.plusNanos(1) : now, false)).toList();
      assertEquals(Set.of(Blocker.RETENTION_ACTIVE),
          assess(snapshot(retained, Optional.of(approval))).blockers());
    }
  }

  @Test
  void signedRetentionDeclarationCannotBeShortenedByNewCatalogInputs() {
    var records = snapshot(protections.stream().map(item -> new TenantProtection(item.tenantId(),
        now.minusSeconds(10), false)).toList(), Optional.of(approval));
    var decision = RecoveryRetention.assess(verified, records, now.minusNanos(1));
    assertEquals(Set.of(Blocker.RETENTION_ACTIVE), decision.blockers());
  }

  @Test
  void missingExtraOrSubstitutedTenantEvidenceAlwaysBlocks() {
    for (var tenants : List.of(List.<TenantProtection>of(), List.of(protections.getFirst()),
        List.of(protections.getFirst(), new TenantProtection(new UUID(0, 99), now, false)))) {
      assertEquals(Set.of(Blocker.COVERAGE_INCOMPLETE),
          assess(snapshot(tenants, Optional.of(approval))).blockers());
    }
  }

  @Test
  void lastValidSetIncompleteStatusAndDependenciesAreIndependentBlockers() {
    var records = snapshot(protections, Optional.of(approval));
    var blocked = new Snapshot(source, 7, records.checkedAt(), records.validUntil(),
        fixture.reference.recoverySetId(), false, protections, true, records.approval());
    assertEquals(Set.of(Blocker.LAST_VALID_SET, Blocker.NOT_COMPLETE, Blocker.DEPENDENCY_EXISTS),
        assess(blocked).blockers());
    assertFalse(assess(blocked).eligible());
  }

  @Test
  void missingWrongOrExpiredApprovalCannotBeUsed() {
    assertEquals(Set.of(Blocker.APPROVAL_REQUIRED), assess(snapshot(protections, Optional.empty())).blockers());
    var expired = new Approval(approval.approvalId(), approval.approvedBy(), source,
        now.minusSeconds(60), now);
    var future = new Approval(approval.approvalId(), approval.approvedBy(), source,
        now.plusNanos(1), now.plusSeconds(60));
    for (var invalid : List.of(expired, future)) {
      assertEquals(Set.of(Blocker.APPROVAL_EXPIRED),
          assess(snapshot(protections, Optional.of(invalid))).blockers());
    }
    var wrong = new Approval(approval.approvalId(), approval.approvedBy(), otherSource(),
        approval.approvedAt(), approval.validUntil());
    assertEquals(Set.of(Blocker.APPROVAL_MISMATCH),
        assess(snapshot(protections, Optional.of(wrong))).blockers());
  }

  @Test
  void staleFutureAndWrongSourceSnapshotsFailClosed() {
    var records = snapshot(protections, Optional.of(approval));
    for (var stale : List.of(
        new Snapshot(source, 7, now.minusSeconds(60), now, records.lastValidSetId(), true,
            protections, false, records.approval()),
        new Snapshot(source, 7, now.plusNanos(1), now.plusSeconds(60), records.lastValidSetId(), true,
            protections, false, records.approval()))) {
      assertEquals(Set.of(Blocker.EVIDENCE_STALE), assess(stale).blockers());
    }
    var wrong = new Snapshot(otherSource(), 7, records.checkedAt(), records.validUntil(),
        records.lastValidSetId(), true, protections, false, records.approval());
    assertEquals(Set.of(Blocker.EVIDENCE_MISMATCH), assess(wrong).blockers());
  }

  @Test
  void immutableEvidenceRejectsDuplicatesInvalidIntervalsAndRevision() {
    var mutable = new ArrayList<>(protections);
    var records = snapshot(mutable, Optional.of(approval));
    mutable.clear();
    assertTrue(assess(records).eligible());
    assertThrows(UnsupportedOperationException.class, () -> records.tenants().clear());
    assertThrows(UnsupportedOperationException.class, () -> assess(records).blockers().clear());
    assertThrows(IllegalArgumentException.class,
        () -> snapshot(List.of(protections.getFirst(), protections.getFirst()), Optional.of(approval)));
    assertThrows(IllegalArgumentException.class, () -> new Snapshot(source, 0, now, now.plusSeconds(1),
        new UUID(0, 99), true, protections, false, Optional.of(approval)));
    assertThrows(IllegalArgumentException.class, () -> new Snapshot(source, 7, now, now,
        new UUID(0, 99), true, protections, false, Optional.of(approval)));
    assertEquals("Snapshot[redacted]", records.toString());
    assertEquals("Approval[redacted]", approval.toString());
  }

  private RecoveryRetention.Decision assess(Snapshot records) {
    return RecoveryRetention.assess(verified, records, now);
  }

  private Snapshot snapshot(List<TenantProtection> tenants, Optional<Approval> authorized) {
    return new Snapshot(source, 7, now.minusSeconds(1), now.plusSeconds(60), new UUID(0, 99), true,
        tenants, false, authorized);
  }

  private StoredArchive otherSource() {
    return new StoredArchive(new BackupObjectStore.Version("remote", source.version().objectId(), "v2"),
        fixture.reference, fixture.pin);
  }
}