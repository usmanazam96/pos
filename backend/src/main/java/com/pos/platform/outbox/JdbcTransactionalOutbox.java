package com.pos.platform.outbox;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class JdbcTransactionalOutbox implements TransactionalOutbox {

  private static final Duration LEASE = Duration.ofSeconds(30);
  private static final int MAX_ATTEMPTS = 5;

  private final JdbcClient jdbc;
  private final Clock clock;
  private final TransactionTemplate transactions;

  @Autowired
  public JdbcTransactionalOutbox(JdbcClient jdbc, PlatformTransactionManager transactionManager) {
    this(jdbc, transactionManager, Clock.systemUTC());
  }

  JdbcTransactionalOutbox(JdbcClient jdbc, PlatformTransactionManager transactionManager, Clock clock) {
    this.jdbc = jdbc;
    this.clock = clock;
    this.transactions = new TransactionTemplate(transactionManager);
    this.transactions.setTimeout(5);
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void appendContextSelection(ContextSelectionEvent event) {
    Objects.requireNonNull(event, "event");
    storage(() -> {
      // Copy only the registered owner's immutable reference; no arbitrary payload or timestamp override.
      int inserted = jdbc.sql("""
              insert into outbox_event
                (id, tenant_id, branch_id, event_type, schema_version, aggregate_type, aggregate_id,
                 aggregate_version, occurred_at, correlation_id, state, attempt_count, next_attempt_at)
              select id, tenant_id, branch_id, 'BROWSER_CONTEXT_SELECTED', 1, 'AUDIT_EVENT', id,
                     1, occurred_at, correlation_id, 'PENDING', 0, ?
              from audit_event where id = ? and tenant_id = ? and branch_id is not distinct from ?
                and correlation_id = ? and action = 'BROWSER_CONTEXT_SELECTED' and schema_version = 1
              """)
          .params(utc(clock.instant()), event.eventId(), event.tenantId(), event.branchId(), event.correlationId())
          .update();
      if (inserted != 1) {
        throw new IllegalArgumentException("Missing or mismatched audit event source");
      }
      return null;
    });
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void appendCatalogChange(CatalogChangeEvent event) {
    Objects.requireNonNull(event, "event");
    storage(() -> {
      int inserted = jdbc.sql("""
              insert into outbox_event
                (id, tenant_id, branch_id, event_type, schema_version, aggregate_type, aggregate_id,
                 aggregate_version, occurred_at, correlation_id, state, attempt_count, next_attempt_at)
              select id, tenant_id, null, 'CATALOG_CHANGED', 1, 'AUDIT_EVENT', id,
                     1, occurred_at, correlation_id, 'PENDING', 0, ?
              from audit_event where id = ? and tenant_id = ? and branch_id is null
                and correlation_id = ? and action = 'CATALOG_CHANGED' and target_type = 'CATALOG_CHANGE'
                and scope_kind = 'ORGANIZATION' and schema_version = 1
              """)
          .params(utc(clock.instant()), event.eventId(), event.tenantId(), event.correlationId()).update();
      if (inserted != 1) {
        throw new IllegalArgumentException("Missing or mismatched audit event source");
      }
      return null;
    });
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void appendSetupChange(SetupChangeEvent event) {
    Objects.requireNonNull(event);
    storage(() -> {
      var inserted = jdbc.sql("""
          insert into outbox_event (id,tenant_id,branch_id,event_type,schema_version,aggregate_type,
            aggregate_id,aggregate_version,occurred_at,correlation_id,state,attempt_count,next_attempt_at)
          select id,tenant_id,branch_id,action,1,'AUDIT_EVENT',id,1,occurred_at,correlation_id,'PENDING',0,?
          from audit_event where id = ? and tenant_id = ? and branch_id = ? and correlation_id = ?
            and action = ? and scope_kind = 'BRANCH' and schema_version = 1
            and ((action = 'BRANCH_REGION_CONFIGURED' and target_type = 'BRANCH_REGION')
              or (action = 'INVENTORY_LOCATION_CREATED' and target_type = 'INVENTORY_LOCATION')
              or (action = 'OPENING_STOCK_PROPOSED' and target_type = 'OPENING_SOURCE')
              or (action = 'OPENING_STOCK_APPROVED' and target_type = 'OPENING_APPROVAL')
              or (action = 'OPENING_POLICY_CONFIGURED' and target_type = 'OPENING_POLICY')
              or (action = 'OPENING_STOCK_POSTED' and target_type = 'OPENING_POSTING')
              or (action in ('TAX_ASSIGNMENT_DRAFTED','TAX_ASSIGNMENT_APPROVED','TAX_ASSIGNMENT_WITHDRAWN') and target_type='TAX_ASSIGNMENT_EVENT')
              or (action in ('COMPLIANCE_CLASSIFICATION_DRAFTED','COMPLIANCE_CLASSIFICATION_APPROVED','COMPLIANCE_CLASSIFICATION_WITHDRAWN') and target_type='COMPLIANCE_CLASSIFICATION_EVENT')
              or (action in ('BRANCH_CONTEXT_DRAFTED','BRANCH_CONTEXT_APPROVED','BRANCH_CONTEXT_WITHDRAWN') and target_type='BRANCH_CONTEXT_EVENT'))
          """).params(utc(clock.instant()), event.eventId(), event.tenantId(), event.branchId(), event.correlationId(), event.action()).update();
      if (inserted != 1) throw new IllegalArgumentException("Missing setup audit source");
      return null;
    });
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void appendTaxChange(TaxChangeEvent event) {
    storage(() -> {
      int inserted = jdbc.sql("""
          insert into outbox_event (id,tenant_id,branch_id,event_type,schema_version,aggregate_type,
            aggregate_id,aggregate_version,occurred_at,correlation_id,state,attempt_count,next_attempt_at)
          select id,tenant_id,null,'TAX_POLICY_CHANGED',1,'AUDIT_EVENT',id,1,occurred_at,correlation_id,'PENDING',0,?
          from audit_event where tenant_id=? and id=? and correlation_id=? and branch_id is null
            and scope_kind='ORGANIZATION' and action='TAX_POLICY_CHANGED' and target_type='TAX_POLICY_EVENT' and schema_version=1
          """).params(utc(clock.instant()),event.tenantId(),event.eventId(),event.correlationId()).update();
      if (inserted != 1) throw new IllegalArgumentException("Missing tax audit source");
      return null;
    });
  }

  @Override @Transactional(propagation=Propagation.MANDATORY) public void appendCashSale(CashSaleEvent e){storage(()->{var n=jdbc.sql("insert into outbox_event(id,tenant_id,branch_id,event_type,schema_version,aggregate_type,aggregate_id,aggregate_version,occurred_at,correlation_id,state,attempt_count,next_attempt_at) select id,tenant_id,branch_id,action,1,'AUDIT_EVENT',id,1,occurred_at,correlation_id,'PENDING',0,? from audit_event where tenant_id=? and branch_id=? and id=? and target_id=? and correlation_id=? and action='CASH_SALE_POSTED' and target_type='POS_CASH_INVOICE' and scope_kind='BRANCH'").params(utc(clock.instant()),e.tenantId(),e.branchId(),e.eventId(),e.invoiceId(),e.invoiceId()).update();if(n!=1)throw new IllegalArgumentException("Missing cash sale audit");return null;});}
  @Override @Transactional(propagation=Propagation.MANDATORY)
  public void appendHardwareChange(HardwareEvent e){storage(()->{int count=jdbc.sql("insert into outbox_event(id,tenant_id,branch_id,event_type,schema_version,aggregate_type,aggregate_id,aggregate_version,occurred_at,correlation_id,state,attempt_count,next_attempt_at) select id,tenant_id,branch_id,action,1,'AUDIT_EVENT',id,1,occurred_at,correlation_id,'PENDING',0,? from audit_event where tenant_id=? and branch_id=? and id=? and correlation_id=? and action=? and target_type='HARDWARE_EVENT' and scope_kind='BRANCH'").params(utc(clock.instant()),e.tenantId(),e.branchId(),e.eventId(),e.correlationId(),"HARDWARE_CHANGED").update();if(count!=1)throw new IllegalArgumentException("Missing cash audit source");return null;});}
  @Override @Transactional(propagation=Propagation.MANDATORY)
  public void appendCashChange(CashEvent e){storage(()->{int count=jdbc.sql("insert into outbox_event(id,tenant_id,branch_id,event_type,schema_version,aggregate_type,aggregate_id,aggregate_version,occurred_at,correlation_id,state,attempt_count,next_attempt_at) select id,tenant_id,branch_id,action,1,'AUDIT_EVENT',id,1,occurred_at,correlation_id,'PENDING',0,? from audit_event where tenant_id=? and branch_id=? and id=? and correlation_id=? and action=? and target_type='POS_CASH_EVENT' and scope_kind='BRANCH'").params(utc(clock.instant()),e.tenantId(),e.branchId(),e.eventId(),e.correlationId(),e.action()).update();if(count!=1)throw new IllegalArgumentException("Missing cash audit source");return null;});}
  @Override @Transactional(propagation=Propagation.MANDATORY)
  public void appendEligibilityChange(EligibilityEvent e){storage(()->{int count=jdbc.sql("insert into outbox_event(id,tenant_id,branch_id,event_type,schema_version,aggregate_type,aggregate_id,aggregate_version,occurred_at,correlation_id,state,attempt_count,next_attempt_at) select id,tenant_id,branch_id,action,1,'AUDIT_EVENT',id,1,occurred_at,correlation_id,'PENDING',0,? from audit_event where tenant_id=? and branch_id=? and id=? and correlation_id=? and action=? and target_type='INVENTORY_ELIGIBILITY_EVENT' and scope_kind='BRANCH'").params(utc(clock.instant()),e.tenantId(),e.branchId(),e.eventId(),e.correlationId(),e.action()).update();if(count!=1)throw new IllegalArgumentException("Missing eligibility audit source");return null;});}
  @Override @Transactional(propagation=Propagation.MANDATORY)
  public void appendReadinessChange(ReadinessEvent e){storage(()->{
    int count=jdbc.sql("insert into outbox_event(id,tenant_id,branch_id,event_type,schema_version,aggregate_type,aggregate_id,aggregate_version,occurred_at,correlation_id,state,attempt_count,next_attempt_at) select id,tenant_id,null,action,1,'AUDIT_EVENT',id,1,occurred_at,correlation_id,'PENDING',0,? from audit_event where tenant_id=? and id=? and correlation_id=? and action=? and target_type='CATALOG_READINESS_EVENT' and branch_id is null and scope_kind='ORGANIZATION' and schema_version=1")
      .params(utc(clock.instant()),e.tenantId(),e.eventId(),e.correlationId(),e.action()).update();if(count!=1)throw new IllegalArgumentException("Missing readiness audit source");return null;});}
  @Override
  @Transactional(propagation = Propagation.NEVER)
  public List<Delivery> claim(UUID tenantId, int limit) {
    return claimEvents(tenantId, limit, "BROWSER_CONTEXT_SELECTED", (rs, row) -> event(rs), Delivery::new);
  }

  @Override
  @Transactional(propagation = Propagation.NEVER)
  public List<CatalogDelivery> claimCatalog(UUID tenantId, int limit) {
    return claimEvents(tenantId, limit, "CATALOG_CHANGED", (rs, row) -> catalogEvent(rs), CatalogDelivery::new);
  }

  private <T, D> List<D> claimEvents(UUID tenantId, int limit, String eventType, RowMapper<T> mapper,
      DeliveryFactory<T, D> factory) {
    Objects.requireNonNull(tenantId, "tenantId");
    if (limit < 1 || limit > 100) {
      throw new IllegalArgumentException("Outbox batch size must be between 1 and 100");
    }
    return storage(() -> transactions.execute(status -> {
      var now = clock.instant();
      // Include exhausted leases in the bounded lock batch so a crashed final attempt is terminal.
      var candidates = jdbc.sql("""
              select id, tenant_id, branch_id, correlation_id, occurred_at, attempt_count
              from outbox_event where tenant_id = ? and event_type = ? and
                ((state = 'PENDING' and next_attempt_at <= ?) or (state = 'LEASED' and lease_until <= ?))
              order by next_attempt_at, id limit ? for update skip locked
              """)
          .params(tenantId, eventType, utc(now), utc(now), limit)
          .query((rs, row) -> new Candidate<>(rs.getObject("id", UUID.class), mapper.mapRow(rs, row),
              rs.getInt("attempt_count"))).list();
      var deliveries = new ArrayList<D>();
      for (var candidate : candidates) {
        if (candidate.attempts() >= MAX_ATTEMPTS) {
          jdbc.sql("""
                  update outbox_event set state = 'DEAD_LETTER', lease_token = null, lease_until = null,
                    failure_code = 'LEASE_EXPIRED' where tenant_id = ? and id = ?
                  """).params(tenantId, candidate.id()).update();
          continue;
        }
        var token = UUID.randomUUID();
        var until = now.plus(LEASE);
        jdbc.sql("""
                update outbox_event set state = 'LEASED', lease_token = ?, lease_until = ?,
                  attempt_count = attempt_count + 1 where tenant_id = ? and id = ?
                """).params(token, utc(until), tenantId, candidate.id()).update();
        deliveries.add(factory.create(candidate.event(), token, until, candidate.attempts() + 1));
      }
      return List.copyOf(deliveries);
    }));
  }

  @Override
  @Transactional(propagation = Propagation.NEVER)
  public boolean acknowledge(UUID tenantId, UUID eventId, UUID leaseToken) {
    requireLease(tenantId, eventId, leaseToken);
    return storage(() -> transactions.execute(status -> {
      var now = utc(clock.instant());
      return jdbc.sql("""
              update outbox_event set state = 'DELIVERED', lease_token = null, lease_until = null,
                delivered_at = ?, failure_code = null
              where tenant_id = ? and id = ? and state = 'LEASED' and lease_token = ? and lease_until > ?
              """).params(now, tenantId, eventId, leaseToken, now).update() == 1;
    }));
  }

  @Override
  @Transactional(propagation = Propagation.NEVER)
  public boolean fail(UUID tenantId, UUID eventId, UUID leaseToken, FailureCode code) {
    requireLease(tenantId, eventId, leaseToken);
    Objects.requireNonNull(code, "code");
    return storage(() -> transactions.execute(status -> {
      var now = clock.instant();
      var attempts = jdbc.sql("""
              select attempt_count from outbox_event
              where tenant_id = ? and id = ? and state = 'LEASED' and lease_token = ? and lease_until > ?
              for update
              """).params(tenantId, eventId, leaseToken, utc(now)).query(Integer.class).optional();
      if (attempts.isEmpty()) {
        return false;
      }
      boolean terminal = code != FailureCode.DELIVERY_UNAVAILABLE || attempts.get() >= MAX_ATTEMPTS;
      long backoffSeconds = 1L << attempts.get();
      var next = now.plusSeconds(backoffSeconds)
          .plusMillis(ThreadLocalRandom.current().nextLong(1000));
      return jdbc.sql("""
              update outbox_event set state = ?, lease_token = null, lease_until = null,
                next_attempt_at = ?, failure_code = ? where tenant_id = ? and id = ?
              """).params(terminal ? "DEAD_LETTER" : "PENDING", utc(next), code.name(), tenantId, eventId)
          .update() == 1;
    }));
  }

  private static ContextSelectionEvent event(ResultSet rs) throws SQLException {
    return new ContextSelectionEvent(rs.getObject("id", UUID.class), rs.getObject("tenant_id", UUID.class),
        rs.getObject("branch_id", UUID.class), rs.getObject("correlation_id", UUID.class),
        rs.getObject("occurred_at", OffsetDateTime.class).toInstant());
  }

  private static CatalogChangeEvent catalogEvent(ResultSet rs) throws SQLException {
    return new CatalogChangeEvent(rs.getObject("id", UUID.class), rs.getObject("tenant_id", UUID.class),
        rs.getObject("correlation_id", UUID.class), rs.getObject("occurred_at", OffsetDateTime.class).toInstant());
  }

  private static void requireLease(UUID tenantId, UUID eventId, UUID leaseToken) {
    Objects.requireNonNull(tenantId, "tenantId");
    Objects.requireNonNull(eventId, "eventId");
    Objects.requireNonNull(leaseToken, "leaseToken");
  }

  private static OffsetDateTime utc(Instant instant) {
    return instant.atOffset(ZoneOffset.UTC);
  }

  private static <T> T storage(Supplier<T> work) {
    try {
      return work.get();
    } catch (DataAccessException exception) {
      throw new OutboxUnavailableException(exception);
    }
  }

  private record Candidate<T>(UUID id, T event, int attempts) {}

  @FunctionalInterface
  private interface DeliveryFactory<T, D> {

    D create(T event, UUID leaseToken, Instant leaseUntil, int attempt);
  }
}
