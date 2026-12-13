package com.pos.recovery.application;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.pos.recovery.application.BackupChunkCipher.Context;
import com.pos.recovery.application.BackupChunkCipher.EncryptedChunk;
import com.pos.recovery.application.BackupInventorySigner.Inventory;
import com.pos.recovery.application.BackupInventorySigner.ObjectInventory;
import com.pos.recovery.application.BackupInventorySigner.SignedInventory;
import com.pos.recovery.application.BackupManifestSigner.Extension;
import com.pos.recovery.application.BackupManifestSigner.FailureCode;
import com.pos.recovery.application.BackupManifestSigner.Manifest;
import com.pos.recovery.application.BackupManifestSigner.ManifestException;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;

class BackupManifestSignerTest {

  private static final String KEY = "signing-v1";
  private static final UUID SET = new UUID(0, 1);
  private static final UUID DATABASE = new UUID(0, 2);
  private static final UUID CONFIGURATION = new UUID(0, 3);
  private static final UUID ATTACHMENT = new UUID(0, 4);
  private static final UUID TENANT = new UUID(0, 5);
  private static final UUID BRANCH = new UUID(0, 6);
  private static final Instant SNAPSHOT_AT = Instant.parse("2026-10-19T10:00:00.123456789Z");

  private final TestKeys keys = new TestKeys();
  private final BackupInventorySigner inventories = new BackupInventorySigner(keys);
  private final BackupManifestSigner signer = new BackupManifestSigner(keys);
  private final BackupChunkCipher cipher = new BackupChunkCipher(new TestDataKeys());
  private final List<EncryptedChunk> chunks = List.of(chunk(DATABASE), chunk(CONFIGURATION), chunk(ATTACHMENT));
  private final SignedInventory inventory = inventories.sign(KEY, new Inventory(SET,
      chunks.stream().map(chunk -> new ObjectInventory(chunk.context().objectId(), "data-v1",
          List.of(BackupInventorySigner.chunkDigest(chunk)))).toList()));
  private final Snapshot snapshot = new Snapshot(SNAPSHOT_AT, SNAPSHOT_AT.plusSeconds(60),
      SNAPSHOT_AT.plusSeconds(86400), "Asia/Karachi", 17, 17, "0.1.0", "6",
      "1".repeat(64), "2".repeat(64), "3".repeat(64), List.of(new Extension("pg_trgm", "1.6")));
  private final List<TenantCoverage> coverage = List.of(new TenantCoverage(TENANT, List.of(BRANCH)));
  private final List<ObjectDescriptor> objects = List.of(
      new ObjectDescriptor(DATABASE, ObjectRole.DATABASE),
      new ObjectDescriptor(CONFIGURATION, ObjectRole.RELEASE_CONFIGURATION),
      new ObjectDescriptor(ATTACHMENT, ObjectRole.ATTACHMENT));
  private final Manifest manifest = new Manifest(snapshot, coverage, objects, inventory);

  @Test
  void versionOneDigestMatchesIndependentBinaryEncodingVector() {
    var fixedInventory = inventories.sign(KEY, new Inventory(SET, objects.stream()
        .map(object -> new ObjectInventory(object.objectId(), "data-v1", List.of("0".repeat(64)))).toList()));
    var fixedManifest = new Manifest(snapshot, coverage, objects, fixedInventory);
    assertEquals("78436124bed91b1816fa06833d19043c6f905156ac83ec27b46ca3a9179bf1cf",
        signer.digest(signer.sign(KEY, fixedManifest)));
  }

  @Test
  void verifiedManifestProvidesInventoryForExactChunkCheckingAndAuthenticatedDecryption() {
    var signed = signer.sign(KEY, manifest);
    var verified = signer.verify(SET, KEY, signer.digest(signed), signed);
    assertEquals(manifest, verified.manifest());
    assertEquals(1, signed.version());
    assertEquals(KEY, signed.signingKeyRef());
    for (var chunk : inventories.verifyChunks(verified.inventory(), chunks.reversed())) {
      assertArrayEquals(new byte[] {42}, cipher.decrypt(chunk.context(), "data-v1", chunk));
    }
    assertThrows(BackupInventorySigner.InventoryException.class,
        () -> inventories.verifyChunks(verified.inventory(), chunks.subList(0, 2)));
  }

