package com.pos.recovery.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import org.junit.jupiter.api.Test;

class BackupArtifactTest {

  @Test
  void independentSha256VectorAndExactLimitDoNotCloseTheSource() {
    var source = new ByteArrayInputStream(new byte[] {97, 98, 99}) {
      private boolean closed;

      @Override
      public void close() {
        closed = true;
      }
    };
    var pin = BackupArtifact.inspect(source, 3);
    assertEquals(3, pin.bytes());
    assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", pin.sha256());
    assertFalse(source.closed);
    assertEquals("Pin[redacted]", pin.toString());
  }

  @Test
  void emptyAndOversizeSourcesFailClosedWithAtMostOneExtraByteRead() {
    failure(BackupArtifact.FailureCode.INVALID_ARTIFACT,
        () -> BackupArtifact.inspect(new ByteArrayInputStream(new byte[0]), 1));
    var source = new ByteArrayInputStream(new byte[100]);
    failure(BackupArtifact.FailureCode.INVALID_ARTIFACT, () -> BackupArtifact.inspect(source, 3));
    assertEquals(96, source.available());
  }

  @Test
  void shortAndZeroBulkReadsStillProduceTheSameDigest() {
    var source = new ByteArrayInputStream(new byte[] {97, 98, 99}) {
      @Override
      public synchronized int read(byte[] target, int offset, int length) {
        return 0;
      }
    };
    assertEquals(BackupArtifact.inspect(new ByteArrayInputStream(new byte[] {97, 98, 99}), 3),
        BackupArtifact.inspect(source, 3));
  }

  @Test
  void ioDetailsAreNotExposed() {
    failure(BackupArtifact.FailureCode.IO_UNAVAILABLE, () -> BackupArtifact.inspect(new InputStream() {
      @Override
      public int read() throws IOException {
        throw new IOException("secret-provider-location");
      }
    }, 5));
  }

  @Test
  void rejectsInvalidPinsAndLimitsBeforeReading() {
    for (long limit : new long[] {0, -1, BackupArtifact.MAX_BYTES + 1, Long.MAX_VALUE}) {
      assertThrows(IllegalArgumentException.class,
          () -> BackupArtifact.inspect(new ByteArrayInputStream(new byte[0]), limit));
      assertThrows(IllegalArgumentException.class, () -> new BackupArtifact.Pin(limit, "a".repeat(64)));
    }
    for (String hash : new String[] {null, "a", "A".repeat(64), "g".repeat(64)}) {
      assertThrows(IllegalArgumentException.class, () -> new BackupArtifact.Pin(1, hash));
    }
    assertEquals(BackupArtifact.MAX_BYTES, new BackupArtifact.Pin(BackupArtifact.MAX_BYTES,
        "a".repeat(64)).bytes());
  }

  private static void failure(BackupArtifact.FailureCode code, Runnable action) {
    var exception = assertThrows(BackupArtifact.ArtifactException.class, action::run);
    assertEquals(code, exception.code());
    assertEquals("Backup artifact processing failed: " + code, exception.getMessage());
    assertNull(exception.getCause());
    assertEquals(0, exception.getSuppressed().length);
  }
}