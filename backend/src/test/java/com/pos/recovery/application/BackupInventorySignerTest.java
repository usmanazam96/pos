package com.pos.recovery.application;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.pos.recovery.application.BackupChunkCipher.Context;
import com.pos.recovery.application.BackupChunkCipher.EncryptedChunk;
import com.pos.recovery.application.BackupInventorySigner.FailureCode;
import com.pos.recovery.application.BackupInventorySigner.Inventory;
import com.pos.recovery.application.BackupInventorySigner.InventoryException;
import com.pos.recovery.application.BackupInventorySigner.ObjectInventory;
import com.pos.recovery.application.BackupInventorySigner.SignedInventory;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.Signature;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;

class BackupInventorySignerTest {

  private static final String SIGNING_KEY = "signing-v1";
  private static final String DATA_KEY = "encryption-v1";
  private static final UUID SET_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
  private static final UUID FIRST_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
  private static final UUID SECOND_ID = UUID.fromString("00000000-0000-0000-0000-000000000003");

  private final TestSigningService keys = new TestSigningService();
  private final BackupInventorySigner signer = new BackupInventorySigner(keys);
  private final BackupChunkCipher cipher = new BackupChunkCipher(new TestDataKeyService());
  private final List<EncryptedChunk> chunks = List.of(
      encrypt(FIRST_ID, 0, 2, "snapshot-first"), encrypt(FIRST_ID, 1, 2, "snapshot-second"),
      encrypt(SECOND_ID, 0, 1, "attachment"));
  private final Inventory inventory = new Inventory(SET_ID, List.of(
      object(FIRST_ID, chunks.subList(0, 2)), object(SECOND_ID, chunks.subList(2, 3))));

  @Test
  void realSignaturesAndEncryptionRoundTripOnlyAfterCompleteInventoryCheck() {
    var signed = signer.sign(SIGNING_KEY, inventory);
    var verified = signer.verify(SET_ID, SIGNING_KEY, signer.digest(signed), signed);
    var checked = signer.verifyChunks(verified, chunks.reversed());
    assertEquals(inventory, verified.inventory());
    assertEquals(1, signed.version());
    assertEquals(64, signed.signature().length);
    for (var chunk : checked) {
      byte[] plaintext = cipher.decrypt(chunk.context(), DATA_KEY, chunk);
      assertFalse(plaintext.length == 0);
    }
    assertArrayEquals("snapshot-first".getBytes(StandardCharsets.UTF_8),
        cipher.decrypt(chunks.getFirst().context(), DATA_KEY, chunks.getFirst()));
  }

  @Test
  void canonicalObjectOrderDoesNotChangeDigestOrSignature() {
    var first = signer.sign(SIGNING_KEY, inventory);
    var reversed = signer.sign(SIGNING_KEY, new Inventory(SET_ID, inventory.objects().reversed()));
    assertEquals(signer.digest(first), signer.digest(reversed));
    assertArrayEquals(first.signature(), reversed.signature());
    assertEquals(FIRST_ID, reversed.inventory().objects().getFirst().objectId());
  }

  @Test
  void versionOneCanonicalDigestMatchesIndependentEncodingVector() {
    var minimal = new Inventory(SET_ID,
        List.of(new ObjectInventory(FIRST_ID, DATA_KEY, List.of("0".repeat(64)))));
    assertEquals("a340c02658b24cfa0ce51fa3a596e48a74293b2eb7a3b618174c7392d6f60e73",
        signer.digest(signer.sign(SIGNING_KEY, minimal)));
  }

  @Test
  void signatureTamperingAndWrongTrustedKeyFailClosed() {
    var signed = signer.sign(SIGNING_KEY, inventory);
    byte[] changed = signed.signature();
    changed[0] ^= 1;
    invalid(new SignedInventory(1, SIGNING_KEY, inventory, changed), signer.digest(signed));
    keys.versions.put(SIGNING_KEY, signingKey());
    invalid(signed, signer.digest(signed));
  }

