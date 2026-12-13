package com.pos.platform.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pos.PosApplication;
import com.pos.access.application.BrowserSessionService;
import com.pos.access.application.CredentialAuthenticationService.AuthenticatedUser;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.audit.AuditRecorder.ContextSelection;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(classes = PosApplication.class)
@Testcontainers
class PostgreSqlFoundationIT {

  @Container
  private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.6");

  @DynamicPropertySource
  static void databaseProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
  }

  @Autowired
  private JdbcClient jdbc;

  @Autowired
  private Flyway flyway;

  @Autowired
  private BrowserSessionService sessions;

  @Autowired
  private TransactionTemplate transactions;

  @Autowired
  private AuditRecorder audit;

  private UUID user;
  private UUID business;
  private UUID branch;

  @BeforeEach
  void createIdentity() {
    user = UUID.randomUUID();
    business = UUID.randomUUID();
    branch = UUID.randomUUID();
    jdbc.sql("insert into app_user values (?, ?, 'Test operator', 'unused-test-hash', true)")
        .params(user, user + "@example.test").update();
    jdbc.sql("insert into business values (?, 'Test business')").param(business).update();
    jdbc.sql("insert into branch values (?, ?, 'Test branch')").params(branch, business).update();
    jdbc.sql("insert into app_user_business values (?, ?, 0)").params(user, business).update();
    jdbc.sql("insert into app_user_branch values (?, ?)").params(user, branch).update();
  }

  @Test
  void startupMigratesAndRestartPreservesDataWithoutReapplyingMigrations() {
    flyway.validate();
    assertEquals("53", flyway.info().current().getVersion().toString());
    assertEquals(0, flyway.migrate().migrationsExecuted);
    assertEquals("Test business", jdbc.sql("select name from business where id = ?")
        .param(business).query(String.class).single());
    assertThrows(FlywayException.class, flyway::clean);
  }

  @Test
  void supportsSessionCreationRecoveryContextSelectionRotationAndRevocation() {
    var permission = "test." + UUID.randomUUID();
    var role = UUID.randomUUID();
    jdbc.sql("insert into access_permission values (?, 'catalog', 'READ', 'LOW', 'INTERNAL', 'STANDARD')")
        .param(permission).update();
    jdbc.sql("insert into access_role values (?, ?, ?, true, 0)").params(role, business, permission).update();
    jdbc.sql("insert into access_role_permission values (?, ?)").params(role, permission).update();
    jdbc.sql("""
            insert into user_role_grant
              (id, user_id, role_id, scope_kind, branch_id, effective_from, reason, version)
            values (?, ?, ?, 'BRANCH', ?, ?, 'Test grant', 0)
            """)
        .params(UUID.randomUUID(), user, role, branch, OffsetDateTime.parse("2026-01-01T00:00:00Z")).update();
    var preSession = sessions.createPreSession();
    var session = sessions.createAuthenticatedSession(preSession.sessionId(), new AuthenticatedUser(user, "Test operator"));
    assertTrue(sessions.recoverAuthenticatedSession(session.sessionId()).isPresent());
    assertEquals(BrowserSessionService.SessionValidation.ACTIVE,
        sessions.validateAuthenticatedSession(session.sessionId(), session.csrfToken()));

    var selected = sessions.switchContext(session.sessionId(), business, branch);
    assertTrue(sessions.recoverAuthenticatedSession(session.sessionId()).isEmpty());
    var recovered = sessions.recoverAuthenticatedSession(selected.sessionId()).orElseThrow();
    assertEquals(business, recovered.businessId());
    assertEquals(branch, recovered.activeBranchId());
    assertTrue(recovered.capabilities().contains(permission));
    assertTrue(Duration.between(session.absoluteExpiresAt(), recovered.absoluteExpiresAt()).abs()
        .compareTo(Duration.ofNanos(1000)) < 0);

    var rotated = sessions.rotateAuthenticatedSession(selected.sessionId());
    assertTrue(sessions.recoverAuthenticatedSession(selected.sessionId()).isEmpty());
    assertEquals(BrowserSessionService.SessionValidation.ROTATED,
        sessions.validateAuthenticatedSession(selected.sessionId(), selected.csrfToken()));
    assertTrue(sessions.recoverAuthenticatedSession(rotated.sessionId()).isPresent());
    jdbc.sql("update app_user_business set authorization_epoch = 1 where user_id = ? and business_id = ?")
        .params(user, business).update();
    assertTrue(sessions.recoverAuthenticatedSession(rotated.sessionId()).isEmpty());
  }

  @Test
  void databaseRejectsCrossBusinessBranchesMissingContextAndDuplicateIdentity() {
    var other = UUID.randomUUID();
    jdbc.sql("insert into business values (?, 'Other business')").param(other).update();
    var preSession = sessions.createPreSession();
    var session = sessions.createAuthenticatedSession(preSession.sessionId(), new AuthenticatedUser(user, "Test operator"));
    var selected = sessions.switchContext(session.sessionId(), business, branch);
    assertThrows(DataIntegrityViolationException.class, () -> jdbc.sql(
            "update browser_session set business_id = ? where user_id = ? and rotated_at is null")
        .params(other, user).update());
    assertThrows(DataIntegrityViolationException.class, () -> jdbc.sql(
            "update browser_session set business_id = null where user_id = ? and rotated_at is null")
        .param(user).update());
    assertThrows(DataIntegrityViolationException.class, () -> jdbc.sql(
            "insert into app_user values (?, ?, 'Duplicate', 'unused', true)")
        .params(UUID.randomUUID(), user + "@example.test").update());
    assertTrue(sessions.recoverAuthenticatedSession(selected.sessionId()).isPresent());
  }

  @Test
  void rollsBackIdentityWritesOnFailure() {
    var id = UUID.randomUUID();
    assertThrows(IllegalStateException.class, () -> transactions.executeWithoutResult(status -> {
      jdbc.sql("insert into business values (?, 'Rolled back')").param(id).update();
      throw new IllegalStateException("Test rollback");
    }));
    assertFalse(jdbc.sql("select id from business where id = ?").param(id).query(UUID.class).optional().isPresent());
  }

  @Test
  void auditEventsRejectUpdateDeleteAndTruncate() {
    var session = sessions.createAuthenticatedSession(sessions.createPreSession().sessionId(),
        new AuthenticatedUser(user, "Test operator"));
    sessions.switchContext(session.sessionId(), business, branch);
    assertThrows(DataAccessException.class, () -> jdbc.sql(
        "update audit_event set outcome = 'SUCCESS' where tenant_id = ?").param(business).update());
    assertThrows(DataAccessException.class, () -> jdbc.sql(
        "delete from audit_event where tenant_id = ?").param(business).update());
    assertThrows(DataAccessException.class, () -> jdbc.sql("truncate table audit_event").update());
    assertEquals(1, jdbc.sql("select count(*) from audit_event where tenant_id = ?")
        .param(business).query(Integer.class).single());
  }

  @Test
  void concurrentAppendsAllocateOneOrderedTenantStream() throws Exception {
    var start = new CountDownLatch(1);
    try (var executor = Executors.newFixedThreadPool(4)) {
      var futures = new ArrayList<Future<UUID>>();
      for (var index = 0; index < 8; index++) {
        futures.add(executor.submit(() -> {
          assertTrue(start.await(10, TimeUnit.SECONDS));
          return transactions.execute(status -> {
            jdbc.sql("set local lock_timeout = '5s'").update();
            jdbc.sql("insert into branch values (?, ?, 'Concurrent writer')")
                .params(UUID.randomUUID(), business).update();
            return audit.appendContextSelection(new ContextSelection(
                business, branch, user, 0, UUID.randomUUID()));
          });
        }));
      }
      start.countDown();
      for (var future : futures) {
        assertTrue(future.get(15, TimeUnit.SECONDS) != null);
      }
    }
    assertEquals(List.of(1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L), jdbc.sql(
            "select sequence_no from audit_event where tenant_id = ? order by sequence_no")
        .param(business).query(Long.class).list());
  }

  @Test
  void competingContextSwitchesCommitOnlyOneSuccessAudit() throws Exception {
    var session = sessions.createAuthenticatedSession(sessions.createPreSession().sessionId(),
        new AuthenticatedUser(user, "Test operator"));
    var start = new CountDownLatch(1);
    try (var executor = Executors.newFixedThreadPool(2)) {
      var futures = new ArrayList<Future<Boolean>>();
      for (var index = 0; index < 2; index++) {
        futures.add(executor.submit(() -> {
          assertTrue(start.await(10, TimeUnit.SECONDS));
          try {
            sessions.switchContext(session.sessionId(), business, branch);
            return true;
          } catch (BrowserSessionService.SessionRotatedException exception) {
            return false;
          }
        }));
      }
      start.countDown();
      var successes = 0;
      for (var future : futures) {
        if (future.get(15, TimeUnit.SECONDS)) {
          successes++;
        }
      }
      assertEquals(1, successes);
    }
    assertEquals(1, jdbc.sql("select count(*) from audit_event where tenant_id = ?")
        .param(business).query(Integer.class).single());
    assertEquals(2, jdbc.sql("select count(*) from browser_session where user_id = ?")
        .param(user).query(Integer.class).single());
  }

  @Test
  void auditInsertFailureRollsBackCallerWritesAndSequence() {
    assertThrows(AuditRecorder.AuditUnavailableException.class,
        () -> transactions.executeWithoutResult(status -> {
          jdbc.sql("update business set name = 'Must roll back' where id = ?").param(business).update();
          audit.appendContextSelection(new ContextSelection(
              business, branch, UUID.randomUUID(), 0, UUID.randomUUID()));
        }));
    assertEquals("Test business", jdbc.sql("select name from business where id = ?")
        .param(business).query(String.class).single());
    assertEquals(0, jdbc.sql("select count(*) from audit_stream where tenant_id = ?")
        .param(business).query(Integer.class).single());
    assertEquals(0, jdbc.sql("select count(*) from audit_event where tenant_id = ?")
        .param(business).query(Integer.class).single());
  }

  @Test
  void refusesUnmanagedSchemasWithoutChangingExistingData() {
    jdbc.sql("create schema unmanaged").update();
    jdbc.sql("create table unmanaged.existing_data (id integer primary key)").update();
    jdbc.sql("insert into unmanaged.existing_data values (1)").update();
    var unmanaged = Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
        .schemas("unmanaged").load();
    assertThrows(FlywayException.class, unmanaged::migrate);
    assertEquals(1, jdbc.sql("select count(*) from unmanaged.existing_data").query(Integer.class).single());
  }
}