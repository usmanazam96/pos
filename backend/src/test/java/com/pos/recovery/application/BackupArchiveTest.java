package com.pos.recovery.application;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pos.recovery.application.BackupArchive.ArchiveException;
import com.pos.recovery.application.BackupArchive.FailureCode;
import com.pos.recovery.application.BackupChunkCipher.Context;
import com.pos.recovery.application.BackupChunkCipher.EncryptedChunk;
import com.pos.recovery.application.BackupInventorySigner.Inventory;
import com.pos.recovery.application.BackupInventorySigner.ObjectInventory;
import com.pos.recovery.application.BackupInventorySigner.SignedInventory;
import com.pos.recovery.application.BackupManifestCipher.Reference;
import com.pos.recovery.application.BackupManifestSigner.Manifest;
import com.pos.recovery.application.BackupManifestSigner.ObjectDescriptor;
import com.pos.recovery.application.BackupManifestSigner.ObjectRole;
import com.pos.recovery.application.BackupManifestSigner.SignedManifest;
import com.pos.recovery.application.BackupManifestSigner.Snapshot;
import com.pos.recovery.application.BackupManifestSigner.TenantCoverage;
import com.pos.recovery.application.BackupManifestSigner.VerifiedManifest;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.Signature;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.function.IntConsumer;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;

class BackupArchiveTest {

  private static final byte[] MAGIC = "POS-RECOVERY-ARCHIVE".getBytes(StandardCharsets.US_ASCII);
  private static final UUID SET = new UUID(0, 1);
  private static final UUID METADATA = new UUID(0, 2);
  private static final UUID DATABASE = UUID.fromString("7fffffff-ffff-ffff-ffff-ffffffffffff");
  private static final UUID CONFIGURATION = UUID.fromString("80000000-0000-0000-0000-000000000000");
  private final TestKeys keys = new TestKeys();
  private final BackupChunkCipher chunks = new BackupChunkCipher(keys);
  private final BackupManifestCipher metadataCipher = new BackupManifestCipher(keys, keys);
  private final BackupArchive archive = new BackupArchive(keys, keys);
  private final List<EncryptedChunk> data = List.of(
      chunks.encrypt(new Context(SET, DATABASE, 0, 2), "data-v1", new byte[] {42, 1}),
      chunks.encrypt(new Context(SET, DATABASE, 1, 2), "data-v1", new byte[0]),
      chunks.encrypt(new Context(SET, CONFIGURATION, 0, 2), "data-v2", new byte[] {43}),
      chunks.encrypt(new Context(SET, CONFIGURATION, 1, 2), "data-v2", new byte[] {44, 2}));
  private final Fixture fixture = fixture(data);

  @Test
  void multiObjectMultiChunkRoundTripIncludingEmptyChunkMatchesIndependentWireContract() {
    var target = new TrackingOutput();
    keys.resetAccesses();
    archive.write(fixture.reference(), fixture.metadata(), data.iterator(), target);
    assertArrayEquals(wire(fixture.metadata(), data), target.bytes.toByteArray());
    assertTrue(keys.unwraps("metadata-v1") > 0);
    assertTrue(keys.unwraps("data-v1") >= 2);
    assertTrue(keys.unwraps("data-v2") >= 2);
    assertEquals(0, keys.generateCalls);

    keys.resetAccesses();
    var source = new TrackingInput(target.bytes.toByteArray());
    assertManifest(fixture, archive.verify(fixture.reference(), source));
    assertTrue(source.eofReads > 0);
    assertTrue(keys.unwraps("metadata-v1") > 0);
    assertTrue(keys.unwraps("data-v1") >= 2);
    assertTrue(keys.unwraps("data-v2") >= 2);
    assertEquals(0, keys.generateCalls);
    assertArrayEquals(new byte[0], chunks.decrypt(data.get(1).context(), "data-v1", data.get(1)));
    assertFalse(target.closed);
    assertEquals(0, target.flushCalls);
    assertFalse(source.closed);
  }

