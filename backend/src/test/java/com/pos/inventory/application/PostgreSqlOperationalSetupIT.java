package com.pos.inventory.application;

import static org.junit.jupiter.api.Assertions.*;

import com.pos.PosApplication;
import com.pos.platform.api.SetupException;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(classes = PosApplication.class)
@Testcontainers
class PostgreSqlOperationalSetupIT extends SetupWorkflowContract {
  @Container private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.6");
  @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
  }
  @Test void concurrentSameKeyReturnsOneLocationAndOneEvidenceSet() throws Exception {
    regions.configure(UUID.randomUUID(), region()); var key = UUID.randomUUID();
    var results = race(() -> locations.create(key, location("MAIN")));
    assertEquals(results.getFirst(), results.getLast()); assertCounts(1, 1, 2);
  }
  @Test void concurrentDifferentKeysCannotCreateDuplicateCodes() throws Exception {
    regions.configure(UUID.randomUUID(), region());
    var results = race(() -> {
      try { return locations.create(UUID.randomUUID(), location("MAIN")); }
      catch (SetupException failure) { return failure.code(); }
    });
    assertEquals(1, results.stream().filter("LOCATION_CODE_EXISTS"::equals).count()); assertCounts(1, 1, 2);
  }
  @Test void initialRegionRacesDoNotOverwriteTimezoneOrDuplicateEvidence() throws Exception {
    var results = race(() -> {
      try { return regions.configure(UUID.randomUUID(), region()); }
      catch (SetupException failure) { return failure.code(); }
    });
    assertEquals(1, results.stream().filter("BRANCH_REGION_ALREADY_CONFIGURED"::equals).count()); assertCounts(1, 0, 1);
  }
  @Test void setupRecordsAreImmutableAndTenantForeignKeysRemainEnforced() {
    regions.configure(UUID.randomUUID(), region()); var saved = locations.create(UUID.randomUUID(), location("MAIN"));
    for (var table : List.of("branch_region", "inventory_location")) {
      for (var sql : List.of("update " + table + " set version = 0 where tenant_id = ?", "delete from " + table + " where tenant_id = ?")) {
        var error = assertThrows(DataAccessException.class, () -> jdbc.sql(sql).param(identity.tenant()).update());
        assertEquals("55000", ((SQLException) error.getMostSpecificCause()).getSQLState());
      }
    }
    var other = identity();
    assertThrows(DataAccessException.class, () -> jdbc.sql("insert into branch_region (id,tenant_id,branch_id,timezone,reason,actor_id,version,created_at) values (?,?,?,'UTC','Test',?,0,current_timestamp)")
        .params(UUID.randomUUID(), other.tenant(), identity.branch(), other.user()).update());
    assertThrows(DataAccessException.class, () -> jdbc.sql("insert into inventory_location (id,tenant_id,branch_id,code,name,location_type,reason,actor_id,version,created_at) values (?,?,?,'FOREIGN','Foreign','SELLABLE','Test',?,0,current_timestamp)")
        .params(UUID.randomUUID(), identity.tenant(), identity.branch(), other.user()).update());
    assertEquals(saved, locations.read(saved.id()));
  }
  @Test void populatedVersion24UpgradePreservesExistingDataAndIntroducesNoGrants() {
    var database = "setup_upgrade_" + UUID.randomUUID().toString().replace("-", "");
    jdbc.sql("create database " + database).update();
    var source = new DriverManagerDataSource("jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + database,
        POSTGRES.getUsername(), POSTGRES.getPassword());
    Flyway.configure().dataSource(source).locations("classpath:db/migration", "classpath:db/vendor/postgresql").target("24").load().migrate();
    var upgrade = JdbcClient.create(source); var tenant = UUID.randomUUID();
    upgrade.sql("insert into business(id,name) values (?,'Existing tenant')").param(tenant).update();
    var branch = UUID.randomUUID(); upgrade.sql("insert into branch(id,business_id,name) values (?,?,'Existing branch')").params(branch,tenant).update();
    Flyway.configure().dataSource(source).locations("classpath:db/migration", "classpath:db/vendor/postgresql").load().migrate();
    assertEquals("Existing branch", upgrade.sql("select name from branch where id = ?").param(branch).query(String.class).single());
    assertEquals(0, upgrade.sql("select count(*) from branch_region").query(Integer.class).single());
    assertEquals(0, upgrade.sql("select count(*) from user_role_grant").query(Integer.class).single());
    assertEquals(4, upgrade.sql("select count(*) from access_permission where code in ('settings.read','settings.regional.manage','inventory.read','inventory.locations.manage')").query(Integer.class).single());
  }
  private List<Object> race(java.util.function.Supplier<Object> work) throws Exception {
    var ready = new CountDownLatch(2); var start = new CountDownLatch(1); var actor = identity.actor();
    try (var executor = Executors.newFixedThreadPool(2)) {
      var first = executor.submit(() -> asActor(actor, () -> awaitAndRun(ready,start,work)));
      var second = executor.submit(() -> asActor(actor, () -> awaitAndRun(ready,start,work)));
      assertTrue(ready.await(10,TimeUnit.SECONDS)); start.countDown();
      return List.of(first.get(30,TimeUnit.SECONDS),second.get(30,TimeUnit.SECONDS));
    } finally { start.countDown(); }
  }
  private Object awaitAndRun(CountDownLatch ready, CountDownLatch start, java.util.function.Supplier<Object> work) {
    ready.countDown(); try { if (!start.await(10,TimeUnit.SECONDS)) throw new IllegalStateException("Worker timeout"); }
    catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new IllegalStateException(interrupted); }
    return work.get();
  }
}
