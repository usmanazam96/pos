package com.pos.inventory.application;

import static org.junit.jupiter.api.Assertions.*;

import com.pos.access.application.BrowserSessionService.BranchOption;
import com.pos.access.application.BrowserActor;
import com.pos.catalog.application.CatalogModels.*;
import com.pos.catalog.application.CatalogService;
import com.pos.catalog.domain.TrackingPolicy.BaseKind;
import com.pos.catalog.domain.TrackingPolicy.ProductType;
import com.pos.catalog.domain.TrackingPolicy.TrackingMode;
import com.pos.inventory.application.OpeningStockModels.*;
import com.pos.platform.api.SetupException;
import com.pos.platform.idempotency.LocalCommandExecutor.IdempotencyConflictException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.support.TransactionTemplate;

/** Shared H2/PostgreSQL scenarios exercise real owners, policy, evidence and command receipts. */
abstract class OpeningSourceWorkflowContract extends OpeningFixture {
  @Test void exactSourceIndependentApprovalAndOriginalResultsAreDurable() {
    var key = UUID.randomUUID(); var proposed = openings.propose(key, input());
    assertEquals(proposed, openings.propose(key, input()));
    var captured = openings.read(proposed.id());
    assertEquals("123.12345678", captured.source().totalCostPkr()); assertEquals("10", captured.source().baseQuantity());
    assertEquals("Asia/Karachi", captured.source().timezone());
    assertEquals(captured.source().capturedAt().atZone(java.time.ZoneId.of("Asia/Karachi")).toLocalDate(), captured.source().businessDate());
    assertEquals("INDEPENDENT_APPROVER_REQUIRED", assertThrows(SetupException.class,
        () -> openings.approve(UUID.randomUUID(), proposed.id(), 0, review())).code());
    authenticate(reviewer); var approvalKey = UUID.randomUUID();
    var approved = openings.approve(approvalKey, proposed.id(), 0, review());
    assertEquals(approved, openings.approve(approvalKey, proposed.id(), 0, review()));
    assertEquals("APPROVED_PENDING_POSTING", openings.read(proposed.id()).status());
    assertEquals(1, openings.read(proposed.id()).version());
    authenticate(identity.actor()); assertEquals(proposed, openings.propose(key, input()));
    assertEquals(initialEvidence + 2, count("audit_event")); assertEquals(1, count("inventory_opening_source"));
    assertEquals(1, count("inventory_opening_approval"));
  }
  @Test void malformedDecimalsEvidenceAndUnsupportedTrackingCreateNoSource() {
    for (var quantity : List.of("0", "-1", "1e2", "1.5", "01", "1.0000001", "100000000000000"))
      assertThrows(SetupException.class, () -> openings.propose(UUID.randomUUID(), new Input(location, variant, quantity, "0", "REF", "Count")));
    for (var cost : List.of("-1", "1e2", "1.123456789", "", " 1"))
      assertThrows(SetupException.class, () -> openings.propose(UUID.randomUUID(), new Input(location, variant, "1", cost, "REF", "Count")));
    assertThrows(SetupException.class, () -> openings.propose(UUID.randomUUID(), new Input(location, variant, "1", "0", " ", "Count")));
    catalog.setVariantTracking(variant, 2, UUID.randomUUID(), tracking(TrackingMode.SERIAL));
    assertEquals("OPENING_TRACKING_UNSUPPORTED", assertThrows(SetupException.class, () -> openings.propose(UUID.randomUUID(), input())).code());
    assertEquals(0, count("inventory_opening_source"));
  }
  @Test void approvalRejectsChangedCatalogStaleRevisionAndDuplicateReview() {
    var proposed = openings.propose(UUID.randomUUID(), input());
    catalog.setVariantTracking(variant, 2, UUID.randomUUID(), tracking(TrackingMode.NONE));
    authenticate(reviewer);
    assertEquals("OPENING_VERSION_MISMATCH", assertThrows(SetupException.class, () -> openings.approve(UUID.randomUUID(), proposed.id(), 1, review())).code());
    assertEquals("OPENING_CATALOG_CHANGED", assertThrows(SetupException.class, () -> openings.approve(UUID.randomUUID(), proposed.id(), 0, review())).code());
    assertEquals(0, count("inventory_opening_approval"));
  }
  @Test void permissionRevocationProtectsReplayAndCostBearingDetail() {
    var key = UUID.randomUUID(); var proposed = openings.propose(key, input());
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'inventory.cost.read'").param(identity.role()).update();
    assertThrows(AccessDeniedException.class, () -> openings.read(proposed.id()));
    authenticate(reviewer); assertThrows(AccessDeniedException.class, () -> openings.approve(UUID.randomUUID(), proposed.id(), 0, review()));
    authenticate(identity.actor());
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'inventory.adjust.post'").param(identity.role()).update();
    assertThrows(AccessDeniedException.class, () -> openings.propose(key, input()));
  }
  @Test void payloadMismatchAndForeignSourceCannotBeApproved() {
    var key = UUID.randomUUID(); var proposed = openings.propose(key, input());
    assertThrows(IdempotencyConflictException.class, () -> openings.propose(key, new Input(location, variant, "11", "0", "REF", "Count")));
    authenticate(reviewer); var approvalKey = UUID.randomUUID(); openings.approve(approvalKey, proposed.id(), 0, review());
    assertThrows(IdempotencyConflictException.class, () -> openings.approve(approvalKey, proposed.id(), 0, new ApprovalInput("Other")));
    assertEquals("OPENING_ALREADY_APPROVED", assertThrows(SetupException.class, () -> openings.approve(UUID.randomUUID(), proposed.id(), 0, review())).code());
    assertEquals("OPENING_NOT_FOUND", assertThrows(SetupException.class, () -> openings.approve(UUID.randomUUID(), UUID.randomUUID(), 0, review())).code());
  }
  @Test void approvalFailureRollsBackReviewAuditOutboxAndReceiptForOriginalKeyRetry() {
    var proposed = openings.propose(UUID.randomUUID(), input()); authenticate(reviewer); var key = UUID.randomUUID();
    var before = count("command_receipt");
    var constraint = "fault_" + UUID.randomUUID().toString().replace("-", "");
    jdbc.sql("alter table outbox_event add constraint " + constraint + " check (tenant_id <> '" + identity.tenant() + "' or event_type <> 'OPENING_STOCK_APPROVED')").update();
    try {
      assertThrows(RuntimeException.class, () -> openings.approve(key, proposed.id(), 0, review()));
      assertEquals(0, count("inventory_opening_approval")); assertEquals(before, count("command_receipt"));
      assertEquals(initialEvidence + 1, count("audit_event")); assertEquals(initialEvidence + 1, count("outbox_event"));
    } finally { jdbc.sql("alter table outbox_event drop constraint " + constraint).update(); }
    openings.approve(key, proposed.id(), 0, review()); assertEquals(1, count("inventory_opening_approval"));
  }
  @Test void outerTransactionRollbackRemovesSourceAndOriginalKeyCanRetry() {
    var key = UUID.randomUUID(); var transaction = new TransactionTemplate(transactionManager);
    assertThrows(IllegalStateException.class, () -> transaction.execute(status -> {
      openings.propose(key, input()); throw new IllegalStateException("Injected rollback");
    }));
    assertEquals(0, count("inventory_opening_source")); assertEquals(initialEvidence, count("audit_event"));
    openings.propose(key, input()); assertEquals(1, count("inventory_opening_source"));
  }
  @Test void scopedDetailAndApprovalHideForeignTenantAndBranchIdentifiers() {
    var proposed = openings.propose(UUID.randomUUID(), input());
    var original = identity; var foreign = identity();
    for (var permission : List.of("inventory.cost.read", "inventory.adjust.approve"))
      jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(foreign.role(), permission).update();
    authenticate(foreign.actor());
    assertEquals("OPENING_NOT_FOUND", assertThrows(SetupException.class, () -> openings.read(proposed.id())).code());
    assertEquals("OPENING_NOT_FOUND", assertThrows(SetupException.class, () -> openings.approve(UUID.randomUUID(), proposed.id(), 0, review())).code());
    var branch = UUID.randomUUID();
    jdbc.sql("insert into branch(id,business_id,name) values (?,?,'Second')").params(branch, original.tenant()).update();
    jdbc.sql("insert into app_user_branch(user_id,branch_id) values (?,?)").params(original.user(), branch).update();
    jdbc.sql("insert into user_role_grant(id,user_id,role_id,scope_kind,branch_id,effective_from,reason,version) values (?,?,?,'BRANCH',?,?,'Second',0)")
        .params(UUID.randomUUID(), original.user(), original.role(), branch, OffsetDateTime.parse("2020-01-01T00:00:00Z")).update();
    authenticate(new BrowserActor(original.user(), original.tenant(), branch, "Second", 1, List.of(new BranchOption(branch, "Second")), List.of()));
    assertEquals("OPENING_NOT_FOUND", assertThrows(SetupException.class, () -> openings.read(proposed.id())).code());
    assertEquals("OPENING_NOT_FOUND", assertThrows(SetupException.class, () -> openings.approve(UUID.randomUUID(), proposed.id(), 0, review())).code());
  }
  @Test void explicitZeroCostIsKnownAndTransitCannotReceiveAnOpening() {
    var proposed = openings.propose(UUID.randomUUID(), new Input(location, variant, "1", "0.00000000", "FREE-OPENING", "Confirmed free opening"));
    assertEquals("0", openings.read(proposed.id()).source().totalCostPkr());
    var transit = locations.create(UUID.randomUUID(), new LocationModels.Input("TRANSIT", "In transit", LocationModels.Type.TRANSIT, "Transit"));
    assertEquals("OPENING_TRANSIT_NOT_ALLOWED", assertThrows(SetupException.class,
        () -> openings.propose(UUID.randomUUID(), new Input(transit.id(), variant, "1", "0", "REF", "Count"))).code());
  }
}
