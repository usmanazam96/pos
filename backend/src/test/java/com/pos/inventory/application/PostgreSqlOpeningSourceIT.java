package com.pos.inventory.application;

import static org.junit.jupiter.api.Assertions.*;

import com.pos.PosApplication;
import com.pos.platform.api.SetupException;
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
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(classes = PosApplication.class)
@Testcontainers
class PostgreSqlOpeningSourceIT extends OpeningSourceWorkflowContract {
  @Container private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.6");
  @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
  }
  @Test void concurrentProposalsWithSameKeyReturnOneImmutableSource() throws Exception {
    var key = UUID.randomUUID(); race(identity.actor(), () -> openings.propose(key, input()));
    assertEquals(1, count("inventory_opening_source"));
  }
  @Test void concurrentApprovalsWithSameKeyReturnOneReview() throws Exception {
    var proposed = openings.propose(UUID.randomUUID(), input()); var key = UUID.randomUUID();
    race(reviewer, () -> openings.approve(key, proposed.id(), 0, review()));
    assertEquals(1, count("inventory_opening_approval"));
  }
  @Test void concurrentDifferentKeysStillAllowOnlyOneApproval() throws Exception {
    var proposed = openings.propose(UUID.randomUUID(), input());
    var successes = new java.util.concurrent.atomic.AtomicInteger();
    race(reviewer, () -> {
      try { openings.approve(UUID.randomUUID(), proposed.id(), 0, review()); successes.incrementAndGet(); }
      catch (SetupException failure) { assertEquals("OPENING_ALREADY_APPROVED", failure.code()); }
      return true;
    });
    assertEquals(1, successes.get()); assertEquals(1, count("inventory_opening_approval"));
  }
  @Test void databaseRejectsSelfApprovalAndMutationOfPermanentSourceAndReview() {
    var proposed = openings.propose(UUID.randomUUID(), input());
    assertThrows(DataAccessException.class, () -> jdbc.sql("""
        insert into inventory_opening_approval(id,tenant_id,branch_id,source_id,actor_id,reason,approved_at)
        values (?,?,?,?,?,'Invalid self review',current_timestamp)
        """).params(UUID.randomUUID(), identity.tenant(), identity.branch(), proposed.id(), identity.user()).update());
    authenticate(reviewer); openings.approve(UUID.randomUUID(), proposed.id(), 0, review());
    for (var table : java.util.List.of("inventory_opening_source", "inventory_opening_approval")) {
      assertThrows(DataAccessException.class, () -> jdbc.sql("update " + table + " set reason = 'Changed' where tenant_id = ?").param(identity.tenant()).update());
      assertThrows(DataAccessException.class, () -> jdbc.sql("delete from " + table + " where tenant_id = ?").param(identity.tenant()).update());
      assertThrows(DataAccessException.class, () -> jdbc.sql("truncate " + table + " cascade").update());
    }
  }
  @Test void populatedV26UpgradePreservesSetupWithoutInventingOpeningsOrGrants() {
    var database = "upgrade_" + UUID.randomUUID().toString().replace("-", "");
    jdbc.sql("create database " + database).update();
    var dataSource = new DriverManagerDataSource("jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + database,
        POSTGRES.getUsername(), POSTGRES.getPassword());
    var old = Flyway.configure().dataSource(dataSource)
        .locations("classpath:db/migration", "classpath:db/vendor/postgresql").target("26").load();
    old.migrate(); var db = JdbcClient.create(dataSource); var tenant = UUID.randomUUID();
    db.sql("insert into business(id,name) values (?,'Existing merchant')").param(tenant).update();
    var latest = Flyway.configure().dataSource(dataSource)
        .locations("classpath:db/migration", "classpath:db/vendor/postgresql").load();
    assertEquals(27,latest.migrate().migrationsExecuted); latest.validate();
    assertEquals("Existing merchant", db.sql("select name from business where id = ?").param(tenant).query(String.class).single());
    assertEquals(0, db.sql("select count(*) from inventory_opening_source").query(Integer.class).single());
    assertEquals(0, db.sql("select count(*) from access_role_permission").query(Integer.class).single());
    assertEquals(0,latest.migrate().migrationsExecuted);
    // The entire database is disposed with this test container.
  }
  private <T> void race(com.pos.access.application.BrowserActor actor, Supplier<T> work) throws Exception {
    try (var executor = Executors.newFixedThreadPool(2)) {
      var ready = new CountDownLatch(2); var start = new CountDownLatch(1);
      java.util.concurrent.Callable<T> task = () -> {
        ready.countDown(); assertTrue(start.await(10, TimeUnit.SECONDS)); return asActor(actor, work);
      };
      var one = executor.submit(task); var two = executor.submit(task);
      assertTrue(ready.await(10, TimeUnit.SECONDS)); start.countDown();
      assertEquals(one.get(30, TimeUnit.SECONDS), two.get(30, TimeUnit.SECONDS));
    }
  }
}
