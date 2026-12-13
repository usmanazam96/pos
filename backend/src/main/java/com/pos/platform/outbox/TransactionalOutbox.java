package com.pos.platform.outbox;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Internal reference-only event boundary; possession of a tenant ID is not worker authorization. */
public interface TransactionalOutbox {

  /** Joins the audit owner's transaction; event ID also identifies the immutable audit source. */
  void appendContextSelection(ContextSelectionEvent event);

  /** Joins the audit transaction; event ID references audit evidence, not the catalog change ID. */
  void appendCatalogChange(CatalogChangeEvent event);

  void appendSetupChange(SetupChangeEvent event);
  void appendHardwareChange(HardwareEvent event);
  record HardwareEvent(UUID eventId,UUID tenantId,UUID branchId,UUID correlationId){public HardwareEvent{Objects.requireNonNull(eventId);Objects.requireNonNull(tenantId);Objects.requireNonNull(branchId);Objects.requireNonNull(correlationId);}}
  void appendCashSale(CashSaleEvent event);
  record CashSaleEvent(UUID eventId,UUID tenantId,UUID branchId,UUID invoiceId){public CashSaleEvent{Objects.requireNonNull(eventId);Objects.requireNonNull(tenantId);Objects.requireNonNull(branchId);Objects.requireNonNull(invoiceId);}}
  void appendCashChange(CashEvent event);
  record CashEvent(UUID eventId,UUID tenantId,UUID branchId,UUID correlationId,String action){public CashEvent{Objects.requireNonNull(eventId);Objects.requireNonNull(tenantId);Objects.requireNonNull(branchId);Objects.requireNonNull(correlationId);if(!List.of("CASH_REGISTER_CREATED","CASH_SESSION_OPENED","CASH_SESSION_STOPPED","CASH_SALE_PREPARED").contains(action))throw new IllegalArgumentException("Invalid cash event");}}
  void appendEligibilityChange(EligibilityEvent event);
  record EligibilityEvent(UUID eventId,UUID tenantId,UUID branchId,UUID correlationId,String action){public EligibilityEvent{Objects.requireNonNull(eventId);Objects.requireNonNull(tenantId);Objects.requireNonNull(branchId);Objects.requireNonNull(correlationId);if(!List.of("ELIGIBILITY_DRAFTED","ELIGIBILITY_APPROVED","ELIGIBILITY_WITHDRAWN").contains(action))throw new IllegalArgumentException("Invalid eligibility event");}}
  void appendReadinessChange(ReadinessEvent event);
  record ReadinessEvent(UUID eventId,UUID tenantId,UUID correlationId,String action){public ReadinessEvent{Objects.requireNonNull(eventId);Objects.requireNonNull(tenantId);Objects.requireNonNull(correlationId);if(!List.of("READINESS_COVERAGE_DRAFTED","READINESS_COVERAGE_APPROVED","READINESS_COVERAGE_WITHDRAWN","READINESS_DECISIONS_ISSUED").contains(action))throw new IllegalArgumentException("Invalid readiness event");}}
  void appendTaxChange(TaxChangeEvent event);
  record TaxChangeEvent(UUID eventId, UUID tenantId, UUID correlationId) {
    public TaxChangeEvent { Objects.requireNonNull(eventId); Objects.requireNonNull(tenantId); Objects.requireNonNull(correlationId); }
  }

  record SetupChangeEvent(UUID eventId, UUID tenantId, UUID branchId, UUID correlationId, String action) {
    public SetupChangeEvent {
      Objects.requireNonNull(eventId); Objects.requireNonNull(tenantId); Objects.requireNonNull(branchId);
      Objects.requireNonNull(correlationId);
      if (!List.of("BRANCH_REGION_CONFIGURED", "INVENTORY_LOCATION_CREATED", "OPENING_STOCK_PROPOSED", "OPENING_STOCK_APPROVED",
          "OPENING_POLICY_CONFIGURED", "OPENING_STOCK_POSTED", "TAX_ASSIGNMENT_DRAFTED", "TAX_ASSIGNMENT_APPROVED", "TAX_ASSIGNMENT_WITHDRAWN", "COMPLIANCE_CLASSIFICATION_DRAFTED", "COMPLIANCE_CLASSIFICATION_APPROVED", "COMPLIANCE_CLASSIFICATION_WITHDRAWN", "BRANCH_CONTEXT_DRAFTED", "BRANCH_CONTEXT_APPROVED", "BRANCH_CONTEXT_WITHDRAWN").contains(action))
        throw new IllegalArgumentException("Unsupported setup event");
    }
  }

  /** Commits a short lease transaction before returning. Never perform delivery inside a caller transaction. */
  List<Delivery> claim(UUID tenantId, int limit);

  /** Claims only CATALOG_CHANGED references, with the same bounded leases and fencing as context delivery. */
  List<CatalogDelivery> claimCatalog(UUID tenantId, int limit);

  boolean acknowledge(UUID tenantId, UUID eventId, UUID leaseToken);

  boolean fail(UUID tenantId, UUID eventId, UUID leaseToken, FailureCode code);

  record ContextSelectionEvent(
      UUID eventId, UUID tenantId, UUID branchId, UUID correlationId, Instant occurredAt) {

    public ContextSelectionEvent {
      Objects.requireNonNull(eventId, "eventId");
      Objects.requireNonNull(tenantId, "tenantId");
      Objects.requireNonNull(correlationId, "correlationId");
      Objects.requireNonNull(occurredAt, "occurredAt");
    }
  }

  /** Version-1 BROWSER_CONTEXT_SELECTED: aggregate is the immutable AUDIT_EVENT at revision 1. */
  record Delivery(ContextSelectionEvent event, UUID leaseToken, Instant leaseUntil, int attempt) {}

  record CatalogChangeEvent(UUID eventId, UUID tenantId, UUID correlationId, Instant occurredAt) {

    public CatalogChangeEvent {
      Objects.requireNonNull(eventId, "eventId");
      Objects.requireNonNull(tenantId, "tenantId");
      Objects.requireNonNull(correlationId, "correlationId");
      Objects.requireNonNull(occurredAt, "occurredAt");
    }
  }

  /** Version-1 CATALOG_CHANGED: aggregate remains the immutable AUDIT_EVENT at revision 1. */
  record CatalogDelivery(CatalogChangeEvent event, UUID leaseToken, Instant leaseUntil, int attempt) {

    public CatalogDelivery {
      Objects.requireNonNull(event, "event");
      Objects.requireNonNull(leaseToken, "leaseToken");
      Objects.requireNonNull(leaseUntil, "leaseUntil");
      if (attempt < 1 || attempt > 5) {
        throw new IllegalArgumentException("Delivery attempt must be between 1 and 5");
      }
    }
  }

  enum FailureCode {
    DELIVERY_UNAVAILABLE, UNKNOWN_SCHEMA, OWNER_REJECTED
  }

  final class OutboxUnavailableException extends RuntimeException {

    public OutboxUnavailableException(RuntimeException cause) {
      super("Outbox storage is unavailable", cause);
    }
  }
}
