package com.pos.recovery.application;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.pos.recovery.application.BackupChunkCipher.Context;
import com.pos.recovery.application.BackupChunkCipher.EncryptedChunk;
import com.pos.recovery.application.BackupChunkCipher.FailureCode;
import com.pos.recovery.application.BackupChunkCipher.RecoveryCryptoException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class BackupChunkCipherTest {

  private static final String KEY_REF = "recovery-key-v1";
  private static final byte[] PLAINTEXT = "generated-test-backup-content".getBytes(StandardCharsets.UTF_8);

  private final TestKeyService keys = new TestKeyService();
  private final BackupChunkCipher cipher = new BackupChunkCipher(keys);
  private final Context context = new Context(UUID.randomUUID(), UUID.randomUUID(), 0, 2);

  @BeforeEach
  void registerKey() {
    keys.versions.put(KEY_REF, newKey());
  }

  @Test
  void roundTripUsesRealAuthenticatedEncryptionAndWrappedDataKeys() {
    var encrypted = cipher.encrypt(context, KEY_REF, PLAINTEXT);
    assertEquals(1, encrypted.version());
    assertEquals(12, encrypted.nonce().length);
    assertEquals(PLAINTEXT.length + 16, encrypted.ciphertext().length);
    assertFalse(Arrays.equals(PLAINTEXT, encrypted.ciphertext()));
    assertEquals(40, encrypted.wrappedKey().length);
    assertArrayEquals(PLAINTEXT, cipher.decrypt(context, KEY_REF, encrypted));
  }

  @Test
  void eachEncryptionUsesFreshDataKeyAndNonceIncludingSameChunkRetry() {
    var first = cipher.encrypt(context, KEY_REF, PLAINTEXT);
    var second = cipher.encrypt(context, KEY_REF, PLAINTEXT);
    assertFalse(Arrays.equals(first.wrappedKey(), second.wrappedKey()));
    assertFalse(Arrays.equals(first.nonce(), second.nonce()));
    assertFalse(Arrays.equals(first.ciphertext(), second.ciphertext()));
    assertArrayEquals(PLAINTEXT, cipher.decrypt(context, KEY_REF, second));
  }

  @Test
  void supportsEmptyAndMaximumSizeChunksWithoutChangingInput() {
    for (byte[] plaintext : new byte[][] {new byte[0], new byte[BackupChunkCipher.MAX_PLAINTEXT_BYTES]}) {
      Arrays.fill(plaintext, (byte) 37);
      byte[] original = plaintext.clone();
      var encrypted = cipher.encrypt(context, KEY_REF, plaintext);
      assertArrayEquals(original, plaintext);
      assertArrayEquals(original, cipher.decrypt(context, KEY_REF, encrypted));
    }
  }

  @Test
  void ciphertextAndTagTamperingNeverReturnPlaintext() {
    var encrypted = cipher.encrypt(context, KEY_REF, PLAINTEXT);
    for (int index : new int[] {0, encrypted.ciphertext().length - 1}) {
      byte[] changed = encrypted.ciphertext();
      changed[index] ^= 1;
      invalid(copy(encrypted, 1, context, encrypted.wrappedKey(), encrypted.nonce(), changed));
    }
  }

  @Test
  void nonceTamperingAndTruncationFailAuthentication() {
    var encrypted = cipher.encrypt(context, KEY_REF, PLAINTEXT);
    byte[] nonce = encrypted.nonce();
    nonce[0] ^= 1;
    invalid(copy(encrypted, 1, context, encrypted.wrappedKey(), nonce, encrypted.ciphertext()));
    invalid(copy(encrypted, 1, context, encrypted.wrappedKey(), encrypted.nonce(),
        Arrays.copyOf(encrypted.ciphertext(), encrypted.ciphertext().length - 1)));
  }

  @Test
  void contextSubstitutionCannotMoveChunkBetweenSetsObjectsOrPositions() {
    var encrypted = cipher.encrypt(context, KEY_REF, PLAINTEXT);
    for (var changed : new Context[] {
        new Context(UUID.randomUUID(), context.objectId(), 0, 2),
        new Context(context.recoverySetId(), UUID.randomUUID(), 0, 2),
        new Context(context.recoverySetId(), context.objectId(), 1, 2),
        new Context(context.recoverySetId(), context.objectId(), 0, 3)}) {
      var substituted = copy(encrypted, 1, changed, encrypted.wrappedKey(), encrypted.nonce(),
          encrypted.ciphertext());
      assertEquals(FailureCode.INVALID_CHUNK, assertThrows(RecoveryCryptoException.class,
          () -> cipher.decrypt(changed, KEY_REF, substituted)).code());
      invalid(substituted);
    }
  }

  @Test
  void unknownSchemaOrUnexpectedKeyReferenceIsRejectedBeforeKeyAccess() {
    var encrypted = cipher.encrypt(context, KEY_REF, PLAINTEXT);
    keys.versions.clear();
    invalid(copy(encrypted, 2, context, encrypted.wrappedKey(), encrypted.nonce(), encrypted.ciphertext()));
    assertEquals(FailureCode.INVALID_CHUNK, assertThrows(RecoveryCryptoException.class,
        () -> cipher.decrypt(context, "other-key-v2", encrypted)).code());
    assertEquals(0, keys.unwrapCalls);
  }

  @Test
  void keyReferenceIsAuthenticatedEvenWhenAdapterResolvesSameWrappingKey() {
    var encrypted = cipher.encrypt(context, KEY_REF, PLAINTEXT);
    keys.versions.put("substituted-key", keys.versions.get(KEY_REF));
    var substituted = new EncryptedChunk(1, context, "substituted-key", encrypted.wrappedKey(),
        encrypted.nonce(), encrypted.ciphertext());
    assertEquals(FailureCode.INVALID_CHUNK, assertThrows(RecoveryCryptoException.class,
        () -> cipher.decrypt(context, "substituted-key", substituted)).code());
  }

  @Test
  void keyRotationRetainsOldDecryptionAndNeverFallsBackAfterRetirement() {
    var encrypted = cipher.encrypt(context, KEY_REF, PLAINTEXT);
    keys.versions.put("recovery-key-v2", newKey());
    var newer = cipher.encrypt(context, "recovery-key-v2", PLAINTEXT);
    assertArrayEquals(PLAINTEXT, cipher.decrypt(context, KEY_REF, encrypted));
    keys.versions.remove(KEY_REF);
    assertEquals(FailureCode.KEY_UNAVAILABLE, assertThrows(RecoveryCryptoException.class,
        () -> cipher.decrypt(context, KEY_REF, encrypted)).code());
    assertArrayEquals(PLAINTEXT, cipher.decrypt(context, "recovery-key-v2", newer));
  }

  @Test
  void corruptWrappedKeyAndWrongUnwrappedDataKeyFailClosed() {
    var encrypted = cipher.encrypt(context, KEY_REF, PLAINTEXT);
    byte[] wrapped = encrypted.wrappedKey();
    wrapped[0] ^= 1;
    assertEquals(FailureCode.KEY_UNAVAILABLE, assertThrows(RecoveryCryptoException.class,
        () -> cipher.decrypt(context, KEY_REF,
            copy(encrypted, 1, context, wrapped, encrypted.nonce(), encrypted.ciphertext()))).code());
    keys.wrongDataKey = true;
    invalid(encrypted);
  }

  @Test
  void keyServiceFailuresAreSanitizedWithoutProviderCause() {
    var encrypted = cipher.encrypt(context, KEY_REF, PLAINTEXT);
    keys.versions.clear();
    var encryptFailure = assertThrows(RecoveryCryptoException.class,
        () -> cipher.encrypt(context, KEY_REF, PLAINTEXT));
    var decryptFailure = assertThrows(RecoveryCryptoException.class,
        () -> cipher.decrypt(context, KEY_REF, encrypted));
    for (var failure : new RecoveryCryptoException[] {encryptFailure, decryptFailure}) {
      assertEquals(FailureCode.KEY_UNAVAILABLE, failure.code());
      assertNull(failure.getCause());
      assertFalse(failure.toString().contains("provider-secret"));
    }
  }

  @Test
  void invalidDataKeysAreRejectedInsteadOfDowngradingEncryption() {
    keys.generatedKey = new SecretKeySpec(new byte[16], "AES");
    assertEquals(FailureCode.KEY_UNAVAILABLE, assertThrows(RecoveryCryptoException.class,
        () -> cipher.encrypt(context, KEY_REF, PLAINTEXT)).code());
    keys.generatedKey = new SecretKeySpec(new byte[32], "HmacSHA256");
    assertEquals(FailureCode.KEY_UNAVAILABLE, assertThrows(RecoveryCryptoException.class,
        () -> cipher.encrypt(context, KEY_REF, PLAINTEXT)).code());
  }

  @Test
  void limitsAndInvalidReferencesAreRejectedBeforeGeneratingKeys() {
    assertThrows(IllegalArgumentException.class,
        () -> cipher.encrypt(context, KEY_REF, new byte[BackupChunkCipher.MAX_PLAINTEXT_BYTES + 1]));
    for (String reference : new String[] {"", "key\nsecret", "https://provider/key", "x".repeat(129)}) {
      assertThrows(IllegalArgumentException.class, () -> cipher.encrypt(context, reference, PLAINTEXT));
    }
    assertThrows(NullPointerException.class, () -> cipher.encrypt(context, KEY_REF, null));
    assertThrows(NullPointerException.class, () -> cipher.encrypt(null, KEY_REF, PLAINTEXT));
    assertEquals(0, keys.generateCalls);
  }

  @Test
  void malformedEnvelopeLengthsAndPositionsAreRejected() {
    assertThrows(IllegalArgumentException.class, () -> new Context(context.recoverySetId(), context.objectId(), -1, 2));
    assertThrows(IllegalArgumentException.class, () -> new Context(context.recoverySetId(), context.objectId(), 2, 2));
    assertThrows(IllegalArgumentException.class, () -> new Context(context.recoverySetId(), context.objectId(), 0, 0));
    for (int length : new int[] {0, 8193}) {
      assertThrows(IllegalArgumentException.class,
          () -> new EncryptedChunk(1, context, KEY_REF, new byte[length], new byte[12], new byte[16]));
    }
    assertThrows(IllegalArgumentException.class,
        () -> new EncryptedChunk(1, context, KEY_REF, new byte[40], new byte[11], new byte[16]));
    for (int length : new int[] {15, BackupChunkCipher.MAX_PLAINTEXT_BYTES + 17}) {
      assertThrows(IllegalArgumentException.class,
          () -> new EncryptedChunk(1, context, KEY_REF, new byte[40], new byte[12], new byte[length]));
    }
  }

  @Test
  void envelopeAndDataKeyDefensivelyCopyArrays() {
    var encrypted = cipher.encrypt(context, KEY_REF, PLAINTEXT);
    byte[] wrapped = encrypted.wrappedKey();
    byte[] nonce = encrypted.nonce();
    byte[] ciphertext = encrypted.ciphertext();
    var copy = copy(encrypted, 1, context, wrapped, nonce, ciphertext);
    Arrays.fill(wrapped, (byte) 0);
    Arrays.fill(nonce, (byte) 0);
    Arrays.fill(ciphertext, (byte) 0);
    Arrays.fill(copy.wrappedKey(), (byte) 0);
    Arrays.fill(copy.nonce(), (byte) 0);
    Arrays.fill(copy.ciphertext(), (byte) 0);
    assertArrayEquals(PLAINTEXT, cipher.decrypt(context, KEY_REF, copy));
    byte[] wrappedInput = {1, 2, 3};
    var key = new BackupKeyPort.DataKey(newKey(), wrappedInput);
    wrappedInput[0] = 9;
    key.wrappedKey()[1] = 9;
    assertArrayEquals(new byte[] {1, 2, 3}, key.wrappedKey());
  }

  private void invalid(EncryptedChunk encrypted) {
    assertEquals(FailureCode.INVALID_CHUNK, assertThrows(RecoveryCryptoException.class,
        () -> cipher.decrypt(context, KEY_REF, encrypted)).code());
  }

  private static EncryptedChunk copy(EncryptedChunk original, int version, Context context,
      byte[] wrapped, byte[] nonce, byte[] ciphertext) {
    return new EncryptedChunk(version, context, original.keyRef(), wrapped, nonce, ciphertext);
  }

  private static SecretKey newKey() {
    try {
      var generator = KeyGenerator.getInstance("AES");
      generator.init(256);
      return generator.generateKey();
    } catch (GeneralSecurityException exception) {
      throw new IllegalStateException(exception);
    }
  }

  /** Real JCE wrapping with ephemeral test-only KEKs, not a production provider adapter. */
  private static final class TestKeyService implements BackupKeyPort {

    private final Map<String, SecretKey> versions = new HashMap<>();
    private int generateCalls;
    private int unwrapCalls;
    private boolean wrongDataKey;
    private SecretKey generatedKey;

    @Override
    public DataKey generateDataKey(String keyRef) {
      generateCalls++;
      try {
        var key = generatedKey == null ? newKey() : generatedKey;
        var wrapping = Cipher.getInstance("AESWrap");
        wrapping.init(Cipher.WRAP_MODE, requiredVersion(keyRef));
        return new DataKey(key, wrapping.wrap(key));
      } catch (GeneralSecurityException exception) {
        throw new IllegalStateException("provider-secret", exception);
      }
    }

    @Override
    public SecretKey unwrapDataKey(String keyRef, byte[] wrappedKey) {
      unwrapCalls++;
      try {
        var wrapping = Cipher.getInstance("AESWrap");
        wrapping.init(Cipher.UNWRAP_MODE, requiredVersion(keyRef));
        var key = (SecretKey) wrapping.unwrap(wrappedKey, "AES", Cipher.SECRET_KEY);
        return wrongDataKey ? newKey() : key;
      } catch (GeneralSecurityException exception) {
        throw new IllegalStateException("provider-secret", exception);
      }
    }

    private SecretKey requiredVersion(String reference) {
      var key = versions.get(reference);
      if (key == null) {
        throw new IllegalStateException("provider-secret");
      }
      return key;
    }
  }
}