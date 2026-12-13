package com.pos.recovery.application;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/** Fingerprints ciphertext bytes only; a checksum is neither signature nor publication evidence. */
public final class BackupArtifact {

  public static final long MAX_BYTES = 23L + (Integer.BYTES + (long) BackupChunkCodec.MAX_BYTES)
      * (BackupInventorySigner.MAX_CHUNKS + 1L);

  private BackupArtifact() {
  }

  /** Caller owns the finite, deadline-bounded source. Reads at most limit + 1 bytes; never closes it. */
  public static Pin inspect(InputStream source, long limit) {
    var measured = measure(source, limit);
    try {
      byte[] buffer = new byte[8192];
      while (measured.read(buffer) != -1) {
        // Digest and count are collected without retaining the artifact.
      }
      return measured.pin();
    } catch (IOException exception) {
      throw new ArtifactException(FailureCode.IO_UNAVAILABLE);
    }
  }

  static MeasuredInput measure(InputStream source, long limit) {
    Objects.requireNonNull(source, "source");
    if (limit < 1 || limit > MAX_BYTES) {
      throw new IllegalArgumentException("Invalid recovery artifact limit");
    }
    return new MeasuredInput(source, limit);
  }

  public record Pin(long bytes, String sha256) {

    public Pin {
      if (bytes < 1 || bytes > MAX_BYTES || sha256 == null || !sha256.matches("[0-9a-f]{64}")) {
        throw new IllegalArgumentException("Invalid recovery artifact pin");
      }
    }

    @Override
    public String toString() {
      return "Pin[redacted]";
    }
  }

  static final class MeasuredInput extends InputStream {

    private final InputStream source;
    private final long limit;
    private final MessageDigest digest;
    private long count;
    private boolean ended;

    private MeasuredInput(InputStream source, long limit) {
      this.source = source;
      this.limit = limit;
      try {
        digest = MessageDigest.getInstance("SHA-256");
      } catch (NoSuchAlgorithmException exception) {
        throw new IllegalStateException("Required digest unavailable");
      }
    }

    @Override
    public int read() throws IOException {
      int value = source.read();
      if (value < 0) {
        ended = true;
      } else {
        accept(1);
        digest.update((byte) value);
      }
      return value;
    }

    @Override
    public int read(byte[] target, int offset, int length) throws IOException {
      Objects.checkFromIndexSize(offset, length, target.length);
      if (length == 0) {
        return 0;
      }
      int size = (int) Math.min(length, limit - count + 1);
      int read = source.read(target, offset, size);
      if (read < 0) {
        ended = true;
      } else if (read == 0) {
        int value = read();
        if (value < 0) {
          return -1;
        }
        target[offset] = (byte) value;
        return 1;
      } else {
        accept(read);
        digest.update(target, offset, read);
      }
      return read;
    }

    private void accept(int length) {
      if (length > limit - count) {
        throw new ArtifactException(FailureCode.INVALID_ARTIFACT);
      }
      count += length;
    }

    Pin pin() {
      if (!ended || count == 0) {
        throw new ArtifactException(FailureCode.INVALID_ARTIFACT);
      }
      return new Pin(count, HexFormat.of().formatHex(digest.digest()));
    }
  }

  public enum FailureCode {
    INVALID_ARTIFACT, IO_UNAVAILABLE
  }

  public static final class ArtifactException extends RuntimeException {

    private final FailureCode code;

    private ArtifactException(FailureCode code) {
      super("Backup artifact processing failed: " + code);
      this.code = code;
    }

    public FailureCode code() {
      return code;
    }
  }
}