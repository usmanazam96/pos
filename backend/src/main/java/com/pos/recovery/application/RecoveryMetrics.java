package com.pos.recovery.application;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Measures an explicitly timed reconciled drill, not an operational readiness or cutover grant. */
public final class RecoveryMetrics {

  private RecoveryMetrics() {
  }

  public static Measurement measure(RecoveryPreflight.Result preflight,
      RecoveryReconciliation.Report reconciliation, Timeline timeline, Targets targets) {
    Objects.requireNonNull(preflight, "preflight");
    Objects.requireNonNull(reconciliation, "reconciliation");
    Objects.requireNonNull(timeline, "timeline");
    Objects.requireNonNull(targets, "targets");
    var request = preflight.request();
    var context = reconciliation.context();
    if (!request.drillId().equals(context.drillId()) || !request.source().equals(context.source())
        || !request.target().id().equals(context.targetId())
        || !request.target().configurationDigest().equals(context.targetDigest())) {
      throw new MeasurementException(FailureCode.EVIDENCE_MISMATCH);
    }
    if (!reconciliation.passed()) {
      throw new MeasurementException(FailureCode.RECONCILIATION_INCOMPLETE);
    }
    var snapshot = preflight.archive().manifest().manifest().snapshot();
    if (timeline.cutoffAt().isBefore(snapshot.snapshotAt())
        || timeline.recoveryStartedAt().isBefore(timeline.cutoffAt())
        || timeline.usableAt().isBefore(timeline.recoveryStartedAt())
        || preflight.checkedAt().isBefore(timeline.recoveryStartedAt())
        || preflight.checkedAt().isBefore(snapshot.completedAt())
        || timeline.usableAt().isBefore(preflight.checkedAt())) {
      throw new MeasurementException(FailureCode.INVALID_TIMELINE);
    }
    return new Measurement(context, targets,
        Duration.between(snapshot.snapshotAt(), timeline.cutoffAt()),
        Duration.between(timeline.recoveryStartedAt(), timeline.usableAt()));
  }

  /** Captured by the authorized drill runner; upload completion is not the recovered boundary. */
  public record Timeline(Instant cutoffAt, Instant recoveryStartedAt, Instant usableAt) {

    public Timeline {
      Objects.requireNonNull(cutoffAt, "cutoffAt");
      Objects.requireNonNull(recoveryStartedAt, "recoveryStartedAt");
      Objects.requireNonNull(usableAt, "usableAt");
    }
  }

  /** Business-approved targets with exact policy revision; changing policy invalidates reuse. */
  public record Targets(UUID policyId, long policyVersion, long rpoSeconds, long rtoSeconds) {

    public Targets {
      Objects.requireNonNull(policyId, "policyId");
      if (policyVersion < 1 || rpoSeconds < 1 || rtoSeconds < 1) {
        throw new IllegalArgumentException("Invalid approved recovery targets");
      }
    }
  }

  public static final class Measurement {

    private final RecoveryReconciliation.Context context;
    private final Targets targets;
    private final Duration rpo;
    private final Duration rto;

    private Measurement(RecoveryReconciliation.Context context, Targets targets, Duration rpo,
        Duration rto) {
      this.context = context;
      this.targets = targets;
      this.rpo = rpo;
      this.rto = rto;
    }

    public RecoveryReconciliation.Context context() {
      return context;
    }

    public Targets targets() {
      return targets;
    }

    public Duration rpo() {
      return rpo;
    }

    public Duration rto() {
      return rto;
    }

    public boolean rpoMet() {
      return rpo.compareTo(Duration.ofSeconds(targets.rpoSeconds())) <= 0;
    }

    public boolean rtoMet() {
      return rto.compareTo(Duration.ofSeconds(targets.rtoSeconds())) <= 0;
    }

    public boolean withinTargets() {
      return rpoMet() && rtoMet();
    }

    @Override
    public String toString() {
      return "Measurement[redacted]";
    }
  }

  public enum FailureCode {
    EVIDENCE_MISMATCH, RECONCILIATION_INCOMPLETE, INVALID_TIMELINE
  }

  public static final class MeasurementException extends RuntimeException {

    private final FailureCode code;

    private MeasurementException(FailureCode code) {
      super("Recovery measurement failed: " + code);
      this.code = code;
    }

    public FailureCode code() {
      return code;
    }
  }
}