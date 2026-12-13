package com.pos.recovery.application;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.pos.recovery.application.BackupChunkCipher.Context;
import com.pos.recovery.application.BackupChunkCipher.EncryptedChunk;
import com.pos.recovery.application.BackupInventorySigner.Inventory;
import com.pos.recovery.application.BackupInventorySigner.ObjectInventory;
import com.pos.recovery.application.BackupInventorySigner.SignedInventory;
import com.pos.recovery.application.BackupManifestCipher.FailureCode;
import com.pos.recovery.application.BackupManifestCipher.MetadataException;
import com.pos.recovery.application.BackupManifestCipher.Reference;
import com.pos.recovery.application.BackupManifestSigner.Manifest;
import com.pos.recovery.application.BackupManifestSigner.ObjectDescriptor;
import com.pos.recovery.application.BackupManifestSigner.ObjectRole;
import com.pos.recovery.application.BackupManifestSigner.SignedManifest;
import com.pos.recovery.application.BackupManifestSigner.Snapshot;
import com.pos.recovery.application.BackupManifestSigner.TenantCoverage;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.Signature;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;

class BackupManifestCipherTest {

  private static final UUID SET = new UUID(0, 1);
  private static final UUID DATABASE = new UUID(0, 2);
  private static final UUID CONFIGURATION = new UUID(0, 3);
  private static final UUID METADATA = new UUID(0, 4);
  private final TestKeys keys = new TestKeys();
  private final BackupManifestSigner signer = new BackupManifestSigner(keys);
  private final BackupChunkCipher chunks = new BackupChunkCipher(keys);
  private final BackupManifestCipher cipher = new BackupManifestCipher(keys, keys);
  private final List<EncryptedChunk> data = List.of(
      chunks.encrypt(new Context(SET, DATABASE, 0, 1), "data-v1", new byte[] {42}),
      chunks.encrypt(new Context(SET, CONFIGURATION, 0, 1), "data-v1", new byte[] {43}));
  private final SignedInventory inventory = new BackupInventorySigner(keys).sign("inventory-v1",
      new Inventory(SET, data.stream().map(chunk -> new ObjectInventory(chunk.context().objectId(),
          chunk.keyRef(), List.of(BackupInventorySigner.chunkDigest(chunk)))).toList()));
  private final Instant at = Instant.parse("2026-10-20T10:00:00Z");
  private final Manifest manifest = new Manifest(new Snapshot(at, at.plusSeconds(60),
      at.plusSeconds(86400), "UTC", 17, 17, "0.1.0", "6", "1".repeat(64), "2".repeat(64),
      "3".repeat(64), List.of()), List.of(new TenantCoverage(new UUID(0, 5), List.of())),
      List.of(new ObjectDescriptor(DATABASE, ObjectRole.DATABASE),
          new ObjectDescriptor(CONFIGURATION, ObjectRole.RELEASE_CONFIGURATION)), inventory);
  private final SignedManifest signed = signer.sign("manifest-v1", manifest);
  private final Reference reference = new Reference(SET, METADATA, "metadata-v1", "manifest-v1",
      signer.digest(signed));

  @Test
  void encryptedRoundTripReturnsVerifiedManifestAndUsableExactDataInventory() {
    var wire = new BackupChunkCodec();
    var encrypted = wire.decode(wire.encode(cipher.encrypt(reference, signed)));
    assertEquals(new Context(SET, METADATA, 0, 1), encrypted.context());
    assertEquals("metadata-v1", encrypted.keyRef());
    assertFalse(Arrays.equals(new BackupManifestCodec().encode(signed), encrypted.ciphertext()));
    var verified = cipher.decrypt(reference, encrypted);
    assertManifest(verified);
    var stored = data.stream().map(chunk -> wire.decode(wire.encode(chunk))).toList();
    var checked = new BackupInventorySigner(keys).verifyChunks(verified.inventory(), stored);
    for (var chunk : checked) {
      assertArrayEquals(new byte[] {(byte) (chunk.context().objectId().equals(DATABASE) ? 42 : 43)},
          chunks.decrypt(chunk.context(), chunk.keyRef(), chunk));
    }
  }

