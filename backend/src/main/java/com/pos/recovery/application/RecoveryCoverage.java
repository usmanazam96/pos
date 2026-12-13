package com.pos.recovery.application;

import com.pos.recovery.application.BackupManifestSigner.TenantCoverage;
import com.pos.recovery.application.BackupManifestSigner.VerifiedManifest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Internal declaration check, not authorization or evidence of actual snapshot completeness. */
public final class RecoveryCoverage {

  private RecoveryCoverage() {}

  /** Expected coverage must come from independently trusted deployment records, not the archive. */
  public static void requireExact(VerifiedManifest verified, List<TenantCoverage> expected) {
    Objects.requireNonNull(verified, "verified");
    var tenants = new ArrayList<>(List.copyOf(Objects.requireNonNull(expected, "expected")));
    if (tenants.isEmpty() || tenants.size() > BackupManifestSigner.MAX_TENANTS) {
      throw new IllegalArgumentException("Invalid expected coverage");
    }
    var tenantIds = new HashSet<UUID>();
    var branchIds = new HashSet<UUID>();
    for (var tenant : tenants) {
      if (!tenantIds.add(tenant.tenantId())) {
        throw new IllegalArgumentException("Invalid expected coverage");
      }
      for (var branchId : tenant.branchIds()) {
        if (!branchIds.add(branchId) || branchIds.size() > BackupManifestSigner.MAX_BRANCHES) {
          throw new IllegalArgumentException("Invalid expected coverage");
        }
      }
    }
    tenants.sort(Comparator.comparing(tenant -> tenant.tenantId().toString()));
    if (!tenants.equals(verified.manifest().coverage())) {
      throw new CoverageException();
    }
  }

  public static final class CoverageException extends RuntimeException {

    private CoverageException() {
      super("Recovery coverage mismatch");
    }
  }
}