  @Test
  void changedInventoryFailsSignatureEvenWhenCallerPinsItsChangedDigest() {
    var signed = signer.sign(SIGNING_KEY, inventory);
    var truncated = new Inventory(SET_ID, List.of(inventory.objects().getFirst()));
    var changed = new SignedInventory(1, SIGNING_KEY, truncated, signed.signature());
    invalid(changed, signer.digest(changed));
  }

  @Test
  void expectedDigestPreventsSubstitutionByAnotherValidSignedInventoryForSameSet() {
    var signed = signer.sign(SIGNING_KEY, inventory);
    var replacement = signer.sign(SIGNING_KEY,
        new Inventory(SET_ID, List.of(inventory.objects().getFirst())));
    invalid(replacement, signer.digest(signed));
    assertEquals(0, keys.verificationCalls);
  }

  @Test
  void versionSetKeyAndDigestMismatchRejectBeforeKeyAccess() {
    var signed = signer.sign(SIGNING_KEY, inventory);
    invalid(new SignedInventory(2, SIGNING_KEY, inventory, signed.signature()), signer.digest(signed));
    invalid(new SignedInventory(1, "substituted-v1", inventory, signed.signature()), signer.digest(signed));
    var otherSet = new Inventory(UUID.randomUUID(), inventory.objects());
    invalid(new SignedInventory(1, SIGNING_KEY, otherSet, signed.signature()), signer.digest(signed));
    invalid(signed, "0".repeat(64));
    assertEquals(0, keys.verificationCalls);
  }

  @Test
  void signingKeyReferenceIsSignedEvenIfAdapterResolvesSameKeyPair() {
    var signed = signer.sign(SIGNING_KEY, inventory);
    keys.versions.put("alias-v1", keys.versions.get(SIGNING_KEY));
    var changed = new SignedInventory(1, "alias-v1", inventory, signed.signature());
    assertEquals(FailureCode.INVALID_INVENTORY, assertThrows(InventoryException.class,
        () -> signer.verify(SET_ID, "alias-v1", signer.digest(changed), changed)).code());
  }

  @Test
  void omittedExtraDuplicatedAndNullChunksFail() {
    rejectChunks(chunks.subList(0, 2));
    rejectChunks(List.of(chunks.getFirst(), chunks.get(1)));
    var extra = new ArrayList<>(chunks);
    extra.add(chunks.getFirst());
    rejectChunks(extra);
    rejectChunks(List.of(chunks.getFirst(), chunks.getFirst(), chunks.getLast()));
    rejectChunks(Arrays.asList(chunks.getFirst(), chunks.get(1), null));
  }

  @Test
  void everyEnvelopeFieldIsBoundToInventoryDigest() {
    var original = chunks.getFirst();
    var context = original.context();
    for (var changed : List.of(
        copy(original, 2, context, DATA_KEY, original.wrappedKey(), original.nonce(), original.ciphertext()),
        copy(original, 1, new Context(UUID.randomUUID(), FIRST_ID, 0, 2), DATA_KEY,
            original.wrappedKey(), original.nonce(), original.ciphertext()),
        copy(original, 1, new Context(SET_ID, UUID.randomUUID(), 0, 2), DATA_KEY,
            original.wrappedKey(), original.nonce(), original.ciphertext()),
        copy(original, 1, new Context(SET_ID, FIRST_ID, 1, 2), DATA_KEY,
            original.wrappedKey(), original.nonce(), original.ciphertext()),
        copy(original, 1, new Context(SET_ID, FIRST_ID, 0, 3), DATA_KEY,
            original.wrappedKey(), original.nonce(), original.ciphertext()),
        copy(original, 1, context, "encryption-v2", original.wrappedKey(), original.nonce(), original.ciphertext()),
        copy(original, 1, context, DATA_KEY, flip(original.wrappedKey()), original.nonce(), original.ciphertext()),
        copy(original, 1, context, DATA_KEY, original.wrappedKey(), flip(original.nonce()), original.ciphertext()),
        copy(original, 1, context, DATA_KEY, original.wrappedKey(), original.nonce(), flip(original.ciphertext())))) {
      assertNotEquals(BackupInventorySigner.chunkDigest(original), BackupInventorySigner.chunkDigest(changed));
      rejectChunks(List.of(changed, chunks.get(1), chunks.getLast()));
    }
  }

