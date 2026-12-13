package com.pos.recovery.application;

import java.util.Objects;
import javax.crypto.SecretKey;

/** Deployment-only key service boundary; callers need independent recovery authorization. */
public interface BackupKeyPort {

  /** Returns a fresh exportable AES-256 data key and its externally wrapped form for each chunk. */
  DataKey generateDataKey(String keyRef);

  /** Resolves the exact retained key version, never a silent fallback to the current key. */
  SecretKey unwrapDataKey(String keyRef, byte[] wrappedKey);

  /** Plaintext key material is transient, never serialized, persisted or logged. */
  final class DataKey {

    private final SecretKey plaintextKey;
    private final byte[] wrappedKey;

    public DataKey(SecretKey plaintextKey, byte[] wrappedKey) {
      this.plaintextKey = Objects.requireNonNull(plaintextKey, "plaintextKey");
      this.wrappedKey = Objects.requireNonNull(wrappedKey, "wrappedKey").clone();
    }

    public SecretKey plaintextKey() {
      return plaintextKey;
    }

    public byte[] wrappedKey() {
      return wrappedKey.clone();
    }
  }
}