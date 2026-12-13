package com.pos.catalog.application;
import com.pos.access.application.ReadinessAccess;
import com.pos.catalog.application.CatalogReadinessModels.*;
import com.pos.catalog.application.CatalogTradingReadiness.Subject;
import com.pos.catalog.infrastructure.*;
import com.pos.tax.application.TaxCatalogReadiness;
import com.pos.compliance.application.ComplianceCatalogReadiness;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.idempotency.LocalCommandExecutor;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.json.JsonMapper;

@Service
public class CatalogReadinessIssuer {
  private final CatalogReadinessScopeService scopes;private final CatalogReadinessRepository repository;private final CatalogRepository catalog;private final CatalogReadinessCandidateReader candidates;
  private final TaxCatalogReadiness tax;private final ComplianceCatalogReadiness compliance;private final LocalCommandExecutor commands;private final AuditRecorder audit;private final JsonMapper json;
  public CatalogReadinessIssuer(CatalogReadinessScopeService scopes,CatalogReadinessRepository repository,CatalogRepository catalog,CatalogReadinessCandidateReader candidates,TaxCatalogReadiness tax,ComplianceCatalogReadiness compliance,LocalCommandExecutor commands,AuditRecorder audit,JsonMapper json){this.scopes=scopes;this.repository=repository;this.catalog=catalog;this.candidates=candidates;this.tax=tax;this.compliance=compliance;this.commands=commands;this.audit=audit;this.json=json;}
  @Transactional(timeout=20)
  public Result issue(UUID key,UUID product,long expected,IssueInput input){
    scopes.permission("issue");CatalogReadinessScopeService.validCommand(key,expected);if(input==null||input.coverageId()==null||input.coverageVersion()==null||input.coverageVersion()!=1||input.intent()==null)throw new CatalogException("INVALID_READINESS_INPUT",422);
    var a=ReadinessAccess.actor();Runnable authorize=()->{scopes.permission("issue");var c=scopes.forUse(input.coverageId());if(!c.productId().equals(product))throw new CatalogException("NOT_FOUND",404);};authorize.run();
    var r=commands.execute(new LocalCommandExecutor.Command(a.businessId(),null,a.userId(),"CATALOG_READINESS_ISSUE",key,"CATALOG_PRODUCT",product,expected,LocalCommandExecutor.hashCanonicalPayload("catalog-readiness-issue-v1:"+json.writeValueAsString(input))),authorize,()->{
      authorize.run();repository.lockCoverage(a.businessId(),input.coverageId());var c=scopes.forUse(input.coverageId());var at=CatalogReadinessScopeService.now();var scope=scopes.scope(c,at);var p=catalog.product(a.businessId(),product);
      if(p.version()!=expected)throw new CatalogException("VERSION_MISMATCH",412);
      String required=switch(input.intent()){case ACTIVATE->"DRAFT";case REACTIVATE->"INACTIVE";case CURRENT->"ACTIVE";};if(!p.status().equals(required))throw new CatalogException("INVALID_PRODUCT_STATE",409);
      long target=input.intent()==Intent.CURRENT?expected:expected+1;var candidate=candidates.read(a.businessId(),p,target,at);var subject=new Subject(a.businessId(),product,target,candidate.configurationDigest(),at);
      var t=tax.evaluate(subject,scope);var comp=compliance.evaluate(subject,scope);validate(t,"TAX",scope);validate(comp,"COMPLIANCE",scope);
      var until=CatalogReadinessModels.earliest(scope.validUntil(),candidate.priceValidUntil());for(var e:t.branches())until=CatalogReadinessModels.earliest(until,e.validUntil());for(var e:comp.branches())until=CatalogReadinessModels.earliest(until,e.validUntil());
      var id=UUID.randomUUID();var bundle=new Bundle(id,product,c.id(),c.version(),target,candidate.configurationDigest(),input.intent(),UUID.randomUUID(),UUID.randomUUID(),a.userId(),at,until,"CATALOG_READINESS_DECISIONS_ONLY");
      repository.decision(bundle.taxDecisionId(),bundle,scope,t);repository.decision(bundle.complianceDecisionId(),bundle,scope,comp);repository.bundle(a.businessId(),bundle);
      audit.appendReadinessChange(new AuditRecorder.ReadinessChange(a.businessId(),a.userId(),a.authorizationEpoch(),id,"READINESS_DECISIONS_ISSUED"));return new LocalCommandExecutor.ResultReference("CATALOG_READINESS_BUNDLE",id,0);
    });authorize.run();return new Result(r.resourceId(),r.resourceVersion(),"RECORDED");
  }
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public Bundle get(UUID id){scopes.permission("read");var b=repository.bundle(ReadinessAccess.actor().businessId(),id);scopes.get(b.coverageId());return b;}
  private static void validate(Evaluation eval,String kind,Scope scope){if(!eval.kind().equals(kind)||!eval.branches().stream().map(Evidence::branchId).toList().equals(scope.branchIds()))throw new CatalogException("READINESS_EVIDENCE_INCOMPLETE",409);}
}
