package com.pos.inventory.application;

import static org.junit.jupiter.api.Assertions.*;

import com.pos.PosApplication;
import com.pos.access.application.BrowserActor;
import com.pos.inventory.application.OpeningStockModels.Input;
import com.pos.platform.api.SetupException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(classes = PosApplication.class)
@Testcontainers
class PostgreSqlOpeningPostingIT extends OpeningPostingWorkflowContract {
  @Container private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.6");
  @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
  }
  @Test void concurrentSameKeyPostsOneMovementOneCostAndOneResult() throws Exception {
    configure("1000"); var source = approved(input()); var key = UUID.randomUUID();
    var results = race(reviewer, () -> stock.post(key, source, 1, postInput()));
    assertEquals(results.getFirst(), results.getLast()); assertEquals(1, count("stock_movements"));
    authenticate(reviewer); assertEquals("10", stock.balance(location, variant).onHand());
  }
  @Test void concurrentDifferentKeysCannotPostTheSameApprovedSourceTwice() throws Exception {
    configure("1000"); var source = approved(input());
    var results = race(reviewer, () -> attempt(source));
    assertEquals(1, results.stream().filter("POSTED"::equals).count()); assertTrue(results.contains("OPENING_ALREADY_POSTED"));
    assertEquals(1, count("stock_movements")); assertEquals(1, count("inventory_cost_events"));
  }
  @Test void concurrentLocationsBlendOneBranchCostPoolWithoutLostUpdates() throws Exception {
    configure("1000"); var quarantine = locations.create(UUID.randomUUID(),
        new LocationModels.Input("QUARANTINE", "Owned quarantine", LocationModels.Type.QUARANTINE, "Owned quarantine")).id();
    var one = approved(new Input(location, variant, "10", "100", "FIRST", "First count"));
    var two = approved(new Input(quarantine, variant, "20", "280", "SECOND", "Second count"));
    race(reviewer, () -> stock.post(UUID.randomUUID(), one, 1, postInput()), () -> stock.post(UUID.randomUUID(), two, 1, postInput()));
    authenticate(reviewer); var value = stock.valuation(variant);
    assertEquals("30", value.ownedQuantity()); assertEquals("380", value.carryingValuePkr()); assertEquals(2, value.version());
    assertEquals("10", stock.balance(location, variant).onHand()); assertEquals("20", stock.balance(quarantine, variant).onHand());
    assertEquals(1, count("inventory_cost_pools")); assertEquals(2, count("stock_pools"));
  }
  @Test void concurrentDocumentsCannotExceedTheSharedBranchOpeningCeiling() throws Exception {
    configure("200"); var one = approved(input()); var two = approved(input());
    var results = race(reviewer, () -> attempt(one), () -> attempt(two));
    assertEquals(1, results.stream().filter("POSTED"::equals).count()); assertTrue(results.contains("OPENING_VALUE_LIMIT_EXCEEDED"));
    authenticate(reviewer); assertEquals("123.12345678", stock.valuation(variant).carryingValuePkr());
  }
  @Test void immutableFactsAndHistoricallyUsedCatalogSemanticsRejectDirectMutation() {
    configure("1000"); var source = approved(input()); post(source);
    for (var table : List.of("inventory_opening_posting", "inventory_opening_policy", "stock_movements", "inventory_cost_events", "catalog_stock_usage")) {
      assertThrows(DataAccessException.class, () -> jdbc.sql("delete from " + table + " where tenant_id = ?").param(identity.tenant()).update());
      assertThrows(DataAccessException.class, () -> jdbc.sql("truncate " + table + " cascade").update());
    }
    var unit = openings.read(source).source().catalog().baseUnitId();
    assertThrows(DataAccessException.class, () -> jdbc.sql("update catalog_unit set quantity_precision = 1 where tenant_id = ? and id = ?").params(identity.tenant(), unit).update());
    assertThrows(DataAccessException.class, () -> jdbc.sql("update catalog_tracking_policy set historical_used = false where tenant_id = ? and variant_id = ?").params(identity.tenant(), variant).update());
    assertThrows(DataAccessException.class, () -> jdbc.sql("update catalog_tracking_policy set tracking_mode = 'SERIAL' where tenant_id = ? and variant_id = ?").params(identity.tenant(), variant).update());
    assertThrows(DataAccessException.class, () -> jdbc.sql("update stock_movements set base_quantity = 20 where tenant_id = ?").param(identity.tenant()).update());
    assertThrows(DataAccessException.class, () -> jdbc.sql("update inventory_cost_events set accepted_value_pkr = 0 where tenant_id = ?").param(identity.tenant()).update());
  }
  @Test void deferredCommitGuardRejectsPartialOrCorruptedProjectionAndOriginalKeyCanRetry() {
    configure("1000"); var source = approved(input()); var key = UUID.randomUUID(); var before = evidence();
    var transaction = new TransactionTemplate(transactionManager);
    assertThrows(RuntimeException.class, () -> transaction.execute(status -> {
      stock.post(key, source, 1, postInput());
      jdbc.sql("update inventory_balances set on_hand = on_hand + 1 where tenant_id = ?").param(identity.tenant()).update(); return null;
    }));
    assertNoPosting(); assertEquals(before, evidence()); stock.post(key, source, 1, postInput());
    assertEquals("10", stock.balance(location, variant).onHand());
  }
  @Test void costEventFailureRollsBackDocumentPinPoolsAndMovementBeforeRetry() {
    configure("1000"); var source = approved(input()); var key = UUID.randomUUID(); var before = evidence();
    var constraint = "fault_" + UUID.randomUUID().toString().replace("-", "");
    jdbc.sql("alter table inventory_cost_events add constraint " + constraint + " check (tenant_id <> '" + identity.tenant() + "')").update();
    try { assertThrows(RuntimeException.class, () -> stock.post(key, source, 1, postInput())); assertNoPosting(); assertEquals(before, evidence()); }
    finally { jdbc.sql("alter table inventory_cost_events drop constraint " + constraint).update(); }
    stock.post(key, source, 1, postInput()); assertEquals(1, count("inventory_cost_events"));
  }
  @Test void populatedV28UpgradePreservesApprovedSourceAndDoesNotInventPostingPolicyStockOrGrants() {
    var source = approved(input()); var database = "upgrade_" + UUID.randomUUID().toString().replace("-", "");
    jdbc.sql("create database " + database).update();
    var ds = new DriverManagerDataSource("jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + database,
        POSTGRES.getUsername(), POSTGRES.getPassword());
    Flyway.configure().dataSource(ds).locations("classpath:db/migration", "classpath:db/vendor/postgresql").target("28").load().migrate();
    var db = JdbcClient.create(ds);
    copyRows(db,"business","id = ?",identity.tenant());
    copyRows(db,"app_user","id in (?,?)",identity.user(),reviewer.userId());
    copyRows(db,"branch","business_id = ?",identity.tenant());
    copyRows(db,"app_user_business","business_id = ?",identity.tenant());
    copyRows(db,"app_user_branch","branch_id = ?",identity.branch());
    for (var table : List.of("branch_region", "inventory_location", "catalog_category", "catalog_unit", "catalog_product", "catalog_variant", "catalog_tracking_policy", "inventory_opening_source", "inventory_opening_approval"))
      copyRows(db,table,"tenant_id = ?",identity.tenant());
    var latest = Flyway.configure().dataSource(ds).locations("classpath:db/migration", "classpath:db/vendor/postgresql").load();
    assertEquals(25,latest.migrate().migrationsExecuted); latest.validate();
    assertEquals(source, db.sql("select id from inventory_opening_source").query(UUID.class).single());
    assertEquals(1, db.sql("select count(*) from inventory_opening_approval").query(Integer.class).single());
    for (var table : List.of("inventory_opening_policy", "inventory_opening_posting", "stock_movements", "inventory_cost_pools", "access_role_permission"))
      assertEquals(0, db.sql("select count(*) from " + table).query(Integer.class).single());
    assertEquals(0,latest.migrate().migrationsExecuted);
    // The entire database is disposed with this test container.
  }
  private void copyRows(JdbcClient target, String table, String predicate, Object... parameters) {
    for (var row : jdbc.sql("select * from " + table + " where " + predicate).params(parameters).query().listOfRows()) {
      var columns = String.join(",",row.keySet()); var placeholders = String.join(",",java.util.Collections.nCopies(row.size(),"?"));
      target.sql("insert into " + table + " (" + columns + ") values (" + placeholders + ")").params(row.values().toArray()).update();
    }
  }
  private String attempt(UUID source) {
    try { stock.post(UUID.randomUUID(), source, 1, postInput()); return "POSTED"; }
    catch (SetupException failure) { return failure.code(); }
  }
  private <T> List<T> race(BrowserActor actor, Supplier<T> work) throws Exception { return race(actor, work, work); }
  private <T> List<T> race(BrowserActor actor, Supplier<T> one, Supplier<T> two) throws Exception {
    try (var executor = Executors.newFixedThreadPool(2)) {
      var ready = new CountDownLatch(2); var start = new CountDownLatch(1);
      java.util.function.Function<Supplier<T>, java.util.concurrent.Callable<T>> task = work -> () -> {
        ready.countDown(); assertTrue(start.await(10, TimeUnit.SECONDS)); return asActor(actor, work);
      };
      var first = executor.submit(task.apply(one)); var second = executor.submit(task.apply(two));
      assertTrue(ready.await(10, TimeUnit.SECONDS)); start.countDown();
      return List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS));
    }
  }
}
