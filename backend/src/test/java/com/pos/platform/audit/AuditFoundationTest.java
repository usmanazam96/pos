package com.pos.platform.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pos.PosApplication;
import com.pos.access.application.BrowserSessionService;
import com.pos.access.application.CredentialAuthenticationService.AuthenticatedUser;
import com.pos.platform.audit.AuditRecorder.AuditUnavailableException;
import com.pos.platform.audit.AuditRecorder.ContextSelection;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(classes = PosApplication.class, properties =
    "spring.datasource.url=jdbc:h2:mem:audit-tests;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE")
@ActiveProfiles("test")
class AuditFoundationTest {

  @Autowired
  private JdbcClient jdbc;

  @Autowired
  private AuditRecorder recorder;

  @Autowired
  private BrowserSessionService sessions;

  @Autowired
  private TransactionTemplate transactions;

  private UUID user;
  private UUID tenant;
  private UUID branch;

  @BeforeEach
  void createIdentity() {
    user = UUID.randomUUID();
    tenant = UUID.randomUUID();
    branch = UUID.randomUUID();
    jdbc.sql("insert into app_user values (?, ?, 'Secret display name', 'secret-password-hash', true)")
        .params(user, user + "@example.test").update();
    jdbc.sql("insert into business values (?, 'Test business')").param(tenant).update();
    jdbc.sql("insert into branch values (?, ?, 'Test branch')").params(branch, tenant).update();
    jdbc.sql("insert into app_user_business values (?, ?, 7)").params(user, tenant).update();
    jdbc.sql("insert into app_user_branch values (?, ?)").params(user, branch).update();
  }

  @Test
  void contextSelectionCommitsAttributedAllowlistedEvidenceWithoutSessionSecrets() {
    var session = createSession();
    var selected = sessions.switchContext(session.sessionId(), tenant, branch);
    var event = jdbc.sql("select * from audit_event where tenant_id = ?")
        .param(tenant).query().singleRow();

    assertEquals(tenant, event.get("TENANT_ID"));
    assertEquals(branch, event.get("BRANCH_ID"));
    assertEquals(user, event.get("ACTOR_ID"));
    assertEquals("USER", event.get("ACTOR_TYPE"));
    assertEquals("BRANCH", event.get("SCOPE_KIND"));
    assertEquals(7L, event.get("AUTHORIZATION_EPOCH"));
    assertEquals("BROWSER_CONTEXT_SELECTED", event.get("ACTION"));
    assertEquals("BUSINESS", event.get("TARGET_TYPE"));
    assertEquals(tenant, event.get("TARGET_ID"));
    assertEquals("SUCCESS", event.get("OUTCOME"));
    assertEquals("BROWSER", event.get("CHANNEL"));
    assertEquals(1, event.get("SCHEMA_VERSION"));
    assertEquals(1L, event.get("SEQUENCE_NO"));
    assertTrue(event.get("ID") instanceof UUID);
    assertTrue(event.get("CORRELATION_ID") instanceof UUID);
    assertTrue(event.get("OCCURRED_AT") instanceof OffsetDateTime);
    assertEquals(event.get("OCCURRED_AT"), event.get("INGESTED_AT"));
    var serialized = event.toString();
    for (var secret : new String[] {session.sessionId(), session.csrfToken(),
        selected.sessionId(), selected.csrfToken(), "Secret display name", "secret-password-hash"}) {
      assertFalse(serialized.contains(secret));
    }
    assertTrue(sessions.recoverAuthenticatedSession(session.sessionId()).isEmpty());
    assertTrue(sessions.recoverAuthenticatedSession(selected.sessionId()).isPresent());
    var outbox = jdbc.sql("select * from outbox_event where tenant_id = ?")
        .param(tenant).query().singleRow();
    assertEquals(event.get("ID"), outbox.get("AGGREGATE_ID"));
    assertEquals(event.get("CORRELATION_ID"), outbox.get("CORRELATION_ID"));
    assertEquals("PENDING", outbox.get("STATE"));
    for (var secret : new String[] {session.sessionId(), session.csrfToken(),
        selected.sessionId(), selected.csrfToken(), "Secret display name", "secret-password-hash"}) {
      assertFalse(outbox.toString().contains(secret));
    }
  }

  @Test
  void outboxFailureRollsBackContextRotationAndAuditThenAllowsRetry() {
    var session = createSession();
    jdbc.sql("alter table outbox_event add constraint test_session_outbox_failure check (tenant_id <> '" + tenant + "')")
        .update();
    try {
      var failure = assertThrows(AuditUnavailableException.class,
          () -> sessions.switchContext(session.sessionId(), tenant, branch));
      assertEquals("Audit storage is unavailable", failure.getMessage());
      assertTrue(sessions.recoverAuthenticatedSession(session.sessionId()).isPresent());
      assertEquals(0, eventCount());
      assertEquals(0, jdbc.sql("select count(*) from outbox_event where tenant_id = ?")
          .param(tenant).query(Integer.class).single());
    } finally {
      jdbc.sql("alter table outbox_event drop constraint test_session_outbox_failure").update();
    }
    sessions.switchContext(session.sessionId(), tenant, branch);
    assertEquals(1, eventCount());
    assertEquals(1, jdbc.sql("select count(*) from outbox_event where tenant_id = ?")
        .param(tenant).query(Integer.class).single());
  }

