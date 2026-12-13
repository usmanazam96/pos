package com.pos.inventory.application;

import static org.junit.jupiter.api.Assertions.*;

import com.pos.access.application.BrowserActor;
import com.pos.access.application.BrowserSessionService.BranchOption;
import com.pos.inventory.application.LocationModels.Input;
import com.pos.inventory.application.LocationModels.Type;
import com.pos.platform.api.SetupException;
import com.pos.platform.idempotency.LocalCommandExecutor.IdempotencyConflictException;
import com.pos.settings.application.BranchRegionModels;
import com.pos.settings.application.BranchRegionService;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;

/** Runs against both portable H2 migrations and real PostgreSQL constraints. */
abstract class SetupWorkflowContract extends OperationalIdentityFixture {
  @Test void configureAndCreateRecoverOriginalResultsWithAtomicEvidence() {
    var regionKey = UUID.randomUUID(); var region = regions.configure(regionKey, region());
    assertEquals(region, regions.configure(regionKey, region())); assertEquals(region, regions.read());
    var locationKey = UUID.randomUUID(); var location = locations.create(locationKey, location("MAIN"));
    assertEquals(location, locations.create(locationKey, location("MAIN"))); assertEquals(location, locations.read(location.id()));
    assertEquals(List.of(location), locations.list()); assertEquals(0, location.version());
    assertCounts(1, 1, 2);
  }
  @Test void conflictsNeverMutateInitialConfigurationOrDuplicateCodes() {
    var key = UUID.randomUUID(); regions.configure(key, region());
    assertThrows(IdempotencyConflictException.class, () -> regions.configure(key, new BranchRegionModels.Input("UTC", "Other zone")));
    assertEquals("BRANCH_REGION_ALREADY_CONFIGURED", assertThrows(SetupException.class,
        () -> regions.configure(UUID.randomUUID(), region())).code());
    var locationKey = UUID.randomUUID(); locations.create(locationKey, location("MAIN"));
    assertThrows(IdempotencyConflictException.class, () -> locations.create(locationKey, location("OTHER")));
    assertEquals("LOCATION_CODE_EXISTS", assertThrows(SetupException.class,
        () -> locations.create(UUID.randomUUID(), location("MAIN"))).code());
    assertCounts(1, 1, 2);
  }
  @Test void invalidInputAndMissingRegionCannotCreateLocationsOrEvidence() {
    assertEquals("BRANCH_REGION_REQUIRED", assertThrows(SetupException.class,
        () -> locations.create(UUID.randomUUID(), location("MAIN"))).code());
    for (var zone : List.of("", "+05:00", "Not/AZone", " Asia/Karachi "))
      assertThrows(SetupException.class, () -> regions.configure(UUID.randomUUID(), new BranchRegionModels.Input(zone, "Reason")));
    for (var code : List.of("", "lowercase", "HAS SPACE", "A".repeat(41)))
      assertThrows(SetupException.class, () -> locations.create(UUID.randomUUID(), location(code)));
    assertCounts(0, 0, 0);
  }
  @Test void replayRequiresCurrentPermissionsAndAuthorizationEpoch() {
    regions.configure(UUID.randomUUID(), region()); var key = UUID.randomUUID(); locations.create(key, location("MAIN"));
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'inventory.locations.manage'").param(identity.role()).update();
    assertThrows(AccessDeniedException.class, () -> locations.create(key, location("MAIN")));
    jdbc.sql("update app_user_business set authorization_epoch = 2 where user_id = ? and business_id = ?")
        .params(identity.user(), identity.tenant()).update();
    assertThrows(AccessDeniedException.class, () -> regions.read()); assertCounts(1, 1, 2);
  }
  @Test void locationReadsHideForeignTenantAndBranchAndDenyLostMembership() {
    regions.configure(UUID.randomUUID(), region()); var saved = locations.create(UUID.randomUUID(), location("MAIN"));
    var original = identity; var other = identity(); authenticate(other.actor());
    assertEquals("LOCATION_NOT_FOUND", assertThrows(SetupException.class, () -> locations.read(saved.id())).code());
    assertTrue(locations.list().isEmpty());
    var secondBranch = UUID.randomUUID(); jdbc.sql("insert into branch (id,business_id,name) values (?,?,'Second')").params(secondBranch, original.tenant()).update();
    jdbc.sql("insert into app_user_branch (user_id,branch_id) values (?,?)").params(original.user(), secondBranch).update();
    var actor = new BrowserActor(original.user(), original.tenant(), secondBranch, "Second", 1, List.of(new BranchOption(secondBranch,"Second")), List.of());
    // The original role grant is scoped to the first branch, not membership alone.
    authenticate(actor); assertThrows(AccessDeniedException.class, () -> locations.read(saved.id()));
    jdbc.sql("insert into user_role_grant(id,user_id,role_id,scope_kind,branch_id,effective_from,reason,version) values (?,?,?,'BRANCH',?,?,'Second branch',0)")
        .params(UUID.randomUUID(),original.user(),original.role(),secondBranch,OffsetDateTime.parse("2020-01-01T00:00:00Z")).update();
    assertEquals("LOCATION_NOT_FOUND", assertThrows(SetupException.class, () -> locations.read(saved.id())).code());
    assertTrue(locations.list().isEmpty());
    authenticate(original.actor()); jdbc.sql("delete from app_user_branch where user_id = ? and branch_id = ?")
        .params(original.user(), original.branch()).update();
    assertThrows(AccessDeniedException.class, () -> locations.list());
  }
  @Test void noSelectedBranchFailsClosed() {
    authenticate(new BrowserActor(identity.user(), identity.tenant(), null, "No branch", 1, List.of(), List.of()));
    assertEquals("ACTIVE_BRANCH_REQUIRED", assertThrows(SetupException.class, () -> regions.configure(UUID.randomUUID(), region())).code());
    assertThrows(SetupException.class, () -> locations.list());
  }
  @Test void anOwnerTransactionRollbackRestoresConfigurationEvidenceAndReceiptTogether() {
    var key = UUID.randomUUID(); var transaction = new TransactionTemplate(transactionManager);
    assertThrows(IllegalStateException.class, () -> transaction.execute(status -> {
      regions.configure(key, region()); throw new IllegalStateException("Injected rollback");
    }));
    assertCounts(0, 0, 0); regions.configure(key, region()); assertCounts(1, 0, 1);
  }
  @Test void outboxFailureRollsBackLocationAuditAndCommandBeforeOriginalKeyRetry() {
    regions.configure(UUID.randomUUID(), region()); var key = UUID.randomUUID();
    var constraint = "fault_" + UUID.randomUUID().toString().replace("-", "");
    jdbc.sql("alter table outbox_event add constraint " + constraint + " check (tenant_id <> '" + identity.tenant() + "' or event_type <> 'INVENTORY_LOCATION_CREATED')").update();
    try { assertThrows(RuntimeException.class, () -> locations.create(key, location("MAIN"))); assertCounts(1, 0, 1); }
    finally { jdbc.sql("alter table outbox_event drop constraint " + constraint).update(); }
    locations.create(key, location("MAIN")); assertCounts(1, 1, 2);
  }
}
