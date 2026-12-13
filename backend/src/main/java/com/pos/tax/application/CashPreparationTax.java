package com.pos.tax.application;
import com.pos.catalog.application.OperationalCatalog;
import java.time.Instant;
import java.util.UUID;
/** CASH is the intended single tender; this is not proof of receiving payment. */
public interface CashPreparationTax {
  Quote quote(OperationalCatalog.Snapshot catalog,String exactExtendedAmount,Instant at);
  record Quote(UUID assignmentId,long assignmentVersion,UUID policyId,long policyVersion,String mode,String basis,String rounding,String roundedLineAmount,String net,String tax,String gross,String ratePercent,Instant validUntil) {}
}
