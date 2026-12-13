package com.pos.compliance.application;
import com.pos.access.application.*;
import com.pos.catalog.application.*;
import com.pos.catalog.application.CatalogReadinessModels.*;
import com.pos.catalog.application.CatalogTradingReadiness.*;
import com.pos.compliance.infrastructure.ComplianceClassificationRepository;
import com.pos.settings.application.BranchContextReadiness;
import com.pos.platform.api.SetupException;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class ComplianceCatalogReadinessService implements ComplianceCatalogReadiness {
  private final ComplianceClassificationRepository classifications;private final ComplianceClassificationCatalog catalog;private final BranchContextReadiness contexts;private final AccessPolicy access;private final CatalogReadinessDecisionPolicy decisions;
  public ComplianceCatalogReadinessService(ComplianceClassificationRepository classifications,ComplianceClassificationCatalog catalog,BranchContextReadiness contexts,AccessPolicy access,CatalogReadinessDecisionPolicy decisions){this.classifications=classifications;this.catalog=catalog;this.contexts=contexts;this.access=access;this.decisions=decisions;}
  @Override @Transactional(propagation=Propagation.MANDATORY)
  public Evaluation evaluate(Subject s,Scope scope){
    try{
      var actor=ReadinessAccess.actor();if(!actor.businessId().equals(s.tenantId())||!scope.productId().equals(s.productId())||!scope.tenantId().equals(s.tenantId()))throw new org.springframework.security.access.AccessDeniedException("Readiness scope mismatch");
      var snapshot=catalog.captureClassification(s.productId());var result=new ArrayList<Evidence>();
      for(var branch:scope.branchIds()){
        ReadinessAccess.branch(access,actor,branch);var ctx=contexts.captureReadiness(actor,branch,s.at());var c=classifications.currentReadiness(s.tenantId(),branch,s.productId(),s.at());var i=c.source();
        if(!s.at().isBefore(i.nextReviewAt()))throw new SetupException("COMPLIANCE_REVIEW_EXPIRED",409);
        if(i.applicability()!=ComplianceClassificationModels.Applicability.NOT_APPLICABLE)throw new SetupException("COMPLIANCE_PROFILE_CONTROLS_REQUIRED",409);
        if(!i.jurisdiction().equals(ctx.jurisdiction()))throw new SetupException("BRANCH_CONTEXT_JURISDICTION_MISMATCH",409);
        if(!c.configurationDigest().equals(snapshot.configurationDigest()))throw new SetupException("COMPLIANCE_CATALOG_CHANGED",409);
        result.add(new Evidence(branch,ctx.contextId(),ctx.contextVersion(),c.id(),c.version(),null,null,c.configurationDigest(),ctx.jurisdiction(),ctx.currencyCode(),ctx.currencyScale(),CatalogReadinessModels.latest(ctx.validFrom(),i.validFrom()),CatalogReadinessModels.earliest(ctx.validUntil(),i.validUntil(),i.nextReviewAt())));
      }return new Evaluation("COMPLIANCE",result);
    }catch(SetupException e){throw new CatalogException(e.code(),e.status());}
  }
  @Transactional(propagation=Propagation.MANDATORY)
  public Proof requireReady(Subject s){var d=decisions.require(s,"COMPLIANCE");if(!d.evaluation().equals(evaluate(s,d.coverage())))throw new CatalogException("COMPLIANCE_READINESS_SOURCE_CHANGED",409);return new Proof(s.tenantId(),s.productId(),s.activationVersion(),s.configurationDigest(),d.id(),0,d.validFrom(),d.validUntil());}
}
