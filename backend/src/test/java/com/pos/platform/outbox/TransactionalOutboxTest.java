package com.pos.platform.outbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pos.PosApplication;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.audit.AuditRecorder.AuditUnavailableException;
import com.pos.platform.audit.AuditRecorder.ContextSelection;
import com.pos.platform.outbox.TransactionalOutbox.ContextSelectionEvent;
import com.pos.platform.outbox.TransactionalOutbox.FailureCode;
import com.pos.platform.outbox.TransactionalOutbox.OutboxUnavailableException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(classes = PosApplication.class, properties =
    "spring.datasource.url=jdbc:h2:mem:outbox-tests;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
@ActiveProfiles("test")
@Import(TransactionalOutboxTest.Configuration.class)
class TransactionalOutboxTest {

  @Autowired
  private TransactionalOutbox outbox;

  @Autowired
  private AuditRecorder audit;

  @Autowired
  private JdbcClient jdbc;

  @Autowired
  private TransactionTemplate transactions;

  @Autowired
  private TestClock clock;

  private UUID tenant;
  private UUID branch;
  private UUID user;

  @BeforeEach
  void createIdentity() {
    clock.now = Instant.parse("2026-10-19T10:00:00Z");
    tenant = UUID.randomUUID();
    branch = UUID.randomUUID();
    user = UUID.randomUUID();
    jdbc.sql("insert into business values (?, 'Test business')").param(tenant).update();
    jdbc.sql("insert into branch values (?, ?, 'Test branch')").params(branch, tenant).update();
    jdbc.sql("insert into app_user values (?, ?, 'Secret name', 'secret-password', true)")
        .params(user, user + "@example.test").update();
  }

  @Test
  void auditProducerCommitsReferenceOnlyEnvelopeAndAcknowledgesOnce() {
    var eventId = append(branch);
    var delivery = outbox.claim(tenant, 10).getFirst();
    assertEquals(eventId, delivery.event().eventId());
    assertEquals(tenant, delivery.event().tenantId());
    assertEquals(branch, delivery.event().branchId());
    assertEquals(1, delivery.attempt());
    assertEquals(clock.instant().plusSeconds(30), delivery.leaseUntil());
    var stored = jdbc.sql("select * from outbox_event where id = ?").param(eventId).query().singleRow();
    var source = jdbc.sql("select * from audit_event where id = ?").param(eventId).query().singleRow();
    assertEquals("BROWSER_CONTEXT_SELECTED", stored.get("EVENT_TYPE"));
    assertEquals(1, stored.get("SCHEMA_VERSION"));
    assertEquals("AUDIT_EVENT", stored.get("AGGREGATE_TYPE"));
    assertEquals(eventId, stored.get("AGGREGATE_ID"));
    assertEquals(source.get("OCCURRED_AT"), stored.get("OCCURRED_AT"));
    assertEquals(source.get("CORRELATION_ID"), delivery.event().correlationId());
    assertFalse(stored.toString().contains("secret-password"));
    assertFalse(stored.toString().contains("Secret name"));
    assertTrue(outbox.claim(tenant, 10).isEmpty());
    assertTrue(outbox.acknowledge(tenant, eventId, delivery.leaseToken()));
    assertFalse(outbox.acknowledge(tenant, eventId, delivery.leaseToken()));
    assertFalse(outbox.fail(tenant, eventId, delivery.leaseToken(), FailureCode.DELIVERY_UNAVAILABLE));
    assertEquals("DELIVERED", state(eventId));
    assertTrue(outbox.claim(tenant, 10).isEmpty());
  }

  @Test
  void rollbackLeavesNeitherAuditNorOutbox() {
    assertThrows(IllegalStateException.class, () -> transactions.executeWithoutResult(status -> {
      audit.appendContextSelection(selection(null));
      throw new IllegalStateException("Caller failed");
    }));
    assertEquals(0, count("outbox_event"));
    assertEquals(0, count("audit_event"));
    assertEquals(0, count("audit_stream"));
  }

  @Test
  void outboxFailureRollsBackAuditEvenWhenCallerCatchesFailure() {
    jdbc.sql("alter table outbox_event add constraint test_storage_failure check (tenant_id <> '" + tenant + "')")
        .update();
    try {
      assertThrows(UnexpectedRollbackException.class, () -> transactions.executeWithoutResult(status ->
          assertThrows(AuditUnavailableException.class, () -> audit.appendContextSelection(selection(branch)))));
      assertEquals(0, count("audit_event"));
      assertEquals(0, count("audit_stream"));
      assertEquals(0, count("outbox_event"));
    } finally {
      jdbc.sql("alter table outbox_event drop constraint test_storage_failure").update();
    }
    append(branch);
    assertEquals(1, count("outbox_event"));
  }

  @Test
  void organizationScopeAndTenantIsolationArePreserved() {
    var eventId = append(null);
    var otherTenant = UUID.randomUUID();
    jdbc.sql("insert into business values (?, 'Other tenant')").param(otherTenant).update();
    assertTrue(outbox.claim(otherTenant, 10).isEmpty());
    var delivery = outbox.claim(tenant, 10).getFirst();
    assertEquals(null, delivery.event().branchId());
    assertFalse(outbox.acknowledge(otherTenant, eventId, delivery.leaseToken()));
    assertFalse(outbox.fail(otherTenant, eventId, delivery.leaseToken(), FailureCode.OWNER_REJECTED));
    assertTrue(outbox.acknowledge(tenant, eventId, delivery.leaseToken()));
  }

  @Test
  void leaseExpiresAtExactBoundaryAndReclaimFencesOldWorker() {
    var eventId = append(branch);
    var first = outbox.claim(tenant, 1).getFirst();
    clock.now = first.leaseUntil();
    assertFalse(outbox.acknowledge(tenant, eventId, first.leaseToken()));
    assertFalse(outbox.fail(tenant, eventId, first.leaseToken(), FailureCode.OWNER_REJECTED));
    var second = outbox.claim(tenant, 1).getFirst();
    assertEquals(first.event(), second.event());
    assertEquals(2, second.attempt());
    assertNotEquals(first.leaseToken(), second.leaseToken());
    assertFalse(outbox.acknowledge(tenant, eventId, first.leaseToken()));
    assertFalse(outbox.fail(tenant, eventId, first.leaseToken(), FailureCode.DELIVERY_UNAVAILABLE));
    assertTrue(outbox.acknowledge(tenant, eventId, second.leaseToken()));
  }

  @Test
  void retryUsesBoundedExponentialDelayAndStopsAtFiveAttempts() {
    var eventId = append(branch);
    for (int attempt = 1; attempt <= 5; attempt++) {
      var delivery = outbox.claim(tenant, 1).getFirst();
      assertEquals(attempt, delivery.attempt());
      assertTrue(outbox.fail(tenant, eventId, delivery.leaseToken(), FailureCode.DELIVERY_UNAVAILABLE));
      if (attempt == 5) {
        assertEquals("DEAD_LETTER", state(eventId));
      } else {
        assertEquals("PENDING", state(eventId));
        var next = jdbc.sql("select next_attempt_at from outbox_event where id = ?").param(eventId)
            .query(OffsetDateTime.class).single().toInstant();
        var delay = Duration.between(clock.instant(), next);
        assertTrue(delay.compareTo(Duration.ofSeconds(1L << attempt)) >= 0);
        assertTrue(delay.compareTo(Duration.ofSeconds((1L << attempt) + 1)) < 0);
        assertTrue(outbox.claim(tenant, 1).isEmpty());
        clock.now = next;
      }
    }
    clock.now = clock.now.plusSeconds(3600);
    assertTrue(outbox.claim(tenant, 100).isEmpty());
    assertEquals("DELIVERY_UNAVAILABLE", jdbc.sql("select failure_code from outbox_event where id = ?")
        .param(eventId).query(String.class).single());
  }

  @Test
  void crashedFinalAttemptBecomesDeadLetterWithoutSixthDelivery() {
    var eventId = append(branch);
    for (int attempt = 1; attempt <= 5; attempt++) {
      var delivery = outbox.claim(tenant, 1).getFirst();
      assertEquals(attempt, delivery.attempt());
      clock.now = delivery.leaseUntil();
    }
    assertTrue(outbox.claim(tenant, 1).isEmpty());
    assertEquals("DEAD_LETTER", state(eventId));
    assertEquals("LEASE_EXPIRED", jdbc.sql("select failure_code from outbox_event where id = ?")
        .param(eventId).query(String.class).single());
  }

  @Test
  void unknownSchemaAndOwnerRejectionAreTerminal() {
    for (var code : new FailureCode[] {FailureCode.UNKNOWN_SCHEMA, FailureCode.OWNER_REJECTED}) {
      var eventId = append(branch);
      var delivery = outbox.claim(tenant, 1).getFirst();
      assertTrue(outbox.fail(tenant, eventId, delivery.leaseToken(), code));
      assertEquals("DEAD_LETTER", state(eventId));
    }
    assertTrue(outbox.claim(tenant, 100).isEmpty());
  }

  @Test
  void claimingIsBoundedAndRejectsInvalidInputs() {
    append(branch);
    append(branch);
    append(branch);
    assertEquals(2, outbox.claim(tenant, 2).size());
    assertEquals(1, outbox.claim(tenant, 2).size());
    assertThrows(IllegalArgumentException.class, () -> outbox.claim(tenant, 0));
    assertThrows(IllegalArgumentException.class, () -> outbox.claim(tenant, 101));
    assertThrows(NullPointerException.class, () -> outbox.claim(null, 1));
  }

  @Test
  void producerRequiresTransactionAndDeliveryOperationsRejectAmbientTransactions() {
    var eventId = UUID.randomUUID();
    var event = new ContextSelectionEvent(eventId, tenant, branch, UUID.randomUUID(), clock.instant());
    assertThrows(IllegalTransactionStateException.class, () -> outbox.appendContextSelection(event));
    assertThrows(IllegalTransactionStateException.class, () -> transactions.execute(status -> outbox.claim(tenant, 1)));
    assertThrows(IllegalTransactionStateException.class, () -> transactions.execute(status ->
        outbox.acknowledge(tenant, eventId, UUID.randomUUID())));
    assertThrows(IllegalTransactionStateException.class, () -> transactions.execute(status ->
        outbox.fail(tenant, eventId, UUID.randomUUID(), FailureCode.DELIVERY_UNAVAILABLE)));
  }

  @Test
  void missingAndMismatchedSourcesFailClosedAndDuplicateAppendRollsBack() {
    var missing = new ContextSelectionEvent(UUID.randomUUID(), tenant, branch, UUID.randomUUID(), clock.instant());
    assertThrows(IllegalArgumentException.class, () -> transactions.executeWithoutResult(status ->
        outbox.appendContextSelection(missing)));
    var eventId = append(branch);
    var delivery = outbox.claim(tenant, 1).getFirst();
    var wrongBranch = new ContextSelectionEvent(eventId, tenant, null,
        delivery.event().correlationId(), clock.instant());
    assertThrows(IllegalArgumentException.class, () -> transactions.executeWithoutResult(status ->
        outbox.appendContextSelection(wrongBranch)));
    var error = assertThrows(OutboxUnavailableException.class, () -> transactions.executeWithoutResult(status ->
        outbox.appendContextSelection(delivery.event())));
    assertEquals("Outbox storage is unavailable", error.getMessage());
    assertEquals(1, count("outbox_event"));
  }

  private ContextSelection selection(UUID selectedBranch) {
    return new ContextSelection(tenant, selectedBranch, user, 0, UUID.randomUUID());
  }

  private UUID append(UUID selectedBranch) {
    return transactions.execute(status -> audit.appendContextSelection(selection(selectedBranch)));
  }

  private String state(UUID eventId) {
    return jdbc.sql("select state from outbox_event where id = ?").param(eventId).query(String.class).single();
  }

  private int count(String table) {
    return jdbc.sql("select count(*) from " + table + " where tenant_id = ?")
        .param(tenant).query(Integer.class).single();
  }

  @TestConfiguration
  static class Configuration {

    @Bean
    TestClock outboxClock() {
      return new TestClock();
    }

    @Bean
    @Primary
    JdbcTransactionalOutbox testOutbox(JdbcClient jdbc, PlatformTransactionManager manager, TestClock clock) {
      return new JdbcTransactionalOutbox(jdbc, manager, clock);
    }
  }

  static class TestClock extends Clock {

    private Instant now = Instant.parse("2026-10-19T10:00:00Z");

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