  @Test
  void maximumPlaintextChunkRemainsWithinTheFrameBoundAndRoundTripsWithPartialReads() {
    byte[] plaintext = new byte[BackupChunkCipher.MAX_PLAINTEXT_BYTES];
    Arrays.fill(plaintext, (byte) 73);
    var large = chunks.encrypt(data.get(1).context(), "data-v1", plaintext);
    var sequence = replacing(1, large);
    var pinned = fixture(sequence);
    var target = new TrackingOutput();
    archive.write(pinned.reference(), pinned.metadata(), sequence.iterator(), target);
    assertArrayEquals(wire(pinned.metadata(), sequence), target.bytes.toByteArray());
    var source = new TrackingInput(target.bytes.toByteArray());
    source.maximumRead = 4093;
    assertManifest(pinned, archive.verify(pinned.reference(), source));
    assertTrue(source.largestRequestedRead <= BackupChunkCodec.MAX_BYTES);
    assertTrue(source.eofReads > 0);
  }

  @Test
  void independentlyAssembledArchiveAcceptsShortPositiveReadsAndAuthenticatesBeforeReadingAhead() {
    var source = new TrackingInput(wire(fixture.metadata(), data));
    source.maximumRead = 3;
    source.boundaries = frameEnds(fixture.metadata(), data);
    keys.resetAccesses();
    source.beforeRead = position -> {
      if (position >= source.boundaries[0]) {
        assertTrue(keys.unwraps("metadata-v1") > 0);
        assertTrue(keys.verificationCalls > 0);
      }
      for (int i = 1; i < source.boundaries.length; i++) {
        if (position >= source.boundaries[i]) {
          assertTrue(keys.dataUnwraps() >= i, "Read past an unauthenticated data frame");
        }
      }
    };
    assertManifest(fixture, archive.verify(fixture.reference(), source));
    assertEquals(source.bytes.length, source.position);
    assertTrue(source.eofReads > 0);
    assertTrue(source.largestRequestedRead <= BackupChunkCodec.MAX_BYTES);
    assertFalse(source.closed);
  }

  @Test
  void writerConsumesIteratorLazilyAndEmitsEachAuthenticatedFrameBeforeRequestingTheNext() {
    var target = new TrackingOutput();
    int[] ends = frameEnds(fixture.metadata(), data);
    keys.resetAccesses();
    Iterator<EncryptedChunk> lazy = new Iterator<>() {
      private int index;

      @Override
      public boolean hasNext() {
        return index < data.size();
      }

      @Override
      public EncryptedChunk next() {
        if (!hasNext()) {
          throw new NoSuchElementException();
        }
        assertEquals(ends[index], target.bytes.size(), "Writer buffered ahead of its output");
        assertTrue(keys.unwraps("metadata-v1") > 0);
        assertTrue(keys.dataUnwraps() >= index);
        return data.get(index++);
      }
    };
    archive.write(fixture.reference(), fixture.metadata(), lazy, target);
    assertArrayEquals(wire(fixture.metadata(), data), target.bytes.toByteArray());
    assertFalse(target.closed);
    assertEquals(0, target.flushCalls);
  }

  @Test
  void unknownMagicAndVersionsFailBeforeAnyKeyAccessOrPayloadRead() {
    var headers = new ArrayList<byte[]>();
    byte[] first = header(1);
    first[0] ^= 1;
    headers.add(first);
    byte[] last = header(1);
    last[MAGIC.length - 1] ^= 1;
    headers.add(last);
    for (int version : new int[] {0, 2, -1, Integer.MAX_VALUE}) {
      headers.add(header(version));
    }
    for (byte[] header : headers) {
      var source = new TrackingInput(header);
      source.beforeRead = position -> assertTrue(position < header.length,
          "Reader requested payload after an invalid archive header");
      keys.resetAccesses();
      failure(FailureCode.INVALID_ARCHIVE, () -> archive.verify(fixture.reference(), source));
      assertEquals(0, keys.unwrapCalls.size());
      assertEquals(0, keys.verificationCalls);
      assertEquals(0, keys.generateCalls);
      assertFalse(source.closed);
    }
  }

  @Test
  void truncatedMagicVersionLengthsAndEveryFramePayloadAreInvalid() {
    byte[] bytes = wire(fixture.metadata(), data);
    var lengths = new ArrayList<Integer>();
    for (int length = 0; length <= header(1).length; length++) {
      lengths.add(length);
    }
    int start = header(1).length;
    for (int end : frameEnds(fixture.metadata(), data)) {
      for (int length = start; length <= start + 4; length++) {
        lengths.add(length);
      }
      lengths.add(start + 4 + (end - start - 4) / 2);
      lengths.add(end - 1);
      start = end;
    }
    for (int length : lengths) {
      var source = new TrackingInput(Arrays.copyOf(bytes, length));
      failure(FailureCode.INVALID_ARCHIVE, () -> archive.verify(fixture.reference(), source));
      assertFalse(source.closed);
    }
  }