  @Test
  void everySnapshotFieldIsSignedIncludingNanosecondsAndExactVersionDigests() throws Exception {
    var signed = signer.sign(KEY, manifest);
    Object[] replacements = {SNAPSHOT_AT.minusNanos(1), snapshot.completedAt().plusNanos(1),
        snapshot.expiresAt().plusNanos(1), "UTC", 16, 18, "0.2.0", "7", "4".repeat(64),
        "5".repeat(64), "6".repeat(64), List.of(new Extension("pg_trgm", "1.7"))};
    var components = Snapshot.class.getRecordComponents();
    var types = Arrays.stream(components).map(component -> component.getType()).toArray(Class<?>[]::new);
    for (int index = 0; index < components.length; index++) {
      Object[] values = new Object[components.length];
      for (int field = 0; field < components.length; field++) {
        values[field] = components[field].getAccessor().invoke(snapshot);
      }
      values[index] = replacements[index];
      var changed = Snapshot.class.getDeclaredConstructor(types).newInstance(values);
      var substituted = copy(signed, new Manifest(changed, coverage, objects, inventory));
      assertNotEquals(signer.digest(signed), signer.digest(substituted), components[index].getName());
      invalid(substituted, signer.digest(substituted));
    }
  }

  @Test
  void coverageAndObjectRolesAreSigned() {
    var signed = signer.sign(KEY, manifest);
    var swapped = List.of(new ObjectDescriptor(DATABASE, ObjectRole.RELEASE_CONFIGURATION),
        new ObjectDescriptor(CONFIGURATION, ObjectRole.DATABASE), objects.getLast());
    for (var changed : List.of(
        new Manifest(snapshot, List.of(new TenantCoverage(new UUID(0, 7), List.of(BRANCH))), objects, inventory),
        new Manifest(snapshot, List.of(new TenantCoverage(TENANT, List.of())), objects, inventory),
        new Manifest(snapshot, coverage, swapped, inventory))) {
      var substituted = copy(signed, changed);
      invalid(substituted, signer.digest(substituted));
    }
  }

  @Test
  void inventoryDigestIsBoundEvenWhenReplacementInventoryHasAValidSignature() {
    var signed = signer.sign(KEY, manifest);
    var changedInventory = inventories.sign(KEY, new Inventory(SET, inventory.inventory().objects().stream()
        .map(object -> new ObjectInventory(object.objectId(), "data-v2", object.chunkDigests())).toList()));
    var substituted = copy(signed, new Manifest(snapshot, coverage, objects, changedInventory));
    invalid(substituted, signer.digest(substituted));
  }

  @Test
  void pinnedDigestRejectsAnotherValidManifestBeforeKeyAccess() {
    var original = signer.sign(KEY, manifest);
    var replacement = signer.sign(KEY, new Manifest(snapshot,
        List.of(new TenantCoverage(TENANT, List.of())), objects, inventory));
    keys.verificationCalls = 0;
    invalid(replacement, signer.digest(original));
    assertEquals(0, keys.verificationCalls);
  }

  @Test
  void unknownVersionWrongSetAndKeyRejectBeforeKeyAccess() {
    var signed = signer.sign(KEY, manifest);
    keys.verificationCalls = 0;
    invalid(new SignedManifest(2, KEY, manifest, signed.signature()), signer.digest(signed));
    invalid(new SignedManifest(1, "other-v1", manifest, signed.signature()), signer.digest(signed));
    assertThrows(ManifestException.class, () -> signer.verify(new UUID(0, 9), KEY, signer.digest(signed), signed));
    assertThrows(ManifestException.class, () -> signer.digest(new SignedManifest(2, KEY, manifest, signed.signature())));
    assertEquals(0, keys.verificationCalls);
  }

  @Test
  void changedSignatureAndWrongTrustedPublicKeyFailClosed() {
    var signed = signer.sign(KEY, manifest);
    byte[] changed = signed.signature();
    changed[0] ^= 1;
    invalid(new SignedManifest(1, KEY, manifest, changed), signer.digest(signed));
    keys.versions.put(KEY, keyPair());
    invalid(signed, signer.digest(signed));
  }

