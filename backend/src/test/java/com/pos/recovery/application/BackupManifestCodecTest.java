package com.pos.recovery.application;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pos.recovery.application.BackupInventorySigner.Inventory;
import com.pos.recovery.application.BackupInventorySigner.ObjectInventory;
import com.pos.recovery.application.BackupInventorySigner.SignedInventory;
import com.pos.recovery.application.BackupManifestCodec.ManifestFormatException;
import com.pos.recovery.application.BackupManifestSigner.Extension;
import com.pos.recovery.application.BackupManifestSigner.Manifest;
import com.pos.recovery.application.BackupManifestSigner.ObjectDescriptor;
import com.pos.recovery.application.BackupManifestSigner.ObjectRole;
import com.pos.recovery.application.BackupManifestSigner.SignedManifest;
import com.pos.recovery.application.BackupManifestSigner.Snapshot;
import com.pos.recovery.application.BackupManifestSigner.TenantCoverage;
import java.nio.ByteBuffer;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class BackupManifestCodecTest {

  private static final UUID SET = new UUID(0, 1);
  private static final UUID DATABASE = new UUID(0, 2);
  private static final UUID CONFIGURATION = new UUID(0, 3);
  private static final int HEADER = "POS-RECOVERY-MANIFEST-WIRE".length();
  private static final int SIGNATURE = HEADER + 8 + 5;
  private static final int SNAPSHOT = SIGNATURE + 64;
  private static final int EXTENSIONS = SNAPSHOT + 36 + 7 + 8 + 10 + 96;
  private static final int TENANTS = EXTENSIONS + 4;
  private static final int BRANCHES = TENANTS + 4 + 16;
  private static final int DESCRIPTORS = BRANCHES + 4 + 16;
  private static final int INVENTORY = DESCRIPTORS + 4 + 28 + 41;
  private static final int INVENTORY_OBJECTS = INVENTORY + 4 + 5 + 64 + 16;
  private final BackupManifestCodec codec = new BackupManifestCodec();
  private final Snapshot snapshot = new Snapshot(Instant.ofEpochSecond(1, 2),
      Instant.ofEpochSecond(3, 4), Instant.ofEpochSecond(5, 6), "UTC", 17, 17, "a", "6",
      "1".repeat(64), "2".repeat(64), "3".repeat(64), List.of());
  private final List<TenantCoverage> coverage = List.of(
      new TenantCoverage(new UUID(0, 4), List.of(new UUID(0, 5))));
  private final List<ObjectDescriptor> descriptors = List.of(
      new ObjectDescriptor(DATABASE, ObjectRole.DATABASE),
      new ObjectDescriptor(CONFIGURATION, ObjectRole.RELEASE_CONFIGURATION));
  private final Inventory inventory = new Inventory(SET, List.of(
      new ObjectInventory(DATABASE, "d", List.of("0".repeat(64))),
      new ObjectInventory(CONFIGURATION, "d", List.of("f".repeat(64)))));
  private final SignedManifest fixture = new SignedManifest(1, "s", new Manifest(snapshot, coverage,
      descriptors, new SignedInventory(1, "i", inventory, new byte[64])), new byte[64]);

  @Test
  void deterministicWireMatchesIndependentEncodingVector() throws Exception {
    byte[] bytes = codec.encode(fixture);
    assertEquals(584, bytes.length);
    assertEquals("47eb46d445fe427801939e486206b33d73d24ff3442353b0bb7340da7fe0d1e4",
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
    assertArrayEquals(bytes, codec.encode(codec.decode(bytes)));
    assertEquals(snapshot, codec.decode(bytes).manifest().snapshot());
  }

  @Test
  void realSignaturesSurviveRoundTripAndStillRequireIndependentPins() throws Exception {
    var pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    BackupSigningKeyPort keys = new BackupSigningKeyPort() {
      @Override
      public byte[] sign(String keyRef, byte[] bytes) {
        try {
          var signature = Signature.getInstance("Ed25519");
          signature.initSign(pair.getPrivate());
          signature.update(bytes);
          return signature.sign();
        } catch (Exception exception) {
          throw new IllegalStateException(exception);
        }
      }

      @Override
      public PublicKey verificationKey(String keyRef) {
        return pair.getPublic();
      }
    };
    var signer = new BackupManifestSigner(keys);
    var signedInventory = new BackupInventorySigner(keys).sign("i", inventory);
    var signed = signer.sign("s", new Manifest(snapshot, coverage, descriptors, signedInventory));
    var decoded = codec.decode(codec.encode(signed));
    assertArrayEquals(signed.signature(), decoded.signature());
    assertArrayEquals(signedInventory.signature(), decoded.manifest().inventory().signature());
    assertEquals(snapshot, signer.verify(SET, "s", signer.digest(signed), decoded).manifest().snapshot());
    assertThrows(BackupManifestSigner.ManifestException.class,
        () -> signer.verify(SET, "s", "0".repeat(64), decoded));
    byte[] tampered = codec.encode(signed);
    tampered[SIGNATURE] ^= 1;
    var untrusted = codec.decode(tampered);
    assertThrows(BackupManifestSigner.ManifestException.class,
        () -> signer.verify(SET, "s", signer.digest(signed), untrusted));
  }

  @Test
  void everyTruncationAndTrailingDataIsRejectedWithSafeDiagnostics() {
    byte[] bytes = codec.encode(fixture);
    for (int length = 0; length < bytes.length; length++) {
      byte[] truncated = Arrays.copyOf(bytes, length);
      var failure = assertThrows(ManifestFormatException.class, () -> codec.decode(truncated));
      assertNull(failure.getCause());
      assertEquals("Invalid backup manifest wire format", failure.getMessage());
    }
    assertThrows(ManifestFormatException.class, () -> codec.decode(Arrays.copyOf(bytes, bytes.length + 1)));
    assertThrows(ManifestFormatException.class,
        () -> codec.decode(new byte[BackupManifestCodec.MAX_BYTES + 1]));
  }

  @Test
  void rejectsUnknownMagicAndAllThreeVersionFields() {
    byte[] bytes = codec.encode(fixture);
    bytes[0] ^= 1;
    assertThrows(ManifestFormatException.class, () -> codec.decode(bytes));
    for (int offset : new int[] {HEADER, HEADER + 4, INVENTORY}) {
      rejectInt(offset, 2);
      rejectInt(offset, -1);
    }
    assertThrows(ManifestFormatException.class, () -> codec.encode(
        new SignedManifest(2, "s", fixture.manifest(), new byte[64])));
  }

  @Test
  void rejectsNegativeOversizedAndImpossibleLengthsAndCounts() {
    for (int offset : new int[] {HEADER + 8, EXTENSIONS, TENANTS, BRANCHES, DESCRIPTORS,
        INVENTORY + 4, INVENTORY_OBJECTS, INVENTORY_OBJECTS + 4 + 16,
        INVENTORY_OBJECTS + 4 + 16 + 5}) {
      rejectInt(offset, -1);
      rejectInt(offset, Integer.MAX_VALUE);
    }
    rejectInt(EXTENSIONS, 129);
    rejectInt(TENANTS, 1025);
    rejectInt(BRANCHES, 10001);
    rejectInt(DESCRIPTORS, 1025);
    rejectInt(INVENTORY_OBJECTS, 1025);
    rejectInt(INVENTORY_OBJECTS + 4 + 16 + 5, 10001);
    rejectInt(TENANTS, 0);
    rejectInt(INVENTORY_OBJECTS + 4 + 16 + 5, 0);
  }

  @Test
  void rejectsMalformedUtf8InvalidIdentifiersRolesAndTimeNormalization() {
    byte[] bytes = codec.encode(fixture);
    bytes[HEADER + 12] = (byte) 0xff;
    assertThrows(ManifestFormatException.class, () -> codec.decode(bytes));
    byte[] identifier = codec.encode(fixture);
    identifier[HEADER + 12] = '/';
    assertThrows(ManifestFormatException.class, () -> codec.decode(identifier));
    byte[] role = codec.encode(fixture);
    role[DESCRIPTORS + 4 + 16 + 4] = 'X';
    assertThrows(ManifestFormatException.class, () -> codec.decode(role));
    rejectInt(SNAPSHOT + 8, -1);
    rejectInt(SNAPSHOT + 8, 1000000000);
    byte[] time = codec.encode(fixture);
    ByteBuffer.wrap(time).putLong(SNAPSHOT, Long.MAX_VALUE);
    assertThrows(ManifestFormatException.class, () -> codec.decode(time));
  }

  @Test
  void rejectsDuplicateObjectIdsAndNoncanonicalObjectOrder() {
    byte[] duplicate = codec.encode(fixture);
    System.arraycopy(duplicate, DESCRIPTORS + 4, duplicate, DESCRIPTORS + 4 + 28, 16);
    assertThrows(ManifestFormatException.class, () -> codec.decode(duplicate));
    byte[] reordered = codec.encode(fixture);
    byte[] first = Arrays.copyOfRange(reordered, DESCRIPTORS + 4, DESCRIPTORS + 4 + 28);
    System.arraycopy(reordered, DESCRIPTORS + 4 + 28, reordered, DESCRIPTORS + 4, 41);
    System.arraycopy(first, 0, reordered, DESCRIPTORS + 4 + 41, first.length);
    assertThrows(ManifestFormatException.class, () -> codec.decode(reordered));
  }

  @Test
  void simultaneousMaximumCoverageObjectsAndChunksFitOneEncryptedMetadataChunk() {
    var objects = IntStream.range(0, 1024).mapToObj(index -> new ObjectInventory(new UUID(0, index),
        "d".repeat(128), Collections.nCopies(index == 0 ? 8977 : 1, "0".repeat(64)))).toList();
    var roles = IntStream.range(0, 1024).mapToObj(index -> new ObjectDescriptor(new UUID(0, index),
        index == 0 ? ObjectRole.DATABASE : index == 1 ? ObjectRole.RELEASE_CONFIGURATION
            : ObjectRole.ATTACHMENT)).toList();
    var tenants = IntStream.range(0, 1024).mapToObj(index -> new TenantCoverage(new UUID(1, index),
        index == 0 ? IntStream.range(0, 10000).mapToObj(branch -> new UUID(2, branch)).toList()
            : List.of())).toList();
    var maximumSnapshot = new Snapshot(snapshot.snapshotAt(), snapshot.completedAt(), snapshot.expiresAt(),
        snapshot.timezone(), 999, 999, "a".repeat(128), "6".repeat(128), snapshot.releaseDigest(),
        snapshot.flywayHistoryDigest(), snapshot.configurationDigest(), IntStream.range(0, 128)
            .mapToObj(index -> new Extension("e".repeat(125) + String.format(java.util.Locale.ROOT, "%03d", index),
                "v".repeat(128))).toList());
    var signed = new SignedManifest(1, "s".repeat(128), new Manifest(maximumSnapshot, tenants, roles,
        new SignedInventory(1, "i".repeat(128), new Inventory(SET, objects), new byte[64])), new byte[64]);
    byte[] wire = codec.encode(signed);
    assertTrue(wire.length < BackupManifestCodec.MAX_BYTES);
    assertArrayEquals(wire, codec.encode(codec.decode(wire)));
  }

  @Test
  void organizationOnlyCoverageAndInputArrayOwnershipArePreserved() {
    var signed = new SignedManifest(1, "s", new Manifest(snapshot,
        List.of(new TenantCoverage(new UUID(0, 4), List.of())), descriptors,
        fixture.manifest().inventory()), new byte[64]);
    byte[] bytes = codec.encode(signed);
    var decoded = codec.decode(bytes);
    Arrays.fill(bytes, (byte) 0);
    assertEquals(List.of(), decoded.manifest().coverage().getFirst().branchIds());
    assertArrayEquals(codec.encode(signed), codec.encode(decoded));
  }

  @Test
  void arbitraryBoundedInputsOnlyProduceSafeFormatFailuresOrCanonicalManifests() {
    var random = new Random(42);
    for (int attempt = 0; attempt < 500; attempt++) {
      byte[] bytes = codec.encode(fixture);
      int offset = random.nextInt(bytes.length);
      bytes[offset] ^= (byte) (1 + random.nextInt(255));
      try {
        assertArrayEquals(bytes, codec.encode(codec.decode(bytes)));
      } catch (ManifestFormatException exception) {
        assertNull(exception.getCause());
      }
    }
  }

  private void rejectInt(int offset, int value) {
    byte[] bytes = codec.encode(fixture);
    ByteBuffer.wrap(bytes).putInt(offset, value);
    assertThrows(ManifestFormatException.class, () -> codec.decode(bytes));
  }
}