  @Test
  void parsedWireTamperingStillFailsMetadataAuthenticationAndDataInventoryChecks() {
    var wire = new BackupChunkCodec();
    byte[] metadata = wire.encode(cipher.encrypt(reference, signed));
    metadata[metadata.length - 1] ^= 1;
    invalid(() -> cipher.decrypt(reference, wire.decode(metadata)));

    var verified = cipher.decrypt(reference, wire.decode(wire.encode(cipher.encrypt(reference, signed))));
    byte[] object = wire.encode(data.getFirst());
    object[object.length - 1] ^= 1;
    var changed = wire.decode(object);
    var failure = assertThrows(BackupInventorySigner.InventoryException.class,
        () -> new BackupInventorySigner(keys).verifyChunks(verified.inventory(), List.of(changed, data.get(1))));
    assertEquals(BackupInventorySigner.FailureCode.INVALID_INVENTORY, failure.code());
    assertThrows(BackupChunkCipher.RecoveryCryptoException.class,
        () -> chunks.decrypt(data.getFirst().context(), data.getFirst().keyRef(), changed));
  }

  @Test
  void repeatedEncryptionUsesFreshEnvelopeButSamePinnedManifest() {
    var first = cipher.encrypt(reference, signed);
    var second = cipher.encrypt(reference, signed);
    assertFalse(Arrays.equals(first.nonce(), second.nonce()));
    assertFalse(Arrays.equals(first.wrappedKey(), second.wrappedKey()));
    assertManifest(cipher.decrypt(reference, first));
    assertManifest(cipher.decrypt(reference, second));
  }

  @Test
  void wrongSetObjectKeyVersionAndPositionFailBeforeAnyKeyAccess() {
    var encrypted = cipher.encrypt(reference, signed);
    int unwraps = keys.unwrapCalls;
    int verifications = keys.verificationCalls;
    for (var changed : List.of(
        new Reference(UUID.randomUUID(), METADATA, "metadata-v1", "manifest-v1", reference.manifestDigest()),
        new Reference(SET, UUID.randomUUID(), "metadata-v1", "manifest-v1", reference.manifestDigest()),
        new Reference(SET, METADATA, "metadata-v2", "manifest-v1", reference.manifestDigest()))) {
      invalid(() -> cipher.decrypt(changed, encrypted));
    }
    for (var context : List.of(new Context(SET, METADATA, 0, 2), new Context(SET, METADATA, 1, 2))) {
      invalid(() -> cipher.decrypt(reference, copy(encrypted, 1, context,
          encrypted.wrappedKey(), encrypted.nonce(), encrypted.ciphertext())));
    }
    invalid(() -> cipher.decrypt(reference, copy(encrypted, 2, encrypted.context(),
        encrypted.wrappedKey(), encrypted.nonce(), encrypted.ciphertext())));
    assertEquals(unwraps, keys.unwrapCalls);
    assertEquals(verifications, keys.verificationCalls);
  }

  @Test
  void ciphertextNonceAndWrappedKeyTamperingNeverReturnMetadata() {
    var encrypted = cipher.encrypt(reference, signed);
    for (int field = 0; field < 3; field++) {
      byte[] wrapped = encrypted.wrappedKey();
      byte[] nonce = encrypted.nonce();
      byte[] ciphertext = encrypted.ciphertext();
      (field == 0 ? ciphertext : field == 1 ? nonce : wrapped)[0] ^= 1;
      var failure = assertThrows(MetadataException.class, () -> cipher.decrypt(reference,
          copy(encrypted, 1, encrypted.context(), wrapped, nonce, ciphertext)));
      assertEquals(field == 2 ? FailureCode.KEY_UNAVAILABLE : FailureCode.INVALID_MANIFEST,
          failure.code());
      assertNull(failure.getCause());
    }
  }

  @Test
  void validEncryptionDoesNotMakeMalformedPlaintextTrusted() {
    for (byte[] bytes : new byte[][] {new byte[0], new byte[] {1, 2, 3},
        Arrays.copyOf(new BackupManifestCodec().encode(signed), 100)}) {
      var encrypted = chunks.encrypt(new Context(SET, METADATA, 0, 1), "metadata-v1", bytes);
      invalid(() -> cipher.decrypt(reference, encrypted));
    }
  }