  @Test
  void signingKeyReferenceCannotBeAliasedWithoutResigning() {
    var signed = signer.sign(KEY, manifest);
    keys.versions.put("alias-v1", keys.versions.get(KEY));
    var changed = new SignedManifest(1, "alias-v1", manifest, signed.signature());
    assertEquals(FailureCode.INVALID_MANIFEST, assertThrows(ManifestException.class,
        () -> signer.verify(SET, "alias-v1", signer.digest(changed), changed)).code());
  }

  @Test
  void corruptNestedSignatureRejectsBothSigningAndVerification() {
    var signed = signer.sign(KEY, manifest);
    byte[] changed = inventory.signature();
    changed[0] ^= 1;
    var badInventory = new SignedInventory(1, KEY, inventory.inventory(), changed);
    var badManifest = new Manifest(snapshot, coverage, objects, badInventory);
    assertEquals(FailureCode.INVALID_MANIFEST,
        assertThrows(ManifestException.class, () -> signer.sign(KEY, badManifest)).code());
    // Inventory signatures are independently checked, even though the manifest binds its content digest.
    invalid(copy(signed, badManifest), signer.digest(signed));
  }

  @Test
  void retainedSigningVersionsRemainVerifiableUntilExplicitlyRetired() {
    var old = signer.sign(KEY, manifest);
    keys.versions.put("signing-v2", keyPair());
    var current = signer.sign("signing-v2", manifest);
    signer.verify(SET, "signing-v2", signer.digest(current), current);
    signer.verify(SET, KEY, signer.digest(old), old);
    keys.versions.remove(KEY);
    assertEquals(FailureCode.KEY_UNAVAILABLE, assertThrows(ManifestException.class,
        () -> signer.verify(SET, KEY, signer.digest(old), old)).code());
  }

  @Test
  void providerFailuresAndWrongAlgorithmsAreSanitized() throws Exception {
    var signed = signer.sign(KEY, manifest);
    keys.fail = true;
    safeFailure(() -> signer.verify(SET, KEY, signer.digest(signed), signed));
    safeFailure(() -> signer.sign(KEY, manifest));
    keys.fail = false;
    keys.overrideKey = KeyPairGenerator.getInstance("RSA").generateKeyPair().getPublic();
    safeFailure(() -> signer.verify(SET, KEY, signer.digest(signed), signed));
    keys.overrideKey = null;
    keys.badSignature = true;
    safeFailure(() -> signer.sign(KEY, manifest));
  }

  @Test
  void duplicateMissingExtraAndMismatchedObjectsReject() {
    for (var invalidObjects : List.of(objects.subList(0, 2),
        List.of(objects.getFirst(), objects.getFirst(), objects.getLast()),
        List.of(objects.getFirst(), objects.getLast(), new ObjectDescriptor(new UUID(0, 99), ObjectRole.RELEASE_CONFIGURATION)),
        List.of(objects.getFirst(), new ObjectDescriptor(CONFIGURATION, ObjectRole.DATABASE), objects.getLast()),
        List.of(objects.getFirst(), new ObjectDescriptor(CONFIGURATION, ObjectRole.ATTACHMENT), objects.getLast()))) {
      assertThrows(IllegalArgumentException.class, () -> new Manifest(snapshot, coverage, invalidObjects, inventory));
    }
    var extra = new ArrayList<>(objects);
    extra.add(new ObjectDescriptor(new UUID(0, 99), ObjectRole.ATTACHMENT));
    assertThrows(IllegalArgumentException.class, () -> new Manifest(snapshot, coverage, extra, inventory));
    assertThrows(IllegalArgumentException.class, () -> new Manifest(snapshot, coverage, objects,
        new SignedInventory(2, KEY, inventory.inventory(), inventory.signature())));
  }

