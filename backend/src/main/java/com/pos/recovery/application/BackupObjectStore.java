package com.pos.recovery.application;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.UUID;

/** Deployment-authorized immutable ciphertext access, not a tenant download or provider URL API. */
public interface BackupObjectStore {

  /**
   * Open exactly this retained immutable version, never latest. Caller closes the stream. The
   * adapter enforces private access, verified TLS, deadlines, bounded retries and version retention.
   */
  InputStream open(Version version) throws IOException;

  record Version(String destinationRef, UUID objectId, String versionRef) {

    public Version {
      Objects.requireNonNull(objectId, "objectId");
      for (String value : new String[] {destinationRef, versionRef}) {
        if (value == null || !value.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")) {
          throw new IllegalArgumentException("Invalid immutable backup object reference");
        }
      }
    }

    @Override
    public String toString() {
      return "Version[redacted]";
    }
  }
}