  @Test
  void invalidFrameLengthsAreRejectedWithoutRequestingTheirPayload() {
    for (int length : new int[] {0, -1, Integer.MIN_VALUE, BackupChunkCodec.MAX_BYTES + 1,
        Integer.MAX_VALUE}) {
      for (boolean afterMetadata : new boolean[] {false, true}) {
        byte[] prefix = afterMetadata ? wire(fixture.metadata(), List.of()) : header(1);
        var source = new TrackingInput(concat(prefix, int32(length)));
        source.beforeRead = position -> assertTrue(position < source.bytes.length,
            "Reader requested payload for an invalid frame length");
        keys.resetAccesses();
        failure(FailureCode.INVALID_ARCHIVE, () -> archive.verify(fixture.reference(), source));
        assertEquals(source.bytes.length, source.position);
        assertEquals(0, keys.dataUnwraps());
        if (!afterMetadata) {
          assertEquals(0, keys.unwrapCalls.size());
          assertEquals(0, keys.verificationCalls);
        }
      }
    }
  }

  @Test
  void positiveButMalformedChunkFramesAndTruncatedMaximumLengthAreInvalid() {
    for (byte[] payload : new byte[][] {new byte[] {0}, new byte[] {1, 2, 3, 4}}) {
      byte[] malformedFrame = concat(int32(payload.length), payload);
      keys.resetAccesses();
      failure(FailureCode.INVALID_ARCHIVE, () -> archive.verify(fixture.reference(),
          new TrackingInput(concat(header(1), malformedFrame))));
      assertEquals(0, keys.unwrapCalls.size());
      failure(FailureCode.INVALID_ARCHIVE, () -> archive.verify(fixture.reference(),
          new TrackingInput(concat(wire(fixture.metadata(), List.of()), malformedFrame))));
      assertEquals(0, keys.dataUnwraps());
    }
    failure(FailureCode.INVALID_ARCHIVE, () -> archive.verify(fixture.reference(),
        new TrackingInput(concat(header(1), int32(BackupChunkCodec.MAX_BYTES)))));
  }

  @Test
  void missingExtraDuplicateAndReorderedFramesFailOnBothPaths() {
    var sequences = List.of(
        List.<EncryptedChunk>of(),
        data.subList(1, data.size()),
        List.of(data.get(0), data.get(2), data.get(3)),
        data.subList(0, data.size() - 1),
        List.of(data.get(0), data.get(1), data.get(2), data.get(3), data.get(3)),
        List.of(data.get(0), data.get(0), data.get(2), data.get(3)),
        List.of(data.get(1), data.get(0), data.get(2), data.get(3)),
        List.of(data.get(2), data.get(3), data.get(0), data.get(1)),
        List.of(fixture.metadata(), data.get(1), data.get(2), data.get(3)));
    for (var sequence : sequences) {
      failure(FailureCode.INVALID_ARCHIVE, () -> archive.verify(fixture.reference(),
          new TrackingInput(wire(fixture.metadata(), sequence))));
      var target = new TrackingOutput();
      failure(FailureCode.INVALID_ARCHIVE,
          () -> archive.write(fixture.reference(), fixture.metadata(), sequence.iterator(), target));
      assertFalse(target.closed);
      assertEquals(0, target.flushCalls);
    }
  }

  @Test
  void exactlyEofIsRequiredAfterTheLastExpectedFrame() {
    byte[] valid = wire(fixture.metadata(), data);
    for (byte[] suffix : new byte[][] {new byte[] {0}, new byte[] {-1}, int32(0),
        int32(Integer.MAX_VALUE), frame(data.get(0)), header(1)}) {
      failure(FailureCode.INVALID_ARCHIVE, () -> archive.verify(fixture.reference(),
          new TrackingInput(concat(valid, suffix))));
    }
  }

