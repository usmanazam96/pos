package com.pos.recovery.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pos.recovery.application.BackupManifestCipher.Reference;
import com.pos.recovery.application.BackupObjectVerifier.StoredArchive;
import com.pos.recovery.application.RecoveryReconciliation.Context;
import com.pos.recovery.application.RecoveryReconciliation.Evidence;
import com.pos.recovery.application.RecoveryReconciliation.Module;
import com.pos.recovery.application.RecoveryReconciliation.OwnerCheck;
import com.pos.recovery.application.RecoveryReconciliation.Report;
import com.pos.recovery.application.RecoveryReconciliation.Status;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Synthetic evidence and logical archive pins only; no actual database reconciliation is tested. */
class RecoveryReconciliationTest {

  private static final String BASELINE = "a".repeat(64);
  private static final String RESTORED = "a".repeat(64);
  private static final String DIFFERENT = "b".repeat(64);
  private static final String TARGET_DIGEST = "c".repeat(64);
  private static final UUID DRILL = new UUID(0, 1);
  private static final UUID TARGET = new UUID(0, 2);
  private static final UUID OTHER = new UUID(0, 99);
  private static final StoredArchive SOURCE = new StoredArchive(
      new BackupObjectStore.Version("test-destination", new UUID(0, 3), "test-version"),
      new Reference(new UUID(0, 4), new UUID(0, 5), "test-encryption", "test-signing",
          "d".repeat(64)), new BackupArtifact.Pin(1, "e".repeat(64)));
  private static final Context CONTEXT = new Context(DRILL, SOURCE, TARGET, TARGET_DIGEST);

  @Test
  void passesOnlyWithAllEightOwnersAndPreservesCanonicalOrder() {
    var expectedOrder = List.of(Module.POS, Module.INVENTORY, Module.BATCH,
        Module.SUPPLIER_SOURCING, Module.CREDIT, Module.PURCHASE, Module.ATTACHMENTS, Module.AUDIT);
    var calls = new ArrayList<Module>();
    var owners = new LinkedHashMap<Module, OwnerCheck>();
    for (var module : expectedOrder.reversed()) {
      owners.put(module, context -> {
        assertSame(CONTEXT, context);
        calls.add(module);
        return new Evidence(context, module, BASELINE, RESTORED);
      });
    }

    var report = new RecoveryReconciliation(owners).run(CONTEXT);

    assertEquals(expectedOrder, calls);
    assertEquals(expectedOrder, new ArrayList<>(report.statuses().keySet()));
    assertSame(CONTEXT, report.context());
    assertEquals(DRILL, report.context().drillId());
    assertEquals(SOURCE, report.context().source());
    assertEquals(TARGET, report.context().targetId());
    assertEquals(TARGET_DIGEST, report.context().targetDigest());
    assertEquals(8, report.statuses().size());
    assertTrue(report.statuses().values().stream().allMatch(status -> status == Status.PASSED));
    assertTrue(report.passed());
  }

  @Test
  void acceptsAnExactlyEqualContextValueRatherThanRequiringObjectIdentity() {
    var owners = passingOwners();
    var source = new StoredArchive(SOURCE.version(), SOURCE.reference(), SOURCE.artifact());
    var equivalent = new Context(DRILL, source, TARGET, TARGET_DIGEST);
    for (var module : Module.values()) {
      owners.put(module, ignored -> new Evidence(equivalent, module, BASELINE, RESTORED));
    }
    assertTrue(new RecoveryReconciliation(owners).run(CONTEXT).passed());
  }

  @Test
  void aDigestMismatchInAnyModuleBlocksPassing() {
    for (var module : Module.values()) {
      var owners = passingOwners();
      owners.put(module, context -> new Evidence(context, module, BASELINE, DIFFERENT));

      assertOnlyFailure(new RecoveryReconciliation(owners).run(CONTEXT), module, Status.MISMATCH);
    }
  }

