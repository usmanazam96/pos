package com.pos.tax.application;
import com.pos.access.application.ActiveBranchAccess;
import com.pos.catalog.application.*;
import com.pos.catalog.application.CatalogTradingReadiness.Subject;
import com.pos.tax.infrastructure.*;
import com.pos.tax.domain.TaxPolicy;
import com.pos.tax.domain.TaxPolicy.*;
import com.pos.platform.api.SetupException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
@Service
public class CashPreparationTaxService implements CashPreparationTax {
  private final TaxCatalogReadinessService readiness;private final TaxAssignmentRepository assignments;private final TaxPolicyRepository policies;
  public CashPreparationTaxService(TaxCatalogReadinessService readiness,TaxAssignmentRepository assignments,TaxPolicyRepository policies){this.readiness=readiness;this.assignments=assignments;this.policies=policies;}
  @Override @Transactional(propagation=Propagation.MANDATORY) public Quote quote(OperationalCatalog.Snapshot c,String exact,Instant at){
    var actor=ActiveBranchAccess.actor();var proof=readiness.requireReady(new Subject(actor.businessId(),c.productId(),c.productVersion(),c.configurationDigest(),at));if(!proof.decisionId().equals(c.taxDecisionId()))throw new SetupException("TAX_READINESS_SOURCE_CHANGED",409);
    var a=assignments.currentReadiness(actor.businessId(),actor.activeBranchId(),c.productId(),at);var p=policies.getReadiness(actor.businessId(),a.source().policyId());var i=p.configuration();
    var rates=i.mode()==Mode.DISABLED?Map.<Tender,BigDecimal>of():Map.of(Tender.CASH,new BigDecimal(i.cashRate()),Tender.CARD,new BigDecimal(i.cardRate()),Tender.ONLINE,new BigDecimal(i.onlineRate()));
    var amount=new BigDecimal(exact).setScale(i.currencyScale(),i.rounding());if(amount.precision()-amount.scale()>15)throw new SetupException("CASH_LINE_AMOUNT_LIMIT",422);
    var q=new TaxPolicy(i.mode(),i.basis(),i.currencyScale(),i.rounding(),rates).quote(amount.toPlainString(),Tender.CASH);
    return new Quote(a.id(),a.version(),p.id(),p.version(),i.mode().name(),i.basis().name(),i.rounding().name(),amount.toPlainString(),q.net(),q.tax(),q.gross(),q.ratePercent(),CatalogReadinessModels.earliest(c.validUntil(),a.source().validUntil(),i.validUntil()));
  }
}