  @Test
  void alteredEnvelopeFieldsAndChecksumsFailBeforeDataKeyUnwrap() {
    EncryptedChunk original = data.getFirst();
    var changed = new ArrayList<EncryptedChunk>();
    changed.add(tamper(original));
    byte[] nonce = original.nonce();
    nonce[0] ^= 1;
    changed.add(copy(original, original.context(), original.keyRef(), original.wrappedKey(), nonce,
        original.ciphertext()));
    byte[] wrapped = original.wrappedKey();
    wrapped[0] ^= 1;
    changed.add(copy(original, original.context(), original.keyRef(), wrapped, original.nonce(),
        original.ciphertext()));
    changed.add(chunks.encrypt(original.context(), original.keyRef(), new byte[] {42, 1}));
    changed.addAll(wrongContextsAndKeys(original));
    for (var chunk : changed) {
      var sequence = replacing(0, chunk);
      keys.resetAccesses();
      failure(FailureCode.INVALID_ARCHIVE, () -> archive.verify(fixture.reference(),
          new TrackingInput(wire(fixture.metadata(), sequence))));
      assertEquals(0, keys.dataUnwraps());
      keys.resetAccesses();
      var target = new TrackingOutput();
      failure(FailureCode.INVALID_ARCHIVE,
          () -> archive.write(fixture.reference(), fixture.metadata(), sequence.iterator(), target));
      assertEquals(0, keys.dataUnwraps());
      assertArrayEquals(wire(fixture.metadata(), List.of()), target.bytes.toByteArray());
    }
  }

  @Test
  void signedChecksumsCannotOverrideExpectedContextOrKeyBeforeUnwrap() {
    for (var chunk : wrongContextsAndKeys(data.getFirst())) {
      var sequence = replacing(0, chunk);
      var pinned = fixture(sequence);
      keys.resetAccesses();
      failure(FailureCode.INVALID_ARCHIVE, () -> archive.verify(pinned.reference(),
          new TrackingInput(wire(pinned.metadata(), sequence))));
      assertEquals(0, keys.dataUnwraps());
      keys.resetAccesses();
      var target = new TrackingOutput();
      failure(FailureCode.INVALID_ARCHIVE,
          () -> archive.write(pinned.reference(), pinned.metadata(), sequence.iterator(), target));
      assertEquals(0, keys.dataUnwraps());
      assertArrayEquals(wire(pinned.metadata(), List.of()), target.bytes.toByteArray());
    }
  }

  @Test
  void correctlySignedInventoryOfInvalidGcmStillFailsAuthenticationOnBothPaths() {
    for (int index = 0; index < data.size(); index++) {
      var sequence = replacing(index, tamper(data.get(index)));
      var pinned = fixture(sequence);
      var verified = metadataCipher.decrypt(pinned.reference(), pinned.metadata());
      assertEquals(sequence.size(), new BackupInventorySigner(keys)
          .verifyChunks(verified.inventory(), sequence).size());
      keys.resetAccesses();
      failure(FailureCode.INVALID_ARCHIVE, () -> archive.verify(pinned.reference(),
          new TrackingInput(wire(pinned.metadata(), sequence))));
      assertTrue(keys.dataUnwraps() > index);
      keys.resetAccesses();
      var target = new TrackingOutput();
      failure(FailureCode.INVALID_ARCHIVE,
          () -> archive.write(pinned.reference(), pinned.metadata(), sequence.iterator(), target));
      assertTrue(keys.dataUnwraps() > index);
      assertArrayEquals(wire(pinned.metadata(), data.subList(0, index)), target.bytes.toByteArray());
    }
  }

  @Test
  void laterDataFailureLeavesOnlyEarlierAuthenticatedFramesAndCallerMustDiscardOutput() {
    var sequence = replacing(1, tamper(data.get(1)));
    var target = new TrackingOutput();
    failure(FailureCode.INVALID_ARCHIVE,
        () -> archive.write(fixture.reference(), fixture.metadata(), sequence.iterator(), target));
    assertArrayEquals(wire(fixture.metadata(), data.subList(0, 1)), target.bytes.toByteArray());
    failure(FailureCode.INVALID_ARCHIVE,
        () -> archive.verify(fixture.reference(), new TrackingInput(target.bytes.toByteArray())));
    assertFalse(target.closed);
    assertEquals(0, target.flushCalls);
  }

  @Test
  void nullDataElementsIncludingAnExtraNullAreInvalidRatherThanProgrammerNullInputs() {
    for (var sequence : List.of(
        Arrays.<EncryptedChunk>asList((EncryptedChunk) null),
        Arrays.asList(data.get(0), null, data.get(2), data.get(3)),
        Arrays.asList(data.get(0), data.get(1), data.get(2), data.get(3), null))) {
      var target = new TrackingOutput();
      failure(FailureCode.INVALID_ARCHIVE,
          () -> archive.write(fixture.reference(), fixture.metadata(), sequence.iterator(), target));
      assertFalse(target.closed);
      assertEquals(0, target.flushCalls);
    }
  }

