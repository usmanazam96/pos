package com.pos.platform.outbox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pos.PosApplication;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.audit.AuditRecorder.ContextSelection;
import com.pos.platform.outbox.TransactionalOutbox.ContextSelectionEvent;
import com.pos.platform.outbox.TransactionalOutbox.Delivery;
import com.pos.platform.outbox.TransactionalOutbox.FailureCode;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(classes = PosApplication.class)
@Testcontainers
class PostgreSqlOutboxIT {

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
  private TransactionTemplate transactions;

  @Autowired
  private AuditRecorder audit;

  @Autowired
  private TransactionalOutbox outbox;

  private Identity identity;

  @BeforeEach
  void createIdentity() {
    identity = newIdentity();
  }

  @Test
  void auditAutomaticallyAppendsMatchingOutboxAndClaimCommitsThirtySecondLease() {
    var correlation = UUID.randomUUID();
    var eventId = append(identity, correlation);
    assertEquals(1, jdbc.sql("""
            select count(*) from audit_event a join outbox_event o on o.id = a.id
            where a.id = ? and o.aggregate_id = a.id and o.tenant_id = ?
              and o.branch_id = ? and o.correlation_id = ?
              and o.event_type = 'BROWSER_CONTEXT_SELECTED' and o.schema_version = 1
              and o.aggregate_type = 'AUDIT_EVENT' and o.aggregate_version = 1
              and o.state = 'PENDING' and o.attempt_count = 0
            """)
        .params(eventId, identity.tenant(), identity.branch(), correlation).query(Integer.class).single());

    var before = databaseNow();
    var delivery = onlyClaim(identity);
    var after = databaseNow();

    assertEquals(eventId, delivery.event().eventId());
    assertEquals(identity.tenant(), delivery.event().tenantId());
    assertEquals(identity.branch(), delivery.event().branchId());
    assertEquals(correlation, delivery.event().correlationId());
    assertEquals(jdbc.sql("select occurred_at from outbox_event where id = ?")
        .param(eventId).query(OffsetDateTime.class).single().toInstant(), delivery.event().occurredAt());
    assertNotNull(delivery.leaseToken());
    assertEquals(1, delivery.attempt());
    assertFalse(delivery.leaseUntil().isBefore(before.plusSeconds(30)));
    assertFalse(delivery.leaseUntil().isAfter(after.plusSeconds(30)));
    assertEquals("LEASED", state(eventId));
    assertEquals(delivery.leaseToken(), jdbc.sql("select lease_token from outbox_event where id = ?")
        .param(eventId).query(UUID.class).single());
    assertTrue(outbox.claim(identity.tenant(), 1).isEmpty());
  }

  @Test
  void rollsBackAuditAndOutboxTogether() {
    var correlation = UUID.randomUUID();
    transactions.executeWithoutResult(status -> {
      var eventId = audit.appendContextSelection(new ContextSelection(
          identity.tenant(), identity.branch(), identity.actor(), 0, correlation));
      assertEquals("PENDING", state(eventId));
      status.setRollbackOnly();
    });

    assertEquals(0, jdbc.sql("select count(*) from audit_event where tenant_id = ?")
        .param(identity.tenant()).query(Integer.class).single());
    assertEquals(0, jdbc.sql("select count(*) from outbox_event where tenant_id = ?")
        .param(identity.tenant()).query(Integer.class).single());
    assertTrue(outbox.claim(identity.tenant(), 1).isEmpty());
  }

  @Test
  void appendRequiresTransactionAndWorkerOperationsRejectAmbientTransactions() {
    var event = new ContextSelectionEvent(UUID.randomUUID(), identity.tenant(), identity.branch(),
        UUID.randomUUID(), Instant.now());
    assertThrows(IllegalTransactionStateException.class, () -> outbox.appendContextSelection(event));
    assertEquals(0, jdbc.sql("select count(*) from outbox_event where tenant_id = ?")
        .param(identity.tenant()).query(Integer.class).single());

    var eventId = append(identity);
    transactions.executeWithoutResult(status ->
        assertThrows(RuntimeException.class, () -> outbox.claim(identity.tenant(), 1)));
    assertEquals("PENDING", state(eventId));
    var delivery = onlyClaim(identity);
    transactions.executeWithoutResult(status ->
        assertThrows(RuntimeException.class, () -> outbox.acknowledge(
            identity.tenant(), eventId, delivery.leaseToken())));
    transactions.executeWithoutResult(status ->
        assertThrows(RuntimeException.class, () -> outbox.fail(
            identity.tenant(), eventId, delivery.leaseToken(), FailureCode.DELIVERY_UNAVAILABLE)));
    assertEquals("LEASED", state(eventId));
    assertTrue(outbox.acknowledge(identity.tenant(), eventId, delivery.leaseToken()));
  }