  @Test
  void validEncryptionDoesNotMakeAlteredOuterOrNestedSignaturesTrusted() {
    byte[] signature = signed.signature();
    signature[0] ^= 1;
    var corrupt = new SignedManifest(1, signed.signingKeyRef(), manifest, signature);
    invalid(() -> cipher.decrypt(reference, rawEncrypt(corrupt, reference)));
    var badInventory = new SignedInventory(1, inventory.signingKeyRef(), inventory.inventory(), new byte[64]);
    var nested = new SignedManifest(1, signed.signingKeyRef(),
        new Manifest(manifest.snapshot(), manifest.coverage(), manifest.objects(), badInventory), signed.signature());
    invalid(() -> cipher.decrypt(reference, rawEncrypt(nested, reference)));
  }

  @Test
  void independentSigningKeyAndDigestPinsAreRequiredOnBothPaths() {
    var encrypted = cipher.encrypt(reference, signed);
    for (var changed : List.of(
        new Reference(SET, METADATA, "metadata-v1", "manifest-v2", reference.manifestDigest()),
        new Reference(SET, METADATA, "metadata-v1", "manifest-v1", "0".repeat(64)))) {
      int generated = keys.generateCalls;
      invalid(() -> cipher.encrypt(changed, signed));
      assertEquals(generated, keys.generateCalls);
      invalid(() -> cipher.decrypt(changed, encrypted));
    }
  }

  @Test
  void invalidSignaturesAreRejectedBeforeGeneratingMetadataDataKey() {
    var corrupt = new SignedManifest(1, signed.signingKeyRef(), manifest, new byte[64]);
    int generated = keys.generateCalls;
    invalid(() -> cipher.encrypt(reference, corrupt));
    assertEquals(generated, keys.generateCalls);
  }

  @Test
  void metadataCannotRecursivelyReuseAnyDataObjectIdentity() {
    for (UUID object : List.of(DATABASE, CONFIGURATION)) {
      var collision = new Reference(SET, object, "metadata-v1", "manifest-v1", reference.manifestDigest());
      int generated = keys.generateCalls;
      invalid(() -> cipher.encrypt(collision, signed));
      assertEquals(generated, keys.generateCalls);
      invalid(() -> cipher.decrypt(collision, rawEncrypt(signed, collision)));
    }
  }

  @Test
  void retainedKeyVersionsWorkAndRetiredVersionsFailWithoutProviderDetails() {
    var encrypted = cipher.encrypt(reference, signed);
    keys.dataVersions.put("metadata-v2", TestKeys.newKey());
    keys.signingVersions.put("manifest-v2", TestKeys.newPair());
    assertManifest(cipher.decrypt(reference, encrypted));
    keys.dataVersions.remove("metadata-v1");
    unavailable(() -> cipher.decrypt(reference, encrypted));
    unavailable(() -> cipher.encrypt(reference, signed));
    keys.dataVersions.put("metadata-v1", TestKeys.newKey());
    keys.signingVersions.remove("manifest-v1");
    unavailable(() -> cipher.decrypt(reference, rawEncrypt(signed, reference)));
    unavailable(() -> cipher.encrypt(reference, signed));
  }

  @Test
  void nestedVerificationKeyMustAlsoRemainAvailable() {
    var encrypted = cipher.encrypt(reference, signed);
    keys.signingVersions.remove("inventory-v1");
    unavailable(() -> cipher.decrypt(reference, encrypted));
    unavailable(() -> cipher.encrypt(reference, signed));
  }

  @Test
  void referenceValidationAndDiagnosticsDoNotExposeMetadata() {
    assertEquals("Reference[redacted]", reference.toString());
    for (String key : new String[] {"", "key/secret", "x".repeat(129)}) {
      assertThrows(IllegalArgumentException.class,
          () -> new Reference(SET, METADATA, key, "manifest-v1", reference.manifestDigest()));
      assertThrows(IllegalArgumentException.class,
          () -> new Reference(SET, METADATA, "metadata-v1", key, reference.manifestDigest()));
    }
    for (String digest : new String[] {"", "A".repeat(64), "0".repeat(63)}) {
      assertThrows(IllegalArgumentException.class,
          () -> new Reference(SET, METADATA, "metadata-v1", "manifest-v1", digest));
    }
  }

