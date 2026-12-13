package com.pos.platform.idempotency;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

import com.pos.PosApplication;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.audit.AuditRecorder.ContextSelection;
import com.pos.platform.idempotency.LocalCommandExecutor.Command;
import com.pos.platform.idempotency.LocalCommandExecutor.CommandStorageUnavailableException;
import com.pos.platform.idempotency.LocalCommandExecutor.IdempotencyConflictException;
import com.pos.platform.idempotency.LocalCommandExecutor.ResultReference;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(classes = PosApplication.class, properties =
    "spring.datasource.url=jdbc:h2:mem:command-tests;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
@ActiveProfiles("test")
class LocalCommandExecutorTest {

  @Autowired
  private LocalCommandExecutor commands;

  @Autowired
  private AuditRecorder audit;

  @Autowired
  private JdbcClient jdbc;

  @Autowired
  private TransactionTemplate transactions;

  private UUID tenant;
  private UUID branch;
  private UUID user;
  private Command command;

  @BeforeEach
  void createIdentity() {
    tenant = UUID.randomUUID();
    branch = UUID.randomUUID();
    user = UUID.randomUUID();
    jdbc.sql("insert into business values (?, 'Before command')").param(tenant).update();
    jdbc.sql("insert into branch values (?, ?, 'Test branch')").params(branch, tenant).update();
    jdbc.sql("insert into app_user values (?, ?, 'Test user', 'unused', true)")
        .params(user, user + "@example.test").update();
    command = new Command(tenant, branch, user, "TEST_UPDATE", UUID.randomUUID(), "BUSINESS", tenant, 0,
        LocalCommandExecutor.hashCanonicalPayload("v1:reviewed-test-input"));
  }

  @Test
  void responseLossRetryReauthorizesAndReturnsOriginalReferenceWithoutRepeatingMutation() {
    var authorizations = new AtomicInteger();
    var first = transactions.execute(status -> commands.execute(command, authorizations::incrementAndGet,
        this::mutate));
    var replay = transactions.execute(status -> commands.execute(command, authorizations::incrementAndGet,
        () -> fail("Replay must not execute mutation")));

    assertEquals(first, replay);
    assertEquals(2, authorizations.get());
    assertEquals(1, receiptCount());
    assertEquals(1, auditCount());
    assertEquals("After command", businessName());
    assertEquals(1, jdbc.sql("select count(*) from outbox_event where tenant_id = ?")
        .param(tenant).query(Integer.class).single());
    var stored = jdbc.sql("select * from command_receipt where tenant_id = ?")
        .param(tenant).query().singleRow();
    assertEquals("SUCCEEDED", stored.get("STATE"));
    assertEquals(command.payloadHash(), stored.get("PAYLOAD_HASH"));
    assertFalse(stored.toString().contains("v1:reviewed-test-input"));
  }

  @Test
  void revokedPermissionDeniesReplayBeforeReturningAReceipt() {
    transactions.execute(status -> commands.execute(command, () -> {}, this::mutate));
    assertThrows(AccessDeniedException.class, () -> transactions.execute(status -> commands.execute(command,
        () -> { throw new AccessDeniedException("Test revocation"); },
        () -> fail("Denied replay must not mutate"))));
    assertEquals(1, receiptCount());
    assertEquals(1, auditCount());
  }

  @Test
  void deniedInitialCommandDoesNotMutateOrCreateEvidence() {
    assertThrows(AccessDeniedException.class, () -> transactions.execute(status -> commands.execute(command,
        () -> { throw new AccessDeniedException("Test denial"); }, this::mutate)));
    assertEquals(0, receiptCount());
    assertEquals(0, auditCount());
    assertEquals("Before command", businessName());
  }

  @Test
  void sameKeyBindsPayloadActorBranchAndSourceRevision() {
    transactions.execute(status -> commands.execute(command, () -> {}, this::mutate));
    var changedInputs = List.of(
        new Command(tenant, branch, user, command.operation(), command.key(), "BUSINESS", tenant, 0,
            LocalCommandExecutor.hashCanonicalPayload("changed")),
        new Command(tenant, null, user, command.operation(), command.key(), "BUSINESS", tenant, 0,
            command.payloadHash()),
        new Command(tenant, branch, UUID.randomUUID(), command.operation(), command.key(), "BUSINESS", tenant, 0,
            command.payloadHash()),
        new Command(tenant, branch, user, command.operation(), command.key(), "BRANCH", tenant, 0,
            command.payloadHash()),
        new Command(tenant, branch, user, command.operation(), command.key(), "BUSINESS", UUID.randomUUID(), 0,
            command.payloadHash()),
        new Command(tenant, branch, user, command.operation(), command.key(), "BUSINESS", tenant, 1,
            command.payloadHash()));
    for (var changed : changedInputs) {
      assertThrows(IdempotencyConflictException.class, () -> transactions.execute(status ->
          commands.execute(changed, () -> {}, () -> fail("Conflict must not execute mutation"))));
    }
    assertEquals(1, receiptCount());
    assertEquals(1, auditCount());
  }

  @Test
  void keyNamespaceIsTenantAndOperationNotGlobal() {
    transactions.execute(status -> commands.execute(command, () -> {}, this::mutate));
    var otherOperation = new Command(tenant, null, user, "OTHER_ACTION", command.key(), "BUSINESS", tenant, 0,
        command.payloadHash());
    var otherTenant = UUID.randomUUID();
    jdbc.sql("insert into business values (?, 'Other business')").param(otherTenant).update();
    var otherScope = new Command(otherTenant, null, user, command.operation(), command.key(), "BUSINESS",
        otherTenant, 0, command.payloadHash());
    var result = new ResultReference("BUSINESS", otherTenant, 1);
    assertEquals(result, transactions.execute(status -> commands.execute(otherOperation, () -> {}, () -> result)));
    assertEquals(result, transactions.execute(status -> commands.execute(otherScope, () -> {}, () -> result)));
    assertEquals(2, receiptCount());
    assertEquals(1, jdbc.sql("select count(*) from command_receipt where tenant_id = ?")
        .param(otherTenant).query(Integer.class).single());
  }

  @Test
  void callbackFailureRollsBackBusinessAuditAndReceiptThenAllowsSameKeyRetry() {
    assertThrows(IllegalStateException.class, () -> transactions.execute(status -> commands.execute(command,
        () -> {}, () -> {
          mutate();
          throw new IllegalStateException("Test failure");
        })));
    assertRolledBack();
    transactions.execute(status -> commands.execute(command, () -> {}, this::mutate));
    assertEquals(1, receiptCount());
    assertEquals(1, auditCount());
  }

  @Test
  void failureAfterExecutionRollsBackReceiptWithOwningTransaction() {
    assertThrows(IllegalStateException.class, () -> transactions.executeWithoutResult(status -> {
      commands.execute(command, () -> {}, this::mutate);
      throw new IllegalStateException("Test failure after receipt");
    }));
    assertRolledBack();
  }

  @Test
  void receiptInsertFailureRollsBackMutationEvenIfCallerCatchesIt() {
    var invalidActor = new Command(tenant, branch, UUID.randomUUID(), command.operation(), command.key(),
        "BUSINESS", tenant, 0, command.payloadHash());
    assertThrows(UnexpectedRollbackException.class, () -> transactions.executeWithoutResult(status -> {
      var failure = assertThrows(CommandStorageUnavailableException.class,
          () -> commands.execute(invalidActor, () -> {}, this::mutate));
      assertEquals("Command receipt storage is unavailable", failure.getMessage());
    }));
    assertRolledBack();
  }

  @Test
  void databaseRejectsForeignTenantBranchAndRollsBackMutation() {
    var foreignTenant = UUID.randomUUID();
    var foreignBranch = UUID.randomUUID();
    jdbc.sql("insert into business values (?, 'Foreign')").param(foreignTenant).update();
    jdbc.sql("insert into branch values (?, ?, 'Foreign branch')").params(foreignBranch, foreignTenant).update();
    var invalidScope = new Command(tenant, foreignBranch, user, command.operation(), command.key(),
        "BUSINESS", tenant, 0, command.payloadHash());
    assertThrows(CommandStorageUnavailableException.class, () -> transactions.execute(status ->
        commands.execute(invalidScope, () -> {}, this::mutate)));
    assertRolledBack();
  }

  @Test
  void requiresExistingTransactionAndNonNullResult() {
    assertThrows(IllegalTransactionStateException.class, () -> commands.execute(command, () -> {}, this::mutate));
    assertThrows(NullPointerException.class, () -> transactions.execute(status -> commands.execute(command,
        () -> {}, () -> { mutate(); return null; })));
    assertRolledBack();
  }

  @Test
  void validatesCommandMetadataAndStableUtf8Hash() {
    assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
        LocalCommandExecutor.hashCanonicalPayload(""));
    assertEquals(64, LocalCommandExecutor.hashCanonicalPayload("اردو").length());
    assertThrows(IllegalArgumentException.class, () -> new Command(tenant, branch, user, "bad operation",
        command.key(), "BUSINESS", tenant, 0, command.payloadHash()));
    assertThrows(IllegalArgumentException.class, () -> new Command(tenant, branch, user, command.operation(),
        command.key(), "BUSINESS", tenant, -1, command.payloadHash()));
    assertThrows(IllegalArgumentException.class, () -> new Command(tenant, branch, user, command.operation(),
        command.key(), "BUSINESS", tenant, 0, "not-a-hash"));
    assertThrows(NullPointerException.class, () -> new Command(null, branch, user, command.operation(),
        command.key(), "BUSINESS", tenant, 0, command.payloadHash()));
    assertThrows(IllegalArgumentException.class, () -> new ResultReference("BUSINESS", tenant, -1));
  }

  private ResultReference mutate() {
    jdbc.sql("update business set name = 'After command' where id = ?").param(tenant).update();
    audit.appendContextSelection(new ContextSelection(tenant, branch, user, 0, UUID.randomUUID()));
    return new ResultReference("BUSINESS", tenant, 1);
  }

  private void assertRolledBack() {
    assertEquals("Before command", businessName());
    assertEquals(0, receiptCount());
    assertEquals(0, auditCount());
    assertEquals(0, jdbc.sql("select count(*) from outbox_event where tenant_id = ?")
        .param(tenant).query(Integer.class).single());
  }

  private String businessName() {
    return jdbc.sql("select name from business where id = ?").param(tenant).query(String.class).single();
  }

  private int receiptCount() {
    return jdbc.sql("select count(*) from command_receipt where tenant_id = ?")
        .param(tenant).query(Integer.class).single();
  }

  private int auditCount() {
    return jdbc.sql("select count(*) from audit_event where tenant_id = ?")
        .param(tenant).query(Integer.class).single();
  }
}