  @Test
  void validatesClaimLimitsWithoutConsumingEvents() {
    var eventId = append(identity);
    assertThrows(IllegalArgumentException.class, () -> outbox.claim(identity.tenant(), 0));
    assertThrows(IllegalArgumentException.class, () -> outbox.claim(identity.tenant(), -1));
    assertThrows(IllegalArgumentException.class, () -> outbox.claim(identity.tenant(), 101));
    assertEquals("PENDING", state(eventId));
    assertEquals(List.of(eventId), outbox.claim(identity.tenant(), 100).stream()
        .map(delivery -> delivery.event().eventId()).toList());
  }

  @Test
  void concurrentClaimersOwnDisjointLeases() throws Exception {
    var first = append(identity);
    var second = append(identity);
    var ready = new CountDownLatch(2);
    var start = new CountDownLatch(1);
    var executor = Executors.newFixedThreadPool(2);
    try {
      var firstClaim = executor.submit(() -> {
        ready.countDown();
        await(start);
        return onlyClaim(identity);
      });
      var secondClaim = executor.submit(() -> {
        ready.countDown();
        await(start);
        return onlyClaim(identity);
      });
      assertTrue(ready.await(5, TimeUnit.SECONDS));
      start.countDown();
      var firstDelivery = firstClaim.get(10, TimeUnit.SECONDS);
      var secondDelivery = secondClaim.get(10, TimeUnit.SECONDS);
      assertEquals(Set.of(first, second), Set.of(
          firstDelivery.event().eventId(), secondDelivery.event().eventId()));
      assertNotEquals(firstDelivery.leaseToken(), secondDelivery.leaseToken());
      assertTrue(outbox.claim(identity.tenant(), 100).isEmpty());
      assertTrue(outbox.acknowledge(identity.tenant(), firstDelivery.event().eventId(), firstDelivery.leaseToken()));
      assertTrue(outbox.acknowledge(identity.tenant(), secondDelivery.event().eventId(), secondDelivery.leaseToken()));
    } finally {
      start.countDown();
      stop(executor);
    }
  }

  @Test
  void skipsLockedFirstRowWithoutWaitingForItsTransaction() throws Exception {
    var first = append(identity);
    var second = append(identity);
    jdbc.sql("update outbox_event set next_attempt_at = current_timestamp - interval '2 seconds' where id = ?")
        .param(first).update();
    jdbc.sql("update outbox_event set next_attempt_at = current_timestamp - interval '1 second' where id = ?")
        .param(second).update();
    var locked = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var executor = Executors.newFixedThreadPool(2);
    try {
      var holder = executor.submit(() -> transactions.executeWithoutResult(status -> {
        jdbc.sql("set local statement_timeout = '5s'").update();
        jdbc.sql("select id from outbox_event where tenant_id = ? and id = ? for update")
            .params(identity.tenant(), first).query(UUID.class).single();
        locked.countDown();
        await(release);
      }));
      assertTrue(locked.await(5, TimeUnit.SECONDS));
      var claim = executor.submit(() -> onlyClaim(identity));
      var delivery = claim.get(5, TimeUnit.SECONDS);
      assertEquals(second, delivery.event().eventId());
      assertEquals("PENDING", state(first));
      release.countDown();
      holder.get(5, TimeUnit.SECONDS);
      assertEquals(first, onlyClaim(identity).event().eventId());
    } finally {
      release.countDown();
      stop(executor);
    }
  }

