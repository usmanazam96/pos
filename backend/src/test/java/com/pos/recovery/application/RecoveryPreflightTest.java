package com.pos.recovery.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.pos.recovery.application.BackupManifestSigner.TenantCoverage;
import com.pos.recovery.application.BackupObjectVerifier.StoredArchive;
import com.pos.recovery.application.RecoveryIsolation.Channel;
import com.pos.recovery.application.RecoveryIsolation.Evidence;
import com.pos.recovery.application.RecoveryIsolation.Target;
import com.pos.recovery.application.RecoveryPreflight.Request;
import java.io.ByteArrayInputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class RecoveryPreflightTest {

  private final BackupRecoveryFixture fixture = new BackupRecoveryFixture();
  private final MutableClock clock = new MutableClock();
  private final Target target = new Target(new UUID(0, 30), "d".repeat(64));
  private final UUID fence = new UUID(0, 31);
  private final StoredArchive source = new StoredArchive(new BackupObjectStore.Version("remote",
      new UUID(0, 40), "v1"), fixture.reference, fixture.pin);
  private final AtomicInteger reads = new AtomicInteger();

  @Test
  void realArchivePassesOnlyAfterBothLiveIsolationProbesAndExactPolicyChecks() {
    var probes = new AtomicInteger();
    var ready = new RecoveryPreflight(verifier(), (expected, token) -> {
      assertEquals(target, expected);
      assertEquals(fence, token);
      assertEquals(probes.get(), reads.get());
      probes.incrementAndGet();
      return evidence(true);
    }, clock).validate(request());
    assertEquals(2, probes.get());
    assertEquals(1, reads.get());
    assertEquals(source, ready.archive().source());
    assertEquals(request(), ready.request());
    assertEquals(clock.instant(), ready.checkedAt());
    assertEquals("Result[redacted]", ready.toString());
  }

  @Test
  void aNonemptyTargetFailsBeforeArchiveOrKeyAccess() {
    int unwraps = fixture.keys.unwraps;
    assertThrows(RecoveryIsolation.IsolationException.class, () -> new RecoveryPreflight(verifier(),
        (expected, token) -> evidence(false), clock).validate(request()));
    assertEquals(0, reads.get());
    assertEquals(unwraps, fixture.keys.unwraps);
  }

  @Test
  void targetChangesDuringReadBackAreRejectedByTheSecondProbe() {
    var probes = new AtomicInteger();
    assertThrows(RecoveryIsolation.IsolationException.class, () -> new RecoveryPreflight(verifier(),
        (expected, token) -> evidence(probes.incrementAndGet() == 1), clock).validate(request()));
    assertEquals(2, probes.get());
    assertEquals(1, reads.get());
  }

  @Test
  void evidenceExpiringDuringReadBackCannotAuthorizeTheResult() {
    var verifier = new BackupObjectVerifier(version -> {
      clock.now = clock.now.plusSeconds(60);
      return new ByteArrayInputStream(fixture.bytes);
    }, fixture.archive);
    var failure = assertThrows(RecoveryIsolation.IsolationException.class,
        () -> new RecoveryPreflight(verifier, (expected, token) -> evidence(true), clock)
            .validate(request()));
    assertEquals(RecoveryIsolation.FailureCode.TARGET_EVIDENCE_STALE, failure.code());
  }

  @Test
  void wrongCoverageAndUnsupportedExactProfileNeverProducePreflightSuccess() {
    var request = request();
    var differentCoverage = new Request(request.drillId(), source, target, fence,
        List.of(new TenantCoverage(new UUID(0, 99), List.of())), request.approvedProfiles());
    assertThrows(RecoveryCoverage.CoverageException.class, () -> preflight().validate(differentCoverage));
    var profile = request.approvedProfiles().getFirst();
    var unsupported = new RecoveryCompatibility.Profile(18, 18, profile.appVersion(),
        profile.schemaVersion(), profile.releaseDigest(), profile.flywayHistoryDigest(),
        profile.configurationDigest(), profile.extensions(), profile.timezone());
    var differentProfile = new Request(request.drillId(), source, target, fence, request.coverage(),
        List.of(unsupported));
    assertThrows(RecoveryCompatibility.CompatibilityException.class,
        () -> preflight().validate(differentProfile));
  }

  @Test
  void invalidArchiveNeverReachesTheSecondProbe() {
    var probes = new AtomicInteger();
    var verifier = new BackupObjectVerifier(version -> new ByteArrayInputStream(new byte[] {0}),
        fixture.archive);
    assertThrows(BackupObjectVerifier.VerificationException.class, () -> new RecoveryPreflight(verifier,
        (expected, token) -> { probes.incrementAndGet(); return evidence(true); }, clock)
        .validate(request()));
    assertEquals(1, probes.get());
  }

  @Test
  void probeFailuresAreSanitizedAndDoNotReadArchives() {
    var failure = assertThrows(RecoveryPreflight.ProbeUnavailableException.class,
        () -> new RecoveryPreflight(verifier(), (expected, token) -> {
          throw new IllegalStateException("secret-infrastructure-error");
        }, clock).validate(request()));
    assertEquals("Recovery isolation probe unavailable", failure.getMessage());
    assertNull(failure.getCause());
    assertEquals(0, reads.get());
  }

  @Test
  void requestPoliciesAreBoundedImmutableSnapshots() {
    var request = request();
    var coverage = new ArrayList<>(request.coverage());
    var profiles = new ArrayList<>(request.approvedProfiles());
    var copied = new Request(request.drillId(), source, target, fence, coverage, profiles);
    coverage.clear();
    profiles.clear();
    assertEquals(request, copied);
    assertThrows(UnsupportedOperationException.class, () -> copied.coverage().clear());
    assertThrows(IllegalArgumentException.class, () -> new Request(request.drillId(), source, target,
        fence, List.of(), request.approvedProfiles()));
    assertEquals("Request[redacted]", request.toString());
  }

  private RecoveryPreflight preflight() {
    return new RecoveryPreflight(verifier(), (expected, token) -> evidence(true), clock);
  }

  private BackupObjectVerifier verifier() {
    return new BackupObjectVerifier(version -> {
      reads.incrementAndGet();
      return new ByteArrayInputStream(fixture.bytes);
    }, fixture.archive);
  }

  private Evidence evidence(boolean empty) {
    return new Evidence(target, fence, BackupRecoveryFixture.SNAPSHOT,
        BackupRecoveryFixture.SNAPSHOT.plusSeconds(60), false, empty, true, true, Set.of(Channel.values()));
  }

  private Request request() {
    var snapshot = fixture.verified.manifest().snapshot();
    var profile = new RecoveryCompatibility.Profile(snapshot.postgresMajor(), snapshot.dumpToolMajor(),
        snapshot.appVersion(), snapshot.schemaVersion(), snapshot.releaseDigest(),
        snapshot.flywayHistoryDigest(), snapshot.configurationDigest(), snapshot.extensions(),
        snapshot.timezone());
    return new Request(new UUID(0, 41), source, target, fence, fixture.verified.manifest().coverage(),
        List.of(profile));
  }

  private static final class MutableClock extends Clock {

    private Instant now = BackupRecoveryFixture.SNAPSHOT;

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }
}