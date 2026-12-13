package com.pos.recovery.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pos.recovery.application.BackupObjectVerifier.StoredArchive;
import com.pos.recovery.application.RecoveryMetrics.FailureCode;
import com.pos.recovery.application.RecoveryMetrics.Targets;
import com.pos.recovery.application.RecoveryMetrics.Timeline;
import com.pos.recovery.application.RecoveryReconciliation.Context;
import com.pos.recovery.application.RecoveryReconciliation.Evidence;
import com.pos.recovery.application.RecoveryReconciliation.Module;
import java.io.ByteArrayInputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RecoveryMetricsTest {

  private final BackupRecoveryFixture fixture = new BackupRecoveryFixture();
  private final Instant snapshot = BackupRecoveryFixture.SNAPSHOT;
  private final RecoveryPreflight.Result ready = preflight();
  private final Context context = new Context(ready.request().drillId(), ready.request().source(),
      ready.request().target().id(), ready.request().target().configurationDigest());
  private final Targets targets = new Targets(new UUID(0, 60), 1, 120, 60);
  private final Timeline timeline = new Timeline(snapshot.plusSeconds(120), snapshot.plusSeconds(120),
      snapshot.plusSeconds(180));

  @Test
  void measuresFromSnapshotAndDeclaredRecoveryStartNotUploadCompletion() {
    var measurement = RecoveryMetrics.measure(ready, report(context, false), timeline, targets);
    assertEquals(Duration.ofSeconds(120), measurement.rpo());
    assertEquals(Duration.ofSeconds(60), measurement.rto());
    assertTrue(measurement.withinTargets());
    assertEquals(context, measurement.context());
    assertEquals(targets, measurement.targets());
    assertEquals("Measurement[redacted]", measurement.toString());
  }

  @Test
  void oneNanosecondOverEachTargetFailsWithoutRoundingDown() {
    var lossOver = new Timeline(timeline.cutoffAt().plusNanos(1),
        timeline.recoveryStartedAt().plusNanos(1), timeline.usableAt());
    var loss = RecoveryMetrics.measure(ready, report(context, false), lossOver, targets);
    assertFalse(loss.rpoMet());
    assertTrue(loss.rtoMet());
    var time = RecoveryMetrics.measure(ready, report(context, false),
        new Timeline(timeline.cutoffAt(), timeline.recoveryStartedAt(), timeline.usableAt().plusNanos(1)),
        targets);
    assertTrue(time.rpoMet());
    assertFalse(time.rtoMet());
    assertFalse(time.withinTargets());
  }

  @Test
  void failedReconciliationCannotClaimAUsableRecoveryTime() {
    failure(FailureCode.RECONCILIATION_INCOMPLETE,
        () -> RecoveryMetrics.measure(ready, report(context, true), timeline, targets));
  }

  @Test
  void anotherDrillSourceOrTargetCannotSupplyTheReconciliationEvidence() {
    var otherSource = new StoredArchive(context.source().version(), context.source().reference(),
        new BackupArtifact.Pin(1, "f".repeat(64)));
    for (var other : List.of(
        new Context(new UUID(0, 99), context.source(), context.targetId(), context.targetDigest()),
        new Context(context.drillId(), otherSource, context.targetId(), context.targetDigest()),
        new Context(context.drillId(), context.source(), new UUID(0, 99), context.targetDigest()),
        new Context(context.drillId(), context.source(), context.targetId(), "f".repeat(64)))) {
      failure(FailureCode.EVIDENCE_MISMATCH,
          () -> RecoveryMetrics.measure(ready, report(other, false), timeline, targets));
    }
  }

  @Test
  void impossibleTimelinesAreRejectedNotClampedToZero() {
    for (var invalid : List.of(
        new Timeline(snapshot.minusNanos(1), timeline.recoveryStartedAt(), timeline.usableAt()),
        new Timeline(timeline.cutoffAt(), timeline.cutoffAt().minusNanos(1), timeline.usableAt()),
        new Timeline(timeline.cutoffAt(), timeline.recoveryStartedAt(), snapshot),
        new Timeline(timeline.cutoffAt(), snapshot.plusSeconds(151), timeline.usableAt()),
        new Timeline(timeline.cutoffAt(), timeline.recoveryStartedAt(), snapshot.plusSeconds(149)))) {
      failure(FailureCode.INVALID_TIMELINE,
          () -> RecoveryMetrics.measure(ready, report(context, false), invalid, targets));
    }
  }

  @Test
  void targetsRequirePositiveValuesAndRetainExactPolicyRevision() {
    for (long value : new long[] {0, -1}) {
      assertThrows(IllegalArgumentException.class, () -> new Targets(targets.policyId(), value, 1, 1));
      assertThrows(IllegalArgumentException.class, () -> new Targets(targets.policyId(), 1, value, 1));
      assertThrows(IllegalArgumentException.class, () -> new Targets(targets.policyId(), 1, 1, value));
    }
    var changed = new Targets(targets.policyId(), 2, 1, 1);
    var measurement = RecoveryMetrics.measure(ready, report(context, false), timeline, changed);
    assertEquals(2, measurement.targets().policyVersion());
    assertFalse(measurement.withinTargets());
  }

  private RecoveryPreflight.Result preflight() {
    var at = snapshot.plusSeconds(150);
    var target = new RecoveryIsolation.Target(new UUID(0, 61), "d".repeat(64));
    var fence = new UUID(0, 62);
    var source = new StoredArchive(new BackupObjectStore.Version("remote", new UUID(0, 63), "v1"),
        fixture.reference, fixture.pin);
    var snapshotMetadata = fixture.verified.manifest().snapshot();
    var profile = new RecoveryCompatibility.Profile(17, 17, snapshotMetadata.appVersion(),
        snapshotMetadata.schemaVersion(), snapshotMetadata.releaseDigest(),
        snapshotMetadata.flywayHistoryDigest(), snapshotMetadata.configurationDigest(), List.of(), "UTC");
    return new RecoveryPreflight(new BackupObjectVerifier(version -> new ByteArrayInputStream(fixture.bytes),
        fixture.archive), (expected, token) -> new RecoveryIsolation.Evidence(target, fence, at,
            at.plusSeconds(60), false, true, true, true, Set.of(RecoveryIsolation.Channel.values())),
        Clock.fixed(at, ZoneOffset.UTC)).validate(new RecoveryPreflight.Request(new UUID(0, 64),
            source, target, fence, fixture.verified.manifest().coverage(), List.of(profile)));
  }

  private RecoveryReconciliation.Report report(Context binding, boolean mismatch) {
    var owners = new EnumMap<Module, RecoveryReconciliation.OwnerCheck>(Module.class);
    for (var module : Module.values()) {
      owners.put(module, expected -> new Evidence(expected, module, "a".repeat(64),
          (mismatch && module == Module.AUDIT ? "b" : "a").repeat(64)));
    }
    return new RecoveryReconciliation(owners).run(binding);
  }

  private static void failure(FailureCode code, Runnable action) {
    var exception = assertThrows(RecoveryMetrics.MeasurementException.class, action::run);
    assertEquals(code, exception.code());
    assertEquals("Recovery measurement failed: " + code, exception.getMessage());
    assertNull(exception.getCause());
  }
}