  @Test
  void expiredLeaseRejectsOldWorkerAndReclaimsWithNewToken() {
    var eventId = append(identity);
    var old = onlyClaim(identity);
    expire(eventId);
    assertFalse(outbox.acknowledge(identity.tenant(), eventId, old.leaseToken()));
    assertFalse(outbox.fail(identity.tenant(), eventId, old.leaseToken(), FailureCode.DELIVERY_UNAVAILABLE));
    assertEquals("LEASED", state(eventId));

    var renewed = onlyClaim(identity);
    assertEquals(old.event(), renewed.event());
    assertEquals(2, renewed.attempt());
    assertNotEquals(old.leaseToken(), renewed.leaseToken());
    assertFalse(outbox.acknowledge(identity.tenant(), eventId, old.leaseToken()));
    assertFalse(outbox.fail(identity.tenant(), eventId, old.leaseToken(), FailureCode.OWNER_REJECTED));
    assertTrue(outbox.acknowledge(identity.tenant(), eventId, renewed.leaseToken()));
    assertFalse(outbox.acknowledge(identity.tenant(), eventId, renewed.leaseToken()));
    assertFalse(outbox.fail(identity.tenant(), eventId, renewed.leaseToken(), FailureCode.DELIVERY_UNAVAILABLE));
    assertEquals("DELIVERED", state(eventId));
    assertEquals(1, jdbc.sql("""
            select count(*) from outbox_event where id = ? and delivered_at is not null
              and lease_token is null and lease_until is null
            """).param(eventId).query(Integer.class).single());
  }

  @Test
  void isolatesClaimsAcknowledgementsAndFailuresByTenant() {
    var other = newIdentity();
    var eventId = append(identity);
    var otherEventId = append(other);
    var delivery = onlyClaim(identity);
    assertEquals(eventId, delivery.event().eventId());
    assertEquals("PENDING", state(otherEventId));
    assertFalse(outbox.acknowledge(other.tenant(), eventId, delivery.leaseToken()));
    assertFalse(outbox.fail(other.tenant(), eventId, delivery.leaseToken(), FailureCode.OWNER_REJECTED));
    assertFalse(outbox.acknowledge(identity.tenant(), eventId, UUID.randomUUID()));
    assertFalse(outbox.fail(identity.tenant(), eventId, UUID.randomUUID(), FailureCode.UNKNOWN_SCHEMA));
    assertEquals("LEASED", state(eventId));
    assertTrue(outbox.claim(identity.tenant(), 100).isEmpty());
    assertEquals(otherEventId, onlyClaim(other).event().eventId());
    assertTrue(outbox.acknowledge(identity.tenant(), eventId, delivery.leaseToken()));
  }

  @Test
  void unavailableDeliverySchedulesRetryBeforeBecomingClaimableAgain() {
    var eventId = append(identity);
    var delivery = onlyClaim(identity);
    var before = databaseNow();
    assertTrue(outbox.fail(identity.tenant(), eventId, delivery.leaseToken(), FailureCode.DELIVERY_UNAVAILABLE));
    assertEquals("PENDING", state(eventId));
    assertEquals("DELIVERY_UNAVAILABLE", failureCode(eventId));
    assertTrue(jdbc.sql("select next_attempt_at from outbox_event where id = ?")
        .param(eventId).query(OffsetDateTime.class).single().toInstant().isAfter(before));
    assertTrue(outbox.claim(identity.tenant(), 1).isEmpty());
    assertFalse(outbox.fail(identity.tenant(), eventId, delivery.leaseToken(), FailureCode.DELIVERY_UNAVAILABLE));
    jdbc.sql("update outbox_event set next_attempt_at = current_timestamp - interval '1 second' where id = ?")
        .param(eventId).update();
    var retried = onlyClaim(identity);
    assertEquals(eventId, retried.event().eventId());
    assertEquals(2, retried.attempt());
    assertNotEquals(delivery.leaseToken(), retried.leaseToken());
  }

  @Test
  void unknownSchemaAndOwnerRejectionDeadLetterPermanently() {
    for (var code : List.of(FailureCode.UNKNOWN_SCHEMA, FailureCode.OWNER_REJECTED)) {
      var eventId = append(identity);
      var delivery = onlyClaim(identity);
      assertTrue(outbox.fail(identity.tenant(), eventId, delivery.leaseToken(), code));
      assertDeadLetter(eventId, code.name());
      assertFalse(outbox.acknowledge(identity.tenant(), eventId, delivery.leaseToken()));
      assertFalse(outbox.fail(identity.tenant(), eventId, delivery.leaseToken(), code));
      assertTrue(outbox.claim(identity.tenant(), 100).isEmpty());
    }
  }

