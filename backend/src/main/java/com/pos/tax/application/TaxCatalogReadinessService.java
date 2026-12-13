package com.pos.tax.application;
import com.pos.access.application.*;
import com.pos.catalog.application.*;
import com.pos.catalog.application.CatalogReadinessModels.*;
import com.pos.catalog.application.CatalogTradingReadiness.*;
import com.pos.settings.application.BranchContextReadiness;
import com.pos.tax.infrastructure.*;
import com.pos.platform.api.SetupException;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class TaxCatalogReadinessService implements TaxCatalogReadiness {
  private final TaxAssignmentRepository assignments;private final TaxPolicyRepository policies;private final TaxAssignmentCatalog catalog;private final BranchContextReadiness contexts;private final AccessPolicy access;private final CatalogReadinessDecisionPolicy decisions;
  public TaxCatalogReadinessService(TaxAssignmentRepository assignments,TaxPolicyRepository policies,TaxAssignmentCatalog catalog,BranchContextReadiness contexts,AccessPolicy access,CatalogReadinessDecisionPolicy decisions){this.assignments=assignments;this.policies=policies;this.catalog=catalog;this.contexts=contexts;this.access=access;this.decisions=decisions;}
  @Override @Transactional(propagation=Propagation.MANDATORY)
  public Evaluation evaluate(Subject s,Scope scope){
    try{
      var actor=ReadinessAccess.actor();if(!actor.businessId().equals(s.tenantId())||!scope.productId().equals(s.productId())||!scope.tenantId().equals(s.tenantId()))throw new org.springframework.security.access.AccessDeniedException("Readiness scope mismatch");
      var snapshot=catalog.captureTaxAssignment(s.productId(),s.at());var result=new ArrayList<Evidence>();
      for(var branch:scope.branchIds()){
        ReadinessAccess.branch(access,actor,branch);var ctx=contexts.captureReadiness(actor,branch,s.at());var a=assignments.currentReadiness(s.tenantId(),branch,s.productId(),s.at());var p=policies.getReadiness(s.tenantId(),a.source().policyId());var c=p.configuration();
        if(!p.status().equals("APPROVED")||p.version()!=a.source().policyVersion())throw new SetupException("TAX_POLICY_NOT_APPROVED",409);
        if(!a.configurationDigest().equals(snapshot.configurationDigest()))throw new SetupException("TAX_ASSIGNMENT_CATALOG_CHANGED",409);
        if(!ctx.jurisdiction().equals(c.jurisdiction()))throw new SetupException("BRANCH_CONTEXT_JURISDICTION_MISMATCH",409);
        if(!ctx.currencyCode().equals(c.currencyCode())||ctx.currencyScale()!=c.currencyScale())throw new SetupException("BRANCH_CONTEXT_CURRENCY_MISMATCH",409);
        boolean inclusive=c.basis()==com.pos.tax.domain.TaxPolicy.Basis.INCLUSIVE;
        if(snapshot.taxInclusive().isEmpty()||snapshot.taxInclusive().stream().anyMatch(value->value!=inclusive))throw new SetupException("TAX_PRICE_BASIS_MISMATCH",409);
        if(s.at().isBefore(c.validFrom())||!s.at().isBefore(c.validUntil())||a.source().validFrom().isBefore(c.validFrom())||a.source().validUntil().isAfter(c.validUntil()))throw new SetupException("TAX_ASSIGNMENT_OUTSIDE_POLICY_PERIOD",409);
        result.add(new Evidence(branch,ctx.contextId(),ctx.contextVersion(),a.id(),a.version(),p.id(),p.version(),a.configurationDigest(),ctx.jurisdiction(),ctx.currencyCode(),ctx.currencyScale(),CatalogReadinessModels.latest(ctx.validFrom(),a.source().validFrom(),c.validFrom()),CatalogReadinessModels.earliest(ctx.validUntil(),a.source().validUntil(),c.validUntil(),snapshot.priceValidUntil())));
      }return new Evaluation("TAX",result);
    }catch(SetupException e){throw new CatalogException(e.code(),e.status());}
  }
  @Transactional(propagation=Propagation.MANDATORY)
  public Proof requireReady(Subject s){var d=decisions.require(s,"TAX");if(!d.evaluation().equals(evaluate(s,d.coverage())))throw new CatalogException("TAX_READINESS_SOURCE_CHANGED",409);return new Proof(s.tenantId(),s.productId(),s.activationVersion(),s.configurationDigest(),d.id(),0,d.validFrom(),d.validUntil());}
}