  @Test
  void organizationSelectionHasExplicitNullBranchAndMonotonicSequence() {
    var selected = sessions.switchContext(createSession().sessionId(), tenant, branch);
    sessions.switchContext(selected.sessionId(), tenant, null);

    assertEquals(2L, jdbc.sql("select last_sequence from audit_stream where tenant_id = ?")
        .param(tenant).query(Long.class).single());
    assertEquals("ORGANIZATION", jdbc.sql(
            "select scope_kind from audit_event where tenant_id = ? and sequence_no = 2 and branch_id is null")
        .param(tenant).query(String.class).single());
    assertThrows(BrowserSessionService.SessionRotatedException.class,
        () -> sessions.switchContext(selected.sessionId(), tenant, branch));
    assertEquals(2, eventCount());
  }

  @Test
  void forbiddenSelectionDoesNotCreateSuccessEvidenceOrRotateSession() {
    var foreignTenant = UUID.randomUUID();
    jdbc.sql("insert into business values (?, 'Foreign')").param(foreignTenant).update();
    var session = createSession();

    assertThrows(BrowserSessionService.ContextForbiddenException.class,
        () -> sessions.switchContext(session.sessionId(), foreignTenant, null));
    assertEquals(0, eventCount());
    assertTrue(sessions.recoverAuthenticatedSession(session.sessionId()).isPresent());
    assertEquals(0, jdbc.sql("select count(*) from audit_event where tenant_id = ?")
        .param(foreignTenant).query(Integer.class).single());
  }

  @Test
  void auditStorageFailureRollsBackRotationAndReplacementSession() {
    var session = createSession();
    jdbc.sql("insert into audit_stream values (?, ?)").params(tenant, Long.MAX_VALUE).update();

    assertThrows(AuditUnavailableException.class,
        () -> sessions.switchContext(session.sessionId(), tenant, branch));

    assertTrue(sessions.recoverAuthenticatedSession(session.sessionId()).isPresent());
    assertEquals(1, jdbc.sql("select count(*) from browser_session where user_id = ?")
        .param(user).query(Integer.class).single());
    assertEquals(0, eventCount());
    assertEquals(Long.MAX_VALUE, jdbc.sql("select last_sequence from audit_stream where tenant_id = ?")
        .param(tenant).query(Long.class).single());
  }

  @Test
  void callerFailureRollsBackAuditAndSequenceWithoutLeavingAGap() {
    assertThrows(IllegalStateException.class, () -> transactions.executeWithoutResult(status -> {
      recorder.appendContextSelection(selection(branch));
      throw new IllegalStateException("Test failure after audit append");
    }));
    assertEquals(0, eventCount());
    assertEquals(0, jdbc.sql("select count(*) from audit_stream where tenant_id = ?")
        .param(tenant).query(Integer.class).single());

    transactions.executeWithoutResult(status -> recorder.appendContextSelection(selection(branch)));
    assertEquals(1L, jdbc.sql("select sequence_no from audit_event where tenant_id = ?")
        .param(tenant).query(Long.class).single());
  }

  @Test
  void recorderRequiresAnExistingTransaction() {
    assertThrows(IllegalTransactionStateException.class,
        () -> recorder.appendContextSelection(selection(branch)));
    assertEquals(0, eventCount());
  }

  @Test
  void databaseRejectsForeignTenantBranchAndRollsBackSequence() {
    var foreignTenant = UUID.randomUUID();
    var foreignBranch = UUID.randomUUID();
    jdbc.sql("insert into business values (?, 'Foreign')").param(foreignTenant).update();
    jdbc.sql("insert into branch values (?, ?, 'Foreign branch')").params(foreignBranch, foreignTenant).update();

    assertThrows(AuditUnavailableException.class, () -> transactions.executeWithoutResult(
        status -> recorder.appendContextSelection(selection(foreignBranch))));
    assertEquals(0, eventCount());
    transactions.executeWithoutResult(status -> recorder.appendContextSelection(selection(branch)));
    assertEquals(1L, jdbc.sql("select sequence_no from audit_event where tenant_id = ?")
        .param(tenant).query(Long.class).single());
  }

  @Test
  void streamsAreTenantLocal() {
    transactions.executeWithoutResult(status -> recorder.appendContextSelection(selection(branch)));
    var otherTenant = UUID.randomUUID();
    jdbc.sql("insert into business values (?, 'Other')").param(otherTenant).update();
    jdbc.sql("insert into app_user_business values (?, ?, 0)").params(user, otherTenant).update();
    sessions.switchContext(createSession().sessionId(), otherTenant, null);

    assertEquals(1L, jdbc.sql("select sequence_no from audit_event where tenant_id = ?")
        .param(otherTenant).query(Long.class).single());
    assertEquals(1, eventCount());
  }

  @Test
  void rejectsMissingAttributionAndInvalidEpoch() {
    assertThrows(NullPointerException.class, () -> new ContextSelection(null, branch, user, 0, UUID.randomUUID()));
    assertThrows(NullPointerException.class, () -> new ContextSelection(tenant, branch, null, 0, UUID.randomUUID()));
    assertThrows(NullPointerException.class, () -> new ContextSelection(tenant, branch, user, 0, null));
    assertThrows(IllegalArgumentException.class, () -> new ContextSelection(tenant, branch, user, -1, UUID.randomUUID()));
  }

  private ContextSelection selection(UUID selectedBranch) {
    return new ContextSelection(tenant, selectedBranch, user, 7, UUID.randomUUID());
  }

  private int eventCount() {
    return jdbc.sql("select count(*) from audit_event where tenant_id = ?")
        .param(tenant).query(Integer.class).single();
  }

  private BrowserSessionService.AuthenticatedSession createSession() {
    return sessions.createAuthenticatedSession(sessions.createPreSession().sessionId(),
        new AuthenticatedUser(user, "Secret display name"));
  }
}