  @Test
  void duplicateTenantsCrossTenantBranchesEmptyAndOversizedCoverageReject() {
    assertThrows(IllegalArgumentException.class, () -> new TenantCoverage(TENANT, List.of(BRANCH, BRANCH)));
    for (var invalidCoverage : List.<List<TenantCoverage>>of(List.of(), List.of(coverage.getFirst(), coverage.getFirst()),
        List.of(coverage.getFirst(), new TenantCoverage(new UUID(0, 7), List.of(BRANCH))),
        IntStream.range(0, 1025).mapToObj(index -> new TenantCoverage(new UUID(1, index), List.of())).toList())) {
      assertThrows(IllegalArgumentException.class, () -> new Manifest(snapshot, invalidCoverage, objects, inventory));
    }
    var branches = IntStream.range(0, 10001).mapToObj(index -> new UUID(2, index)).toList();
    assertThrows(IllegalArgumentException.class, () -> new TenantCoverage(TENANT, branches));
    var split = List.of(new TenantCoverage(TENANT, branches.subList(0, 5000)),
        new TenantCoverage(new UUID(0, 7), branches.subList(5000, branches.size())));
    assertThrows(IllegalArgumentException.class, () -> new Manifest(snapshot, split, objects, inventory));
  }

  @Test
  void snapshotValidationRejectsBadBoundariesVersionsTimezoneAndDuplicateExtensions() {
    assertThrows(IllegalArgumentException.class, () -> snapshot(SNAPSHOT_AT.minusNanos(1), snapshot.expiresAt(), "UTC", 17, 17, List.of()));
    assertThrows(IllegalArgumentException.class, () -> snapshot(snapshot.completedAt(), snapshot.completedAt(), "UTC", 17, 17, List.of()));
    assertThrows(IllegalArgumentException.class, () -> snapshot(snapshot.completedAt(), snapshot.expiresAt(), "Invalid/Zone", 17, 17, List.of()));
    assertThrows(IllegalArgumentException.class, () -> snapshot(snapshot.completedAt(), snapshot.expiresAt(), "UTC", 0, 17, List.of()));
    assertThrows(IllegalArgumentException.class, () -> snapshot(snapshot.completedAt(), snapshot.expiresAt(), "UTC", 17, 16, List.of()));
    assertThrows(IllegalArgumentException.class, () -> snapshot(snapshot.completedAt(), snapshot.expiresAt(), "UTC", 17, 1000, List.of()));
    assertThrows(IllegalArgumentException.class, () -> snapshot(snapshot.completedAt(), snapshot.expiresAt(), "UTC", 17, 17,
        List.of(new Extension("pg_trgm", "1.6"), new Extension("pg_trgm", "1.7"))));
    assertThrows(IllegalArgumentException.class, () -> snapshot(snapshot.completedAt(), snapshot.expiresAt(), "UTC", 17, 17,
        IntStream.range(0, 129).mapToObj(index -> new Extension("extension-" + index, "1")).toList()));
  }

  @Test
  void fullDatabaseAndConfigurationWithNoAttachmentsIsValid() {
    var noAttachments = inventories.sign(KEY, new Inventory(SET, inventory.inventory().objects().subList(0, 2)));
    var minimal = new Manifest(snapshot, List.of(new TenantCoverage(TENANT, List.of())),
        objects.subList(0, 2), noAttachments);
    var signed = signer.sign(KEY, minimal);
    assertEquals(minimal, signer.verify(SET, KEY, signer.digest(signed), signed).manifest());
  }

  @Test
  void exactCoverageBoundsAndExtensionOrderAreSupported() {
    var maximumCoverage = IntStream.range(0, 1024)
        .mapToObj(index -> new TenantCoverage(new UUID(1, index), index == 0
            ? IntStream.range(0, 10000).mapToObj(branch -> new UUID(2, branch)).toList() : List.of())).toList();
    var extensions = new ArrayList<>(List.of(new Extension("pg_trgm", "1.6"), new Extension("btree_gist", "1.7")));
    var metadata = snapshot(snapshot.completedAt(), snapshot.expiresAt(), "UTC", 17, 17, extensions);
    var reordered = snapshot(snapshot.completedAt(), snapshot.expiresAt(), "UTC", 17, 17, extensions.reversed());
    extensions.clear();
    assertEquals(metadata, reordered);
    var maximal = new Manifest(metadata, maximumCoverage, objects, inventory);
    var signed = signer.sign(KEY, maximal);
    assertEquals(maximal, signer.verify(SET, KEY, signer.digest(signed), signed).manifest());
  }

