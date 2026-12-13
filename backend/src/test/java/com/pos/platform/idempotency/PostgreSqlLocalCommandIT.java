package com.pos.platform.idempotency;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pos.PosApplication;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.audit.AuditRecorder.ContextSelection;
import com.pos.platform.idempotency.LocalCommandExecutor.Command;
import com.pos.platform.idempotency.LocalCommandExecutor.IdempotencyConflictException;
import com.pos.platform.idempotency.LocalCommandExecutor.ResultReference;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(classes = PosApplication.class)
@Testcontainers
class PostgreSqlLocalCommandIT {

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
  private LocalCommandExecutor commands;

  @Autowired
  private AuditRecorder audit;

  private UUID user;
  private UUID business;
  private UUID branch;
  private AtomicInteger mutations;
  private AtomicInteger authorizations;

  @BeforeEach
  void createIdentity() {
    user = UUID.randomUUID();
    business = UUID.randomUUID();
    branch = UUID.randomUUID();
    mutations = new AtomicInteger();
    authorizations = new AtomicInteger();
    transactions.executeWithoutResult(status -> {
      jdbc.sql("insert into app_user values (?, ?, 'Test operator', 'unused-test-hash', true)")
          .params(user, user + "@example.test").update();
      jdbc.sql("insert into business values (?, 'Test business')").param(business).update();
      jdbc.sql("insert into branch values (?, ?, 'Test branch')").params(branch, business).update();
      jdbc.sql("insert into app_user_business values (?, ?, 0)").params(user, business).update();
      jdbc.sql("insert into app_user_branch values (?, ?)").params(user, branch).update();
    });
  }

  @Test
  void concurrentIdenticalDeliveriesReturnSameReferenceAndCommitOnlyOnce() throws Exception {
    var command = command(UUID.randomUUID(), "v1:rename:updated");

    var attempts = deliverConcurrently(command, command);

    assertEquals(List.of(new Attempt(expectedResult(), false), new Attempt(expectedResult(), false)), attempts);
    assertEquals(2, authorizations.get());
    assertEquals(1, mutations.get());
    assertCommittedOnce(command);
  }

  @Test
  void concurrentDifferentHashesCommitOneDeliveryAndRejectTheOther() throws Exception {
    var key = UUID.randomUUID();
    var first = command(key, "v1:rename:first");
    var second = command(key, "v1:rename:second");

    var attempts = deliverConcurrently(first, second);

    assertEquals(1L, attempts.stream().filter(Attempt::conflict).count());
    assertEquals(List.of(expectedResult()), attempts.stream()
        .filter(attempt -> !attempt.conflict()).map(Attempt::result).toList());
    assertEquals(2, authorizations.get());
    assertEquals(1, mutations.get());
    assertCommittedOnce(first);
    var winner = attempts.get(0).conflict() ? second : first;
    assertEquals(winner.payloadHash(), jdbc.sql("select payload_hash from command_receipt where tenant_id = ?")
        .param(business).query(String.class).single());
  }

  @Test
  void callbackFailureRollsBackBusinessAuditAndReceiptAndAllowsSameKeyRetry() {
    var command = command(UUID.randomUUID(), "v1:rename:retry");
    var failure = new IllegalStateException("Test callback failure");

    assertSame(failure, assertThrows(IllegalStateException.class,
        () -> transactions.execute(status -> commands.execute(command, this::authorize, () -> {
          mutateAndAppendAudit();
          throw failure;
        }))));

    assertEquals("Test business", businessName());
    assertEquals(0, receiptCount());
    assertEquals(List.of(), auditSequences());
    assertEquals(0, jdbc.sql("select count(*) from audit_stream where tenant_id = ?")
        .param(business).query(Integer.class).single());

    assertEquals(expectedResult(), transactions.execute(status ->
        commands.execute(command, this::authorize, this::mutateAndAppendAudit)));
    assertEquals(expectedResult(), transactions.execute(status ->
        commands.execute(command, this::authorize, this::mutateAndAppendAudit)));

    assertEquals(3, authorizations.get());
    assertEquals(2, mutations.get());
    assertCommittedOnce(command);
  }

  private List<Attempt> deliverConcurrently(Command first, Command second) throws Exception {
    var authorized = new CountDownLatch(2);
    var executor = Executors.newFixedThreadPool(2);
    try {
      var firstDelivery = executor.submit(() -> deliver(first, authorized));
      var secondDelivery = executor.submit(() -> deliver(second, authorized));
      return List.of(firstDelivery.get(15, TimeUnit.SECONDS), secondDelivery.get(15, TimeUnit.SECONDS));
    } finally {
      executor.shutdownNow();
      assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS), "Command deliveries did not terminate");
    }
  }

  private Attempt deliver(Command command, CountDownLatch authorized) {
    try {
      var result = transactions.execute(status -> {
        jdbc.sql("set local lock_timeout = '5s'").update();
        return commands.execute(command, () -> {
          authorize();
          authorized.countDown();
          try {
            assertTrue(authorized.await(10, TimeUnit.SECONDS), "Both deliveries must reach authorization");
          } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Command delivery interrupted", exception);
          }
        }, this::mutateAndAppendAudit);
      });
      return new Attempt(result, false);
    } catch (IdempotencyConflictException exception) {
      return new Attempt(null, true);
    }
  }

  private void authorize() {
    authorizations.incrementAndGet();
    assertEquals(1, jdbc.sql("""
            select count(*) from app_user_business ub
            join app_user_branch ur on ur.user_id = ub.user_id
            join branch b on b.id = ur.branch_id and b.business_id = ub.business_id
            where ub.user_id = ? and ub.business_id = ? and b.id = ?
            """)
        .params(user, business, branch).query(Integer.class).single());
  }

  private ResultReference mutateAndAppendAudit() {
    mutations.incrementAndGet();
    assertEquals(1, jdbc.sql("update business set name = name || ' updated' where id = ?")
        .param(business).update());
    audit.appendContextSelection(new ContextSelection(business, branch, user, 0, UUID.randomUUID()));
    return expectedResult();
  }

  private Command command(UUID key, String payload) {
    return new Command(business, branch, user, "TEST_RENAME_BUSINESS", key,
        "BUSINESS", business, 0, LocalCommandExecutor.hashCanonicalPayload(payload));
  }

  private ResultReference expectedResult() {
    return new ResultReference("BUSINESS", business, 1);
  }

  private void assertCommittedOnce(Command command) {
    assertEquals("Test business updated", businessName());
    assertEquals(List.of(1L), auditSequences());
    assertEquals(1, receiptCount());
    assertEquals(expectedResult(), jdbc.sql("""
            select result_type, result_id, result_version from command_receipt
            where tenant_id = ? and operation = ? and command_key = ? and state = 'SUCCEEDED'
            """)
        .params(business, command.operation(), command.key())
        .query((rs, row) -> new ResultReference(rs.getString("result_type"),
            rs.getObject("result_id", UUID.class), rs.getLong("result_version"))).single());
  }

  private String businessName() {
    return jdbc.sql("select name from business where id = ?").param(business).query(String.class).single();
  }

  private int receiptCount() {
    return jdbc.sql("select count(*) from command_receipt where tenant_id = ?")
        .param(business).query(Integer.class).single();
  }

  private List<Long> auditSequences() {
    return jdbc.sql("select sequence_no from audit_event where tenant_id = ? order by sequence_no")
        .param(business).query(Long.class).list();
  }

  private record Attempt(ResultReference result, boolean conflict) {
  }
}