  @Test
  void chunkOrderWithinAnObjectIsSigned() {
    var first = inventory.objects().getFirst();
    var changed = new Inventory(SET_ID, List.of(
        new ObjectInventory(FIRST_ID, DATA_KEY, first.chunkDigests().reversed()), inventory.objects().getLast()));
    var signed = signer.sign(SIGNING_KEY, changed);
    var verified = signer.verify(SET_ID, SIGNING_KEY, signer.digest(signed), signed);
    assertEquals(FailureCode.INVALID_INVENTORY,
        assertThrows(InventoryException.class, () -> signer.verifyChunks(verified, chunks)).code());
  }

  @Test
  void retainsOldVerificationKeysAndNeverFallsBackAfterRetirement() {
    var signed = signer.sign(SIGNING_KEY, inventory);
    keys.versions.put("signing-v2", signingKey());
    var newer = signer.sign("signing-v2", inventory);
    signer.verify(SET_ID, SIGNING_KEY, signer.digest(signed), signed);
    keys.versions.remove(SIGNING_KEY);
    assertEquals(FailureCode.KEY_UNAVAILABLE, assertThrows(InventoryException.class,
        () -> signer.verify(SET_ID, SIGNING_KEY, signer.digest(signed), signed)).code());
    signer.verify(SET_ID, "signing-v2", signer.digest(newer), newer);
  }

  @Test
  void providerFailuresAreSanitizedAndNonEd25519KeysAreRejected() throws Exception {
    var signed = signer.sign(SIGNING_KEY, inventory);
    keys.fail = true;
    for (var failure : List.of(
        assertThrows(InventoryException.class, () -> signer.sign(SIGNING_KEY, inventory)),
        assertThrows(InventoryException.class,
            () -> signer.verify(SET_ID, SIGNING_KEY, signer.digest(signed), signed)))) {
      assertEquals(FailureCode.KEY_UNAVAILABLE, failure.code());
      assertNull(failure.getCause());
      assertFalse(failure.toString().contains("provider-secret"));
    }
    keys.fail = false;
    keys.overrideKey = KeyPairGenerator.getInstance("Ed448").generateKeyPair().getPublic();
    assertEquals(FailureCode.KEY_UNAVAILABLE, assertThrows(InventoryException.class,
        () -> signer.verify(SET_ID, SIGNING_KEY, signer.digest(signed), signed)).code());
    keys.overrideKey = KeyPairGenerator.getInstance("EC").generateKeyPair().getPublic();
    assertEquals(FailureCode.KEY_UNAVAILABLE, assertThrows(InventoryException.class,
        () -> signer.verify(SET_ID, SIGNING_KEY, signer.digest(signed), signed)).code());
  }

  @Test
  void invalidProviderSignaturesAreRejected() {
    for (int size : new int[] {0, 63, 65}) {
      keys.signatureOverride = new byte[size];
      assertEquals(FailureCode.KEY_UNAVAILABLE,
          assertThrows(InventoryException.class, () -> signer.sign(SIGNING_KEY, inventory)).code());
    }
    keys.signatureOverride = new byte[64];
    var signed = signer.sign(SIGNING_KEY, inventory);
    invalid(signed, signer.digest(signed));
  }