  @Test
  void runtimeExceptionsInAnyModuleAreUnavailableWithoutRetainingDetails() {
    for (var module : Module.values()) {
      var owners = passingOwners();
      owners.put(module, context -> {
        var failure = new IllegalStateException("secret owner failure",
            new IllegalArgumentException("secret cause"));
        failure.addSuppressed(new IllegalStateException("secret suppressed"));
        throw failure;
      });

      var report = new RecoveryReconciliation(owners).run(CONTEXT);

      assertOnlyFailure(report, module, Status.UNAVAILABLE);
      assertEquals("Report[redacted]", report.toString());
      assertFalse(report.statuses().toString().contains("secret"));
    }
  }

  @Test
  void nullEvidenceInAnyModuleIsInvalidRatherThanPassing() {
    for (var module : Module.values()) {
      var owners = passingOwners();
      owners.put(module, context -> null);

      assertOnlyFailure(new RecoveryReconciliation(owners).run(CONTEXT), module,
          Status.INVALID_EVIDENCE);
    }
  }

  @Test
  void rejectsEvidenceForAnotherDrillTargetOrTargetDigestBeforeDigestComparison() {
    var wrongContexts = List.of(
        new Context(OTHER, SOURCE, TARGET, TARGET_DIGEST),
        new Context(DRILL, SOURCE, OTHER, TARGET_DIGEST),
        new Context(DRILL, SOURCE, TARGET, DIFFERENT));
    for (var module : Module.values()) {
      for (var wrong : wrongContexts) {
        for (var actual : List.of(RESTORED, DIFFERENT)) {
          var owners = passingOwners();
          owners.put(module, ignored -> new Evidence(wrong, module, BASELINE, actual));
          assertOnlyFailure(new RecoveryReconciliation(owners).run(CONTEXT), module,
              Status.INVALID_EVIDENCE);
        }
      }
    }
  }

  @Test
  void rejectsEveryChangedSourcePinEvenWithMatchingDigests() {
    var version = SOURCE.version();
    var reference = SOURCE.reference();
    var artifact = SOURCE.artifact();
    var wrongSources = List.of(
        new StoredArchive(new BackupObjectStore.Version("other-destination", version.objectId(),
            version.versionRef()), reference, artifact),
        new StoredArchive(new BackupObjectStore.Version(version.destinationRef(), OTHER,
            version.versionRef()), reference, artifact),
        new StoredArchive(new BackupObjectStore.Version(version.destinationRef(), version.objectId(),
            "other-version"), reference, artifact),
        new StoredArchive(version, new Reference(OTHER, reference.metadataObjectId(),
            reference.encryptionKeyRef(), reference.signingKeyRef(), reference.manifestDigest()),
            artifact),
        new StoredArchive(version, new Reference(reference.recoverySetId(), OTHER,
            reference.encryptionKeyRef(), reference.signingKeyRef(), reference.manifestDigest()),
            artifact),
        new StoredArchive(version, new Reference(reference.recoverySetId(), reference.metadataObjectId(),
            "other-encryption", reference.signingKeyRef(), reference.manifestDigest()), artifact),
        new StoredArchive(version, new Reference(reference.recoverySetId(), reference.metadataObjectId(),
            reference.encryptionKeyRef(), "other-signing", reference.manifestDigest()), artifact),
        new StoredArchive(version, new Reference(reference.recoverySetId(), reference.metadataObjectId(),
            reference.encryptionKeyRef(), reference.signingKeyRef(), DIFFERENT), artifact),
        new StoredArchive(version, reference, new BackupArtifact.Pin(2, artifact.sha256())),
        new StoredArchive(version, reference, new BackupArtifact.Pin(artifact.bytes(), DIFFERENT)));
    for (var module : Module.values()) {
      for (var source : wrongSources) {
        var owners = passingOwners();
        owners.put(module, ignored -> new Evidence(new Context(DRILL, source, TARGET, TARGET_DIGEST),
            module, BASELINE, RESTORED));
        assertOnlyFailure(new RecoveryReconciliation(owners).run(CONTEXT), module,
            Status.INVALID_EVIDENCE);
      }
    }
  }