  @Test
  void independentReferenceMismatchesNeverTouchDataOrWriteEvenTheHeader() {
    for (var expected : List.of(
        new Reference(new UUID(0, 99), METADATA, "metadata-v1", "manifest-v1",
            fixture.reference().manifestDigest()),
        new Reference(SET, new UUID(0, 99), "metadata-v1", "manifest-v1",
            fixture.reference().manifestDigest()),
        new Reference(SET, METADATA, "metadata-v2", "manifest-v1",
            fixture.reference().manifestDigest()),
        new Reference(SET, METADATA, "metadata-v1", "manifest-v2",
            fixture.reference().manifestDigest()),
        new Reference(SET, METADATA, "metadata-v1", "manifest-v1", "0".repeat(64)))) {
      keys.resetAccesses();
      var target = new TrackingOutput();
      failure(FailureCode.INVALID_ARCHIVE,
          () -> archive.write(expected, fixture.metadata(), untouchedData(), target));
      assertEquals(0, target.bytes.size());
      assertEquals(0, keys.dataUnwraps());
      var source = new TrackingInput(wire(fixture.metadata(), data));
      failure(FailureCode.INVALID_ARCHIVE, () -> archive.verify(expected, source));
      assertTrue(source.position <= frameEnds(fixture.metadata(), data)[0]);
      assertEquals(0, keys.dataUnwraps());
    }
  }

  @Test
  void metadataMustAuthenticateBeforeHeaderOrDataAndValidGcmDoesNotTrustInvalidSignatures() {
    var badMetadata = new ArrayList<EncryptedChunk>();
    badMetadata.add(tamper(fixture.metadata()));
    badMetadata.add(chunks.encrypt(new Context(SET, METADATA, 0, 1), "metadata-v1", new byte[] {1}));
    var signer = new BackupManifestSigner(keys);
    var signed = signer.sign("manifest-v1", fixture.manifest());
    var badSignature = new SignedManifest(1, signed.signingKeyRef(), signed.manifest(), new byte[64]);
    badMetadata.add(rawMetadata(badSignature));
    var inventory = fixture.manifest().inventory();
    var badInventory = new SignedInventory(1, inventory.signingKeyRef(), inventory.inventory(), new byte[64]);
    var nested = new Manifest(fixture.manifest().snapshot(), fixture.manifest().coverage(),
        fixture.manifest().objects(), badInventory);
    badMetadata.add(rawMetadata(new SignedManifest(1, "manifest-v1", nested, signed.signature())));
    for (var metadata : badMetadata) {
      keys.resetAccesses();
      var target = new TrackingOutput();
      failure(FailureCode.INVALID_ARCHIVE,
          () -> archive.write(fixture.reference(), metadata, untouchedData(), target));
      assertEquals(0, target.bytes.size());
      failure(FailureCode.INVALID_ARCHIVE, () -> archive.verify(fixture.reference(),
          new TrackingInput(wire(metadata, data))));
      assertEquals(0, keys.dataUnwraps());
      assertFalse(target.closed);
      assertEquals(0, target.flushCalls);
    }
  }

  @Test
  void retiredMetadataAndEachDataKeyProduceOnlySanitizedKeyUnavailableFailures() {
    byte[] bytes = wire(fixture.metadata(), data);
    keys.dataVersions.put("metadata-v2", TestKeys.newKey());
    keys.dataVersions.put("data-v3", TestKeys.newKey());
    assertManifest(fixture, archive.verify(fixture.reference(), new TrackingInput(bytes)));
    for (String keyRef : List.of("metadata-v1", "data-v1", "data-v2")) {
      SecretKey retired = keys.dataVersions.remove(keyRef);
      try {
        var source = new TrackingInput(bytes);
        failure(FailureCode.KEY_UNAVAILABLE, () -> archive.verify(fixture.reference(), source));
        var target = new TrackingOutput();
        failure(FailureCode.KEY_UNAVAILABLE,
            () -> archive.write(fixture.reference(), fixture.metadata(), data.iterator(), target));
        byte[] expectedPrefix = keyRef.equals("metadata-v1") ? new byte[0]
            : wire(fixture.metadata(), keyRef.equals("data-v1") ? List.of() : data.subList(0, 2));
        assertArrayEquals(expectedPrefix, target.bytes.toByteArray());
        assertFalse(source.closed);
        assertFalse(target.closed);
        assertEquals(0, target.flushCalls);
      } finally {
        keys.dataVersions.put(keyRef, retired);
      }
    }
    assertManifest(fixture, archive.verify(fixture.reference(), new TrackingInput(bytes)));
  }