  @Test
  void boundedInventoryAndInputValidationRejectMalformedData() {
    var first = inventory.objects().getFirst();
    assertThrows(IllegalArgumentException.class, () -> new Inventory(SET_ID, List.of()));
    assertThrows(IllegalArgumentException.class, () -> new Inventory(SET_ID, List.of(first, first)));
    assertThrows(IllegalArgumentException.class,
        () -> new Inventory(SET_ID, Collections.nCopies(BackupInventorySigner.MAX_OBJECTS + 1, first)));
    assertThrows(IllegalArgumentException.class, () -> new ObjectInventory(FIRST_ID, DATA_KEY, List.of()));
    assertThrows(IllegalArgumentException.class, () -> new ObjectInventory(FIRST_ID, DATA_KEY,
        Collections.nCopies(BackupInventorySigner.MAX_CHUNKS + 1, "0".repeat(64))));
    for (String digest : new String[] {"", "0".repeat(63), "A".repeat(64), "g".repeat(64)}) {
      assertThrows(IllegalArgumentException.class, () -> new ObjectInventory(FIRST_ID, DATA_KEY, List.of(digest)));
    }
    for (String keyRef : new String[] {"", "https://provider/key", "key\nsecret", "x".repeat(129)}) {
      assertThrows(IllegalArgumentException.class, () -> signer.sign(keyRef, inventory));
      assertThrows(IllegalArgumentException.class, () -> new ObjectInventory(FIRST_ID, keyRef, List.of("0".repeat(64))));
    }
    var maximum = new ObjectInventory(FIRST_ID, DATA_KEY,
        Collections.nCopies(BackupInventorySigner.MAX_CHUNKS, "0".repeat(64)));
    var accepted = signer.sign(SIGNING_KEY, new Inventory(SET_ID, List.of(maximum)));
    signer.verify(SET_ID, SIGNING_KEY, signer.digest(accepted), accepted);
    assertThrows(IllegalArgumentException.class,
        () -> new Inventory(SET_ID, List.of(maximum, inventory.objects().getLast())));
    var maximumObjects = new ArrayList<ObjectInventory>();
    for (int index = 0; index < BackupInventorySigner.MAX_OBJECTS; index++) {
      maximumObjects.add(new ObjectInventory(new UUID(0, index), DATA_KEY, List.of("0".repeat(64))));
    }
    var manyObjects = signer.sign(SIGNING_KEY, new Inventory(SET_ID, maximumObjects));
    signer.verify(SET_ID, SIGNING_KEY, signer.digest(manyObjects), manyObjects);
    assertThrows(IllegalArgumentException.class, () -> new SignedInventory(1, SIGNING_KEY, inventory, new byte[63]));
    assertThrows(NullPointerException.class, () -> new Inventory(null, inventory.objects()));
    assertThrows(NullPointerException.class, () -> signer.verifyChunks(null, chunks));
  }

  @Test
  void collectionsSignaturesAndCheckedChunksAreDefensiveSnapshots() {
    var digests = new ArrayList<>(inventory.objects().getFirst().chunkDigests());
    var object = new ObjectInventory(FIRST_ID, DATA_KEY, digests);
    digests.clear();
    assertEquals(2, object.chunkDigests().size());
    var objects = new ArrayList<>(inventory.objects());
    var snapshot = new Inventory(SET_ID, objects);
    objects.clear();
    assertEquals(2, snapshot.objects().size());
    var signed = signer.sign(SIGNING_KEY, snapshot);
    byte[] signature = signed.signature();
    var copied = new SignedInventory(1, SIGNING_KEY, snapshot, signature);
    Arrays.fill(signature, (byte) 0);
    Arrays.fill(copied.signature(), (byte) 0);
    var verified = signer.verify(SET_ID, SIGNING_KEY, signer.digest(signed), copied);
    var mutableChunks = new ArrayList<>(chunks);
    var checked = signer.verifyChunks(verified, mutableChunks);
    mutableChunks.clear();
    assertEquals(3, checked.size());
    assertThrows(UnsupportedOperationException.class, checked::clear);
    assertThrows(UnsupportedOperationException.class, snapshot.objects()::clear);
    assertThrows(UnsupportedOperationException.class, object.chunkDigests()::clear);
  }

