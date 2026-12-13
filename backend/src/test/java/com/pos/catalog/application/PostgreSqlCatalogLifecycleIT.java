package com.pos.catalog.application;

import static org.junit.jupiter.api.Assertions.*;

import com.pos.PosApplication;
import com.pos.catalog.application.CatalogLifecycleModels.*;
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
class PostgreSqlCatalogLifecycleIT extends CatalogLifecycleWorkflowContract {
  @Container private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.6");
  @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url",POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username",POSTGRES::getUsername);
    registry.add("spring.datasource.password",POSTGRES::getPassword);
  }
  @Test void sameKeyConcurrentActivationReturnsOneImmutableResultAndPeriodSet() throws Exception {
    var key = UUID.randomUUID(); var version = version(); var input = new ReasonInput("Reviewed activation");
    var results = race(() -> lifecycle.transition(key,product,version,"ACTIVATE",input), () -> lifecycle.transition(key,product,version,"ACTIVATE",input));
    assertEquals(results.getFirst(),results.getLast()); assertEquals(1,count("catalog_lifecycle_event")); assertEquals(1,count("catalog_identifier_period"));
  }
  @Test void differentKeysCompetingForTheSameRevisionCannotActivateTwice() throws Exception {
    var version = version();
    var results = race(() -> activationAttempt(version),() -> activationAttempt(version));
    assertEquals(1,results.stream().filter("ACTIVE"::equals).count()); assertTrue(results.contains("VERSION_MISMATCH"));
    assertEquals(1,count("catalog_identifier_period"));
  }
  @Test void equivalentCanonicalCodesCannotPublishToTwoActiveProductsConcurrently() throws Exception {
    transition("ACTIVATE"); var primaryVersion = version(); var second = configured(true,false);
    var secondVersion = catalog.product(second.getFirst()).version();
    lifecycle.transition(UUID.randomUUID(),second.getFirst(),secondVersion,"ACTIVATE",new ReasonInput("Second product"));
    var results = race(() -> publicationAttempt(product,variant,primaryVersion,"036000291452","UPC_A"),
        () -> publicationAttempt(second.getFirst(),second.getLast(),secondVersion+1,"0036000291452","EAN_13"));
    assertEquals(1,results.stream().filter("ACTIVE"::equals).count()); assertTrue(results.contains("BARCODE_ALREADY_RESERVED"));
    assertEquals(2,count("catalog_draft_barcode")); assertEquals(2,count("catalog_identifier_period"));
  }
  @Test void catalogEvidenceAndIdentifierHistoryCannotBeRewrittenAndClosedIntervalsCannotReopen() {
    transition("ACTIVATE"); var period = barcode().periodId();
    assertThrows(DataAccessException.class, () -> jdbc.sql("update catalog_lifecycle_event set reason = 'rewrite' where tenant_id = ?").param(tenant).update());
    assertThrows(DataAccessException.class, () -> jdbc.sql("delete from catalog_draft_barcode where tenant_id = ?").param(tenant).update());
    assertThrows(DataAccessException.class, () -> jdbc.sql("update catalog_unit set quantity_precision = 1 where tenant_id = ? and id = ?").params(tenant,unit).update());
    assertThrows(DataAccessException.class, () -> jdbc.sql("update catalog_variant_unit set base_factor = 2 where tenant_id = ?").param(tenant).update());
    assertThrows(DataAccessException.class, () -> jdbc.sql("update catalog_product set status = 'DRAFT',version = version + 1 where tenant_id = ? and id = ?").params(tenant,product).update());
    transition("DEACTIVATE");
    assertThrows(DataAccessException.class, () -> jdbc.sql("update catalog_identifier_period set valid_until = null,closed_by = null where tenant_id = ? and id = ?").params(tenant,period).update());
    assertThrows(DataAccessException.class, () -> jdbc.sql("truncate catalog_identifier_period cascade").update());
  }
  @Test void databaseRejectsOverlappingPeriodEvenWithAnOtherwiseMatchingPublicationCapture() {
    transition("ACTIVATE"); var period = barcode().periodId();
    assertThrows(DataAccessException.class, () -> jdbc.sql("""
        insert into catalog_identifier_period(id,tenant_id,product_id,variant_id,assignment_id,unit_id,canonical_gtin14,
          base_factor,valid_from,valid_until,opened_by,closed_by)
        select ?,tenant_id,product_id,variant_id,assignment_id,unit_id,canonical_gtin14,base_factor,valid_from,null,opened_by,null
        from catalog_identifier_period where tenant_id = ? and id = ?
        """).params(UUID.randomUUID(),tenant,period).update());
    assertEquals(1,count("catalog_identifier_period"));
  }
  @Test void deferredCommitRejectsPartialVariantStateAndRetriesTheOriginalActivationKey() {
    var key = UUID.randomUUID(); var before = version(); var transaction = new TransactionTemplate(transactions);
    assertThrows(RuntimeException.class, () -> transaction.execute(status -> {
      lifecycle.transition(key,product,before,"ACTIVATE",new ReasonInput("Activate"));
      jdbc.sql("update catalog_variant set status = 'DRAFT' where tenant_id = ? and id = ?").params(tenant,variant).update(); return null;
    }));
    assertEquals("DRAFT",lifecycle.state(product).status()); assertEquals(0,count("catalog_identifier_period"));
    lifecycle.transition(key,product,before,"ACTIVATE",new ReasonInput("Activate")); assertEquals("ACTIVE",lifecycle.state(product).status());
  }
  @Test void populatedV30UpgradePreservesDraftIdentityPricesAndEvidenceWithoutInventingApprovalsOrActivation() {
    var database = "lifecycle_" + UUID.randomUUID().toString().replace("-",""); jdbc.sql("create database " + database).update();
    var ds = new DriverManagerDataSource("jdbc:postgresql://"+POSTGRES.getHost()+":"+POSTGRES.getMappedPort(5432)+"/"+database,POSTGRES.getUsername(),POSTGRES.getPassword());
    Flyway.configure().dataSource(ds).locations("classpath:db/migration","classpath:db/vendor/postgresql").target("30").load().migrate();
    var target = JdbcClient.create(ds);
    copy(target,"business","id = ?",tenant); copy(target,"app_user","id = ?",user); copy(target,"app_user_business","business_id = ?",tenant);
    for (var table : List.of("catalog_category","catalog_unit","catalog_product","catalog_variant","catalog_sku_identity","catalog_variant_unit",
        "catalog_tracking_policy","catalog_draft_barcode","catalog_price_period","catalog_change","audit_event","outbox_event","command_receipt"))
      copy(target,table,"tenant_id = ?",tenant);
    var original = target.sql("select * from catalog_product").query().singleRow();
    var barcode = target.sql("select * from catalog_draft_barcode").query().singleRow();
    var history = target.sql("select count(*) from catalog_change").query(Integer.class).single();
    var latest = Flyway.configure().dataSource(ds).locations("classpath:db/migration","classpath:db/vendor/postgresql").load();
    assertEquals(23,latest.migrate().migrationsExecuted); latest.validate(); assertEquals("53",latest.info().current().getVersion().toString());
    assertEquals(original,target.sql("select * from catalog_product").query().singleRow());
    assertEquals(barcode,target.sql("select * from catalog_draft_barcode").query().singleRow());
    assertEquals(history,target.sql("select count(*) from catalog_change").query(Integer.class).single());
    assertEquals(0,target.sql("select count(*) from catalog_lifecycle_event").query(Integer.class).single());
    assertEquals(0,target.sql("select count(*) from catalog_identifier_period").query(Integer.class).single());
    assertEquals(0,latest.migrate().migrationsExecuted);
  }
  @Test void defaultAndBranchSpecificPriceScopesRemainSeparateWithNullableUuidParameters() {
    var branch = UUID.randomUUID(); jdbc.sql("insert into branch(id,business_id,name) values (?,?,'Pricing branch')").params(branch,tenant).update();
    jdbc.sql("insert into app_user_branch(user_id,branch_id) values (?,?)").params(user,branch).update();
    authenticate(new com.pos.access.application.BrowserActor(user,tenant,null,"Catalog manager",1,
        List.of(new com.pos.access.application.BrowserSessionService.BranchOption(branch,"Pricing branch")),List.of()));
    prices.create(UUID.randomUUID(),new CatalogPriceModels.PriceScheduleInput(variant,unit,branch,"10",false,
        java.time.Instant.parse("2020-01-01T00:00:00Z"),null));
    assertEquals("PRICE_PERIOD_OVERLAP",assertThrows(CatalogException.class, () -> prices.create(UUID.randomUUID(),
        new CatalogPriceModels.PriceScheduleInput(variant,unit,null,"1",false,java.time.Instant.parse("2020-01-01T00:00:00Z"),null))).code());
    assertEquals(2,count("catalog_price_period"));
  }
  private void copy(JdbcClient target, String table, String predicate, Object... params) {
    for (var row : jdbc.sql("select * from " + table + " where " + predicate).params(params).query().listOfRows())
      target.sql("insert into " + table + " (" + String.join(",",row.keySet()) + ") values (" +
          String.join(",",java.util.Collections.nCopies(row.size(),"?")) + ")").params(row.values().toArray()).update();
  }
  private String activationAttempt(long version) {
    try { return lifecycle.transition(UUID.randomUUID(),product,version,"ACTIVATE",new ReasonInput("Activate")).status(); }
    catch (CatalogException failure) { return failure.code(); }
  }
  private String publicationAttempt(UUID product, UUID variant, long version, String raw, String symbology) {
    try { return lifecycle.publish(UUID.randomUUID(),product,version,new PublishInput(variant,unit,raw,symbology,"Reviewed barcode")).status(); }
    catch (CatalogException failure) { return failure.code(); }
  }
  private <T> List<T> race(Supplier<T> one, Supplier<T> two) throws Exception {
    var current = actor;
    try (var executor = Executors.newFixedThreadPool(2)) {
      var ready = new CountDownLatch(2); var start = new CountDownLatch(1);
      java.util.function.Function<Supplier<T>,java.util.concurrent.Callable<T>> task = work -> () -> {
        authenticate(current); ready.countDown();
        try { assertTrue(start.await(10,TimeUnit.SECONDS)); return work.get(); }
        finally { org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
      };
      var first = executor.submit(task.apply(one)); var second = executor.submit(task.apply(two));
      assertTrue(ready.await(10,TimeUnit.SECONDS)); start.countDown(); return List.of(first.get(30,TimeUnit.SECONDS),second.get(30,TimeUnit.SECONDS));
    }
  }
}
