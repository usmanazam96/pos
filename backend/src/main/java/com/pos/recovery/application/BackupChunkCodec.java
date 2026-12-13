package com.pos.recovery.application;

import com.pos.recovery.application.BackupChunkCipher.Context;
import com.pos.recovery.application.BackupChunkCipher.EncryptedChunk;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;

/** One bounded encrypted envelope per artifact; decoding does not authenticate its contents. */
public final class BackupChunkCodec {

  private static final byte[] MAGIC = "POS-RECOVERY-CHUNK-WIRE".getBytes(StandardCharsets.US_ASCII);
  private static final int VERSION = 1;
  private static final int MAX_KEY_REF_BYTES = 128;
  private static final int MAX_WRAPPED_KEY_BYTES = 8192;
  private static final int NONCE_BYTES = 12;
  private static final int TAG_BYTES = 16;
  private static final int FIXED_BYTES = MAGIC.length + 8 + 32 + 8 + 12 + NONCE_BYTES;
  public static final int MAX_BYTES = FIXED_BYTES + MAX_KEY_REF_BYTES + MAX_WRAPPED_KEY_BYTES
      + BackupChunkCipher.MAX_PLAINTEXT_BYTES + TAG_BYTES;

  public byte[] encode(EncryptedChunk chunk) {
    Objects.requireNonNull(chunk, "chunk");
    if (chunk.version() != VERSION) {
      throw new ChunkFormatException();
    }
    byte[] keyRef = chunk.keyRef().getBytes(StandardCharsets.US_ASCII);
    byte[] wrappedKey = chunk.wrappedKey();
    byte[] nonce = chunk.nonce();
    byte[] ciphertext = chunk.ciphertext();
    var output = ByteBuffer.allocate(FIXED_BYTES + keyRef.length + wrappedKey.length + ciphertext.length);
    output.put(MAGIC).putInt(VERSION).putInt(chunk.version());
    uuid(output, chunk.context().recoverySetId());
    uuid(output, chunk.context().objectId());
    output.putInt(chunk.context().chunkIndex()).putInt(chunk.context().chunkCount());
    bytes(output, keyRef);
    bytes(output, wrappedKey);
    output.put(nonce);
    bytes(output, ciphertext);
    return output.array();
  }

  /** Verify independent inventory/pins and authenticate decryption before using parsed contents. */
  public EncryptedChunk decode(byte[] bytes) {
    Objects.requireNonNull(bytes, "bytes");
    if (bytes.length > MAX_BYTES) {
      throw new ChunkFormatException();
    }
    var input = ByteBuffer.wrap(bytes.clone());
    try {
      byte[] magic = new byte[MAGIC.length];
      input.get(magic);
      if (!Arrays.equals(MAGIC, magic) || input.getInt() != VERSION || input.getInt() != VERSION) {
        throw new ChunkFormatException();
      }
      var context = new Context(uuid(input), uuid(input), input.getInt(), input.getInt());
      byte[] reference = bytes(input, 1, MAX_KEY_REF_BYTES);
      for (byte value : reference) {
        if (value < 0) {
          throw new ChunkFormatException();
        }
      }
      String keyRef = new String(reference, StandardCharsets.US_ASCII);
      byte[] wrappedKey = bytes(input, 1, MAX_WRAPPED_KEY_BYTES);
      byte[] nonce = new byte[NONCE_BYTES];
      input.get(nonce);
      byte[] ciphertext = bytes(input, TAG_BYTES, BackupChunkCipher.MAX_PLAINTEXT_BYTES + TAG_BYTES);
      if (input.hasRemaining()) {
        throw new ChunkFormatException();
      }
      return new EncryptedChunk(VERSION, context, keyRef, wrappedKey, nonce, ciphertext);
    } catch (BufferUnderflowException | IllegalArgumentException exception) {
      throw new ChunkFormatException();
    }
  }

  private static byte[] bytes(ByteBuffer input, int minimum, int maximum) {
    int length = input.getInt();
    if (length < minimum || length > maximum || length > input.remaining()) {
      throw new ChunkFormatException();
    }
    byte[] value = new byte[length];
    input.get(value);
    return value;
  }

  private static void bytes(ByteBuffer output, byte[] value) {
    output.putInt(value.length).put(value);
  }

  private static UUID uuid(ByteBuffer input) {
    return new UUID(input.getLong(), input.getLong());
  }

  private static void uuid(ByteBuffer output, UUID value) {
    output.putLong(value.getMostSignificantBits()).putLong(value.getLeastSignificantBits());
  }

  public static final class ChunkFormatException extends RuntimeException {

    private ChunkFormatException() {
      super("Invalid backup chunk wire format");
    }
  }
}