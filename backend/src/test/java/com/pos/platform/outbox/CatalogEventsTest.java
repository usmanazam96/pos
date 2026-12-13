package com.pos.platform.outbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pos.PosApplication;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.audit.AuditRecorder.AuditUnavailableException;
import com.pos.platform.audit.AuditRecorder.CatalogChange;
import com.pos.platform.audit.AuditRecorder.ContextSelection;
import com.pos.platform.outbox.TransactionalOutbox.CatalogChangeEvent;
import com.pos.platform.outbox.TransactionalOutbox.CatalogDelivery;
import com.pos.platform.outbox.TransactionalOutbox.ContextSelectionEvent;
import com.pos.platform.outbox.TransactionalOutbox.FailureCode;
import com.pos.platform.outbox.TransactionalOutbox.OutboxUnavailableException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(classes = PosApplication.class, properties =
    "spring.datasource.url=jdbc:h2:mem:catalog-event-tests;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
@ActiveProfiles("test")
@Import(CatalogEventsTest.Configuration.class)
class CatalogEventsTest {

  @Autowired
  private AuditRecorder audit;

  @Autowired
  private TransactionalOutbox outbox;

  @Autowired
  private JdbcClient jdbc;

  @Autowired
  private TransactionTemplate transactions;

  @Autowired
  private TestClock clock;

  private UUID tenant;
  private UUID actor;
  private UUID correlation;
  private UUID changeId;

  @BeforeEach
  void createIdentity() {
    clock.now = Instant.parse("2026-10-21T10:00:00Z");
    tenant = UUID.randomUUID();
    actor = UUID.randomUUID();
    correlation = UUID.randomUUID();
    changeId = UUID.randomUUID();
    jdbc.sql("insert into business values (?, 'Test business')").param(tenant).update();
    jdbc.sql("insert into app_user values (?, ?, 'Secret name', 'secret-password', true)")
        .params(actor, actor + "@example.test").update();
  }

  @Test
  void commitsAttributedAuditAndSingleReferenceOnlyOutboxWithOwnerMutation() {
    var eventId = transactions.execute(status -> {
      jdbc.sql("update business set name = 'Changed business' where id = ?").param(tenant).update();
      var appended = audit.appendCatalogChange(change());
      assertEquals(1, count("audit_event"));
      assertEquals(1, count("outbox_event"));
      return appended;
    });
    var source = jdbc.sql("select * from audit_event where id = ?").param(eventId).query().singleRow();
    assertEquals(tenant, source.get("TENANT_ID"));
    assertNull(source.get("BRANCH_ID"));
    assertEquals("USER", source.get("ACTOR_TYPE"));
    assertEquals(actor, source.get("ACTOR_ID"));
    assertEquals("ORGANIZATION", source.get("SCOPE_KIND"));
    assertEquals(7L, source.get("AUTHORIZATION_EPOCH"));
    assertEquals("CATALOG_CHANGED", source.get("ACTION"));
    assertEquals("CATALOG_CHANGE", source.get("TARGET_TYPE"));
    assertEquals(changeId, source.get("TARGET_ID"));
    assertEquals("SUCCESS", source.get("OUTCOME"));
    assertEquals("BROWSER", source.get("CHANNEL"));
    assertEquals(1, source.get("SCHEMA_VERSION"));
    assertEquals(correlation, source.get("CORRELATION_ID"));
    assertEquals(source.get("OCCURRED_AT"), source.get("INGESTED_AT"));
    assertNotEquals(changeId, eventId);
    var stored = jdbc.sql("select * from outbox_event where tenant_id = ?").param(tenant).query().singleRow();
    assertEquals(eventId, stored.get("ID"));
    assertEquals(eventId, stored.get("AGGREGATE_ID"));
    assertEquals("AUDIT_EVENT", stored.get("AGGREGATE_TYPE"));
    assertEquals(1L, stored.get("AGGREGATE_VERSION"));
    assertEquals("CATALOG_CHANGED", stored.get("EVENT_TYPE"));
    assertEquals(1, stored.get("SCHEMA_VERSION"));
    assertNull(stored.get("BRANCH_ID"));
    assertEquals(source.get("OCCURRED_AT"), stored.get("OCCURRED_AT"));
    assertEquals(correlation, stored.get("CORRELATION_ID"));
    assertEquals("PENDING", stored.get("STATE"));
    assertEquals("Changed business", businessName());
    for (var secret : List.of("secret-password", "Secret name", "Changed business")) {
      assertFalse(source.toString().contains(secret));
      assertFalse(stored.toString().contains(secret));
    }
  }

  @Test
  void contextAndCatalogShareTheRealTenantStreamButNeverClaimEachOthersEvents() {
    var contextId = appendContext();
    var catalogId = append();
    var nextContextId = appendContext();
    var nextCatalogId = append();
    assertEquals(List.of(contextId, catalogId, nextContextId, nextCatalogId), jdbc.sql(
            "select id from audit_event where tenant_id = ? order by sequence_no")
        .param(tenant).query(UUID.class).list());
    assertEquals(List.of(1L, 2L, 3L, 4L), jdbc.sql(
            "select sequence_no from audit_event where tenant_id = ? order by sequence_no")
        .param(tenant).query(Long.class).list());
    assertEquals(4L, lastSequence());
    var contexts = outbox.claim(tenant, 100);
    assertEquals(2, contexts.size());
    assertEquals(Set.of(contextId, nextContextId), contexts.stream()
        .map(delivery -> delivery.event().eventId()).collect(Collectors.toSet()));
    assertEquals("PENDING", state(catalogId));
    assertEquals("PENDING", state(nextCatalogId));
    var catalogs = outbox.claimCatalog(tenant, 1);
    assertEquals(1, catalogs.size());
    assertEquals(1, outbox.claimCatalog(tenant, 100).size());
    assertTrue(outbox.claim(tenant, 100).isEmpty());
    assertTrue(outbox.claimCatalog(tenant, 100).isEmpty());
    assertTrue(Set.of(catalogId, nextCatalogId).contains(catalogs.getFirst().event().eventId()));
  }

  @Test
  void catalogClaimsCannotLeaseContextEventsAndAcknowledgementIsTenantScopedAndFenced() {
    var contextId = appendContext();
    assertTrue(outbox.claimCatalog(tenant, 10).isEmpty());
    assertEquals("PENDING", state(contextId));
    var eventId = append();
    var foreignTenant = UUID.randomUUID();
    assertTrue(outbox.claimCatalog(foreignTenant, 10).isEmpty());
    var delivery = outbox.claimCatalog(tenant, 10).getFirst();
    assertEquals(eventId, delivery.event().eventId());
    assertEquals(tenant, delivery.event().tenantId());
    assertEquals(correlation, delivery.event().correlationId());
    assertEquals(jdbc.sql("select occurred_at from audit_event where id = ?").param(eventId)
        .query(OffsetDateTime.class).single().toInstant(), delivery.event().occurredAt());
    assertEquals(1, delivery.attempt());
    assertEquals(clock.instant().plusSeconds(30), delivery.leaseUntil());
    assertFalse(outbox.acknowledge(foreignTenant, eventId, delivery.leaseToken()));
    assertFalse(outbox.fail(foreignTenant, eventId, delivery.leaseToken(), FailureCode.OWNER_REJECTED));
    assertFalse(outbox.acknowledge(tenant, eventId, UUID.randomUUID()));
    assertTrue(outbox.acknowledge(tenant, eventId, delivery.leaseToken()));
    assertFalse(outbox.acknowledge(tenant, eventId, delivery.leaseToken()));
    assertFalse(outbox.fail(tenant, eventId, delivery.leaseToken(), FailureCode.DELIVERY_UNAVAILABLE));
    assertEquals("DELIVERED", state(eventId));
    assertTrue(outbox.claimCatalog(tenant, 10).isEmpty());
  }

  @Test
  void expiryAtExactBoundaryFencesThePreviousCatalogWorker() {
    var eventId = append();
    var first = outbox.claimCatalog(tenant, 1).getFirst();
    clock.now = first.leaseUntil();
    assertFalse(outbox.acknowledge(tenant, eventId, first.leaseToken()));
    assertFalse(outbox.fail(tenant, eventId, first.leaseToken(), FailureCode.OWNER_REJECTED));
    var second = outbox.claimCatalog(tenant, 1).getFirst();
    assertEquals(first.event(), second.event());
    assertEquals(2, second.attempt());
    assertNotEquals(first.leaseToken(), second.leaseToken());
    assertFalse(outbox.acknowledge(tenant, eventId, first.leaseToken()));
    assertFalse(outbox.fail(tenant, eventId, first.leaseToken(), FailureCode.DELIVERY_UNAVAILABLE));
    assertTrue(outbox.acknowledge(tenant, eventId, second.leaseToken()));
  }

  @Test
  void transientFailureBacksOffAndStopsAtFiveAttempts() {
    var eventId = append();
    for (int attempt = 1; attempt <= 5; attempt++) {
      var delivery = outbox.claimCatalog(tenant, 1).getFirst();
      assertEquals(attempt, delivery.attempt());
      assertTrue(outbox.fail(tenant, eventId, delivery.leaseToken(), FailureCode.DELIVERY_UNAVAILABLE));
      if (attempt == 5) {
        assertEquals("DEAD_LETTER", state(eventId));
      } else {
        var next = jdbc.sql("select next_attempt_at from outbox_event where id = ?").param(eventId)
            .query(OffsetDateTime.class).single().toInstant();
        var delay = Duration.between(clock.instant(), next);
        assertTrue(delay.compareTo(Duration.ofSeconds(1L << attempt)) >= 0);
        assertTrue(delay.compareTo(Duration.ofSeconds((1L << attempt) + 1)) < 0);
        assertTrue(outbox.claimCatalog(tenant, 1).isEmpty());
        clock.now = next;
      }
    }
    clock.now = clock.now.plusSeconds(3600);
    assertTrue(outbox.claimCatalog(tenant, 100).isEmpty());
  }

  @Test
  void crashedFinalCatalogLeaseAndPermanentFailuresBecomeTerminal() {
    var eventId = append();
    for (int attempt = 1; attempt <= 5; attempt++) {
      var delivery = outbox.claimCatalog(tenant, 1).getFirst();
      assertEquals(attempt, delivery.attempt());
      clock.now = delivery.leaseUntil();
    }
    assertTrue(outbox.claimCatalog(tenant, 1).isEmpty());
    assertEquals("DEAD_LETTER", state(eventId));
    assertEquals("LEASE_EXPIRED", jdbc.sql("select failure_code from outbox_event where id = ?")
        .param(eventId).query(String.class).single());
    for (var code : List.of(FailureCode.UNKNOWN_SCHEMA, FailureCode.OWNER_REJECTED)) {
      var nextId = append();
      var delivery = outbox.claimCatalog(tenant, 1).getFirst();
      assertTrue(outbox.fail(tenant, nextId, delivery.leaseToken(), code));
      assertEquals("DEAD_LETTER", state(nextId));
    }
  }

  @Test
  void callerRollbackRevertsOwnerAuditOutboxAndSequenceWithoutAGap() {
    appendContext();
    assertThrows(IllegalStateException.class, () -> transactions.executeWithoutResult(status -> {
      jdbc.sql("update business set name = 'Must roll back' where id = ?").param(tenant).update();
      audit.appendCatalogChange(change());
      throw new IllegalStateException("Caller failed");
    }));
    assertEquals("Test business", businessName());
    assertEquals(1, count("audit_event"));
    assertEquals(1, count("outbox_event"));
    assertEquals(1L, lastSequence());
    var eventId = append();
    assertEquals(2L, jdbc.sql("select sequence_no from audit_event where id = ?")
        .param(eventId).query(Long.class).single());
  }

  @Test
  void outboxFailureRollsBackOwnerAuditAndNewStreamEvenIfCallerCatchesIt() {
    jdbc.sql("alter table outbox_event add constraint test_catalog_outbox_failure check (tenant_id <> '" + tenant + "')")
        .update();
    try {
      assertThrows(UnexpectedRollbackException.class, () -> transactions.executeWithoutResult(status -> {
        jdbc.sql("update business set name = 'Must roll back' where id = ?").param(tenant).update();
        var error = assertThrows(AuditUnavailableException.class, () -> audit.appendCatalogChange(change()));
        assertEquals("Audit storage is unavailable", error.getMessage());
      }));
      assertEquals("Test business", businessName());
      assertEquals(0, count("audit_event"));
      assertEquals(0, count("outbox_event"));
      assertEquals(0, count("audit_stream"));
    } finally {
      jdbc.sql("alter table outbox_event drop constraint test_catalog_outbox_failure").update();
    }
    append();
    assertEquals(1L, lastSequence());
  }

  @Test
  void auditStorageFailureRevertsOwnerMutationAndSequence() {
    jdbc.sql("insert into audit_stream values (?, ?)").params(tenant, Long.MAX_VALUE).update();
    assertThrows(AuditUnavailableException.class, () -> transactions.executeWithoutResult(status -> {
      jdbc.sql("update business set name = 'Must roll back' where id = ?").param(tenant).update();
      audit.appendCatalogChange(change());
    }));
    assertEquals("Test business", businessName());
    assertEquals(Long.MAX_VALUE, lastSequence());
    assertEquals(0, count("audit_event"));
    assertEquals(0, count("outbox_event"));
  }

  @Test
  void catalogProducersRequireTransactionsAndClaimsRejectAmbientTransactions() {
    var event = new CatalogChangeEvent(UUID.randomUUID(), tenant, correlation, clock.instant());
    assertThrows(IllegalTransactionStateException.class, () -> audit.appendCatalogChange(change()));
    assertThrows(IllegalTransactionStateException.class, () -> outbox.appendCatalogChange(event));
    assertThrows(IllegalTransactionStateException.class, () -> transactions.execute(status ->
        outbox.claimCatalog(tenant, 1)));
    assertEquals(0, count("audit_event"));
    assertEquals(0, count("outbox_event"));
  }

  @Test
  void outboxRejectsMissingWrongTenantWrongCorrelationWrongTypeAndDuplicateSources() {
    var missing = new CatalogChangeEvent(changeId, tenant, correlation, clock.instant());
    assertThrows(IllegalArgumentException.class, () -> transactions.executeWithoutResult(status ->
        outbox.appendCatalogChange(missing)));
    var contextId = appendContext();
    assertThrows(IllegalArgumentException.class, () -> transactions.executeWithoutResult(status ->
        outbox.appendCatalogChange(new CatalogChangeEvent(contextId, tenant, correlation, clock.instant()))));
    var eventId = append();
    for (var mismatched : List.of(
        new CatalogChangeEvent(eventId, UUID.randomUUID(), correlation, clock.instant()),
        new CatalogChangeEvent(eventId, tenant, UUID.randomUUID(), clock.instant()))) {
      assertThrows(IllegalArgumentException.class, () -> transactions.executeWithoutResult(status ->
          outbox.appendCatalogChange(mismatched)));
    }
    assertThrows(IllegalArgumentException.class, () -> transactions.executeWithoutResult(status ->
        outbox.appendContextSelection(new ContextSelectionEvent(eventId, tenant, null, correlation, clock.instant()))));
    var duplicate = new CatalogChangeEvent(eventId, tenant, correlation, clock.instant());
    var error = assertThrows(OutboxUnavailableException.class, () -> transactions.executeWithoutResult(status ->
        outbox.appendCatalogChange(duplicate)));
    assertEquals("Outbox storage is unavailable", error.getMessage());
    assertEquals(2, count("outbox_event"));
  }

  @Test
  void catalogOutboxCopiesTheImmutableAuditTimestampRatherThanTheSuppliedTimestamp() {
    var eventId = UUID.randomUUID();
    transactions.executeWithoutResult(status -> {
      insertAudit(jdbc, eventId, 1, "CATALOG_CHANGED", "CATALOG_CHANGE", changeId);
      outbox.appendCatalogChange(new CatalogChangeEvent(eventId, tenant, correlation, Instant.EPOCH));
    });
    var delivery = outbox.claimCatalog(tenant, 1).getFirst();
    var occurredAt = jdbc.sql("select occurred_at from audit_event where id = ?").param(eventId)
        .query(OffsetDateTime.class).single().toInstant();
    assertEquals(occurredAt, delivery.event().occurredAt());
    assertNotEquals(Instant.EPOCH, delivery.event().occurredAt());
  }

  @Test
  void catalogSequencingIsTenantLocalAndStartsAfterAnExistingStreamPosition() {
    jdbc.sql("insert into audit_stream values (?, 41)").param(tenant).update();
    var eventId = append();
    assertEquals(42L, jdbc.sql("select sequence_no from audit_event where id = ?")
        .param(eventId).query(Long.class).single());
    var otherTenant = UUID.randomUUID();
    jdbc.sql("insert into business values (?, 'Other tenant')").param(otherTenant).update();
    var otherId = transactions.execute(status -> audit.appendCatalogChange(
        new CatalogChange(otherTenant, actor, 0, correlation, UUID.randomUUID())));
    assertEquals(1L, jdbc.sql("select sequence_no from audit_event where id = ?")
        .param(otherId).query(Long.class).single());
    assertEquals(42L, lastSequence());
  }

  @Test
  void rejectsInvalidAttributionEnvelopesDeliveriesAndClaimArguments() {
    assertThrows(NullPointerException.class, () -> new CatalogChange(null, actor, 0, correlation, changeId));
    assertThrows(NullPointerException.class, () -> new CatalogChange(tenant, null, 0, correlation, changeId));
    assertThrows(NullPointerException.class, () -> new CatalogChange(tenant, actor, 0, null, changeId));
    assertThrows(NullPointerException.class, () -> new CatalogChange(tenant, actor, 0, correlation, null));
    assertThrows(IllegalArgumentException.class, () -> new CatalogChange(tenant, actor, -1, correlation, changeId));
    assertThrows(NullPointerException.class, () -> new CatalogChangeEvent(null, tenant, correlation, clock.instant()));
    assertThrows(NullPointerException.class, () -> new CatalogChangeEvent(changeId, null, correlation, clock.instant()));
    assertThrows(NullPointerException.class, () -> new CatalogChangeEvent(changeId, tenant, null, clock.instant()));
    assertThrows(NullPointerException.class, () -> new CatalogChangeEvent(changeId, tenant, correlation, null));
    var event = new CatalogChangeEvent(changeId, tenant, correlation, clock.instant());
    assertThrows(NullPointerException.class, () -> new CatalogDelivery(null, changeId, clock.instant(), 1));
    assertThrows(NullPointerException.class, () -> new CatalogDelivery(event, null, clock.instant(), 1));
    assertThrows(NullPointerException.class, () -> new CatalogDelivery(event, changeId, null, 1));
    assertThrows(IllegalArgumentException.class, () -> new CatalogDelivery(event, changeId, clock.instant(), 0));
    assertThrows(IllegalArgumentException.class, () -> new CatalogDelivery(event, changeId, clock.instant(), 6));
    assertThrows(NullPointerException.class, () -> outbox.claimCatalog(null, 1));
    assertThrows(IllegalArgumentException.class, () -> outbox.claimCatalog(tenant, 0));
    assertThrows(IllegalArgumentException.class, () -> outbox.claimCatalog(tenant, 101));
    assertThrows(NullPointerException.class, () -> transactions.executeWithoutResult(status ->
        audit.appendCatalogChange(null)));
    assertThrows(NullPointerException.class, () -> transactions.executeWithoutResult(status ->
        outbox.appendCatalogChange(null)));
  }

  @Test
  void migrationPreservesExistingEnvelopesAndUnrelatedChecksWhileEnforcingPairedTargets() throws Exception {
    var database = new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.H2).build();
    try (var connection = database.getConnection()) {
      var source = new SingleConnectionDataSource(connection, true);
      Flyway.configure().dataSource(source).target("6").load().migrate();
      var fixture = JdbcClient.create(source);
      fixture.sql("insert into business values (?, 'Existing business')").param(tenant).update();
      fixture.sql("insert into app_user values (?, 'migration@example.test', 'Test', 'unused', true)")
          .param(actor).update();
      var existingId = UUID.randomUUID();
      insertAudit(fixture, existingId, 1, "BROWSER_CONTEXT_SELECTED", "BUSINESS", tenant);
      fixture.sql("""
              insert into outbox_event
                (id, tenant_id, event_type, schema_version, aggregate_type, aggregate_id,
                 aggregate_version, occurred_at, correlation_id, state, attempt_count, next_attempt_at)
              values (?, ?, 'BROWSER_CONTEXT_SELECTED', 1, 'AUDIT_EVENT', ?, 1, current_timestamp,
                      ?, 'PENDING', 0, current_timestamp)
              """).params(existingId, tenant, existingId, correlation).update();
      fixture.sql("alter table audit_event add constraint keep_action check (char_length(action) > 0)").update();
      fixture.sql("alter table audit_event add constraint keep_target_type check (char_length(target_type) > 0)").update();
      fixture.sql("alter table audit_event add constraint keep_target_id check (target_id <> '00000000-0000-0000-0000-000000000000')")
          .update();
      fixture.sql("alter table outbox_event add constraint keep_event_type check (char_length(event_type) > 0)").update();
      var before = checkCount(fixture);
      var flyway = Flyway.configure().dataSource(source).target("7").load();
      assertEquals(1, flyway.migrate().migrationsExecuted);
      flyway.validate();
      assertEquals(0, flyway.migrate().migrationsExecuted);
      assertEquals(before - 2, checkCount(fixture));
      assertEquals(4, fixture.sql("""
              select count(*) from information_schema.table_constraints
              where constraint_name in ('KEEP_ACTION', 'KEEP_TARGET_TYPE', 'KEEP_TARGET_ID', 'KEEP_EVENT_TYPE')
              """).query(Integer.class).single());
      assertEquals(existingId, fixture.sql("select id from audit_event").query(UUID.class).single());
      assertEquals(existingId, fixture.sql("select aggregate_id from outbox_event").query(UUID.class).single());
      insertAudit(fixture, UUID.randomUUID(), 2, "CATALOG_CHANGED", "CATALOG_CHANGE", changeId);
      assertThrows(DataIntegrityViolationException.class, () ->
          insertAudit(fixture, UUID.randomUUID(), 3, "BROWSER_CONTEXT_SELECTED", "BUSINESS", changeId));
      assertThrows(DataIntegrityViolationException.class, () ->
          insertAudit(fixture, UUID.randomUUID(), 3, "BROWSER_CONTEXT_SELECTED", "CATALOG_CHANGE", tenant));
      assertThrows(DataIntegrityViolationException.class, () ->
          insertAudit(fixture, UUID.randomUUID(), 3, "CATALOG_CHANGED", "BUSINESS", changeId));
      assertThrows(DataIntegrityViolationException.class, () ->
          insertAudit(fixture, UUID.randomUUID(), 3, "UNREGISTERED", "CATALOG_CHANGE", changeId));
      assertThrows(DataIntegrityViolationException.class, () ->
          insertAudit(fixture, UUID.randomUUID(), 0, "CATALOG_CHANGED", "CATALOG_CHANGE", changeId));
      assertThrows(DataIntegrityViolationException.class, () ->
          fixture.sql("update outbox_event set aggregate_type = 'CATALOG_CHANGE' where id = ?")
              .param(existingId).update());
      assertThrows(DataIntegrityViolationException.class, () ->
          fixture.sql("update outbox_event set aggregate_id = ? where id = ?").params(changeId, existingId).update());
      assertThrows(DataIntegrityViolationException.class, () ->
          fixture.sql("update outbox_event set event_type = 'UNREGISTERED' where id = ?").param(existingId).update());
      assertThrows(DataIntegrityViolationException.class, () ->
          fixture.sql("update outbox_event set state = 'LEASED' where id = ?").param(existingId).update());
    } finally {
      database.shutdown();
    }
  }

  private void insertAudit(JdbcClient fixture, UUID eventId, long sequence, String action, String targetType,
      UUID targetId) {
    fixture.sql("""
            insert into audit_event values (?, ?, null, ?, current_timestamp, current_timestamp,
              'USER', ?, 'ORGANIZATION', 0, ?, ?, ?, 'SUCCESS', ?, 'BROWSER', 1)
            """).params(eventId, tenant, sequence, actor, action, targetType, targetId, correlation).update();
  }

  private int checkCount(JdbcClient fixture) {
    return fixture.sql("""
            select count(*) from information_schema.table_constraints
            where table_name in ('AUDIT_EVENT', 'OUTBOX_EVENT') and constraint_type = 'CHECK'
            """).query(Integer.class).single();
  }

  private CatalogChange change() {
    return new CatalogChange(tenant, actor, 7, correlation, changeId);
  }

  private UUID append() {
    return transactions.execute(status -> audit.appendCatalogChange(change()));
  }

  private UUID appendContext() {
    return transactions.execute(status -> audit.appendContextSelection(
        new ContextSelection(tenant, null, actor, 7, correlation)));
  }

  private int count(String table) {
    return jdbc.sql("select count(*) from " + table + " where tenant_id = ?")
        .param(tenant).query(Integer.class).single();
  }

  private long lastSequence() {
    return jdbc.sql("select last_sequence from audit_stream where tenant_id = ?")
        .param(tenant).query(Long.class).single();
  }

  private String state(UUID eventId) {
    return jdbc.sql("select state from outbox_event where id = ?").param(eventId).query(String.class).single();
  }

  private String businessName() {
    return jdbc.sql("select name from business where id = ?").param(tenant).query(String.class).single();
  }

  @TestConfiguration
  static class Configuration {

    @Bean
    TestClock catalogOutboxClock() {
      return new TestClock();
    }

    @Bean
    @Primary
    JdbcTransactionalOutbox catalogTestOutbox(JdbcClient jdbc, PlatformTransactionManager manager, TestClock clock) {
      return new JdbcTransactionalOutbox(jdbc, manager, clock);
    }
  }

  static class TestClock extends Clock {

    private Instant now = Instant.parse("2026-10-21T10:00:00Z");

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return Clock.fixed(now, zone);
    }

    @Override
    public Instant instant() {
      return now;
    }
  }
}