  @Test
  void retiredOuterOrNestedSigningKeyFailsBeforeDataAndBeforeWriterHeader() {
    for (String keyRef : List.of("manifest-v1", "inventory-v1")) {
      KeyPair retired = keys.signingVersions.remove(keyRef);
      try {
        keys.resetAccesses();
        failure(FailureCode.KEY_UNAVAILABLE, () -> archive.verify(fixture.reference(),
            new TrackingInput(wire(fixture.metadata(), data))));
        var target = new TrackingOutput();
        failure(FailureCode.KEY_UNAVAILABLE,
            () -> archive.write(fixture.reference(), fixture.metadata(), untouchedData(), target));
        assertEquals(0, keys.dataUnwraps());
        assertEquals(0, target.bytes.size());
      } finally {
        keys.signingVersions.put(keyRef, retired);
      }
    }
  }

  @Test
  void checkedReadFailuresIncludingFinalEofProbeAreSanitizedWithoutClosingSource() {
    byte[] bytes = wire(fixture.metadata(), data);
    for (int position : new int[] {0, MAGIC.length + 1, header(1).length + 5,
        frameEnds(fixture.metadata(), data)[0] + 5, bytes.length}) {
      var source = new TrackingInput(bytes);
      source.failAt = position;
      source.failure = secretIo();
      failure(FailureCode.IO_UNAVAILABLE, () -> archive.verify(fixture.reference(), source));
      assertFalse(source.closed);
    }
    for (int position : new int[] {0, header(1).length + 2, bytes.length - 1, bytes.length}) {
      var source = new TrackingInput(bytes);
      source.failAt = position;
      source.failure = new EOFException("provider-secret");
      failure(FailureCode.INVALID_ARCHIVE, () -> archive.verify(fixture.reference(), source));
      assertFalse(source.closed);
    }
  }

  @Test
  void checkedWriteFailuresAreSanitizedAndLeaveCallerOwnedPartialOutputUnflushed() {
    byte[] expected = wire(fixture.metadata(), data);
    for (int position : new int[] {0, MAGIC.length + 1, header(1).length + 5,
        frameEnds(fixture.metadata(), data)[0] + 5, expected.length - 1}) {
      var target = new TrackingOutput();
      target.failAt = position;
      target.failure = secretIo();
      failure(FailureCode.IO_UNAVAILABLE,
          () -> archive.write(fixture.reference(), fixture.metadata(), data.iterator(), target));
      assertArrayEquals(Arrays.copyOf(expected, position), target.bytes.toByteArray());
      assertFalse(target.closed);
      assertEquals(0, target.flushCalls);
    }
  }

  @Test
  void nullTopLevelArgumentsRemainProgrammerErrorsWithoutKeyAccess() {
    var target = new TrackingOutput();
    var source = new TrackingInput(new byte[0]);
    keys.resetAccesses();
    assertThrows(NullPointerException.class, () -> new BackupArchive(null, keys));
    assertThrows(NullPointerException.class, () -> new BackupArchive(keys, null));
    assertThrows(NullPointerException.class,
        () -> archive.write(null, fixture.metadata(), data.iterator(), target));
    assertThrows(NullPointerException.class,
        () -> archive.write(fixture.reference(), null, data.iterator(), target));
    assertThrows(NullPointerException.class,
        () -> archive.write(fixture.reference(), fixture.metadata(), null, target));
    assertThrows(NullPointerException.class,
        () -> archive.write(fixture.reference(), fixture.metadata(), data.iterator(), null));
    assertThrows(NullPointerException.class, () -> archive.verify(null, source));
    assertThrows(NullPointerException.class, () -> archive.verify(fixture.reference(), null));
    assertEquals(0, keys.unwrapCalls.size());
    assertEquals(0, keys.verificationCalls);
    assertEquals(0, target.bytes.size());
  }

