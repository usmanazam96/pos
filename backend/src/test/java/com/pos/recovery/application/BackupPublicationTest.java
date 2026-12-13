package com.pos.recovery.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pos.recovery.application.BackupObjectVerifier.StoredArchive;
import com.pos.recovery.application.BackupPublication.Outcome;
import java.io.ByteArrayInputStream;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class BackupPublicationTest {

  private final BackupRecoveryFixture fixture = new BackupRecoveryFixture();
  private final StoredArchive candidate = new StoredArchive(new BackupObjectStore.Version("remote",
      new UUID(0, 21), "v1"), fixture.reference, fixture.pin);

  @Test
  void catalogIsCalledOnlyAfterFullReadBackAndStreamClosure() {
    var source = new ByteArrayInputStream(fixture.bytes) {
      private boolean closed;

      @Override
      public void close() {
        closed = true;
      }
    };
    var publication = new BackupPublication(new BackupObjectVerifier(request -> source, fixture.archive),
        (checked, revision) -> {
          assertTrue(source.closed);
          assertEquals(0, source.available());
          assertEquals(candidate, checked.source());
          assertEquals(4, revision);
          return Outcome.PUBLISHED;
        });
    assertEquals(Outcome.PUBLISHED, publication.publish(candidate, 4));
  }

  @Test
  void corruptReadBackCannotTouchTheCatalog() {
    var calls = new AtomicInteger();
    var publication = new BackupPublication(new BackupObjectVerifier(request ->
        new ByteArrayInputStream(new byte[] {0}), fixture.archive), (checked, revision) -> {
          calls.incrementAndGet();
          return Outcome.PUBLISHED;
        });
    assertThrows(BackupObjectVerifier.VerificationException.class, () -> publication.publish(candidate, 0));
    assertEquals(0, calls.get());
  }

  @Test
  void exactReplayAndVersionConflictsAreNotRetriedOrReinterpreted() {
    for (var outcome : Outcome.values()) {
      var reads = new AtomicInteger();
      var calls = new AtomicInteger();
      var publication = new BackupPublication(new BackupObjectVerifier(request -> {
        reads.incrementAndGet();
        return new ByteArrayInputStream(fixture.bytes);
      }, fixture.archive), (checked, revision) -> {
        calls.incrementAndGet();
        return outcome;
      });
      assertEquals(outcome, publication.publish(candidate, 0));
      assertEquals(outcome, publication.publish(candidate, 0));
      assertEquals(2, reads.get());
      assertEquals(2, calls.get());
    }
  }

  @Test
  void lostCatalogResponseRemainsUnknownAndDoesNotCauseAutomaticRetry() {
    var calls = new AtomicInteger();
    var publication = new BackupPublication(verifier(), (checked, revision) -> {
      calls.incrementAndGet();
      throw new IllegalStateException("secret-catalog-response");
    });
    var failure = assertThrows(BackupPublication.PublicationException.class,
        () -> publication.publish(candidate, 0));
    assertEquals("Backup publication outcome unavailable", failure.getMessage());
    assertNull(failure.getCause());
    assertEquals(0, failure.getSuppressed().length);
    assertEquals(1, calls.get());
  }

  @Test
  void invalidRevisionFailsBeforeAnyStorageAccessAndNullCatalogResultFailsClosed() {
    var calls = new AtomicInteger();
    var publication = new BackupPublication(new BackupObjectVerifier(request -> {
      calls.incrementAndGet();
      return new ByteArrayInputStream(fixture.bytes);
    }, fixture.archive), (checked, revision) -> null);
    assertThrows(IllegalArgumentException.class, () -> publication.publish(candidate, -1));
    assertEquals(0, calls.get());
    assertThrows(BackupPublication.PublicationException.class, () -> publication.publish(candidate, 0));
  }

  private BackupObjectVerifier verifier() {
    return new BackupObjectVerifier(request -> new ByteArrayInputStream(fixture.bytes), fixture.archive);
  }
}