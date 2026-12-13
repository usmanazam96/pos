package com.pos.recovery.application;

import com.pos.recovery.application.BackupObjectVerifier.StoredArchive;
import com.pos.recovery.application.BackupObjectVerifier.VerifiedObject;
import java.util.Objects;

/** Verify immutable stored bytes before requesting publication; never performs blind retries. */
public final class BackupPublication {

  private final BackupObjectVerifier verifier;
  private final Catalog catalog;

  public BackupPublication(BackupObjectVerifier verifier, Catalog catalog) {
    this.verifier = Objects.requireNonNull(verifier, "verifier");
    this.catalog = Objects.requireNonNull(catalog, "catalog");
  }

  public Outcome publish(StoredArchive candidate, long expectedCatalogVersion) {
    Objects.requireNonNull(candidate, "candidate");
    if (expectedCatalogVersion < 0) {
      throw new IllegalArgumentException("Invalid recovery catalog revision");
    }
    var checked = verifier.verify(candidate);
    try {
      return Objects.requireNonNull(catalog.publish(checked, expectedCatalogVersion));
    } catch (RuntimeException exception) {
      throw new PublicationException();
    }
  }

  /**
   * Separately trusted deployment catalog, outside tenant-facing application tables. The adapter
   * must reauthorize deployment coverage, atomically CAS this revision, persist all independent
   * pins, enforce set-ID uniqueness, and publish the completion pointer last. Exact same-set/pins
   * replay returns ALREADY_PUBLISHED; changed pins conflict. Never regress a newer valid snapshot
   * pointer. Provider I/O must not occur under catalog DB locks. No adapter is installed here.
   */
  public interface Catalog {

    Outcome publish(VerifiedObject candidate, long expectedCatalogVersion);
  }

  public enum Outcome {
    PUBLISHED, ALREADY_PUBLISHED, VERSION_CONFLICT
  }

  /** Uncertain catalog commit: reconcile the original set/pins, never invent a new set on retry. */
  public static final class PublicationException extends RuntimeException {

    private PublicationException() {
      super("Backup publication outcome unavailable");
    }
  }
}