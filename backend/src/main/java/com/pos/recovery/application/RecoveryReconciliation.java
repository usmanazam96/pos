package com.pos.recovery.application;

import com.pos.recovery.application.BackupObjectVerifier.StoredArchive;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Internal owner-check orchestration, not proof that real reconciliation adapters are installed. */
public final class RecoveryReconciliation {

  private final Map<Module, OwnerCheck> owners;

  /** Requires exactly one nonnull deployment-authorized check for every module; no waivers. */
  public RecoveryReconciliation(Map<Module, OwnerCheck> owners) {
    Objects.requireNonNull(owners, "owners");
    var checks = new EnumMap<Module, OwnerCheck>(Module.class);
    owners.forEach((module, check) -> checks.put(Objects.requireNonNull(module, "module"),
        Objects.requireNonNull(check, "owner")));
    if (checks.size() != Module.values().length) {
      throw new IllegalArgumentException("Incomplete recovery owner registry");
    }
    this.owners = Collections.unmodifiableMap(checks);
  }

  /** Calls every owner sequentially in enum order, retaining only bound statuses, never failures. */
  public Report run(Context context) {
    Objects.requireNonNull(context, "context");
    var statuses = new EnumMap<Module, Status>(Module.class);
    for (var module : Module.values()) {
      Status status;
      try {
        var evidence = owners.get(module).check(context);
        if (evidence == null || !context.equals(evidence.context()) || module != evidence.module()) {
          status = Status.INVALID_EVIDENCE;
        } else {
          status = evidence.expectedDigest().equals(evidence.actualDigest())
              ? Status.PASSED : Status.MISMATCH;
        }
      } catch (RuntimeException exception) {
        status = Status.UNAVAILABLE;
      }
      statuses.put(module, status);
    }
    return new Report(context, statuses);
  }

  public enum Module {
    POS, INVENTORY, BATCH, SUPPLIER_SOURCING, CREDIT, PURCHASE, ATTACHMENTS, AUDIT
  }

  public enum Status {
    PASSED, MISMATCH, UNAVAILABLE, INVALID_EVIDENCE
  }

  /**
   * All fields must come from independently checked preflight records supplied by the recovery
   * owner. This value is not an authorization token or proof of source verification or isolation.
   */
  public record Context(UUID drillId, StoredArchive source, UUID targetId, String targetDigest) {

    public Context {
      Objects.requireNonNull(drillId, "drillId");
      Objects.requireNonNull(source, "source");
      Objects.requireNonNull(targetId, "targetId");
      requireDigest(targetDigest);
    }

    @Override
    public String toString() {
      return "Context[redacted]";
    }
  }

  /** Owner-produced evidence bound to the complete source/target context and owning module. */
  public record Evidence(Context context, Module module, String expectedDigest, String actualDigest) {

    public Evidence {
      Objects.requireNonNull(context, "context");
      Objects.requireNonNull(module, "module");
      requireDigest(expectedDigest);
      requireDigest(actualDigest);
    }

    @Override
    public String toString() {
      return "Evidence[redacted]";
    }
  }

  /**
   * Read-only, deployment-authorized check implemented by the owning module. Each check aggregates
   * all its documented invariants: POS invoices/tenders/cash sessions; inventory stock/reservations/
   * MWA; batch lots/recalls/provenance; sourcing assignments/offers/receipt provenance; credit AR;
   * purchase receipts/provenance/AP; attachment counts/hashes/references; audit continuity.
   *
   * <p>The expected digest MUST come from an independently approved baseline, never be computed
   * from the actual restored digest. Owners enforce deployment authorization themselves; the context
   * does not grant access, and this orchestrator cannot establish baseline independence.
   */
  @FunctionalInterface
  public interface OwnerCheck {

    Evidence check(Context context);
  }

  public static final class Report {

    private final Context context;
    private final Map<Module, Status> statuses;

    private Report(Context context, EnumMap<Module, Status> statuses) {
      this.context = context;
      this.statuses = Collections.unmodifiableMap(new EnumMap<>(statuses));
    }

    public Context context() {
      return context;
    }

    public Map<Module, Status> statuses() {
      return statuses;
    }

    public boolean passed() {
      return statuses.size() == Module.values().length
          && statuses.values().stream().allMatch(status -> status == Status.PASSED);
    }

    @Override
    public String toString() {
      return "Report[redacted]";
    }
  }

  private static void requireDigest(String digest) {
    Objects.requireNonNull(digest, "digest");
    if (!digest.matches("[0-9a-f]{64}")) {
      throw new IllegalArgumentException("Invalid recovery reconciliation digest");
    }
  }
}