  private void rejectChunks(List<EncryptedChunk> input) {
    var signed = signer.sign(SIGNING_KEY, inventory);
    var verified = signer.verify(SET_ID, SIGNING_KEY, signer.digest(signed), signed);
    assertEquals(FailureCode.INVALID_INVENTORY,
        assertThrows(InventoryException.class, () -> signer.verifyChunks(verified, input)).code());
  }

  private void invalid(SignedInventory signed, String expectedDigest) {
    assertEquals(FailureCode.INVALID_INVENTORY, assertThrows(InventoryException.class,
        () -> signer.verify(SET_ID, SIGNING_KEY, expectedDigest, signed)).code());
  }

  private EncryptedChunk encrypt(UUID objectId, int index, int count, String value) {
    return cipher.encrypt(new Context(SET_ID, objectId, index, count), DATA_KEY,
        value.getBytes(StandardCharsets.UTF_8));
  }

  private static ObjectInventory object(UUID id, List<EncryptedChunk> chunks) {
    return new ObjectInventory(id, DATA_KEY, chunks.stream().map(BackupInventorySigner::chunkDigest).toList());
  }

  private static EncryptedChunk copy(EncryptedChunk original, int version, Context context,
      String keyRef, byte[] wrapped, byte[] nonce, byte[] ciphertext) {
    return new EncryptedChunk(version, context, keyRef, wrapped, nonce, ciphertext);
  }

  private static byte[] flip(byte[] bytes) {
    bytes[0] ^= 1;
    return bytes;
  }

  private static KeyPair signingKey() {
    try {
      return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    } catch (GeneralSecurityException exception) {
      throw new IllegalStateException(exception);
    }
  }

  private static final class TestSigningService implements BackupSigningKeyPort {

    private final Map<String, KeyPair> versions = new HashMap<>(Map.of(SIGNING_KEY, signingKey()));
    private int verificationCalls;
    private boolean fail;
    private PublicKey overrideKey;
    private byte[] signatureOverride;

    @Override
    public byte[] sign(String keyRef, byte[] bytes) {
      if (fail) {
        throw new IllegalStateException("provider-secret");
      }
      if (signatureOverride != null) {
        return signatureOverride;
      }
      try {
        var signer = Signature.getInstance("Ed25519");
        signer.initSign(versions.get(keyRef).getPrivate());
        signer.update(bytes);
        return signer.sign();
      } catch (GeneralSecurityException exception) {
        throw new IllegalStateException(exception);
      }
    }

    @Override
    public PublicKey verificationKey(String keyRef) {
      verificationCalls++;
      if (fail || !versions.containsKey(keyRef)) {
        throw new IllegalStateException("provider-secret");
      }
      return overrideKey == null ? versions.get(keyRef).getPublic() : overrideKey;
    }
  }

  private static final class TestDataKeyService implements BackupKeyPort {

    private final SecretKey wrappingKey = aesKey();

    @Override
    public DataKey generateDataKey(String keyRef) {
      var key = aesKey();
      try {
        var wrapping = Cipher.getInstance("AESWrap");
        wrapping.init(Cipher.WRAP_MODE, wrappingKey);
        return new DataKey(key, wrapping.wrap(key));
      } catch (GeneralSecurityException exception) {
        throw new IllegalStateException(exception);
      }
    }

    @Override
    public SecretKey unwrapDataKey(String keyRef, byte[] wrappedKey) {
      try {
        var wrapping = Cipher.getInstance("AESWrap");
        wrapping.init(Cipher.UNWRAP_MODE, wrappingKey);
        return (SecretKey) wrapping.unwrap(wrappedKey, "AES", Cipher.SECRET_KEY);
      } catch (GeneralSecurityException exception) {
        throw new IllegalStateException(exception);
      }
    }

    private static SecretKey aesKey() {
      try {
        var generator = KeyGenerator.getInstance("AES");
        generator.init(256);
        return generator.generateKey();
      } catch (GeneralSecurityException exception) {
        throw new IllegalStateException(exception);
      }
    }
  }
}