  @Test
  void evidenceForAnyOtherModuleIsInvalidEvenWithMatchingDigests() {
    for (var module : Module.values()) {
      for (var wrong : Module.values()) {
        if (module == wrong) {
          continue;
        }
        var owners = passingOwners();
        owners.put(module, context -> new Evidence(context, wrong, BASELINE, RESTORED));
        assertOnlyFailure(new RecoveryReconciliation(owners).run(CONTEXT), module,
            Status.INVALID_EVIDENCE);
      }
    }
  }

  @Test
  void invokesEveryOwnerExactlyOnceInOrderDespiteMixedFailures() {
    var calls = new ArrayList<Module>();
    var owners = new EnumMap<Module, OwnerCheck>(Module.class);
    var expected = new EnumMap<Module, Status>(Module.class);
    for (var module : Module.values()) {
      int failureKind = module.ordinal() % 4;
      expected.put(module, switch (failureKind) {
        case 0 -> Status.UNAVAILABLE;
        case 1, 2 -> Status.INVALID_EVIDENCE;
        default -> Status.MISMATCH;
      });
      owners.put(module, context -> {
        calls.add(module);
        return switch (failureKind) {
          case 0 -> throw new IllegalStateException("secret failure");
          case 1 -> null;
          case 2 -> new Evidence(new Context(OTHER, SOURCE, TARGET, TARGET_DIGEST), module,
              BASELINE, RESTORED);
          default -> new Evidence(context, module, BASELINE, DIFFERENT);
        };
      });
    }

    var report = new RecoveryReconciliation(owners).run(CONTEXT);

    assertEquals(Arrays.asList(Module.values()), calls);
    assertEquals(expected, report.statuses());
    assertFalse(report.passed());
  }

  @Test
  void rejectsNullIncompleteAndNullContainingRegistries() {
    assertThrows(NullPointerException.class, () -> new RecoveryReconciliation(null));
    var empty = assertThrows(IllegalArgumentException.class,
        () -> new RecoveryReconciliation(Map.of()));
    assertEquals("Incomplete recovery owner registry", empty.getMessage());
    assertNull(empty.getCause());
    assertEquals(0, empty.getSuppressed().length);
    for (var module : Module.values()) {
      var missing = passingOwners();
      missing.remove(module);
      assertThrows(IllegalArgumentException.class, () -> new RecoveryReconciliation(missing));
      var nullOwner = passingOwners();
      nullOwner.put(module, null);
      assertThrows(NullPointerException.class, () -> new RecoveryReconciliation(nullOwner));
    }
    var nullModule = new HashMap<>(passingOwners());
    nullModule.put(null, context -> new Evidence(context, Module.POS, BASELINE, RESTORED));
    assertThrows(NullPointerException.class, () -> new RecoveryReconciliation(nullModule));
  }

  @Test
  void snapshotsRegistryAndExposesOnlyAnImmutableReport() {
    var owners = passingOwners();
    var reconciliation = new RecoveryReconciliation(owners);
    owners.replaceAll((module, owner) -> context -> null);
    owners.clear();

    var report = reconciliation.run(CONTEXT);

    assertTrue(report.passed());
    assertThrows(UnsupportedOperationException.class,
        () -> report.statuses().put(Module.POS, Status.MISMATCH));
    assertThrows(UnsupportedOperationException.class, () -> report.statuses().remove(Module.POS));
    assertThrows(UnsupportedOperationException.class, report.statuses()::clear);
    assertThrows(UnsupportedOperationException.class,
        () -> report.statuses().entrySet().iterator().next().setValue(Status.MISMATCH));
    assertTrue(report.passed());
    assertTrue(reconciliation.run(CONTEXT).passed());
  }

