package com.pos.recovery.application;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Bounded internal encryption primitive, not an archive format, export grant or restore gate. */
public final class BackupChunkCipher {

  public static final int MAX_PLAINTEXT_BYTES = 1024 * 1024;
  private static final int VERSION = 1;
  private static final int NONCE_BYTES = 12;
  private static final int TAG_BYTES = 16;
  private static final int MAX_WRAPPED_KEY_BYTES = 8192;
  private static final byte[] DOMAIN = "POS-RECOVERY-CHUNK".getBytes(StandardCharsets.US_ASCII);

  private final BackupKeyPort keys;
  private final SecureRandom random = new SecureRandom();

  public BackupChunkCipher(BackupKeyPort keys) {
    this.keys = Objects.requireNonNull(keys, "keys");
  }

  /** keyRef is an opaque, immutable key-version identifier registered by the deployment adapter. */
  public EncryptedChunk encrypt(Context context, String keyRef, byte[] plaintext) {
    Objects.requireNonNull(context, "context");
    requireKeyRef(keyRef);
    Objects.requireNonNull(plaintext, "plaintext");
    if (plaintext.length > MAX_PLAINTEXT_BYTES) {
      throw new IllegalArgumentException("Backup chunk exceeds size limit");
    }
    BackupKeyPort.DataKey dataKey;
    try {
      dataKey = Objects.requireNonNull(keys.generateDataKey(keyRef));
      requireDataKey(dataKey.plaintextKey());
      requireWrappedKey(dataKey.wrappedKey());
    } catch (RuntimeException exception) {
      throw new RecoveryCryptoException(FailureCode.KEY_UNAVAILABLE);
    }
    byte[] nonce = new byte[NONCE_BYTES];
    random.nextBytes(nonce);
    byte[] wrappedKey = dataKey.wrappedKey();
    try {
      var cipher = cipher(Cipher.ENCRYPT_MODE, dataKey.plaintextKey(), nonce);
      cipher.updateAAD(aad(VERSION, context, keyRef, wrappedKey));
      return new EncryptedChunk(VERSION, context, keyRef, wrappedKey, nonce, cipher.doFinal(plaintext));
    } catch (GeneralSecurityException exception) {
      throw new RecoveryCryptoException(FailureCode.ENCRYPTION_UNAVAILABLE);
    }
  }

  /** Expected context/key version must come from separately verified recovery inventory, not this chunk. */
  public byte[] decrypt(Context expectedContext, String expectedKeyRef, EncryptedChunk chunk) {
    Objects.requireNonNull(expectedContext, "expectedContext");
    requireKeyRef(expectedKeyRef);
    Objects.requireNonNull(chunk, "chunk");
    if (chunk.version != VERSION || !expectedContext.equals(chunk.context)
        || !expectedKeyRef.equals(chunk.keyRef)) {
      throw new RecoveryCryptoException(FailureCode.INVALID_CHUNK);
    }
    SecretKey key;
    try {
      key = keys.unwrapDataKey(expectedKeyRef, chunk.wrappedKey());
      requireDataKey(key);
    } catch (RuntimeException exception) {
      throw new RecoveryCryptoException(FailureCode.KEY_UNAVAILABLE);
    }
    try {
      var cipher = cipher(Cipher.DECRYPT_MODE, key, chunk.nonce);
      cipher.updateAAD(aad(chunk.version, chunk.context, chunk.keyRef, chunk.wrappedKey));
      // One bounded doFinal: no unauthenticated plaintext is exposed to a restore consumer.
      return cipher.doFinal(chunk.ciphertext);
    } catch (GeneralSecurityException exception) {
      throw new RecoveryCryptoException(FailureCode.INVALID_CHUNK);
    }
  }

  private static Cipher cipher(int mode, SecretKey key, byte[] nonce) throws GeneralSecurityException {
    var cipher = Cipher.getInstance("AES/GCM/NoPadding");
    cipher.init(mode, key, new GCMParameterSpec(TAG_BYTES * 8, nonce));
    return cipher;
  }

