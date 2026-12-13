package com.pos.platform.audit;

import java.util.Objects;
import java.util.UUID;

/** Internal owner boundary: append only after verifying membership, inside the mutation transaction. */
public interface AuditRecorder {

  UUID appendContextSelection(ContextSelection selection);

  /** Appends tenant-wide evidence targeting the catalog owner's immutable change, in the caller transaction. */
  UUID appendCatalogChange(CatalogChange change);

  UUID appendSetupChange(SetupChange change);

  UUID appendHardwareChange(HardwareChange change);
  record HardwareChange(UUID tenantId,UUID branchId,UUID actorId,long authorizationEpoch,UUID eventId){public HardwareChange{Objects.requireNonNull(tenantId);Objects.requireNonNull(branchId);Objects.requireNonNull(actorId);Objects.requireNonNull(eventId);if(authorizationEpoch<0)throw new IllegalArgumentException("Invalid hardware actor");}}
  UUID appendCashSale(CashSale sale);
  record CashSale(UUID tenantId,UUID branchId,UUID actorId,long authorizationEpoch,UUID invoiceId){public CashSale{Objects.requireNonNull(tenantId);Objects.requireNonNull(branchId);Objects.requireNonNull(actorId);Objects.requireNonNull(invoiceId);if(authorizationEpoch<0)throw new IllegalArgumentException("Invalid cash sale actor");}}
  UUID appendCashChange(CashChange change);
  record CashChange(UUID tenantId,UUID branchId,UUID actorId,long authorizationEpoch,UUID eventId,String action){public CashChange{Objects.requireNonNull(tenantId);Objects.requireNonNull(branchId);Objects.requireNonNull(actorId);Objects.requireNonNull(eventId);if(authorizationEpoch<0||!java.util.List.of("CASH_REGISTER_CREATED","CASH_SESSION_OPENED","CASH_SESSION_STOPPED","CASH_SALE_PREPARED").contains(action))throw new IllegalArgumentException("Invalid cash event");}}
  UUID appendEligibilityChange(EligibilityChange change);
  record EligibilityChange(UUID tenantId,UUID branchId,UUID actorId,long authorizationEpoch,UUID eventId,String action){public EligibilityChange{Objects.requireNonNull(tenantId);Objects.requireNonNull(branchId);Objects.requireNonNull(actorId);Objects.requireNonNull(eventId);if(authorizationEpoch<0||!java.util.List.of("ELIGIBILITY_DRAFTED","ELIGIBILITY_APPROVED","ELIGIBILITY_WITHDRAWN").contains(action))throw new IllegalArgumentException("Invalid eligibility event");}}
  UUID appendReadinessChange(ReadinessChange change);
  record ReadinessChange(UUID tenantId,UUID actorId,long authorizationEpoch,UUID eventId,String action){
    public ReadinessChange{Objects.requireNonNull(tenantId);Objects.requireNonNull(actorId);Objects.requireNonNull(eventId);if(authorizationEpoch<0||!java.util.List.of("READINESS_COVERAGE_DRAFTED","READINESS_COVERAGE_APPROVED","READINESS_COVERAGE_WITHDRAWN","READINESS_DECISIONS_ISSUED").contains(action))throw new IllegalArgumentException("Invalid readiness event");}
  }
  UUID appendTaxChange(TaxChange change);
  record TaxChange(UUID tenantId, UUID actorId, long authorizationEpoch, UUID eventId) {
    public TaxChange {
      Objects.requireNonNull(tenantId); Objects.requireNonNull(actorId); Objects.requireNonNull(eventId);
      if (authorizationEpoch < 0) throw new IllegalArgumentException("Invalid authorization epoch");
    }
  }

  enum SetupKind {
    BRANCH_REGION_CONFIGURED, INVENTORY_LOCATION_CREATED, OPENING_STOCK_PROPOSED, OPENING_STOCK_APPROVED,
    OPENING_POLICY_CONFIGURED, OPENING_STOCK_POSTED, TAX_ASSIGNMENT_DRAFTED, TAX_ASSIGNMENT_APPROVED, TAX_ASSIGNMENT_WITHDRAWN,
    COMPLIANCE_CLASSIFICATION_DRAFTED, COMPLIANCE_CLASSIFICATION_APPROVED, COMPLIANCE_CLASSIFICATION_WITHDRAWN,
    BRANCH_CONTEXT_DRAFTED, BRANCH_CONTEXT_APPROVED, BRANCH_CONTEXT_WITHDRAWN
  }

  record SetupChange(UUID tenantId, UUID branchId, UUID actorId, long authorizationEpoch,
      UUID correlationId, UUID targetId, SetupKind kind) {
    public SetupChange {
      Objects.requireNonNull(tenantId); Objects.requireNonNull(branchId); Objects.requireNonNull(actorId);
      Objects.requireNonNull(correlationId); Objects.requireNonNull(targetId); Objects.requireNonNull(kind);
      if (authorizationEpoch < 0) throw new IllegalArgumentException("Invalid authorization epoch");
    }
  }

  final class AuditUnavailableException extends RuntimeException {

    public AuditUnavailableException(RuntimeException cause) {
      super("Audit storage is unavailable", cause);
    }
  }

  /** Closed allowlist for workspace-selection evidence; credentials and free-form payloads are excluded. */
  record ContextSelection(
      UUID tenantId, UUID branchId, UUID actorId, long authorizationEpoch, UUID correlationId) {

    public ContextSelection {
      Objects.requireNonNull(tenantId, "tenantId");
      Objects.requireNonNull(actorId, "actorId");
      Objects.requireNonNull(correlationId, "correlationId");
      if (authorizationEpoch < 0) {
        throw new IllegalArgumentException("Authorization epoch must be non-negative");
      }
    }
  }

  /** Reference-only attribution; catalog owns the permitted before/after fields, not the audit envelope. */
  record CatalogChange(
      UUID tenantId, UUID actorId, long authorizationEpoch, UUID correlationId, UUID changeId) {

    public CatalogChange {
      Objects.requireNonNull(tenantId, "tenantId");
      Objects.requireNonNull(actorId, "actorId");
      Objects.requireNonNull(correlationId, "correlationId");
      Objects.requireNonNull(changeId, "changeId");
      if (authorizationEpoch < 0) {
        throw new IllegalArgumentException("Authorization epoch must be non-negative");
      }
    }
  }
}
