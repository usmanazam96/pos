package com.pos.recovery.application;

import com.pos.recovery.application.BackupChunkCipher.Context;
import com.pos.recovery.application.BackupChunkCipher.EncryptedChunk;
import com.pos.recovery.application.BackupChunkCipher.RecoveryCryptoException;
import com.pos.recovery.application.BackupInventorySigner.ObjectInventory;
import com.pos.recovery.application.BackupManifestCipher.MetadataException;
import com.pos.recovery.application.BackupManifestCipher.Reference;
import com.pos.recovery.application.BackupManifestSigner.VerifiedManifest;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Objects;
import java.util.UUID;

/** Streaming encrypted archives, not publication evidence, an import tool or restore authorization. */
public final class BackupArchive {

  private static final byte[] MAGIC = "POS-RECOVERY-ARCHIVE".getBytes(StandardCharsets.US_ASCII);
  private static final int VERSION = 1;
  private final BackupManifestCipher manifests;
  private final BackupChunkCipher chunks;
  private final BackupChunkCodec codec = new BackupChunkCodec();

  public BackupArchive(BackupKeyPort dataKeys, BackupSigningKeyPort signingKeys) {
    manifests = new BackupManifestCipher(dataKeys, signingKeys);
    chunks = new BackupChunkCipher(dataKeys);
  }

  /**
   * Data must follow canonical inventory object order, then ascending chunk index. The caller owns
   * staging/publication: discard ALL partial output on failure. Does not close or flush target.
   */
  public void write(Reference expected, EncryptedChunk metadata, Iterator<EncryptedChunk> data,
      OutputStream target) {
    Objects.requireNonNull(expected, "expected");
    Objects.requireNonNull(metadata, "metadata");
    Objects.requireNonNull(data, "data");
    Objects.requireNonNull(target, "target");
    var verified = manifest(expected, metadata);
    var inventory = verified.inventory().inventory();
    var output = new DataOutputStream(target);
    try {
      output.write(MAGIC);
      output.writeInt(VERSION);
      writeFrame(output, metadata);
      for (var object : inventory.objects()) {
        for (int index = 0; index < object.chunkDigests().size(); index++) {
          if (!data.hasNext()) {
            throw new ArchiveException(FailureCode.INVALID_ARCHIVE);
          }
          var chunk = data.next();
          authenticate(inventory.recoverySetId(), object, index, chunk);
          writeFrame(output, chunk);
        }
      }
      if (data.hasNext()) {
        throw new ArchiveException(FailureCode.INVALID_ARCHIVE);
      }
    } catch (IOException exception) {
      throw new ArchiveException(FailureCode.IO_UNAVAILABLE);
    }
  }

  /**
   * Requires independently stored pins and a finite, bounded-time source. Returns metadata only
   * after exact completeness, checksums, all authenticated decryptions and EOF; exposes no plaintext.
   * Does not close source. Later imports must reverify immutable source bytes, not reuse this result
   * as permission to import a potentially changed stream.
   */
  public VerifiedManifest verify(Reference expected, InputStream source) {
    Objects.requireNonNull(expected, "expected");
    Objects.requireNonNull(source, "source");
    var input = new DataInputStream(source);
    try {
      byte[] magic = new byte[MAGIC.length];
      input.readFully(magic);
      if (!Arrays.equals(MAGIC, magic) || input.readInt() != VERSION) {
        throw new ArchiveException(FailureCode.INVALID_ARCHIVE);
      }
      var verified = manifest(expected, readFrame(input));
      var inventory = verified.inventory().inventory();
      for (var object : inventory.objects()) {
        for (int index = 0; index < object.chunkDigests().size(); index++) {
          authenticate(inventory.recoverySetId(), object, index, readFrame(input));
        }
      }
      if (input.read() != -1) {
        throw new ArchiveException(FailureCode.INVALID_ARCHIVE);
      }
      return verified;
    } catch (EOFException exception) {
      throw new ArchiveException(FailureCode.INVALID_ARCHIVE);
    } catch (IOException exception) {
      throw new ArchiveException(FailureCode.IO_UNAVAILABLE);
    }
  }

  private VerifiedManifest manifest(Reference expected, EncryptedChunk metadata) {
    try {
      return manifests.decrypt(expected, metadata);
    } catch (MetadataException exception) {
      throw new ArchiveException(exception.code() == BackupManifestCipher.FailureCode.KEY_UNAVAILABLE
          ? FailureCode.KEY_UNAVAILABLE : FailureCode.INVALID_ARCHIVE);
    }
  }

  private void authenticate(UUID setId, ObjectInventory object, int index, EncryptedChunk chunk) {
    var context = new Context(setId, object.objectId(), index, object.chunkDigests().size());
    if (chunk == null || chunk.version() != VERSION || !context.equals(chunk.context())
        || !object.keyRef().equals(chunk.keyRef())
        || !object.chunkDigests().get(index).equals(BackupInventorySigner.chunkDigest(chunk))) {
      throw new ArchiveException(FailureCode.INVALID_ARCHIVE);
    }
    byte[] plaintext = null;
    try {
      plaintext = chunks.decrypt(context, object.keyRef(), chunk);
    } catch (RecoveryCryptoException exception) {
      throw new ArchiveException(exception.code() == BackupChunkCipher.FailureCode.KEY_UNAVAILABLE
          ? FailureCode.KEY_UNAVAILABLE : FailureCode.INVALID_ARCHIVE);
    } finally {
      if (plaintext != null) {
        Arrays.fill(plaintext, (byte) 0);
      }
    }
  }

  private EncryptedChunk readFrame(DataInputStream input) throws IOException {
    int length = input.readInt();
    if (length < 1 || length > BackupChunkCodec.MAX_BYTES) {
      throw new ArchiveException(FailureCode.INVALID_ARCHIVE);
    }
    byte[] frame = new byte[length];
    input.readFully(frame);
    try {
      return codec.decode(frame);
    } catch (BackupChunkCodec.ChunkFormatException exception) {
      throw new ArchiveException(FailureCode.INVALID_ARCHIVE);
    }
  }

  private void writeFrame(DataOutputStream output, EncryptedChunk chunk) throws IOException {
    byte[] frame = codec.encode(chunk);
    output.writeInt(frame.length);
    output.write(frame);
  }

  public enum FailureCode {
    INVALID_ARCHIVE, KEY_UNAVAILABLE, IO_UNAVAILABLE
  }

  public static final class ArchiveException extends RuntimeException {

    private final FailureCode code;

    private ArchiveException(FailureCode code) {
      super("Backup archive processing failed: " + code);
      this.code = code;
    }

    public FailureCode code() {
      return code;
    }
  }
}