  @Test
  void expiredFifthLeaseDeadLettersRatherThanClaimingSixthAttempt() {
    var eventId = append(identity);
    var delivery = onlyClaim(identity);
    jdbc.sql("""
            update outbox_event set attempt_count = 5,
              lease_until = current_timestamp - interval '1 second' where id = ?
            """).param(eventId).update();

    assertTrue(outbox.claim(identity.tenant(), 100).isEmpty());
    assertDeadLetter(eventId, "LEASE_EXPIRED");
    assertEquals(5, jdbc.sql("select attempt_count from outbox_event where id = ?")
        .param(eventId).query(Integer.class).single());
    assertFalse(outbox.acknowledge(identity.tenant(), eventId, delivery.leaseToken()));
    assertFalse(outbox.fail(identity.tenant(), eventId, delivery.leaseToken(), FailureCode.DELIVERY_UNAVAILABLE));
  }

  @Test
  void unavailableFifthAttemptDeadLettersInsteadOfSchedulingRetry() {
    var eventId = append(identity);
    jdbc.sql("update outbox_event set attempt_count = 4 where id = ?").param(eventId).update();
    var delivery = onlyClaim(identity);
    assertEquals(5, delivery.attempt());
    assertTrue(outbox.fail(identity.tenant(), eventId, delivery.leaseToken(), FailureCode.DELIVERY_UNAVAILABLE));
    assertDeadLetter(eventId, "DELIVERY_UNAVAILABLE");
    assertTrue(outbox.claim(identity.tenant(), 100).isEmpty());
  }

  private Identity newIdentity() {
    var fixture = new Identity(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
    transactions.executeWithoutResult(status -> {
      jdbc.sql("insert into app_user values (?, ?, 'Test operator', 'unused-test-hash', true)")
          .params(fixture.actor(), fixture.actor() + "@example.test").update();
      jdbc.sql("insert into business values (?, 'Test business')").param(fixture.tenant()).update();
      jdbc.sql("insert into branch values (?, ?, 'Test branch')").params(fixture.branch(), fixture.tenant()).update();
      jdbc.sql("insert into app_user_business values (?, ?, 0)").params(fixture.actor(), fixture.tenant()).update();
      jdbc.sql("insert into app_user_branch values (?, ?)").params(fixture.actor(), fixture.branch()).update();
    });
    return fixture;
  }

  private UUID append(Identity fixture) {
    return append(fixture, UUID.randomUUID());
  }

  private UUID append(Identity fixture, UUID correlation) {
    return transactions.execute(status -> audit.appendContextSelection(new ContextSelection(
        fixture.tenant(), fixture.branch(), fixture.actor(), 0, correlation)));
  }

  private Delivery onlyClaim(Identity fixture) {
    var deliveries = outbox.claim(fixture.tenant(), 1);
    assertEquals(1, deliveries.size());
    return deliveries.get(0);
  }

  private Instant databaseNow() {
    return jdbc.sql("select current_timestamp").query(OffsetDateTime.class).single().toInstant();
  }

  private String state(UUID eventId) {
    return jdbc.sql("select state from outbox_event where id = ?").param(eventId).query(String.class).single();
  }

  private String failureCode(UUID eventId) {
    return jdbc.sql("select failure_code from outbox_event where id = ?").param(eventId).query(String.class).single();
  }

  private void expire(UUID eventId) {
    jdbc.sql("update outbox_event set lease_until = current_timestamp - interval '1 second' where id = ?")
        .param(eventId).update();
  }

  private void assertDeadLetter(UUID eventId, String code) {
    assertEquals("DEAD_LETTER", state(eventId));
    assertEquals(code, failureCode(eventId));
    assertEquals(1, jdbc.sql("""
            select count(*) from outbox_event where id = ?
              and lease_token is null and lease_until is null and delivered_at is null
            """).param(eventId).query(Integer.class).single());
  }

  private static void await(CountDownLatch latch) {
    try {
      assertTrue(latch.await(15, TimeUnit.SECONDS));
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while coordinating outbox workers", exception);
    }
  }

  private static void stop(ExecutorService executor) throws InterruptedException {
    executor.shutdownNow();
    assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
  }

  private record Identity(UUID tenant, UUID branch, UUID actor) {}
}