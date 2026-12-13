package com.pos.recovery.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.pos.recovery.application.RecoveryIsolation.Channel;
import com.pos.recovery.application.RecoveryIsolation.Evidence;
import com.pos.recovery.application.RecoveryIsolation.FailureCode;
import com.pos.recovery.application.RecoveryIsolation.Target;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RecoveryIsolationTest {

  private final Instant at = BackupRecoveryFixture.SNAPSHOT;
  private final Target target = new Target(new UUID(0, 30), "d".repeat(64));
  private final UUID fence = new UUID(0, 31);

  @Test
  void freshExactEmptyFencedAndFullySuppressedTargetPasses() {
    var evidence = evidence(false, true, true, true, Set.of(Channel.values()));
    RecoveryIsolation.require(target, fence, evidence, at);
    RecoveryIsolation.require(target, fence, evidence, at.plusSeconds(60).minusNanos(1));
  }

  @Test
  void staleAndFutureEvidenceFailAtExactBoundaries() {
    var evidence = evidence(false, true, true, true, Set.of(Channel.values()));
    failure(FailureCode.TARGET_EVIDENCE_STALE,
        () -> RecoveryIsolation.require(target, fence, evidence, at.minusNanos(1)));
    failure(FailureCode.TARGET_EVIDENCE_STALE,
        () -> RecoveryIsolation.require(target, fence, evidence, at.plusSeconds(60)));
  }

  @Test
  void everyOutboundChannelMustBeExplicitlyBlocked() {
    for (var channel : Channel.values()) {
      var blocked = new HashSet<>(Set.of(Channel.values()));
      blocked.remove(channel);
      failure(FailureCode.TARGET_NOT_ISOLATED, () -> RecoveryIsolation.require(target, fence,
          evidence(false, true, true, true, blocked), at));
    }
  }

  @Test
  void productionNetworkAndWorkerGuardFailuresCannotBeOverridden() {
    for (var evidence : new Evidence[] {
        evidence(true, true, true, true, Set.of(Channel.values())),
        evidence(false, true, false, true, Set.of(Channel.values())),
        evidence(false, true, true, false, Set.of(Channel.values()))}) {
      failure(FailureCode.TARGET_NOT_ISOLATED,
          () -> RecoveryIsolation.require(target, fence, evidence, at));
    }
  }

  @Test
  void anExistingDatabaseIsNeverAnAllowedRestoreTarget() {
    failure(FailureCode.TARGET_NOT_EMPTY, () -> RecoveryIsolation.require(target, fence,
        evidence(false, false, true, true, Set.of(Channel.values())), at));
  }

  @Test
  void changedTargetDigestIdentityOrFenceFails() {
    var evidence = evidence(false, true, true, true, Set.of(Channel.values()));
    for (var expected : new Target[] {new Target(target.id(), "e".repeat(64)),
        new Target(new UUID(0, 32), target.configurationDigest())}) {
      failure(FailureCode.TARGET_MISMATCH,
          () -> RecoveryIsolation.require(expected, fence, evidence, at));
    }
    failure(FailureCode.TARGET_MISMATCH,
        () -> RecoveryIsolation.require(target, new UUID(0, 32), evidence, at));
  }

  @Test
  void evidenceIsImmutableValidatedAndRedacted() {
    var blocked = new HashSet<>(Set.of(Channel.values()));
    var evidence = evidence(false, true, true, true, blocked);
    blocked.clear();
    RecoveryIsolation.require(target, fence, evidence, at);
    assertThrows(UnsupportedOperationException.class, () -> evidence.blockedChannels().clear());
    assertThrows(IllegalArgumentException.class, () -> new Evidence(target, fence, at, at,
        false, true, true, true, Set.of()));
    assertThrows(IllegalArgumentException.class, () -> new Target(target.id(), "bad"));
    assertEquals("Evidence[redacted]", evidence.toString());
    assertEquals("Target[redacted]", target.toString());
  }

  private Evidence evidence(boolean production, boolean empty, boolean network, boolean worker,
      Set<Channel> channels) {
    return new Evidence(target, fence, at, at.plusSeconds(60), production, empty, network, worker,
        channels);
  }

  private static void failure(FailureCode code, Runnable action) {
    var exception = assertThrows(RecoveryIsolation.IsolationException.class, action::run);
    assertEquals(code, exception.code());
    assertEquals("Recovery isolation check failed: " + code, exception.getMessage());
    assertNull(exception.getCause());
  }
}