  @Test
  void rejectsNullContextAndEvidenceFields() {
    assertThrows(NullPointerException.class, () -> new Context(null, SOURCE, TARGET, TARGET_DIGEST));
    assertThrows(NullPointerException.class, () -> new Context(DRILL, null, TARGET, TARGET_DIGEST));
    assertThrows(NullPointerException.class, () -> new Context(DRILL, SOURCE, null, TARGET_DIGEST));
    assertThrows(NullPointerException.class, () -> new Context(DRILL, SOURCE, TARGET, null));
    assertThrows(NullPointerException.class,
        () -> new Evidence(null, Module.POS, BASELINE, RESTORED));
    assertThrows(NullPointerException.class, () -> new Evidence(CONTEXT, null, BASELINE, RESTORED));
    assertThrows(NullPointerException.class, () -> new Evidence(CONTEXT, Module.POS, null, RESTORED));
    assertThrows(NullPointerException.class, () -> new Evidence(CONTEXT, Module.POS, BASELINE, null));
    var calls = new ArrayList<Module>();
    var owners = passingOwners();
    owners.replaceAll((module, owner) -> context -> {
      calls.add(module);
      return owner.check(context);
    });
    assertThrows(NullPointerException.class, () -> new RecoveryReconciliation(owners).run(null));
    assertTrue(calls.isEmpty());
  }

  @Test
  void rejectsInvalidDigestGrammarWithoutEchoingInputOrRetainingCauses() {
    var invalid = List.of("", "a".repeat(63), "a".repeat(65), "A".repeat(64),
        "g".repeat(64), " " + BASELINE, BASELINE + " ", BASELINE + "\n",
        "\n" + BASELINE, "０".repeat(64), "secret://owner-password");
    for (var digest : invalid) {
      var failures = List.of(
          assertThrows(IllegalArgumentException.class,
              () -> new Context(DRILL, SOURCE, TARGET, digest)),
          assertThrows(IllegalArgumentException.class,
              () -> new Evidence(CONTEXT, Module.POS, digest, RESTORED)),
          assertThrows(IllegalArgumentException.class,
              () -> new Evidence(CONTEXT, Module.POS, BASELINE, digest)));
      for (var failure : failures) {
        assertEquals("Invalid recovery reconciliation digest", failure.getMessage());
        assertNull(failure.getCause());
        assertEquals(0, failure.getSuppressed().length);
      }
    }
    var digest = "0123456789abcdef".repeat(4);
    assertEquals(digest, new Context(DRILL, SOURCE, TARGET, digest).targetDigest());
    var evidence = new Evidence(CONTEXT, Module.POS, digest, digest);
    assertEquals(digest, evidence.expectedDigest());
    assertEquals(digest, evidence.actualDigest());
  }

  @Test
  void diagnosticsRedactContextEvidenceAndReport() {
    assertEquals("Context[redacted]", CONTEXT.toString());
    assertEquals("Evidence[redacted]",
        new Evidence(CONTEXT, Module.POS, BASELINE, DIFFERENT).toString());
    assertEquals("Report[redacted]",
        new RecoveryReconciliation(passingOwners()).run(CONTEXT).toString());
  }

  private EnumMap<Module, OwnerCheck> passingOwners() {
    var owners = new EnumMap<Module, OwnerCheck>(Module.class);
    for (var module : Module.values()) {
      owners.put(module, context -> new Evidence(context, module, BASELINE, RESTORED));
    }
    return owners;
  }

  private void assertOnlyFailure(Report report, Module failed, Status status) {
    assertFalse(report.passed());
    assertSame(CONTEXT, report.context());
    assertEquals(8, report.statuses().size());
    for (var module : Module.values()) {
      assertEquals(module == failed ? status : Status.PASSED, report.statuses().get(module),
          module.name());
    }
  }
}