  private Fixture fixture(List<EncryptedChunk> sequence) {
    var inventory = new BackupInventorySigner(keys).sign("inventory-v1", new Inventory(SET, List.of(
        new ObjectInventory(CONFIGURATION, "data-v2", sequence.subList(2, 4).stream()
            .map(BackupInventorySigner::chunkDigest).toList()),
        new ObjectInventory(DATABASE, "data-v1", sequence.subList(0, 2).stream()
            .map(BackupInventorySigner::chunkDigest).toList()))));
    var at = Instant.parse("2026-10-20T10:00:00Z");
    var manifest = new Manifest(new Snapshot(at, at.plusSeconds(60), at.plusSeconds(86400),
        "UTC", 17, 17, "0.1.0", "6", "1".repeat(64), "2".repeat(64), "3".repeat(64), List.of()),
        List.of(new TenantCoverage(new UUID(0, 5), List.of())),
        List.of(new ObjectDescriptor(CONFIGURATION, ObjectRole.RELEASE_CONFIGURATION),
            new ObjectDescriptor(DATABASE, ObjectRole.DATABASE)), inventory);
    var signer = new BackupManifestSigner(keys);
    var signed = signer.sign("manifest-v1", manifest);
    var reference = new Reference(SET, METADATA, "metadata-v1", "manifest-v1", signer.digest(signed));
    return new Fixture(manifest, reference, metadataCipher.encrypt(reference, signed));
  }

  private EncryptedChunk rawMetadata(SignedManifest signed) {
    return chunks.encrypt(new Context(SET, METADATA, 0, 1), "metadata-v1",
        new BackupManifestCodec().encode(signed));
  }

  private List<EncryptedChunk> replacing(int index, EncryptedChunk replacement) {
    var sequence = new ArrayList<>(data);
    sequence.set(index, replacement);
    return sequence;
  }

  private static List<EncryptedChunk> wrongContextsAndKeys(EncryptedChunk original) {
    var changed = new ArrayList<EncryptedChunk>();
    for (var context : List.of(new Context(new UUID(0, 99), DATABASE, 0, 2),
        new Context(SET, CONFIGURATION, 0, 2), new Context(SET, DATABASE, 1, 2),
        new Context(SET, DATABASE, 0, 3))) {
      changed.add(copy(original, context, original.keyRef(), original.wrappedKey(), original.nonce(),
          original.ciphertext()));
    }
    changed.add(copy(original, original.context(), "data-v2", original.wrappedKey(), original.nonce(),
        original.ciphertext()));
    return changed;
  }

  private static EncryptedChunk tamper(EncryptedChunk original) {
    byte[] ciphertext = original.ciphertext();
    ciphertext[0] ^= 1;
    return copy(original, original.context(), original.keyRef(), original.wrappedKey(), original.nonce(),
        ciphertext);
  }

  private static EncryptedChunk copy(EncryptedChunk original, Context context, String keyRef,
      byte[] wrapped, byte[] nonce, byte[] ciphertext) {
    return new EncryptedChunk(original.version(), context, keyRef, wrapped, nonce, ciphertext);
  }

  private static Iterator<EncryptedChunk> untouchedData() {
    return new Iterator<>() {
      @Override
      public boolean hasNext() {
        throw new AssertionError("Data iterator accessed before metadata verification");
      }

      @Override
      public EncryptedChunk next() {
        throw new AssertionError("Data iterator accessed before metadata verification");
      }
    };
  }

  private static void assertManifest(Fixture expected, VerifiedManifest verified) {
    assertEquals(expected.manifest().snapshot(), verified.manifest().snapshot());
    assertEquals(expected.manifest().coverage(), verified.manifest().coverage());
    assertEquals(expected.manifest().objects(), verified.manifest().objects());
    assertEquals(expected.manifest().inventory().inventory(), verified.inventory().inventory());
    assertArrayEquals(expected.manifest().inventory().signature(), verified.manifest().inventory().signature());
  }

  private static void failure(FailureCode code, Runnable action) {
    var exception = assertThrows(ArchiveException.class, action::run);
    assertEquals(code, exception.code());
    assertEquals("Backup archive processing failed: " + code, exception.getMessage());
    assertNull(exception.getCause());
    assertEquals(0, exception.getSuppressed().length);
  }

  private static byte[] header(int version) {
    return concat(MAGIC, int32(version));
  }

  private static byte[] int32(int value) {
    return ByteBuffer.allocate(Integer.BYTES).putInt(value).array();
  }

  private static byte[] frame(EncryptedChunk chunk) {
    byte[] encoded = new BackupChunkCodec().encode(chunk);
    return concat(int32(encoded.length), encoded);
  }

  private static byte[] wire(EncryptedChunk metadata, List<EncryptedChunk> sequence) {
    var output = new ByteArrayOutputStream();
    output.writeBytes(header(1));
    output.writeBytes(frame(metadata));
    for (var chunk : sequence) {
      output.writeBytes(frame(chunk));
    }
    return output.toByteArray();
  }

