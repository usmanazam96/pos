package com.pos.recovery.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pos.recovery.application.BackupObjectVerifier.FailureCode;
import com.pos.recovery.application.BackupObjectVerifier.StoredArchive;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BackupObjectVerifierTest {

  private final BackupRecoveryFixture fixture = new BackupRecoveryFixture();
  private final BackupObjectStore.Version version = new BackupObjectStore.Version("remote-v1",
      new UUID(0, 20), "immutable-v1");
  private final StoredArchive expected = new StoredArchive(version, fixture.reference, fixture.pin);

  @Test
  void verifiesExactRemoteVersionAndClosesItsStreamOnlyAfterEof() {
    var source = new ByteArrayInputStream(fixture.bytes) {
      private boolean closed;

      @Override
      public synchronized int read(byte[] target, int offset, int length) {
        return super.read(target, offset, Math.min(length, 3));
      }

      @Override
      public void close() {
        assertEquals(0, available());
        closed = true;
      }
    };
    var result = new BackupObjectVerifier(request -> {
      assertEquals(version, request);
      return source;
    }, fixture.archive).verify(expected);
    assertEquals(expected, result.source());
    assertEquals(fixture.verified.manifest().snapshot(), result.manifest().manifest().snapshot());
    assertTrue(source.closed);
    assertEquals("VerifiedObject[redacted]", result.toString());
  }

  @Test
  void aValidArchiveWithTheWrongWholeObjectDigestOrLengthFails() {
    var verifier = verifier(fixture.bytes);
    failure(FailureCode.INVALID_ARCHIVE, () -> verifier.verify(new StoredArchive(version,
        fixture.reference, new BackupArtifact.Pin(fixture.bytes.length, "0".repeat(64)))));
    for (long size : new long[] {fixture.bytes.length - 1, fixture.bytes.length + 1}) {
      failure(FailureCode.INVALID_ARCHIVE, () -> verifier.verify(new StoredArchive(version,
          fixture.reference, new BackupArtifact.Pin(size, fixture.pin.sha256()))));
    }
  }

  @Test
  void matchingChecksumDoesNotMakeCorruptionACryptographicallyValidBackup() {
    byte[] changed = fixture.bytes.clone();
    changed[changed.length - 1] ^= 1;
    var pin = BackupArtifact.inspect(new ByteArrayInputStream(changed), BackupArtifact.MAX_BYTES);
    failure(FailureCode.INVALID_ARCHIVE, () -> verifier(changed).verify(new StoredArchive(version,
        fixture.reference, pin)));
  }

  @Test
  void missingRetainedKeysFailClosed() {
    fixture.keys.unavailable = true;
    failure(FailureCode.KEY_UNAVAILABLE, () -> verifier(fixture.bytes).verify(expected));
  }

  @Test
  void storageOpenReadAndCloseFailuresAreSafeAndNeverReturnEvidence() {
    failure(FailureCode.STORAGE_UNAVAILABLE,
        () -> new BackupObjectVerifier(request -> { throw new IOException("secret"); },
            fixture.archive).verify(expected));
    failure(FailureCode.STORAGE_UNAVAILABLE,
        () -> new BackupObjectVerifier(request -> { throw new IllegalStateException("secret"); },
            fixture.archive).verify(expected));
    failure(FailureCode.STORAGE_UNAVAILABLE, () -> new BackupObjectVerifier(request -> new InputStream() {
      @Override
      public int read() throws IOException {
        throw new IOException("secret");
      }
    }, fixture.archive).verify(expected));
    failure(FailureCode.STORAGE_UNAVAILABLE, () -> new BackupObjectVerifier(request ->
        new ByteArrayInputStream(fixture.bytes) {
          @Override
          public void close() throws IOException {
            throw new IOException("secret");
          }
        }, fixture.archive).verify(expected));
  }

  @Test
  void failureClosesSourceAndSanitizesSuppressedCloseErrors() {
    var source = new ByteArrayInputStream(new byte[] {0}) {
      private boolean closed;

      @Override
      public void close() throws IOException {
        closed = true;
        throw new IOException("secret-close");
      }
    };
    failure(FailureCode.INVALID_ARCHIVE,
        () -> new BackupObjectVerifier(request -> source, fixture.archive).verify(expected));
    assertTrue(source.closed);
  }

  @Test
  void versionReferencesAreOpaqueBoundedLogicalIdentifiersNotUrlsOrPaths() {
    for (String bad : new String[] {"", "https://secret", "../secret", "a".repeat(129)}) {
      assertThrows(IllegalArgumentException.class,
          () -> new BackupObjectStore.Version(bad, new UUID(0, 1), "v1"));
      assertThrows(IllegalArgumentException.class,
          () -> new BackupObjectStore.Version("store", new UUID(0, 1), bad));
    }
    assertEquals("StoredArchive[redacted]", expected.toString());
    assertEquals("Version[redacted]", version.toString());
  }

  private BackupObjectVerifier verifier(byte[] bytes) {
    return new BackupObjectVerifier(request -> new ByteArrayInputStream(bytes), fixture.archive);
  }

  private static void failure(FailureCode code, Runnable action) {
    var exception = assertThrows(BackupObjectVerifier.VerificationException.class, action::run);
    assertEquals(code, exception.code());
    assertEquals("Stored backup verification failed: " + code, exception.getMessage());
    assertNull(exception.getCause());
    assertEquals(0, exception.getSuppressed().length);
  }
}