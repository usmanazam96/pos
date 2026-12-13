package com.pos.inventory.application;

import static org.junit.jupiter.api.Assertions.*;

import com.pos.access.application.BrowserActor;
import com.pos.access.application.BrowserSessionService.BranchOption;
import com.pos.catalog.application.CatalogException;
import com.pos.catalog.domain.TrackingPolicy.TrackingMode;
import com.pos.inventory.application.OpeningPostingModels.*;
import com.pos.inventory.application.OpeningStockModels.Input;
import com.pos.platform.api.SetupException;
import com.pos.platform.idempotency.LocalCommandExecutor.IdempotencyConflictException;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.support.TransactionTemplate;

abstract class OpeningPostingWorkflowContract extends OpeningFixture {
  @Autowired protected OpeningPostingService stock;

  @BeforeEach void postingGrants() {
    for (var permission : List.of("inventory.adjust.policy.manage", "inventory.history.read"))
      jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(identity.role(), permission).update();
  }
  protected PolicyInput policyInput(String maximum) { return new PolicyInput(maximum, "Reviewed branch opening ceiling"); }
  protected PostInput postInput() { return new PostInput("Post independently checked opening source"); }
  protected UUID approved(Input input) {
    authenticate(identity.actor()); var source = openings.propose(UUID.randomUUID(), input);
    authenticate(reviewer); openings.approve(UUID.randomUUID(), source.id(), 0, review()); return source.id();
  }
  protected void configure(String limit) { authenticate(identity.actor()); stock.configure(UUID.randomUUID(), policyInput(limit)); }
  protected PostResult post(UUID source) { authenticate(reviewer); return stock.post(UUID.randomUUID(), source, 1, postInput()); }
  protected int evidence() { return count("audit_event"); }
  protected void assertNoPosting() {
    for (var table : List.of("inventory_opening_posting", "stock_movements", "stock_pools", "inventory_balances", "inventory_cost_pools", "inventory_cost_events", "catalog_stock_usage"))
      assertEquals(0, count(table), table);
  }
  @Test void postsExactMovementCostBalanceEvidenceAndOriginalRecoveryOnce() {
    configure("1000"); var source = approved(input()); var key = UUID.randomUUID(); var before = evidence();
    var receipts = count("command_receipt"); var result = stock.post(key, source, 1, postInput());
    assertEquals(result, stock.post(key, source, 1, postInput()));
    assertEquals("POSTED", result.status()); assertEquals(2, result.version());
    assertEquals("10", stock.balance(location, variant).onHand());
    var value = stock.valuation(variant); assertEquals("10", value.ownedQuantity());
    assertEquals("123.12345678", value.carryingValuePkr()); assertEquals("12.31234567", value.averageBaseCostPkr());
    assertEquals("0.00000008", value.averageResidualPkr());
    var movement = stock.movement(result.movementId()); assertEquals(source, movement.sourceId());
    assertEquals("1", movement.baseFactor()); assertEquals("10", movement.baseQuantity());
    assertEquals(movement.occurredAt().atZone(java.time.ZoneId.of(movement.timezone())).toLocalDate(), movement.businessDate());
    var detail = openings.read(source); assertEquals("POSTED", detail.status()); assertEquals(2, detail.version());
    assertEquals(result.postingId(), detail.posting().id()); assertEquals(before + 1, evidence());
    assertEquals(before + 1, count("outbox_event")); assertEquals(receipts + 1, count("command_receipt"));
    for (var table : List.of("inventory_opening_posting", "stock_movements", "inventory_cost_events", "catalog_stock_usage")) assertEquals(1, count(table));
    assertEquals("OPENING_ALREADY_POSTED", assertThrows(SetupException.class, () -> stock.post(UUID.randomUUID(), source, 1, postInput())).code());
    assertThrows(IdempotencyConflictException.class, () -> stock.post(key, source, 1, new PostInput("Different reason")));
  }
  @Test void mergesTwoLocationsIntoOneExactBranchCostPoolAndKeepsQuarantineOwned() {
    configure("1000"); var secondLocation = locations.create(UUID.randomUUID(),
        new LocationModels.Input("QUARANTINE", "Quarantine", LocationModels.Type.QUARANTINE, "Owned quarantine")).id();
    var first = approved(new Input(location, variant, "10", "100", "A", "First count"));
    var second = approved(new Input(secondLocation, variant, "20", "280", "B", "Second count"));
    post(first); post(second);
    assertEquals("10", stock.balance(location, variant).onHand()); assertEquals("20", stock.balance(secondLocation, variant).onHand());
    var value = stock.valuation(variant); assertEquals("30", value.ownedQuantity()); assertEquals("380", value.carryingValuePkr());
    assertEquals("12.66666666", value.averageBaseCostPkr()); assertEquals("0.0000002", value.averageResidualPkr());
    assertEquals(2, value.version()); assertEquals(1, count("inventory_cost_pools")); assertEquals(2, count("inventory_cost_events"));
  }
  @Test void missingApprovalPolicyWrongReviewerAndStaleVersionCannotPost() {
    var proposed = openings.propose(UUID.randomUUID(), input());
    assertEquals("OPENING_APPROVAL_REQUIRED", assertThrows(SetupException.class, () -> stock.post(UUID.randomUUID(), proposed.id(), 1, postInput())).code());
    authenticate(reviewer); openings.approve(UUID.randomUUID(), proposed.id(), 0, review());
    assertEquals("OPENING_POLICY_REQUIRED", assertThrows(SetupException.class, () -> stock.post(UUID.randomUUID(), proposed.id(), 1, postInput())).code());
    configure("1000");
    assertEquals("OPENING_APPROVER_MUST_POST", assertThrows(SetupException.class, () -> stock.post(UUID.randomUUID(), proposed.id(), 1, postInput())).code());
    authenticate(reviewer);
    assertEquals("OPENING_VERSION_MISMATCH", assertThrows(SetupException.class, () -> stock.post(UUID.randomUUID(), proposed.id(), 0, postInput())).code());
    assertNoPosting();
  }
  @Test void explicitCumulativeCeilingCannotBeBypassedBySplittingOpeningDocuments() {
    configure("200"); var first = approved(input()); var second = approved(input()); post(first);
    assertEquals("OPENING_VALUE_LIMIT_EXCEEDED", assertThrows(SetupException.class, () -> post(second)).code());
    assertEquals("10", stock.balance(location, variant).onHand()); assertEquals(1, count("inventory_opening_posting"));
  }
  @Test void zeroCeilingAndExplicitZeroValueStockAreSupportedWithoutDefaultingMissingCost() {
    configure("0"); post(approved(new Input(location, variant, "1", "0", "FREE", "Confirmed free opening")));
    var value = stock.valuation(variant); assertEquals("0", value.carryingValuePkr()); assertEquals("0", value.averageBaseCostPkr());
    assertEquals("0", value.averageResidualPkr()); assertEquals("1", value.ownedQuantity());
  }
  @Test void fractionalBaseQuantityPostsWithoutRoundingAndReconstructsExactValue() {
    configure("1000");
    var original = catalog.variant(variant); var product = catalog.product(original.productId());
    var unit = catalog.createUnit(UUID.randomUUID(), new com.pos.catalog.application.CatalogModels.UnitInput("KG",
        com.pos.catalog.application.CatalogModels.Dimension.MASS, 6, true));
    var weighed = catalog.createVariant(product.id(), product.version(), UUID.randomUUID(),
        new com.pos.catalog.application.CatalogModels.VariantInput("OPEN-KG", java.util.Map.of("size", "loose"), unit.id()));
    catalog.setVariantTracking(weighed.id(), product.version() + 1, UUID.randomUUID(),
        new com.pos.catalog.application.CatalogModels.VariantTrackingInput(
            com.pos.catalog.domain.TrackingPolicy.BaseKind.MASS, TrackingMode.NONE, false, null, 0, 30, false, "Fixed-weight base precision"));
    post(approved(new Input(location, weighed.id(), "0.123456", "0.00000001", "WEIGHT", "Exact fractional count")));
    assertEquals("0.123456", stock.balance(location, weighed.id()).onHand());
    var value = stock.valuation(weighed.id()); assertEquals("0.00000001", value.carryingValuePkr());
    assertEquals(0, new BigDecimal(value.carryingValuePkr()).compareTo(new BigDecimal(value.averageBaseCostPkr())
        .multiply(new BigDecimal(value.ownedQuantity())).add(new BigDecimal(value.averageResidualPkr()))));
  }
  @Test void postingRechecksCatalogAndHistoricalPinBlocksSubsequentPolicyRewrite() {
    configure("1000"); var first = approved(input()); authenticate(identity.actor());
    catalog.setVariantTracking(variant, 2, UUID.randomUUID(), tracking(TrackingMode.NONE));
    assertEquals("OPENING_CATALOG_CHANGED", assertThrows(SetupException.class, () -> post(first)).code()); assertNoPosting();
    var second = approved(input()); post(second); authenticate(identity.actor());
    assertEquals("TRACKING_MIGRATION_REQUIRED", assertThrows(CatalogException.class,
        () -> catalog.setVariantTracking(variant, 3, UUID.randomUUID(), tracking(TrackingMode.SERIAL))).code());
  }
  @Test void livePermissionsEpochAndValuationGatesApplyToReadAndReplay() {
    configure("1000"); var source = approved(input()); var key = UUID.randomUUID(); var result = stock.post(key, source, 1, postInput());
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'inventory.cost.read'").param(identity.role()).update();
    assertEquals("10", stock.balance(location, variant).onHand()); assertEquals(result.movementId(), stock.movement(result.movementId()).id());
    assertThrows(AccessDeniedException.class, () -> stock.valuation(variant)); assertThrows(AccessDeniedException.class, () -> openings.read(source));
    assertThrows(AccessDeniedException.class, () -> stock.post(key, source, 1, postInput()));
    jdbc.sql("update app_user_business set authorization_epoch = 2 where user_id = ? and business_id = ?").params(reviewer.userId(), identity.tenant()).update();
    assertThrows(AccessDeniedException.class, () -> stock.balance(location, variant));
  }
  @Test void failedOutboxRollsBackPinsMovementValueProjectionAuditAndReceiptThenOriginalKeyRetries() {
    configure("1000"); var source = approved(input()); var key = UUID.randomUUID(); var before = evidence(); var receipts = count("command_receipt");
    var constraint = "fault_" + UUID.randomUUID().toString().replace("-", "");
    jdbc.sql("alter table outbox_event add constraint " + constraint + " check (tenant_id <> '" + identity.tenant() + "' or event_type <> 'OPENING_STOCK_POSTED')").update();
    try {
      assertThrows(RuntimeException.class, () -> stock.post(key, source, 1, postInput())); assertNoPosting();
      assertEquals(before, evidence()); assertEquals(before, count("outbox_event")); assertEquals(receipts, count("command_receipt"));
      assertEquals(0, jdbc.sql("select count(*) from catalog_tracking_policy where tenant_id = ? and historical_used = true").param(identity.tenant()).query(Integer.class).single());
    } finally { jdbc.sql("alter table outbox_event drop constraint " + constraint).update(); }
    stock.post(key, source, 1, postInput()); assertEquals("10", stock.balance(location, variant).onHand());
  }
  @Test void failureAfterStockWritesRollsBackThroughOuterOwnerTransaction() {
    configure("1000"); var source = approved(input()); var key = UUID.randomUUID(); var before = evidence();
    var transaction = new TransactionTemplate(transactionManager);
    assertThrows(IllegalStateException.class, () -> transaction.execute(status -> {
      stock.post(key, source, 1, postInput()); throw new IllegalStateException("Injected owner failure");
    }));
    assertNoPosting(); assertEquals(before, evidence()); stock.post(key, source, 1, postInput());
    assertEquals(1, count("stock_movements"));
  }
  @Test void maximumQuantityOverflowRollsBackTheSecondPostingWithoutLosingTheFirst() {
    configure("1000"); var first = approved(new Input(location, variant, "99999999999999", "1", "MAX", "Maximum opening"));
    var second = approved(new Input(location, variant, "1", "1", "EXTRA", "Extra opening")); post(first);
    assertEquals("STOCK_AMOUNT_OUT_OF_RANGE", assertThrows(SetupException.class, () -> post(second)).code());
    assertEquals("99999999999999", stock.balance(location, variant).onHand()); assertEquals(1, count("inventory_cost_events"));
  }
  @Test void policyHasNoDefaultIsImmutableAndRecoversOriginalKey() {
    assertEquals("OPENING_POLICY_REQUIRED", assertThrows(SetupException.class, stock::policy).code());
    var key = UUID.randomUUID(); var policy = stock.configure(key, policyInput("1000.00000000"));
    assertEquals(policy, stock.configure(key, policyInput("1000"))); assertEquals(policy, stock.policy());
    assertThrows(IdempotencyConflictException.class, () -> stock.configure(key, policyInput("1001")));
    assertEquals("OPENING_POLICY_ALREADY_CONFIGURED", assertThrows(SetupException.class, () -> stock.configure(UUID.randomUUID(), policyInput("1001"))).code());
  }
  @Test void originalProposalAndApprovalRemainRecoverableAfterPostingAndBranchLossDeniesPostingReplay() {
    configure("1000"); var proposalKey = UUID.randomUUID(); var proposed = openings.propose(proposalKey, input());
    authenticate(reviewer); var approvalKey = UUID.randomUUID(); var approval = openings.approve(approvalKey, proposed.id(), 0, review());
    var postKey = UUID.randomUUID(); stock.post(postKey, proposed.id(), 1, postInput());
    assertEquals(approval, openings.approve(approvalKey, proposed.id(), 0, review()));
    authenticate(identity.actor()); assertEquals(proposed, openings.propose(proposalKey, input()));
    authenticate(reviewer);
    jdbc.sql("delete from app_user_branch where user_id = ? and branch_id = ?").params(reviewer.userId(), identity.branch()).update();
    assertThrows(AccessDeniedException.class, () -> stock.post(postKey, proposed.id(), 1, postInput()));
    assertEquals(1, count("stock_movements"));
  }
  @Test void foreignTenantAndOtherBranchCannotReadOrPostSourceMovementOrProjection() {
    configure("1000"); var source = approved(input()); var result = post(source); var original = identity; var other = identity();
    for (var permission : List.of("inventory.adjust.post", "inventory.adjust.approve", "inventory.cost.read", "inventory.history.read"))
      jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(other.role(), permission).update();
    authenticate(other.actor()); assertHidden(source, result);
    var branch = UUID.randomUUID(); jdbc.sql("insert into branch(id,business_id,name) values (?,?,'Other')").params(branch, original.tenant()).update();
    jdbc.sql("insert into app_user_branch(user_id,branch_id) values (?,?)").params(original.user(), branch).update();
    jdbc.sql("insert into user_role_grant(id,user_id,role_id,scope_kind,branch_id,effective_from,reason,version) values (?,?,?,'BRANCH',?,?,'Other',0)")
        .params(UUID.randomUUID(),original.user(),original.role(),branch,OffsetDateTime.parse("2020-01-01T00:00:00Z")).update();
    authenticate(new BrowserActor(original.user(), original.tenant(), branch, "Other", 1, List.of(new BranchOption(branch, "Other")), List.of()));
    assertHidden(source, result);
  }
  private void assertHidden(UUID source, PostResult result) {
    assertEquals("OPENING_NOT_FOUND", assertThrows(SetupException.class, () -> stock.post(UUID.randomUUID(), source, 1, postInput())).code());
    assertEquals("STOCK_MOVEMENT_NOT_FOUND", assertThrows(SetupException.class, () -> stock.movement(result.movementId())).code());
    assertEquals("STOCK_BALANCE_NOT_FOUND", assertThrows(SetupException.class, () -> stock.balance(location, variant)).code());
    assertEquals("STOCK_VALUATION_NOT_FOUND", assertThrows(SetupException.class, () -> stock.valuation(variant)).code());
  }
}