  @Test
  void malformedIdentifiersDigestsAndNullsReject() {
    assertThrows(IllegalArgumentException.class, () -> signer.sign("https://secret", manifest));
    assertThrows(IllegalArgumentException.class, () -> new Extension("secret\nvalue", "1"));
    assertThrows(IllegalArgumentException.class, () -> new Extension("valid", "x".repeat(129)));
    var signed = signer.sign(KEY, manifest);
    assertThrows(IllegalArgumentException.class, () -> signer.verify(SET, KEY, "A".repeat(64), signed));
    assertThrows(IllegalArgumentException.class, () -> new SignedManifest(1, KEY, manifest, new byte[63]));
    assertThrows(NullPointerException.class, () -> new TenantCoverage(null, List.of()));
    assertThrows(NullPointerException.class, () -> new Manifest(null, coverage, objects, inventory));
    assertThrows(NullPointerException.class, () -> new ObjectDescriptor(DATABASE, null));
  }

  @Test
  void sortingAndDefensiveCopiesKeepCanonicalContentStable() {
    var branches = new ArrayList<>(List.of(new UUID(0, 8), BRANCH));
    var tenant = new TenantCoverage(TENANT, branches);
    branches.clear();
    var tenantList = new ArrayList<>(List.of(tenant, new TenantCoverage(new UUID(0, 7), List.of())));
    var descriptorList = new ArrayList<>(objects.reversed());
    var original = new Manifest(snapshot, tenantList, descriptorList, inventory);
    var reordered = new Manifest(snapshot, tenantList.reversed(), objects, inventory);
    tenantList.clear();
    descriptorList.clear();
    var signed = signer.sign(KEY, original);
    assertEquals(signer.digest(signed), signer.digest(signer.sign(KEY, reordered)));
    assertArrayEquals(signed.signature(), signer.sign(KEY, reordered).signature());
    byte[] signature = signed.signature();
    var copied = new SignedManifest(1, KEY, original, signature);
    Arrays.fill(signature, (byte) 0);
    Arrays.fill(copied.signature(), (byte) 0);
    signer.verify(SET, KEY, signer.digest(signed), copied);
    assertThrows(UnsupportedOperationException.class, tenant.branchIds()::clear);
    assertThrows(UnsupportedOperationException.class, original.coverage()::clear);
    assertThrows(UnsupportedOperationException.class, original.objects()::clear);
    assertThrows(UnsupportedOperationException.class, snapshot.extensions()::clear);
    assertEquals("Manifest[redacted]", original.toString());
    assertFalse(signed.toString().contains(TENANT.toString()));
  }

  private Snapshot snapshot(Instant completedAt, Instant expiresAt, String timezone, int postgresMajor,
      int dumpMajor, List<Extension> extensions) {
    return new Snapshot(SNAPSHOT_AT, completedAt, expiresAt, timezone, postgresMajor, dumpMajor,
        "0.1.0", "6", "1".repeat(64), "2".repeat(64), "3".repeat(64), extensions);
  }

  private EncryptedChunk chunk(UUID objectId) {
    return cipher.encrypt(new Context(SET, objectId, 0, 1), "data-v1", new byte[] {42});
  }

  private SignedManifest copy(SignedManifest signed, Manifest replacement) {
    return new SignedManifest(1, KEY, replacement, signed.signature());
  }

  private void invalid(SignedManifest signed, String digest) {
    assertEquals(FailureCode.INVALID_MANIFEST, assertThrows(ManifestException.class,
        () -> signer.verify(SET, KEY, digest, signed)).code());
  }

  private void safeFailure(Runnable action) {
    var failure = assertThrows(ManifestException.class, action::run);
    assertEquals(FailureCode.KEY_UNAVAILABLE, failure.code());
    assertNull(failure.getCause());
    assertEquals(0, failure.getSuppressed().length);
    assertFalse(failure.getMessage().contains("provider-secret"));
  }

  private static KeyPair keyPair() {
    try {
      return KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    } catch (GeneralSecurityException exception) {
      throw new IllegalStateException(exception);
    }
  }

  private static final class TestKeys implements BackupSigningKeyPort {

    private final Map<String, KeyPair> versions = new HashMap<>(Map.of(KEY, keyPair()));
    private int verificationCalls;
    private boolean fail;
    private boolean badSignature;
    private PublicKey overrideKey;

    @Override
    public byte[] sign(String keyRef, byte[] bytes) {
      if (fail) {
        throw new IllegalStateException("provider-secret");
      }
      if (badSignature) {
        return new byte[63];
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

  private static final class TestDataKeys implements BackupKeyPort {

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