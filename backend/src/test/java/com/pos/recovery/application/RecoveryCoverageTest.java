package com.pos.recovery.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.pos.recovery.application.BackupManifestSigner.TenantCoverage;
import com.pos.recovery.application.BackupManifestSigner.VerifiedManifest;
import com.pos.recovery.application.RecoveryCoverage.CoverageException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class RecoveryCoverageTest {

  private static final UUID TENANT = RecoveryPolicyFixture.TENANT;
  private static final UUID BRANCH = RecoveryPolicyFixture.BRANCH;
  private static final UUID OTHER_TENANT = new UUID(Long.MIN_VALUE, 0);
  private static final UUID OTHER_BRANCH = new UUID(Long.MIN_VALUE, 1);
  private final RecoveryPolicyFixture fixture = new RecoveryPolicyFixture();

  @Test
  void comparesExactMappingUsingUuidTextOrderWithoutMutatingExpected() {
    var branches = new ArrayList<>(List.of(OTHER_BRANCH, BRANCH));
    var tenant = new TenantCoverage(TENANT, branches);
    var organization = new TenantCoverage(OTHER_TENANT, List.of());
    var expected = new ArrayList<>(List.of(organization, tenant));
    var verified = fixture.verified(RecoveryPolicyFixture.snapshot(), List.of(tenant, organization));
    branches.clear();

    RecoveryCoverage.requireExact(verified, expected);
    RecoveryCoverage.requireExact(verified, List.copyOf(expected));
    assertEquals(List.of(organization, tenant), expected);
    assertEquals(List.of(BRANCH, OTHER_BRANCH), tenant.branchIds());
    assertThrows(UnsupportedOperationException.class, tenant.branchIds()::clear);
    assertThrows(UnsupportedOperationException.class, verified.manifest().coverage()::clear);
    expected.clear();
    RecoveryCoverage.requireExact(verified, List.of(organization, tenant));
  }

  @Test
  void rejectsMissingExtraWrongOrReassignedTenantsAndBranches() {
    var coverage = List.of(new TenantCoverage(TENANT, List.of(BRANCH)),
        new TenantCoverage(OTHER_TENANT, List.of(OTHER_BRANCH)));
    var verified = fixture.verified(RecoveryPolicyFixture.snapshot(), coverage);
    var wrong = new UUID(0, 99);
    var alternatives = List.of(
        List.of(coverage.getFirst()),
        List.of(coverage.getFirst(), coverage.getLast(), new TenantCoverage(wrong, List.of())),
        List.of(coverage.getFirst(), new TenantCoverage(wrong, List.of(OTHER_BRANCH))),
        List.of(new TenantCoverage(TENANT, List.of()), coverage.getLast()),
        List.of(new TenantCoverage(TENANT, List.of(BRANCH, wrong)), coverage.getLast()),
        List.of(new TenantCoverage(TENANT, List.of(wrong)), coverage.getLast()),
        List.of(new TenantCoverage(TENANT, List.of(OTHER_BRANCH)),
            new TenantCoverage(OTHER_TENANT, List.of(BRANCH))));

    for (var expected : alternatives) {
      mismatch(verified, expected);
      var other = fixture.verified(RecoveryPolicyFixture.snapshot(), expected);
      mismatch(other, coverage);
    }
  }

  @Test
  void organizationOnlyCoverageIsExplicitAndNotAWildcard() {
    var organization = List.of(new TenantCoverage(TENANT, List.of()));
    var verified = fixture.verified(RecoveryPolicyFixture.snapshot(), organization);
    RecoveryCoverage.requireExact(verified, organization);
    mismatch(verified, RecoveryPolicyFixture.coverage());
    mismatch(fixture.verified(), organization);
  }

  @Test
  void rejectsNullAndEmptyExpectedCoverage() {
    var verified = fixture.verified();
    assertThrows(NullPointerException.class, () -> RecoveryCoverage.requireExact(null, List.of()));
    assertThrows(NullPointerException.class, () -> RecoveryCoverage.requireExact(verified, null));
    assertThrows(IllegalArgumentException.class,
        () -> RecoveryCoverage.requireExact(verified, List.of()));
    assertThrows(NullPointerException.class, () -> RecoveryCoverage.requireExact(verified,
        Arrays.asList(RecoveryPolicyFixture.coverage().getFirst(), null)));
  }

  @Test
  void rejectsDuplicateTenantsEvenWhenBranchListsDiffer() {
    var verified = fixture.verified();
    var tenant = RecoveryPolicyFixture.coverage().getFirst();
    assertThrows(IllegalArgumentException.class,
        () -> RecoveryCoverage.requireExact(verified, List.of(tenant, tenant)));
    var failure = assertThrows(IllegalArgumentException.class,
        () -> RecoveryCoverage.requireExact(verified,
            List.of(tenant, new TenantCoverage(TENANT, List.of(OTHER_BRANCH)))));
    assertEquals("Invalid expected coverage", failure.getMessage());
    assertNull(failure.getCause());
  }

  @Test
  void rejectsBranchesSharedBetweenDifferentTenants() {
    var failure = assertThrows(IllegalArgumentException.class,
        () -> RecoveryCoverage.requireExact(fixture.verified(), List.of(
            new TenantCoverage(TENANT, List.of(BRANCH)),
            new TenantCoverage(OTHER_TENANT, List.of(BRANCH)))));
    assertEquals("Invalid expected coverage", failure.getMessage());
    assertNull(failure.getCause());
  }

  @Test
  void acceptsMaximumTenantCountAndRejectsOneMore() {
    var tenants = IntStream.range(0, 1024)
        .mapToObj(index -> new TenantCoverage(new UUID(0, index), List.of())).toList();
    var verified = fixture.verified(RecoveryPolicyFixture.snapshot(), tenants);
    RecoveryCoverage.requireExact(verified, tenants.reversed());
    var excessive = new ArrayList<>(tenants);
    excessive.add(new TenantCoverage(OTHER_TENANT, List.of()));
    assertThrows(IllegalArgumentException.class,
        () -> RecoveryCoverage.requireExact(verified, excessive));
  }

  @Test
  void boundsBranchesGloballyRatherThanPerTenant() {
    var branches = IntStream.range(0, 10000).mapToObj(index -> new UUID(0, index)).toList();
    var coverage = List.of(new TenantCoverage(TENANT, branches.subList(0, 5000)),
        new TenantCoverage(OTHER_TENANT, branches.subList(5000, 10000)));
    var verified = fixture.verified(RecoveryPolicyFixture.snapshot(), coverage);
    RecoveryCoverage.requireExact(verified, coverage);
    var excessive = List.of(coverage.getFirst(),
        new TenantCoverage(OTHER_TENANT, branches.subList(5000, 10000)),
        new TenantCoverage(new UUID(0, 99), List.of(OTHER_BRANCH)));
    assertThrows(IllegalArgumentException.class,
        () -> RecoveryCoverage.requireExact(verified, excessive));
  }

  @Test
  void tenantValuesRejectInvalidBranchesBeforePolicyComparison() {
    assertThrows(NullPointerException.class, () -> new TenantCoverage(null, List.of()));
    assertThrows(NullPointerException.class, () -> new TenantCoverage(TENANT, null));
    assertThrows(NullPointerException.class,
        () -> new TenantCoverage(TENANT, Arrays.asList(BRANCH, null)));
    assertThrows(IllegalArgumentException.class,
        () -> new TenantCoverage(TENANT, List.of(BRANCH, BRANCH)));
    var branches = IntStream.range(0, 10001).mapToObj(index -> new UUID(0, index)).toList();
    assertThrows(IllegalArgumentException.class, () -> new TenantCoverage(TENANT, branches));
  }

  private void mismatch(VerifiedManifest verified, List<TenantCoverage> expected) {
    var failure = assertThrows(CoverageException.class,
        () -> RecoveryCoverage.requireExact(verified, expected));
    assertEquals("Recovery coverage mismatch", failure.getMessage());
    assertNull(failure.getCause());
    assertEquals(0, failure.getSuppressed().length);
  }
}