  private static int[] frameEnds(EncryptedChunk metadata, List<EncryptedChunk> sequence) {
    int[] ends = new int[sequence.size() + 1];
    ends[0] = header(1).length + frame(metadata).length;
    for (int i = 0; i < sequence.size(); i++) {
      ends[i + 1] = ends[i] + frame(sequence.get(i)).length;
    }
    return ends;
  }

  private static byte[] concat(byte[]... parts) {
    var output = new ByteArrayOutputStream();
    for (byte[] part : parts) {
      output.writeBytes(part);
    }
    return output.toByteArray();
  }

  private static IOException secretIo() {
    var failure = new IOException("provider-secret", new IllegalStateException("secret-cause"));
    failure.addSuppressed(new IOException("secret-suppressed"));
    return failure;
  }

  private record Fixture(Manifest manifest, Reference reference, EncryptedChunk metadata) {
  }

  private static final class TrackingInput extends InputStream {

    private final byte[] bytes;
    private int position;
    private int maximumRead = Integer.MAX_VALUE;
    private int largestRequestedRead;
    private int eofReads;
    private int failAt = -1;
    private IOException failure;
    private int[] boundaries = new int[0];
    private IntConsumer beforeRead = ignored -> {};
    private boolean closed;

    private TrackingInput(byte[] bytes) {
      this.bytes = bytes;
    }

    @Override
    public int read() throws IOException {
      beforeRead.accept(position);
      checkFailure();
      if (position == bytes.length) {
        eofReads++;
        return -1;
      }
      return Byte.toUnsignedInt(bytes[position++]);
    }

    @Override
    public int read(byte[] target, int offset, int length) throws IOException {
      if (length == 0) {
        return 0;
      }
      largestRequestedRead = Math.max(largestRequestedRead, length);
      beforeRead.accept(position);
      checkFailure();
      if (position == bytes.length) {
        eofReads++;
        return -1;
      }
      int count = Math.min(Math.min(length, maximumRead), bytes.length - position);
      if (failAt > position) {
        count = Math.min(count, failAt - position);
      }
      for (int boundary : boundaries) {
        if (boundary > position) {
          count = Math.min(count, boundary - position);
          break;
        }
      }
      System.arraycopy(bytes, position, target, offset, count);
      position += count;
      return count;
    }

    private void checkFailure() throws IOException {
      if (position == failAt) {
        throw failure;
      }
    }

    @Override
    public void close() {
      closed = true;
    }
  }

  private static final class TrackingOutput extends OutputStream {

    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    private int failAt = Integer.MAX_VALUE;
    private IOException failure;
    private boolean closed;
    private int flushCalls;

    @Override
    public void write(int value) throws IOException {
      if (bytes.size() == failAt) {
        throw failure;
      }
      bytes.write(value);
    }

    @Override
    public void write(byte[] source, int offset, int length) throws IOException {
      for (int i = 0; i < length; i++) {
        write(source[offset + i]);
      }
    }

    @Override
    public void flush() {
      flushCalls++;
    }

    @Override
    public void close() {
      closed = true;
    }
  }

  /** Ephemeral test-only keys with real JCE wrapping and Ed25519 signatures. */
  private static final class TestKeys implements BackupKeyPort, BackupSigningKeyPort {

    private final Map<String, SecretKey> dataVersions = new HashMap<>(Map.of(
        "metadata-v1", newKey(), "data-v1", newKey(), "data-v2", newKey()));
    private final Map<String, KeyPair> signingVersions = new HashMap<>(Map.of(
        "manifest-v1", newPair(), "inventory-v1", newPair()));
    private final Map<String, Integer> unwrapCalls = new HashMap<>();
    private int verificationCalls;
    private int generateCalls;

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
      unwrapCalls.merge(keyRef, 1, Integer::sum);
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

    private int unwraps(String keyRef) {
      return unwrapCalls.getOrDefault(keyRef, 0);
    }

    private int dataUnwraps() {
      return unwraps("data-v1") + unwraps("data-v2");
    }

    private void resetAccesses() {
      unwrapCalls.clear();
      verificationCalls = 0;
      generateCalls = 0;
    }

    private static <T> T required(Map<String, T> versions, String keyRef) {
      T key = versions.get(keyRef);
      if (key == null) {
        throw new IllegalStateException("provider-secret", secretIo());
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