package com.pos.recovery.application;

import com.pos.recovery.application.BackupManifestSigner.Extension;
import com.pos.recovery.application.BackupManifestSigner.Snapshot;
import com.pos.recovery.application.BackupManifestSigner.VerifiedManifest;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** Internal exact-profile check, not authorization or evidence of actual snapshot completeness. */
public final class RecoveryCompatibility {

  private RecoveryCompatibility() {}

  /** Trusted deployment approvals enumerate exact profiles; no upgrade compatibility is inferred. */
  public static void requireSupported(VerifiedManifest verified, List<Profile> approved) {
    Objects.requireNonNull(verified, "verified");
    var profiles = List.copyOf(Objects.requireNonNull(approved, "approved"));
    if (profiles.isEmpty() || profiles.size() > 128) {
      throw new IllegalArgumentException("Invalid approved profiles");
    }
    var snapshot = verified.manifest().snapshot();
    var actual = new Profile(snapshot.postgresMajor(), snapshot.dumpToolMajor(), snapshot.appVersion(),
        snapshot.schemaVersion(), snapshot.releaseDigest(), snapshot.flywayHistoryDigest(),
        snapshot.configurationDigest(), snapshot.extensions(), snapshot.timezone());
    if (!profiles.contains(actual)) {
      throw new CompatibilityException();
    }
  }

  /** Immutable exact values validated by the same rules as signed snapshot declarations. */
  public record Profile(int postgresMajor, int dumpToolMajor, String appVersion, String schemaVersion,
      String releaseDigest, String flywayHistoryDigest, String configurationDigest,
      List<Extension> extensions, String timezone) {

    public Profile {
      var validated = new Snapshot(Instant.EPOCH, Instant.EPOCH, Instant.EPOCH.plusSeconds(1), timezone,
          postgresMajor, dumpToolMajor, appVersion, schemaVersion, releaseDigest, flywayHistoryDigest,
          configurationDigest, extensions);
      extensions = validated.extensions();
    }

    @Override
    public String toString() {
      return "Profile[redacted]";
    }
  }

  public static final class CompatibilityException extends RuntimeException {

    private CompatibilityException() {
      super("Recovery compatibility unsupported");
    }
  }
}