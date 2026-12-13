package com.pos.platform.audit;

import com.pos.platform.outbox.TransactionalOutbox;
import com.pos.platform.outbox.TransactionalOutbox.CatalogChangeEvent;
import com.pos.platform.outbox.TransactionalOutbox.ContextSelectionEvent;
import com.pos.platform.outbox.TransactionalOutbox.OutboxUnavailableException;
import java.sql.DatabaseMetaData;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcUtils;
import org.springframework.jdbc.support.MetaDataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class JdbcAuditRecorder implements AuditRecorder {

  private final JdbcClient jdbc;
  private final Clock clock;
  private final String tenantLockClause;
  private final TransactionalOutbox outbox;

  @Autowired
  public JdbcAuditRecorder(JdbcClient jdbc, DataSource dataSource, TransactionalOutbox outbox)
      throws MetaDataAccessException {
    this.jdbc = jdbc;
    this.outbox = outbox;
    this.clock = Clock.systemUTC();
    var databaseProduct = JdbcUtils.extractDatabaseMetaData(dataSource, DatabaseMetaData::getDatabaseProductName);
    this.tenantLockClause = switch (databaseProduct) {
      case "PostgreSQL" -> "for no key update";
      case "H2" -> "for update";
      default -> throw new IllegalStateException("Unsupported audit database");
    };
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public UUID appendContextSelection(ContextSelection selection) {
    Objects.requireNonNull(selection, "selection");
    try {
      return insertContextSelection(selection);
    } catch (DataAccessException | OutboxUnavailableException exception) {
      throw new AuditUnavailableException(exception);
    }
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public UUID appendCatalogChange(CatalogChange change) {
    Objects.requireNonNull(change, "change");
    try {
      var sequence = nextSequence(change.tenantId());
      var eventId = UUID.randomUUID();
      var now = clock.instant().atOffset(ZoneOffset.UTC);
      jdbc.sql("""
              insert into audit_event
                (id, tenant_id, branch_id, sequence_no, occurred_at, ingested_at,
                 actor_type, actor_id, scope_kind, authorization_epoch, action,
                 target_type, target_id, outcome, correlation_id, channel, schema_version)
              values (?, ?, null, ?, ?, ?, 'USER', ?, 'ORGANIZATION', ?, 'CATALOG_CHANGED',
                      'CATALOG_CHANGE', ?, 'SUCCESS', ?, 'BROWSER', 1)
              """)
          .params(eventId, change.tenantId(), sequence, now, now, change.actorId(),
              change.authorizationEpoch(), change.changeId(), change.correlationId()).update();
      outbox.appendCatalogChange(new CatalogChangeEvent(eventId, change.tenantId(), change.correlationId(),
          now.toInstant()));
      return eventId;
    } catch (DataAccessException | OutboxUnavailableException exception) {
      throw new AuditUnavailableException(exception);
    }
  }

  private long nextSequence(UUID tenantId) {
    // PostgreSQL NO KEY UPDATE serializes appends without conflicting with tenant FK key-share locks.
    jdbc.sql("select id from business where id = ? " + tenantLockClause)
        .param(tenantId).query(UUID.class).single();
    jdbc.sql("""
            insert into audit_stream (tenant_id, last_sequence)
            select ?, 0 where not exists (select 1 from audit_stream where tenant_id = ?)
            """)
        .params(tenantId, tenantId).update();
    jdbc.sql("update audit_stream set last_sequence = last_sequence + 1 where tenant_id = ?")
        .param(tenantId).update();
    return jdbc.sql("select last_sequence from audit_stream where tenant_id = ?")
        .param(tenantId).query(Long.class).single();
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public UUID appendSetupChange(SetupChange change) {
    Objects.requireNonNull(change);
    try {
      var sequence = nextSequence(change.tenantId());
      var id = UUID.randomUUID(); var now = clock.instant().atOffset(ZoneOffset.UTC);
      var target = switch (change.kind()) {
        case BRANCH_REGION_CONFIGURED -> "BRANCH_REGION";
        case INVENTORY_LOCATION_CREATED -> "INVENTORY_LOCATION";
        case OPENING_STOCK_PROPOSED -> "OPENING_SOURCE";
        case OPENING_STOCK_APPROVED -> "OPENING_APPROVAL";
        case OPENING_POLICY_CONFIGURED -> "OPENING_POLICY";
        case OPENING_STOCK_POSTED -> "OPENING_POSTING";
        case BRANCH_CONTEXT_DRAFTED, BRANCH_CONTEXT_APPROVED, BRANCH_CONTEXT_WITHDRAWN -> "BRANCH_CONTEXT_EVENT";
        case COMPLIANCE_CLASSIFICATION_DRAFTED, COMPLIANCE_CLASSIFICATION_APPROVED, COMPLIANCE_CLASSIFICATION_WITHDRAWN -> "COMPLIANCE_CLASSIFICATION_EVENT";
        case TAX_ASSIGNMENT_DRAFTED, TAX_ASSIGNMENT_APPROVED, TAX_ASSIGNMENT_WITHDRAWN -> "TAX_ASSIGNMENT_EVENT";
      };
      jdbc.sql("""
          insert into audit_event (id,tenant_id,branch_id,sequence_no,occurred_at,ingested_at,
            actor_type,actor_id,scope_kind,authorization_epoch,action,target_type,target_id,
            outcome,correlation_id,channel,schema_version)
          values (?,?,?,?,?,?,'USER',?,'BRANCH',?,?,?,?,'SUCCESS',?,'BROWSER',1)
          """).params(id, change.tenantId(), change.branchId(), sequence, now, now, change.actorId(),
              change.authorizationEpoch(), change.kind().name(), target, change.targetId(), change.correlationId()).update();
      outbox.appendSetupChange(new TransactionalOutbox.SetupChangeEvent(id, change.tenantId(), change.branchId(),
          change.correlationId(), change.kind().name()));
      return id;
    } catch (DataAccessException | OutboxUnavailableException exception) { throw new AuditUnavailableException(exception); }
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public UUID appendTaxChange(TaxChange change) {
    try {
      var sequence = nextSequence(change.tenantId()); var id = UUID.randomUUID();
      var now = clock.instant().atOffset(ZoneOffset.UTC);
      int inserted = jdbc.sql("""
          insert into audit_event (id,tenant_id,branch_id,sequence_no,occurred_at,ingested_at,
            actor_type,actor_id,scope_kind,authorization_epoch,action,target_type,target_id,
            outcome,correlation_id,channel,schema_version)
          select ?,e.tenant_id,null,?,?,?,'USER',e.actor_id,'ORGANIZATION',?,'TAX_POLICY_CHANGED',
            'TAX_POLICY_EVENT',e.id,'SUCCESS',e.id,'BROWSER',1
          from tax_policy_event e where e.tenant_id=? and e.id=? and e.actor_id=?
          """).params(id,sequence,now,now,change.authorizationEpoch(),change.tenantId(),change.eventId(),change.actorId()).update();
      if (inserted != 1) throw new IllegalArgumentException("Missing tax owner event");
      outbox.appendTaxChange(new TransactionalOutbox.TaxChangeEvent(id,change.tenantId(),change.eventId()));
      return id;
    } catch (DataAccessException | OutboxUnavailableException exception) { throw new AuditUnavailableException(exception); }
  }

  @Override @Transactional(propagation=Propagation.MANDATORY) public UUID appendCashSale(CashSale c){
   try{var seq=nextSequence(c.tenantId());var id=UUID.randomUUID();var now=clock.instant().atOffset(ZoneOffset.UTC);jdbc.sql("insert into audit_event(id,tenant_id,branch_id,sequence_no,occurred_at,ingested_at,actor_type,actor_id,scope_kind,authorization_epoch,action,target_type,target_id,outcome,correlation_id,channel,schema_version) values(?,?,?,?,?,?,'USER',?,'BRANCH',?,'CASH_SALE_POSTED','POS_CASH_INVOICE',?,'SUCCESS',?,'BROWSER',1)").params(id,c.tenantId(),c.branchId(),seq,now,now,c.actorId(),c.authorizationEpoch(),c.invoiceId(),c.invoiceId()).update();outbox.appendCashSale(new TransactionalOutbox.CashSaleEvent(id,c.tenantId(),c.branchId(),c.invoiceId()));return id;}catch(DataAccessException|OutboxUnavailableException e){throw new AuditUnavailableException(e);}
  }
  @Override @Transactional(propagation=Propagation.MANDATORY)
  public UUID appendHardwareChange(HardwareChange c){
    try{var sequence=nextSequence(c.tenantId());var id=UUID.randomUUID();var now=clock.instant().atOffset(ZoneOffset.UTC);
      jdbc.sql("insert into audit_event(id,tenant_id,branch_id,sequence_no,occurred_at,ingested_at,actor_type,actor_id,scope_kind,authorization_epoch,action,target_type,target_id,outcome,correlation_id,channel,schema_version) values(?,?,?,?,?,?,'USER',?,'BRANCH',?,?,'HARDWARE_EVENT',?,'SUCCESS',?,'BROWSER',1)").params(id,c.tenantId(),c.branchId(),sequence,now,now,c.actorId(),c.authorizationEpoch(),"HARDWARE_CHANGED",c.eventId(),c.eventId()).update();
      outbox.appendHardwareChange(new TransactionalOutbox.HardwareEvent(id,c.tenantId(),c.branchId(),c.eventId()));return id;
    }catch(DataAccessException|OutboxUnavailableException e){throw new AuditUnavailableException(e);}
  }
  @Override @Transactional(propagation=Propagation.MANDATORY)
  public UUID appendCashChange(CashChange c){
    try{var sequence=nextSequence(c.tenantId());var id=UUID.randomUUID();var now=clock.instant().atOffset(ZoneOffset.UTC);
      jdbc.sql("insert into audit_event(id,tenant_id,branch_id,sequence_no,occurred_at,ingested_at,actor_type,actor_id,scope_kind,authorization_epoch,action,target_type,target_id,outcome,correlation_id,channel,schema_version) values(?,?,?,?,?,?,'USER',?,'BRANCH',?,?,'POS_CASH_EVENT',?,'SUCCESS',?,'BROWSER',1)").params(id,c.tenantId(),c.branchId(),sequence,now,now,c.actorId(),c.authorizationEpoch(),c.action(),c.eventId(),c.eventId()).update();
      outbox.appendCashChange(new TransactionalOutbox.CashEvent(id,c.tenantId(),c.branchId(),c.eventId(),c.action()));return id;
    }catch(DataAccessException|OutboxUnavailableException e){throw new AuditUnavailableException(e);}
  }
  @Override @Transactional(propagation=Propagation.MANDATORY)
  public UUID appendEligibilityChange(EligibilityChange c){
    try{var sequence=nextSequence(c.tenantId());var id=UUID.randomUUID();var now=clock.instant().atOffset(ZoneOffset.UTC);
      jdbc.sql("insert into audit_event(id,tenant_id,branch_id,sequence_no,occurred_at,ingested_at,actor_type,actor_id,scope_kind,authorization_epoch,action,target_type,target_id,outcome,correlation_id,channel,schema_version) values(?,?,?,?,?,?,'USER',?,'BRANCH',?,?,'INVENTORY_ELIGIBILITY_EVENT',?,'SUCCESS',?,'BROWSER',1)").params(id,c.tenantId(),c.branchId(),sequence,now,now,c.actorId(),c.authorizationEpoch(),c.action(),c.eventId(),c.eventId()).update();
      outbox.appendEligibilityChange(new TransactionalOutbox.EligibilityEvent(id,c.tenantId(),c.branchId(),c.eventId(),c.action()));return id;
    }catch(DataAccessException|OutboxUnavailableException e){throw new AuditUnavailableException(e);}
  }
  @Override @Transactional(propagation=Propagation.MANDATORY)
  public UUID appendReadinessChange(ReadinessChange c){
    try{var sequence=nextSequence(c.tenantId());var id=UUID.randomUUID();var now=clock.instant().atOffset(ZoneOffset.UTC);
      jdbc.sql("insert into audit_event(id,tenant_id,branch_id,sequence_no,occurred_at,ingested_at,actor_type,actor_id,scope_kind,authorization_epoch,action,target_type,target_id,outcome,correlation_id,channel,schema_version) values(?,?,null,?,?,?,'USER',?,'ORGANIZATION',?,?,'CATALOG_READINESS_EVENT',?,'SUCCESS',?,'BROWSER',1)")
        .params(id,c.tenantId(),sequence,now,now,c.actorId(),c.authorizationEpoch(),c.action(),c.eventId(),c.eventId()).update();
      outbox.appendReadinessChange(new TransactionalOutbox.ReadinessEvent(id,c.tenantId(),c.eventId(),c.action()));return id;
    }catch(DataAccessException|OutboxUnavailableException e){throw new AuditUnavailableException(e);}
  }
  private UUID insertContextSelection(ContextSelection selection) {
    var sequence = nextSequence(selection.tenantId());
    var eventId = UUID.randomUUID();
    var now = clock.instant().atOffset(ZoneOffset.UTC);
    jdbc.sql("""
            insert into audit_event
              (id, tenant_id, branch_id, sequence_no, occurred_at, ingested_at,
               actor_type, actor_id, scope_kind, authorization_epoch, action,
               target_type, target_id, outcome, correlation_id, channel, schema_version)
            values (?, ?, ?, ?, ?, ?, 'USER', ?, ?, ?, 'BROWSER_CONTEXT_SELECTED',
                    'BUSINESS', ?, 'SUCCESS', ?, 'BROWSER', 1)
            """)
        .params(eventId, selection.tenantId(), selection.branchId(), sequence, now, now,
            selection.actorId(), selection.branchId() == null ? "ORGANIZATION" : "BRANCH",
            selection.authorizationEpoch(), selection.tenantId(), selection.correlationId())
        .update();
    outbox.appendContextSelection(new ContextSelectionEvent(eventId, selection.tenantId(), selection.branchId(),
        selection.correlationId(), now.toInstant()));
    return eventId;
  }
}
