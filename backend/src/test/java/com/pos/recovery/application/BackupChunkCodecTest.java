package com.pos.recovery.application;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.pos.recovery.application.BackupChunkCipher.Context;
import com.pos.recovery.application.BackupChunkCipher.EncryptedChunk;
import com.pos.recovery.application.BackupChunkCodec.ChunkFormatException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BackupChunkCodecTest {

  // Independent literal: magic, two versions, UUIDs 1/2, position 0/1, key k,
  // wrapped key 01, nonce 00..0b, ciphertext/tag 00..0f. Not cryptographic evidence.
  private static final byte[] VECTOR = HexFormat.of().parseHex(
      "504f532d5245434f564552592d4348554e4b2d57495245"
          + "0000000100000001"
          + "00000000000000000000000000000001"
          + "00000000000000000000000000000002"
          + "0000000000000001"
          + "000000016b0000000101"
          + "000102030405060708090a0b"
          + "00000010000102030405060708090a0b0c0d0e0f");
  private static final int WIRE_VERSION = 23;
  private static final int CHUNK_VERSION = 27;
  private static final int INDEX = 63;
  private static final int COUNT = 67;
  private static final int KEY_LENGTH = 71;
  private static final int KEY = 75;
  private static final int WRAPPED_LENGTH = 76;
  private static final int CIPHERTEXT_LENGTH = 93;
  private final BackupChunkCodec codec = new BackupChunkCodec();

  @Test
  void independentVectorFreezesEveryWireField() {
    var expected = new EncryptedChunk(1, new Context(new UUID(0, 1), new UUID(0, 2), 0, 1),
        "k", new byte[] {1}, sequence(12), sequence(16));
    assertArrayEquals(VECTOR, codec.encode(expected));
    var decoded = codec.decode(VECTOR);
    assertEquals(expected.version(), decoded.version());
    assertEquals(expected.context(), decoded.context());
    assertEquals(expected.keyRef(), decoded.keyRef());
    assertArrayEquals(expected.wrappedKey(), decoded.wrappedKey());
    assertArrayEquals(expected.nonce(), decoded.nonce());
    assertArrayEquals(expected.ciphertext(), decoded.ciphertext());
  }

  @Test
  void everyTruncationAndTrailingBytesFailClosed() {
    for (int length = 0; length < VECTOR.length; length++) {
      invalid(Arrays.copyOf(VECTOR, length));
    }
    invalid(Arrays.copyOf(VECTOR, VECTOR.length + 1));
    invalid(new byte[BackupChunkCodec.MAX_BYTES + 1]);
  }

  @Test
  void unknownMagicAndBothVersionsAreRejected() {
    byte[] magic = VECTOR.clone();
    magic[0] ^= 1;
    invalid(magic);
    for (int offset : new int[] {WIRE_VERSION, CHUNK_VERSION}) {
      for (int value : new int[] {-1, 0, 2, Integer.MAX_VALUE}) {
        invalid(withInt(offset, value));
      }
    }
    var chunk = codec.decode(VECTOR);
    assertThrows(ChunkFormatException.class, () -> codec.encode(new EncryptedChunk(2,
        chunk.context(), chunk.keyRef(), chunk.wrappedKey(), chunk.nonce(), chunk.ciphertext())));
  }

  @Test
  void negativeEmptyExcessiveAndUnavailableVariableLengthsAreRejected() {
    for (int offset : new int[] {KEY_LENGTH, WRAPPED_LENGTH, CIPHERTEXT_LENGTH}) {
      for (int length : new int[] {Integer.MIN_VALUE, -1, 0, Integer.MAX_VALUE}) {
        invalid(withInt(offset, length));
      }
    }
    invalid(withInt(KEY_LENGTH, 129));
    invalid(withInt(WRAPPED_LENGTH, 8193));
    invalid(withInt(WRAPPED_LENGTH, 100));
    invalid(withInt(CIPHERTEXT_LENGTH, 15));
    invalid(withInt(CIPHERTEXT_LENGTH, 17));
    invalid(withInt(CIPHERTEXT_LENGTH, BackupChunkCipher.MAX_PLAINTEXT_BYTES + 17));
  }

  @Test
  void nonAsciiAndInvalidLogicalKeyReferencesAreRejected() {
    for (int value : new int[] {0, 32, '/', '-', '.', '_', 127, 128, 255}) {
      byte[] changed = VECTOR.clone();
      changed[KEY] = (byte) value;
      invalid(changed);
    }
  }

  @Test
  void invalidPositionsFailWithoutAllocatingByCount() {
    invalid(withInt(INDEX, -1));
    invalid(withInt(INDEX, 1));
    invalid(withInt(COUNT, 0));
    invalid(withInt(COUNT, -1));
    var largePosition = codec.decode(withInt(COUNT, Integer.MAX_VALUE));
    assertEquals(Integer.MAX_VALUE, largePosition.context().chunkCount());
    assertArrayEquals(withInt(COUNT, Integer.MAX_VALUE), codec.encode(largePosition));
  }

  @Test
  void simultaneousMaximumFieldBoundsFitExactly() {
    var maximum = new EncryptedChunk(1,
        new Context(new UUID(-1, -2), new UUID(-3, -4), 9999, 10000),
        "k".repeat(128), new byte[8192], new byte[12],
        new byte[BackupChunkCipher.MAX_PLAINTEXT_BYTES + 16]);
    byte[] wire = codec.encode(maximum);
    assertEquals(BackupChunkCodec.MAX_BYTES, wire.length);
    var decoded = codec.decode(wire);
    assertEquals(maximum.context(), decoded.context());
    assertEquals(maximum.keyRef(), decoded.keyRef());
    assertArrayEquals(maximum.wrappedKey(), decoded.wrappedKey());
    assertArrayEquals(maximum.ciphertext(), decoded.ciphertext());
    assertArrayEquals(wire, codec.encode(decoded));
  }

  @Test
  void parsedEnvelopeDoesNotAuthenticateTamperedContents() {
    byte[] changed = VECTOR.clone();
    changed[changed.length - 1] ^= 1;
    // Structural parsing deliberately preserves corrupt tags for later cryptographic rejection.
    assertArrayEquals(changed, codec.encode(codec.decode(changed)));
  }

  @Test
  void callerAndReturnedArraysCannotMutateParsedEnvelope() {
    byte[] input = VECTOR.clone();
    var chunk = codec.decode(input);
    Arrays.fill(input, (byte) 0);
    byte[] encoded = codec.encode(chunk);
    Arrays.fill(encoded, (byte) 0);
    Arrays.fill(chunk.ciphertext(), (byte) 0);
    Arrays.fill(chunk.wrappedKey(), (byte) 0);
    Arrays.fill(chunk.nonce(), (byte) 0);
    assertArrayEquals(VECTOR, codec.encode(chunk));
  }

  @Test
  void seededMutationsEitherFailSafelyOrRoundTripWithoutNormalization() {
    var random = new Random(137);
    for (int iteration = 0; iteration < 1000; iteration++) {
      byte[] changed = VECTOR.clone();
      changed[random.nextInt(changed.length)] ^= (byte) (1 + random.nextInt(255));
      try {
        assertArrayEquals(changed, codec.encode(codec.decode(changed)));
      } catch (ChunkFormatException exception) {
        assertEquals("Invalid backup chunk wire format", exception.getMessage());
        assertNull(exception.getCause());
      }
    }
  }

  private void invalid(byte[] bytes) {
    var failure = assertThrows(ChunkFormatException.class, () -> codec.decode(bytes));
    assertEquals("Invalid backup chunk wire format", failure.getMessage());
    assertNull(failure.getCause());
  }

  private static byte[] withInt(int offset, int value) {
    byte[] changed = VECTOR.clone();
    ByteBuffer.wrap(changed).putInt(offset, value);
    return changed;
  }

  private static byte[] sequence(int length) {
    byte[] bytes = new byte[length];
    for (int index = 0; index < length; index++) {
      bytes[index] = (byte) index;
    }
    return bytes;
  }
}