  private void assertManifest(BackupManifestSigner.VerifiedManifest verified) {
    assertEquals(manifest.snapshot(), verified.manifest().snapshot());
    assertEquals(manifest.coverage(), verified.manifest().coverage());
    assertEquals(manifest.objects(), verified.manifest().objects());
    assertEquals(inventory.inventory(), verified.manifest().inventory().inventory());
    assertArrayEquals(inventory.signature(), verified.manifest().inventory().signature());
  }

  private EncryptedChunk rawEncrypt(SignedManifest value, Reference expected) {
    return chunks.encrypt(new Context(expected.recoverySetId(), expected.metadataObjectId(), 0, 1),
        expected.encryptionKeyRef(), new BackupManifestCodec().encode(value));
  }

  private static EncryptedChunk copy(EncryptedChunk original, int version, Context context,
      byte[] wrapped, byte[] nonce, byte[] ciphertext) {
    return new EncryptedChunk(version, context, original.keyRef(), wrapped, nonce, ciphertext);
  }

  private static void invalid(Runnable action) {
    var failure = assertThrows(MetadataException.class, action::run);
    assertEquals(FailureCode.INVALID_MANIFEST, failure.code());
    assertNull(failure.getCause());
    assertEquals("Backup metadata cryptography failed: INVALID_MANIFEST", failure.getMessage());
  }

  private static void unavailable(Runnable action) {
    var failure = assertThrows(MetadataException.class, action::run);
    assertEquals(FailureCode.KEY_UNAVAILABLE, failure.code());
    assertNull(failure.getCause());
    assertEquals("Backup metadata cryptography failed: KEY_UNAVAILABLE", failure.getMessage());
  }

  /** Ephemeral test-only keys with real JCE wrapping and Ed25519 signatures. */
  private static final class TestKeys implements BackupKeyPort, BackupSigningKeyPort {

    private final Map<String, SecretKey> dataVersions = new HashMap<>(Map.of(
        "data-v1", newKey(), "metadata-v1", newKey()));
    private final Map<String, KeyPair> signingVersions = new HashMap<>(Map.of(
        "inventory-v1", newPair(), "manifest-v1", newPair()));
    private int generateCalls;
    private int unwrapCalls;
    private int verificationCalls;

    @Override
    public DataKey generateDataKey(String keyRef) {
      generateCalls++;
      try {
        var wrapping = Cipher.getInstance("AESWrap");
        wrapping.init(Cipher.WRAP_MODE, required(dataVersions, keyRef));
        var key = newKey();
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
        wrapping.init(Cipher.UNWRAP_MODE, required(dataVersions, keyRef));
        return (SecretKey) wrapping.unwrap(wrappedKey, "AES", Cipher.SECRET_KEY);
      } catch (GeneralSecurityException exception) {
        throw new IllegalStateException("provider-secret", exception);
      }
    }

    @Override
    public byte[] sign(String keyRef, byte[] bytes) {
      try {
        var signature = Signature.getInstance("Ed25519");
        signature.initSign(required(signingVersions, keyRef).getPrivate());
        signature.update(bytes);
        return signature.sign();
      } catch (GeneralSecurityException exception) {
        throw new IllegalStateException("provider-secret", exception);
      }
    }

    @Override
    public PublicKey verificationKey(String keyRef) {
      verificationCalls++;
      return required(signingVersions, keyRef).getPublic();
    }

    private static <T> T required(Map<String, T> versions, String keyRef) {
      var key = versions.get(keyRef);
      if (key == null) {
        throw new IllegalStateException("provider-secret");
      }
      return key;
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

    private static KeyPair newPair() {
      try {
        return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
      } catch (GeneralSecurityException exception) {
        throw new IllegalStateException(exception);
      }
    }
  }
}