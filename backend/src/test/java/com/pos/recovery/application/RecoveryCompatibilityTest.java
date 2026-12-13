package com.pos.recovery.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pos.recovery.application.BackupManifestSigner.Extension;
import com.pos.recovery.application.BackupManifestSigner.Snapshot;
import com.pos.recovery.application.BackupManifestSigner.VerifiedManifest;
import com.pos.recovery.application.RecoveryCompatibility.CompatibilityException;
import com.pos.recovery.application.RecoveryCompatibility.Profile;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class RecoveryCompatibilityTest {

  private final RecoveryPolicyFixture fixture = new RecoveryPolicyFixture();

  @Test
  void acceptsAnExactProfileAmongMultipleExplicitApprovals() throws Exception {
    var verified = fixture.verified();
    var exact = profile();
    var older = changed(2, "0.0.9");
    var newer = changed(2, "0.2.0");
    RecoveryCompatibility.requireSupported(verified, List.of(exact));
    RecoveryCompatibility.requireSupported(verified, List.of(older, exact, newer));
    RecoveryCompatibility.requireSupported(verified, List.of(newer, older, exact));
    unsupported(verified, List.of(older, newer));
  }

  @Test
  void everyProfileFieldMustMatchTheSnapshotExactly() throws Exception {
    var verified = fixture.verified();
    Object[] alternatives = {16, 19, "0.1.1", "7", "4".repeat(64), "5".repeat(64),
        "6".repeat(64), List.of(new Extension("hstore", "1.8"), new Extension("pg_trgm", "1.7")), "UTC"};
    assertEquals(Profile.class.getRecordComponents().length, alternatives.length);
    var mismatches = new ArrayList<Profile>();
    for (int index = 0; index < alternatives.length; index++) {
      var different = changed(index, alternatives[index]);
      unsupported(verified, List.of(different));
      mismatches.add(different);
    }
    unsupported(verified, mismatches);
  }

  @Test
  void extensionsMustBeCompleteWithoutMissingExtraOrWrongVersions() throws Exception {
    var verified = fixture.verified();
    var alternatives = List.of(List.<Extension>of(), List.of(new Extension("pg_trgm", "1.6")),
        List.of(new Extension("pg_trgm", "1.6"), new Extension("hstore", "1.8"),
            new Extension("citext", "1.6")),
        List.of(new Extension("pg_trgm", "1.5"), new Extension("hstore", "1.8")),
        List.of(new Extension("pg_trgm", "1.6"), new Extension("citext", "1.8")));
    for (var extensions : alternatives) {
      unsupported(verified, List.of(changed(7, extensions)));
    }
  }

  @Test
  void versionsAndTimezoneNamesAreNotWildcardsOrAutomaticUpgrades() throws Exception {
    var verified = fixture.verified();
    for (var appVersion : List.of("latest", "0.1", "0.2.0", "0.1.0-rc")) {
      unsupported(verified, List.of(changed(2, appVersion)));
    }
    unsupported(verified, List.of(changed(3, "latest")));
    unsupported(verified, List.of(changed(0, 18)));
    unsupported(verified, List.of(changed(1, 17)));
    var snapshot = RecoveryPolicyFixture.snapshot();
    var utc = new Snapshot(snapshot.snapshotAt(), snapshot.completedAt(), snapshot.expiresAt(), "UTC",
        snapshot.postgresMajor(), snapshot.dumpToolMajor(), snapshot.appVersion(), snapshot.schemaVersion(),
        snapshot.releaseDigest(), snapshot.flywayHistoryDigest(), snapshot.configurationDigest(),
        snapshot.extensions());
    var utcVerified = fixture.verified(utc, RecoveryPolicyFixture.coverage());
    RecoveryCompatibility.requireSupported(utcVerified, List.of(changed(8, "UTC")));
    unsupported(utcVerified, List.of(changed(8, "Etc/UTC")));
  }

  @Test
  void compatibilityDoesNotApproveOrDependOnSnapshotTimeBoundaries() {
    var original = RecoveryPolicyFixture.snapshot();
    var later = new Snapshot(original.snapshotAt().plusSeconds(86400),
        original.completedAt().plusSeconds(86400), original.expiresAt().plusSeconds(86400),
        original.timezone(), original.postgresMajor(), original.dumpToolMajor(), original.appVersion(),
        original.schemaVersion(), original.releaseDigest(), original.flywayHistoryDigest(),
        original.configurationDigest(), original.extensions());
    RecoveryCompatibility.requireSupported(fixture.verified(later, RecoveryPolicyFixture.coverage()),
        List.of(profile()));
  }

  @Test
  void canonicalExtensionsAreDefensivelyCopiedImmutableAndRedacted() throws Exception {
    var input = new ArrayList<>(List.of(new Extension("pg_trgm", "1.6"), new Extension("hstore", "1.8")));
    var approved = changed(7, input);
    assertEquals("pg_trgm", input.getFirst().name());
    input.clear();
    assertEquals(List.of(new Extension("hstore", "1.8"), new Extension("pg_trgm", "1.6")),
        approved.extensions());
    assertEquals(profile(), approved);
    assertEquals(profile().hashCode(), approved.hashCode());
    assertThrows(UnsupportedOperationException.class, approved.extensions()::clear);
    assertEquals("Profile[redacted]", approved.toString());
    RecoveryCompatibility.requireSupported(fixture.verified(), List.of(approved));
  }

  @Test
  void snapshotsTheEntireApprovedListRatherThanDelegatingToCallerMatching() throws Exception {
    var verified = fixture.verified();
    var approved = new ArrayList<Profile>(List.of(changed(2, "latest"))) {
      @Override
      public boolean contains(Object value) {
        return true;
      }
    };
    unsupported(verified, approved);
    approved.add(profile());
    RecoveryCompatibility.requireSupported(verified, approved);
    assertEquals(2, approved.size());
    assertThrows(NullPointerException.class, () -> RecoveryCompatibility.requireSupported(verified,
        Arrays.asList(profile(), null)));
  }

  @Test
  void approvedProfilesAreRequiredAndBoundedEvenIfTheFirstMatches() {
    var verified = fixture.verified();
    assertThrows(NullPointerException.class,
        () -> RecoveryCompatibility.requireSupported(null, List.of(profile())));
    assertThrows(NullPointerException.class,
        () -> RecoveryCompatibility.requireSupported(verified, null));
    assertThrows(IllegalArgumentException.class,
        () -> RecoveryCompatibility.requireSupported(verified, List.of()));
    RecoveryCompatibility.requireSupported(verified, Collections.nCopies(128, profile()));
    var failure = assertThrows(IllegalArgumentException.class,
        () -> RecoveryCompatibility.requireSupported(verified, Collections.nCopies(129, profile())));
    assertEquals("Invalid approved profiles", failure.getMessage());
    assertNull(failure.getCause());
  }

  @Test
  void validatesBothMajorBoundsAndDumpToolNotOlderThanPostgres() {
    for (int major : new int[] {-1, 0, 1000}) {
      invalid(0, major);
      invalid(1, major);
    }
    invalid(1, 16);
    var valid = profile();
    new Profile(1, 1, valid.appVersion(), valid.schemaVersion(), valid.releaseDigest(),
        valid.flywayHistoryDigest(), valid.configurationDigest(), valid.extensions(), valid.timezone());
    new Profile(999, 999, valid.appVersion(), valid.schemaVersion(), valid.releaseDigest(),
        valid.flywayHistoryDigest(), valid.configurationDigest(), valid.extensions(), valid.timezone());
    new Profile(1, 999, valid.appVersion(), valid.schemaVersion(), valid.releaseDigest(),
        valid.flywayHistoryDigest(), valid.configurationDigest(), valid.extensions(), valid.timezone());
  }

  @Test
  void validatesIdentifiersAndTheirLengthBounds() throws Exception {
    for (int field : new int[] {2, 3}) {
      for (var identifier : Arrays.asList(null, "", "*", "-bad", "deployment-secret/invalid", "a".repeat(129))) {
        invalid(field, identifier);
      }
      changed(field, "a".repeat(128));
      changed(field, "1");
    }
  }

  @Test
  void validatesAllThreeDigestsAsExactLowercaseSha256() {
    for (int field : new int[] {4, 5, 6}) {
      for (var digest : Arrays.asList(null, "", "a".repeat(63), "a".repeat(65), "A".repeat(64),
          "g".repeat(64), "deployment-secret")) {
        invalid(field, digest);
      }
    }
  }

  @Test
  void rejectsInvalidTimezoneAndExtensionCollections() throws Exception {
    for (var timezone : Arrays.asList(null, "", "+05:00", "deployment-secret", "x".repeat(129))) {
      invalid(8, timezone);
    }
    invalid(7, null);
    invalid(7, Arrays.asList(new Extension("pg_trgm", "1.6"), null));
    invalid(7, List.of(new Extension("pg_trgm", "1.6"), new Extension("pg_trgm", "1.6")));
    invalid(7, List.of(new Extension("pg_trgm", "1.6"), new Extension("pg_trgm", "1.7")));
    var extensions = IntStream.range(0, 129).mapToObj(index -> new Extension("ext-" + index, "1")).toList();
    invalid(7, extensions);
    changed(7, extensions.subList(0, 128));
    var empty = changed(7, List.of());
    var snapshot = RecoveryPolicyFixture.snapshot();
    var withoutExtensions = new Snapshot(snapshot.snapshotAt(), snapshot.completedAt(), snapshot.expiresAt(),
        snapshot.timezone(), snapshot.postgresMajor(), snapshot.dumpToolMajor(), snapshot.appVersion(),
        snapshot.schemaVersion(), snapshot.releaseDigest(), snapshot.flywayHistoryDigest(),
        snapshot.configurationDigest(), List.of());
    RecoveryCompatibility.requireSupported(fixture.verified(withoutExtensions, RecoveryPolicyFixture.coverage()),
        List.of(empty));
  }

  @Test
  void extensionIdentifiersRejectInvalidNamesAndVersions() {
    for (var identifier : Arrays.asList(null, "", "*", "deployment-secret/invalid", "a".repeat(129))) {
      assertThrows(IllegalArgumentException.class, () -> new Extension(identifier, "1"));
      assertThrows(IllegalArgumentException.class, () -> new Extension("pg_trgm", identifier));
    }
    new Extension("a".repeat(128), "v".repeat(128));
  }

  private static Profile profile() {
    var snapshot = RecoveryPolicyFixture.snapshot();
    return new Profile(snapshot.postgresMajor(), snapshot.dumpToolMajor(), snapshot.appVersion(),
        snapshot.schemaVersion(), snapshot.releaseDigest(), snapshot.flywayHistoryDigest(),
        snapshot.configurationDigest(), snapshot.extensions(), snapshot.timezone());
  }

  private static Profile changed(int field, Object replacement) throws ReflectiveOperationException {
    var components = Profile.class.getRecordComponents();
    var types = Arrays.stream(components).map(component -> component.getType()).toArray(Class<?>[]::new);
    var values = new Object[components.length];
    var original = profile();
    for (int index = 0; index < components.length; index++) {
      values[index] = components[index].getAccessor().invoke(original);
    }
    values[field] = replacement;
    return Profile.class.getDeclaredConstructor(types).newInstance(values);
  }

  private static void invalid(int field, Object replacement) {
    var failure = assertThrows(InvocationTargetException.class, () -> changed(field, replacement)).getCause();
    assertTrue(failure instanceof IllegalArgumentException || failure instanceof NullPointerException);
    assertNull(failure.getCause());
    assertFalse(failure.getMessage().contains("deployment-secret"));
  }

  private void unsupported(VerifiedManifest verified, List<Profile> approved) {
    var failure = assertThrows(CompatibilityException.class,
        () -> RecoveryCompatibility.requireSupported(verified, approved));
    assertEquals("Recovery compatibility unsupported", failure.getMessage());
    assertNull(failure.getCause());
    assertEquals(0, failure.getSuppressed().length);
  }
}