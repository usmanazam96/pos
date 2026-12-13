package com.pos.access.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class AccessPolicyServiceTest {

  private static final Instant NOW = Instant.parse("2026-10-14T06:00:00Z");
  private static final UUID USER = UUID.fromString("00000000-0000-0000-0000-000000000001");
  private static final UUID BUSINESS = UUID.fromString("00000000-0000-0000-0000-000000000002");
  private static final UUID BRANCH_A = UUID.fromString("00000000-0000-0000-0000-000000000003");
  private static final UUID BRANCH_B = UUID.fromString("00000000-0000-0000-0000-000000000004");
  private static final UUID OTHER_BUSINESS = UUID.fromString("00000000-0000-0000-0000-000000000005");
  private static final UUID OTHER_BRANCH = UUID.fromString("00000000-0000-0000-0000-000000000006");

  private EmbeddedDatabase database;
  private SingleConnectionDataSource connection;
  private JdbcClient jdbc;
  private AccessPolicyService policy;
  private BrowserActor actor;

  @BeforeEach
  void setUp() throws java.sql.SQLException {
    database = new EmbeddedDatabaseBuilder().generateUniqueName(true)
        .setType(EmbeddedDatabaseType.H2).build();
    connection = new SingleConnectionDataSource(database.getConnection(), true);
    Flyway.configure().dataSource(connection).load().migrate();
    jdbc = JdbcClient.create(connection);
    policy = new AccessPolicyService(jdbc, Clock.fixed(NOW, ZoneOffset.UTC));
    jdbc.sql("insert into app_user values (?, ?, ?, ?, true)")
        .params(USER, "operator@example.test", "Operator", "unused-test-hash").update();
    jdbc.sql("insert into business values (?, ?), (?, ?)")
        .params(BUSINESS, "Test business", OTHER_BUSINESS, "Other business").update();
    jdbc.sql("insert into branch values (?, ?, ?), (?, ?, ?), (?, ?, ?)")
        .params(BRANCH_A, BUSINESS, "A", BRANCH_B, BUSINESS, "B", OTHER_BRANCH, OTHER_BUSINESS, "Other").update();
    jdbc.sql("insert into app_user_business values (?, ?, 7)").params(USER, BUSINESS).update();
    jdbc.sql("insert into app_user_branch values (?, ?), (?, ?)")
        .params(USER, BRANCH_A, USER, BRANCH_B).update();
    assertEquals(1, jdbc.sql("select count(*) from access_permission where code = 'catalog.read'")
        .query(Integer.class).single());
    actor = new BrowserActor(USER, BUSINESS, BRANCH_A, "Operator", 7, List.of(), List.of());
    authenticate(actor);
  }

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
    connection.destroy();
    database.shutdown();
  }

  @Test
  void returnsImmutableLiveProvenanceWithoutFieldOrApprovalAuthority() {
    var organizationGrant = grant(BUSINESS, null, NOW, null);
    var branchGrant = grant(BUSINESS, BRANCH_A, NOW.minusSeconds(1), null);
    var decision = require(BRANCH_A);
    assertTrue(decision.allowed());
    assertNotNull(decision.decisionId());
    assertEquals(1, decision.policyVersion());
    assertEquals(2, decision.grantIds().size());
    assertTrue(decision.grantIds().containsAll(List.of(organizationGrant, branchGrant)));
    assertTrue(decision.fieldMask().isEmpty());
    assertNull(decision.requiredApproval());
    assertThrows(UnsupportedOperationException.class, () -> decision.grantIds().clear());
    assertThrows(UnsupportedOperationException.class, () -> decision.fieldMask().add("referenceCost"));
  }

  @Test
  void organizationScopeRequiresAnExplicitOrganizationGrant() {
    grant(BUSINESS, BRANCH_A, NOW, null);
    assertThrows(AccessDeniedException.class, () -> require(null));
    grant(BUSINESS, null, NOW, null);
    assertTrue(require(null).allowed());
    assertTrue(require(BRANCH_B).allowed());
  }

  @Test
  void evaluatesTheStoredResourceBranchNotTheSelectedBranch() {
    grant(BUSINESS, BRANCH_A, NOW, null);
    assertThrows(AccessDeniedException.class, () -> require(BRANCH_B));
    grant(BUSINESS, BRANCH_B, NOW, null);
    assertTrue(require(BRANCH_B).allowed());
  }

  @Test
  void rechecksLiveRoleAndGrantRevocationInsteadOfActorPermissions() {
    var grantId = grant(BUSINESS, null, NOW, null);
    assertTrue(require(null).allowed());
    jdbc.sql("update access_role set active = false").update();
    assertThrows(AccessDeniedException.class, () -> require(null));
    jdbc.sql("update access_role set active = true").update();
    jdbc.sql("update user_role_grant set revoked_at = ? where id = ?").params(NOW, grantId).update();
    assertThrows(AccessDeniedException.class, () -> require(null));
  }

  @Test
  void usesHalfOpenGrantPeriodsAtTheExactBoundary() {
    grant(BUSINESS, null, NOW.minusSeconds(60), NOW);
    grant(BUSINESS, null, NOW.plusSeconds(1), null);
    assertThrows(AccessDeniedException.class, () -> require(null));
    var current = grant(BUSINESS, null, NOW, NOW.plusSeconds(1));
    assertEquals(List.of(current), require(null).grantIds());
  }

  @Test
  void removalOfOneContributingGrantDoesNotCancelAnotherLiveGrant() {
    var first = grant(BUSINESS, null, NOW, null);
    var second = grant(BUSINESS, null, NOW, null);
    jdbc.sql("update user_role_grant set revoked_at = ? where id = ?").params(NOW, first).update();
    assertEquals(List.of(second), require(null).grantIds());
  }

  @Test
  void rechecksPermissionRemovalWithoutAnEpochBump() {
    grant(BUSINESS, null, NOW, null);
    assertTrue(require(null).allowed());
    jdbc.sql("delete from access_role_permission").update();
    assertThrows(AccessDeniedException.class, () -> require(null));
  }

  @Test
  void ownerRoleNameAndActorSnapshotDoNotGrantActions() {
    actor = new BrowserActor(USER, BUSINESS, BRANCH_A, "Owner", 7, List.of(), List.of("catalog.read"));
    authenticate(actor);
    assertThrows(AccessDeniedException.class, () -> require(null));
    grant(BUSINESS, null, NOW, null);
    assertThrows(AccessDeniedException.class, () -> policy.require(actor, "catalog.manage", context(null)));
    assertThrows(AccessDeniedException.class, () -> policy.require(actor, "*", context(null)));
  }

  @Test
  void rejectsCrossBusinessRolesResourcesAndMalformedBranchGrants() {
    grant(OTHER_BUSINESS, null, NOW, null);
    grant(BUSINESS, OTHER_BRANCH, NOW, null);
    assertThrows(AccessDeniedException.class, () -> require(null));
    grant(BUSINESS, null, NOW, null);
    assertThrows(AccessDeniedException.class, () -> require(OTHER_BRANCH));
    var other = new ResourceContext(OTHER_BUSINESS, ResourceContext.ScopeKind.ORGANIZATION,
        null, "catalog", null, null, "READ", ResourceContext.OwnershipPolicy.NONE,
        null, ResourceContext.Sensitivity.INTERNAL);
    assertThrows(AccessDeniedException.class, () -> policy.require(actor, "catalog.read", other));
  }

  @Test
  void rejectsRemovedTargetAndSelectedBranchMembership() {
    grant(BUSINESS, null, NOW, null);
    jdbc.sql("delete from app_user_branch where branch_id = ?").param(BRANCH_B).update();
    assertThrows(AccessDeniedException.class, () -> require(BRANCH_B));
    assertTrue(require(BRANCH_A).allowed());
    jdbc.sql("delete from app_user_branch where branch_id = ?").param(BRANCH_A).update();
    assertThrows(AccessDeniedException.class, () -> require(null));
  }

  @Test
  void rejectsChangedEpochDisabledUserAndRemovedBusinessMembership() {
    grant(BUSINESS, null, NOW, null);
    jdbc.sql("update app_user_business set authorization_epoch = 8").update();
    assertThrows(AccessDeniedException.class, () -> require(null));
    jdbc.sql("update app_user_business set authorization_epoch = 7").update();
    jdbc.sql("update app_user set enabled = false").update();
    assertThrows(AccessDeniedException.class, () -> require(null));
    jdbc.sql("update app_user set enabled = true").update();
    jdbc.sql("delete from app_user_business").update();
    assertThrows(AccessDeniedException.class, () -> require(null));
  }

  @Test
  void rejectsUnauthenticatedWrongAndSubstitutedPrincipals() {
    grant(BUSINESS, null, NOW, null);
    SecurityContextHolder.clearContext();
    assertThrows(AccessDeniedException.class, () -> require(null));
    SecurityContextHolder.getContext().setAuthentication(
        UsernamePasswordAuthenticationToken.authenticated("operator", null, List.of()));
    assertThrows(AccessDeniedException.class, () -> require(null));
    authenticate(actor);
    var forged = new BrowserActor(UUID.randomUUID(), BUSINESS, BRANCH_A, "Operator", 7, List.of(), List.of());
    assertThrows(AccessDeniedException.class, () -> policy.require(forged, "catalog.read", context(null)));
    SecurityContextHolder.getContext().setAuthentication(
        UsernamePasswordAuthenticationToken.unauthenticated(actor, null));
    assertThrows(AccessDeniedException.class, () -> require(null));
  }

  @Test
  void enforcesSelfOwnershipAndDeniesUninstalledSensitivePolicies() {
    grant(BUSINESS, null, NOW, null);
    var own = new ResourceContext(BUSINESS, ResourceContext.ScopeKind.ORGANIZATION, null,
        "catalog", UUID.randomUUID(), 1L, "READ", ResourceContext.OwnershipPolicy.SELF,
        USER, ResourceContext.Sensitivity.INTERNAL);
    assertTrue(policy.require(actor, "catalog.read", own).allowed());
    var otherOwner = new ResourceContext(BUSINESS, own.scopeKind(), null, "catalog", own.resourceId(),
        1L, "READ", own.ownershipPolicy(), UUID.randomUUID(), own.sensitivity());
    assertThrows(AccessDeniedException.class, () -> policy.require(actor, "catalog.read", otherOwner));
    var restricted = new ResourceContext(BUSINESS, own.scopeKind(), null, "catalog", own.resourceId(),
        1L, "READ", own.ownershipPolicy(), USER, ResourceContext.Sensitivity.RESTRICTED);
    assertThrows(AccessDeniedException.class, () -> policy.require(actor, "catalog.read", restricted));
    jdbc.sql("update access_permission set risk_level = 'HIGH'").update();
    assertThrows(AccessDeniedException.class, () -> require(null));
    jdbc.sql("update access_permission set risk_level = 'LOW', sensitivity = 'SALARY'").update();
    assertThrows(AccessDeniedException.class, () -> require(null));
  }

  @Test
  void permissionMustMatchResourceTypeAndActionExactly() {
    grant(BUSINESS, null, NOW, null);
    jdbc.sql("update access_permission set action = 'WRITE'").update();
    assertThrows(AccessDeniedException.class, () -> require(null));
    jdbc.sql("update access_permission set action = 'READ', resource = 'payroll'").update();
    assertThrows(AccessDeniedException.class, () -> require(null));
    assertThrows(AccessDeniedException.class, () -> policy.require(actor, "", context(null)));
    assertThrows(AccessDeniedException.class, () -> policy.require(actor, null, context(null)));
    assertThrows(AccessDeniedException.class, () -> policy.require(actor, "catalog.read", null));
  }

  @Test
  void refusesIncompleteOrInconsistentAuthoritativeResourceContexts() {
    assertThrows(IllegalArgumentException.class, () -> new ResourceContext(BUSINESS,
        ResourceContext.ScopeKind.BRANCH, null, "catalog", null, null, "READ",
        ResourceContext.OwnershipPolicy.NONE, null, ResourceContext.Sensitivity.INTERNAL));
    assertThrows(IllegalArgumentException.class, () -> new ResourceContext(BUSINESS,
        ResourceContext.ScopeKind.ORGANIZATION, BRANCH_A, "catalog", null, null, "READ",
        ResourceContext.OwnershipPolicy.NONE, null, ResourceContext.Sensitivity.INTERNAL));
    assertThrows(IllegalArgumentException.class, () -> new ResourceContext(BUSINESS,
        ResourceContext.ScopeKind.ORGANIZATION, null, "catalog", null, null, "READ",
        ResourceContext.OwnershipPolicy.SELF, null, ResourceContext.Sensitivity.INTERNAL));
    assertThrows(IllegalArgumentException.class, () -> new ResourceContext(BUSINESS,
        ResourceContext.ScopeKind.ORGANIZATION, null, "catalog", null, 1L, "READ",
        ResourceContext.OwnershipPolicy.NONE, null, ResourceContext.Sensitivity.INTERNAL));
  }

  @Test
  void unavailableStorageFailsClosedWithoutDatabaseDetails() {
    jdbc.sql("drop table user_role_grant").update();
    var failure = assertThrows(AccessPolicyService.AuthorizationUnavailableException.class,
        () -> require(null));
    assertEquals("The access service is unavailable", failure.getMessage());
    assertFalse(failure.getMessage().contains("user_role_grant"));
    assertNull(failure.getCause());
  }

  private AccessDecision require(UUID branchId) {
    return policy.require(actor, "catalog.read", context(branchId));
  }

  private ResourceContext context(UUID branchId) {
    return new ResourceContext(BUSINESS, branchId == null
        ? ResourceContext.ScopeKind.ORGANIZATION : ResourceContext.ScopeKind.BRANCH,
        branchId, "catalog", null, null, "READ", ResourceContext.OwnershipPolicy.NONE,
        null, ResourceContext.Sensitivity.INTERNAL);
  }

  private void authenticate(BrowserActor principal) {
    SecurityContextHolder.getContext().setAuthentication(
        UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
  }

  private UUID grant(UUID businessId, UUID branchId, Instant from, Instant to) {
    var roleId = UUID.randomUUID();
    var grantId = UUID.randomUUID();
    jdbc.sql("insert into access_role values (?, ?, ?, true, 1)")
        .params(roleId, businessId, "Owner " + roleId).update();
    jdbc.sql("insert into access_role_permission values (?, 'catalog.read')").param(roleId).update();
    jdbc.sql("insert into user_role_grant values (?, ?, ?, ?, ?, ?, ?, null, ?, 1)")
        .params(grantId, USER, roleId, branchId == null ? "ORGANIZATION" : "BRANCH",
            branchId, from, to, "Test assignment").update();
    return grantId;
  }
}