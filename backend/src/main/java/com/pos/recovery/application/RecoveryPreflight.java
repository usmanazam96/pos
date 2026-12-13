package com.pos.recovery.application;

import com.pos.recovery.application.BackupManifestSigner.TenantCoverage;
import com.pos.recovery.application.BackupObjectVerifier.StoredArchive;
import com.pos.recovery.application.BackupObjectVerifier.VerifiedObject;
import com.pos.recovery.application.RecoveryIsolation.Evidence;
import com.pos.recovery.application.RecoveryIsolation.Target;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Validates a drill candidate without importing data, creating targets or granting cutover authority. */
public final class RecoveryPreflight {

  private final BackupObjectVerifier verifier;
  private final IsolationProbe isolation;
  private final Clock clock;

  public RecoveryPreflight(BackupObjectVerifier verifier, IsolationProbe isolation, Clock clock) {
    this.verifier = Objects.requireNonNull(verifier, "verifier");
    this.isolation = Objects.requireNonNull(isolation, "isolation");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  public Result validate(Request request) {
    Objects.requireNonNull(request, "request");
    requireIsolation(request);
    var archive = verifier.verify(request.source());
    RecoveryCoverage.requireExact(archive.manifest(), request.coverage());
    RecoveryCompatibility.requireSupported(archive.manifest(), request.approvedProfiles());
    var evidence = requireIsolation(request);
    var checkedAt = clock.instant();
    RecoveryIsolation.require(request.target(), request.fencingToken(), evidence, checkedAt);
    return new Result(request, archive, evidence, checkedAt);
  }

  private Evidence requireIsolation(Request request) {
    Evidence evidence;
    try {
      evidence = Objects.requireNonNull(isolation.inspect(request.target(), request.fencingToken()));
    } catch (RuntimeException exception) {
      throw new ProbeUnavailableException();
    }
    RecoveryIsolation.require(request.target(), request.fencingToken(), evidence, clock.instant());
    return evidence;
  }

  /** Adapter must attest current emptiness and enforce an exclusive, continuously fenced target. */
  public interface IsolationProbe {

    Evidence inspect(Target target, UUID fencingToken);
  }

  /** Independently authorized deployment inputs, never values copied from an untrusted archive. */
  public record Request(UUID drillId, StoredArchive source, Target target, UUID fencingToken,
      List<TenantCoverage> coverage, List<RecoveryCompatibility.Profile> approvedProfiles) {

    public Request {
      Objects.requireNonNull(drillId, "drillId");
      Objects.requireNonNull(source, "source");
      Objects.requireNonNull(target, "target");
      Objects.requireNonNull(fencingToken, "fencingToken");
      coverage = List.copyOf(coverage);
      approvedProfiles = List.copyOf(approvedProfiles);
      if (coverage.isEmpty() || coverage.size() > BackupManifestSigner.MAX_TENANTS || approvedProfiles.isEmpty()
          || approvedProfiles.size() > 128) {
        throw new IllegalArgumentException("Invalid recovery preflight policy bounds");
      }
    }

    @Override
    public String toString() {
      return "Request[redacted]";
    }
  }

  /** Point-in-time evidence only. Actual import must reverify source and continuously enforce fences. */
  public static final class Result {

    private final Request request;
    private final VerifiedObject archive;
    private final Evidence isolation;
    private final Instant checkedAt;

    private Result(Request request, VerifiedObject archive, Evidence isolation, Instant checkedAt) {
      this.request = request;
      this.archive = archive;
      this.isolation = isolation;
      this.checkedAt = checkedAt;
    }

    public Request request() {
      return request;
    }

    public VerifiedObject archive() {
      return archive;
    }

    public Evidence isolation() {
      return isolation;
    }

    public Instant checkedAt() {
      return checkedAt;
    }

    @Override
    public String toString() {
      return "Result[redacted]";
    }
  }

  public static final class ProbeUnavailableException extends RuntimeException {

    private ProbeUnavailableException() {
      super("Recovery isolation probe unavailable");
    }
  }
}