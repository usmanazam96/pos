package com.pos.platform.idempotency;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/** Internal owner boundary for DB-only work; never dispatch external effects from the callback. */
public interface LocalCommandExecutor {

  /**
   * Joins the owner's transaction. Live authorization runs on every invocation, including replay.
   * Call before acquiring domain/audit locks; callbacks must not swallow failures or start new transactions.
   */
  ResultReference execute(Command command, Runnable authorize, Supplier<ResultReference> mutation);

  /** Hash an owner-canonicalized, versioned payload; never hash untrusted transport JSON directly. */
  static String hashCanonicalPayload(String canonicalPayload) {
    Objects.requireNonNull(canonicalPayload, "canonicalPayload");
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
          .digest(canonicalPayload.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException exception) {
      throw new IllegalStateException("SHA-256 is unavailable", exception);
    }
  }

  /** Scope and source are loaded by the owner, not copied from request tenant/branch selectors. */
  record Command(
      UUID tenantId, UUID branchId, UUID actorId, String operation, UUID key,
      String sourceType, UUID sourceId, long sourceVersion, String payloadHash) {

    public Command {
      Objects.requireNonNull(tenantId, "tenantId");
      Objects.requireNonNull(actorId, "actorId");
      Objects.requireNonNull(key, "key");
      Objects.requireNonNull(sourceId, "sourceId");
      requireType(operation);
      requireType(sourceType);
      if (sourceVersion < 0 || payloadHash == null || !payloadHash.matches("[0-9a-f]{64}")) {
        throw new IllegalArgumentException("Invalid command revision or payload hash");
      }
    }
  }

  /** Minimal recovery reference only: result reads must independently reauthorize and project fields. */
  record ResultReference(String resourceType, UUID resourceId, long resourceVersion) {

    public ResultReference {
      requireType(resourceType);
      Objects.requireNonNull(resourceId, "resourceId");
      if (resourceVersion < 0) {
        throw new IllegalArgumentException("Invalid result revision");
      }
    }
  }

  final class IdempotencyConflictException extends RuntimeException {

    public IdempotencyConflictException() {
      super("The command key is already bound to different input");
    }
  }

  final class CommandStorageUnavailableException extends RuntimeException {

    public CommandStorageUnavailableException(RuntimeException cause) {
      super("Command receipt storage is unavailable", cause);
    }
  }

  private static void requireType(String value) {
    if (value == null || !value.matches("[A-Z][A-Z0-9_]{0,79}")) {
      throw new IllegalArgumentException("Invalid command or resource type");
    }
  }
}