  private static byte[] aad(int version, Context context, String keyRef, byte[] wrappedKey) {
    var reference = keyRef.getBytes(StandardCharsets.US_ASCII);
    return ByteBuffer.allocate(DOMAIN.length + 4 + 32 + 8 + 4 + reference.length + 4 + wrappedKey.length)
        .put(DOMAIN).putInt(version)
        .putLong(context.recoverySetId().getMostSignificantBits())
        .putLong(context.recoverySetId().getLeastSignificantBits())
        .putLong(context.objectId().getMostSignificantBits()).putLong(context.objectId().getLeastSignificantBits())
        .putInt(context.chunkIndex()).putInt(context.chunkCount())
        .putInt(reference.length).put(reference).putInt(wrappedKey.length).put(wrappedKey).array();
  }

  private static void requireKeyRef(String keyRef) {
    if (keyRef == null || !keyRef.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")) {
      throw new IllegalArgumentException("Invalid backup key reference");
    }
  }

  private static void requireWrappedKey(byte[] wrappedKey) {
    if (wrappedKey.length == 0 || wrappedKey.length > MAX_WRAPPED_KEY_BYTES) {
      throw new IllegalArgumentException("Invalid wrapped data key");
    }
  }

  private static void requireDataKey(SecretKey key) {
    Objects.requireNonNull(key, "key");
    byte[] encoded = key.getEncoded();
    try {
      if (!"AES".equals(key.getAlgorithm()) || encoded == null || encoded.length != 32) {
        throw new IllegalArgumentException("AES-256 data key required");
      }
    } finally {
      if (encoded != null) {
        Arrays.fill(encoded, (byte) 0);
      }
    }
  }

  public record Context(UUID recoverySetId, UUID objectId, int chunkIndex, int chunkCount) {

    public Context {
      Objects.requireNonNull(recoverySetId, "recoverySetId");
      Objects.requireNonNull(objectId, "objectId");
      if (chunkCount < 1 || chunkIndex < 0 || chunkIndex >= chunkCount) {
        throw new IllegalArgumentException("Invalid backup chunk position");
      }
    }
  }

  /** Defensive copies keep untrusted input from changing during validation or authentication. */
  public static final class EncryptedChunk {

    private final int version;
    private final Context context;
    private final String keyRef;
    private final byte[] wrappedKey;
    private final byte[] nonce;
    private final byte[] ciphertext;

    public EncryptedChunk(int version, Context context, String keyRef, byte[] wrappedKey,
        byte[] nonce, byte[] ciphertext) {
      this.context = Objects.requireNonNull(context, "context");
      requireKeyRef(keyRef);
      Objects.requireNonNull(wrappedKey, "wrappedKey");
      Objects.requireNonNull(nonce, "nonce");
      Objects.requireNonNull(ciphertext, "ciphertext");
      requireWrappedKey(wrappedKey);
      if (nonce.length != NONCE_BYTES || ciphertext.length < TAG_BYTES
          || ciphertext.length > MAX_PLAINTEXT_BYTES + TAG_BYTES) {
        throw new IllegalArgumentException("Invalid encrypted chunk size");
      }
      this.version = version;
      this.keyRef = keyRef;
      this.wrappedKey = wrappedKey.clone();
      this.nonce = nonce.clone();
      this.ciphertext = ciphertext.clone();
    }

    public int version() {
      return version;
    }

    public Context context() {
      return context;
    }

    public String keyRef() {
      return keyRef;
    }

    public byte[] wrappedKey() {
      return wrappedKey.clone();
    }

    public byte[] nonce() {
      return nonce.clone();
    }

    public byte[] ciphertext() {
      return ciphertext.clone();
    }
  }

  public enum FailureCode {
    INVALID_CHUNK, KEY_UNAVAILABLE, ENCRYPTION_UNAVAILABLE
  }

  /** Safe diagnostics only: provider exceptions may contain credentials or key material. */
  public static final class RecoveryCryptoException extends RuntimeException {

    private final FailureCode code;

    private RecoveryCryptoException(FailureCode code) {
      super("Backup cryptography failed: " + code);
      this.code = code;
    }

    public FailureCode code() {
      return code;
    }
  }
}