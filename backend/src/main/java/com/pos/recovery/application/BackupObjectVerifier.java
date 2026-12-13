package com.pos.recovery.application;

import com.pos.recovery.application.BackupManifestCipher.Reference;
import com.pos.recovery.application.BackupManifestSigner.VerifiedManifest;
import java.io.IOException;
import java.util.Objects;

/** Read-back verification of exact immutable stored bytes; does not upload or authorize recovery. */
public final class BackupObjectVerifier {

  private final BackupObjectStore storage;
  private final BackupArchive archives;

  public BackupObjectVerifier(BackupObjectStore storage, BackupArchive archives) {
    this.storage = Objects.requireNonNull(storage, "storage");
    this.archives = Objects.requireNonNull(archives, "archives");
  }

  public VerifiedObject verify(StoredArchive expected) {
    Objects.requireNonNull(expected, "expected");
    try (var source = Objects.requireNonNull(storage.open(expected.version()))) {
      var measured = BackupArtifact.measure(source, expected.artifact().bytes());
      var manifest = archives.verify(expected.reference(), measured);
      if (!expected.artifact().equals(measured.pin())) {
        throw new VerificationException(FailureCode.INVALID_ARCHIVE);
      }
      return new VerifiedObject(expected, manifest);
    } catch (VerificationException exception) {
      throw new VerificationException(exception.code());
    } catch (BackupArtifact.ArtifactException exception) {
      throw new VerificationException(exception.code() == BackupArtifact.FailureCode.INVALID_ARTIFACT
          ? FailureCode.INVALID_ARCHIVE : FailureCode.STORAGE_UNAVAILABLE);
    } catch (BackupArchive.ArchiveException exception) {
      throw new VerificationException(switch (exception.code()) {
        case INVALID_ARCHIVE -> FailureCode.INVALID_ARCHIVE;
        case KEY_UNAVAILABLE -> FailureCode.KEY_UNAVAILABLE;
        case IO_UNAVAILABLE -> FailureCode.STORAGE_UNAVAILABLE;
      });
    } catch (IOException | RuntimeException exception) {
      throw new VerificationException(FailureCode.STORAGE_UNAVAILABLE);
    }
  }

  /** Every pin must come from trusted staging/catalog records, not provider headers or this object. */
  public record StoredArchive(BackupObjectStore.Version version, Reference reference,
      BackupArtifact.Pin artifact) {

    public StoredArchive {
      Objects.requireNonNull(version, "version");
      Objects.requireNonNull(reference, "reference");
      Objects.requireNonNull(artifact, "artifact");
    }

    @Override
    public String toString() {
      return "StoredArchive[redacted]";
    }
  }

  public static final class VerifiedObject {

    private final StoredArchive source;
    private final VerifiedManifest manifest;

    private VerifiedObject(StoredArchive source, VerifiedManifest manifest) {
      this.source = source;
      this.manifest = manifest;
    }

    public StoredArchive source() {
      return source;
    }

    public VerifiedManifest manifest() {
      return manifest;
    }

    @Override
    public String toString() {
      return "VerifiedObject[redacted]";
    }
  }

  public enum FailureCode {
    INVALID_ARCHIVE, KEY_UNAVAILABLE, STORAGE_UNAVAILABLE
  }

  public static final class VerificationException extends RuntimeException {

    private final FailureCode code;

    private VerificationException(FailureCode code) {
      super("Stored backup verification failed: " + code);
      this.code = code;
    }

    public FailureCode code() {
      return code;
    }
  }
}