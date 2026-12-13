package com.pos.recovery.application;

import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Checks trusted infrastructure attestations; does not itself install network or worker fences. */
public final class RecoveryIsolation {

  private RecoveryIsolation() {
  }

  public static void require(Target expected, UUID fencingToken, Evidence evidence, Instant now) {
    Objects.requireNonNull(expected, "expected");
    Objects.requireNonNull(fencingToken, "fencingToken");
    Objects.requireNonNull(evidence, "evidence");
    Objects.requireNonNull(now, "now");
    if (!expected.equals(evidence.target()) || !fencingToken.equals(evidence.fencingToken())) {
      throw new IsolationException(FailureCode.TARGET_MISMATCH);
    }
    if (now.isBefore(evidence.checkedAt()) || !now.isBefore(evidence.validUntil())) {
      throw new IsolationException(FailureCode.TARGET_EVIDENCE_STALE);
    }
    if (evidence.production() || !evidence.networkIsolated() || !evidence.workerGuardEnabled()
        || !evidence.blockedChannels().containsAll(Set.of(Channel.values()))) {
      throw new IsolationException(FailureCode.TARGET_NOT_ISOLATED);
    }
    if (!evidence.empty()) {
      throw new IsolationException(FailureCode.TARGET_NOT_EMPTY);
    }
  }

  public record Target(UUID id, String configurationDigest) {

    public Target {
      Objects.requireNonNull(id, "id");
      if (configurationDigest == null || !configurationDigest.matches("[0-9a-f]{64}")) {
        throw new IllegalArgumentException("Invalid recovery target digest");
      }
    }

    @Override
    public String toString() {
      return "Target[redacted]";
    }
  }

  public enum Channel {
    EMAIL, SMS, PUSH, STOREFRONT, FISCAL, PAYMENT, HARDWARE, OUTBOUND_JOBS
  }

  /** Evidence must come from a live, independently authorized infrastructure probe, not a request. */
  public record Evidence(Target target, UUID fencingToken, Instant checkedAt, Instant validUntil,
      boolean production, boolean empty, boolean networkIsolated, boolean workerGuardEnabled,
      Set<Channel> blockedChannels) {

    public Evidence {
      Objects.requireNonNull(target, "target");
      Objects.requireNonNull(fencingToken, "fencingToken");
      Objects.requireNonNull(checkedAt, "checkedAt");
      Objects.requireNonNull(validUntil, "validUntil");
      if (!validUntil.isAfter(checkedAt)) {
        throw new IllegalArgumentException("Invalid isolation evidence interval");
      }
      blockedChannels = Set.copyOf(blockedChannels);
    }

    @Override
    public String toString() {
      return "Evidence[redacted]";
    }
  }

  public enum FailureCode {
    TARGET_MISMATCH, TARGET_EVIDENCE_STALE, TARGET_NOT_ISOLATED, TARGET_NOT_EMPTY
  }

  public static final class IsolationException extends RuntimeException {

    private final FailureCode code;

    private IsolationException(FailureCode code) {
      super("Recovery isolation check failed: " + code);
      this.code = code;
    }

    public FailureCode code() {
      return code;
    }
  }
}