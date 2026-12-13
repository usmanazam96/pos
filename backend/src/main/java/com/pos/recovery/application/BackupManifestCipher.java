package com.pos.recovery.application;

import com.pos.recovery.application.BackupChunkCipher.Context;
import com.pos.recovery.application.BackupChunkCipher.EncryptedChunk;
import com.pos.recovery.application.BackupChunkCipher.RecoveryCryptoException;
import com.pos.recovery.application.BackupManifestSigner.ManifestException;
import com.pos.recovery.application.BackupManifestSigner.SignedManifest;
import com.pos.recovery.application.BackupManifestSigner.VerifiedManifest;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;

/** Deployment-only metadata encryption, not publication evidence or restore authorization. */
public final class BackupManifestCipher {

  private final BackupChunkCipher chunks;
  private final BackupManifestSigner manifests;
  private final BackupManifestCodec codec = new BackupManifestCodec();

  public BackupManifestCipher(BackupKeyPort dataKeys, BackupSigningKeyPort signingKeys) {
    chunks = new BackupChunkCipher(dataKeys);
    manifests = new BackupManifestSigner(signingKeys);
  }

  /** Verify independent pins before encrypting; metadata is never part of its own inventory. */
  public EncryptedChunk encrypt(Reference expected, SignedManifest signed) {
    Objects.requireNonNull(expected, "expected");
    Objects.requireNonNull(signed, "signed");
    byte[] plaintext = null;
    try {
      verify(expected, signed);
      plaintext = codec.encode(signed);
      return chunks.encrypt(context(expected), expected.encryptionKeyRef(), plaintext);
    } catch (ManifestException exception) {
      throw manifestFailure(exception);
    } catch (BackupManifestCodec.ManifestFormatException exception) {
      throw new MetadataException(FailureCode.INVALID_MANIFEST);
    } catch (RecoveryCryptoException exception) {
      throw cryptoFailure(exception);
    } finally {
      if (plaintext != null) {
        Arrays.fill(plaintext, (byte) 0);
      }
    }
  }

  /** Authenticate before parsing and verify both signatures before returning any metadata. */
  public VerifiedManifest decrypt(Reference expected, EncryptedChunk encrypted) {
    Objects.requireNonNull(expected, "expected");
    Objects.requireNonNull(encrypted, "encrypted");
    byte[] plaintext = null;
    try {
      plaintext = chunks.decrypt(context(expected), expected.encryptionKeyRef(), encrypted);
      return verify(expected, codec.decode(plaintext));
    } catch (ManifestException exception) {
      throw manifestFailure(exception);
    } catch (BackupManifestCodec.ManifestFormatException exception) {
      throw new MetadataException(FailureCode.INVALID_MANIFEST);
    } catch (RecoveryCryptoException exception) {
      throw cryptoFailure(exception);
    } finally {
      if (plaintext != null) {
        Arrays.fill(plaintext, (byte) 0);
      }
    }
  }

  private VerifiedManifest verify(Reference expected, SignedManifest signed) {
    var verified = manifests.verify(expected.recoverySetId(), expected.signingKeyRef(),
        expected.manifestDigest(), signed);
    if (verified.manifest().objects().stream()
        .anyMatch(object -> object.objectId().equals(expected.metadataObjectId()))) {
      throw new MetadataException(FailureCode.INVALID_MANIFEST);
    }
    return verified;
  }

  private static Context context(Reference reference) {
    return new Context(reference.recoverySetId(), reference.metadataObjectId(), 0, 1);
  }

  private static MetadataException manifestFailure(ManifestException exception) {
    return new MetadataException(exception.code() == BackupManifestSigner.FailureCode.KEY_UNAVAILABLE
        ? FailureCode.KEY_UNAVAILABLE : FailureCode.INVALID_MANIFEST);
  }

  private static MetadataException cryptoFailure(RecoveryCryptoException exception) {
    return new MetadataException(switch (exception.code()) {
      case INVALID_CHUNK -> FailureCode.INVALID_MANIFEST;
      case KEY_UNAVAILABLE -> FailureCode.KEY_UNAVAILABLE;
      case ENCRYPTION_UNAVAILABLE -> FailureCode.ENCRYPTION_UNAVAILABLE;
    });
  }

  /** All fields must come from trusted deployment records, never the artifact being opened. */
  public record Reference(UUID recoverySetId, UUID metadataObjectId, String encryptionKeyRef,
      String signingKeyRef, String manifestDigest) {

    public Reference {
      Objects.requireNonNull(recoverySetId, "recoverySetId");
      Objects.requireNonNull(metadataObjectId, "metadataObjectId");
      for (String key : new String[] {encryptionKeyRef, signingKeyRef}) {
        if (key == null || !key.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")) {
          throw new IllegalArgumentException("Invalid backup metadata key reference");
        }
      }
      if (manifestDigest == null || !manifestDigest.matches("[0-9a-f]{64}")) {
        throw new IllegalArgumentException("Invalid backup metadata digest");
      }
    }

    @Override
    public String toString() {
      return "Reference[redacted]";
    }
  }

  public enum FailureCode {
    INVALID_MANIFEST, KEY_UNAVAILABLE, ENCRYPTION_UNAVAILABLE
  }

  public static final class MetadataException extends RuntimeException {

    private final FailureCode code;

    private MetadataException(FailureCode code) {
      super("Backup metadata cryptography failed: " + code);
      this.code = code;
    }

    public FailureCode code() {
      return code;
    }
  }
}