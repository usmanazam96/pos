package com.pos.tax.application;

import com.pos.access.application.*;
import com.pos.catalog.application.TaxAssignmentCatalog;
import com.pos.platform.api.SetupException;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.idempotency.LocalCommandExecutor;
import com.pos.tax.application.TaxAssignmentModels.*;
import com.pos.tax.infrastructure.*;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.json.JsonMapper;

/** Explicit branch/product applicability configuration. Never a catalog tax proof or compliance decision. */
@Service
public class TaxAssignmentService {
  private final TaxAssignmentRepository repository;private final TaxPolicyRepository policies;private final TaxAssignmentCatalog catalog;
  private final AccessPolicy access;private final LocalCommandExecutor commands;private final AuditRecorder audit;private final JsonMapper json;
  public TaxAssignmentService(TaxAssignmentRepository repository,TaxPolicyRepository policies,TaxAssignmentCatalog catalog,AccessPolicy access,LocalCommandExecutor commands,AuditRecorder audit,JsonMapper json){
    this.repository=repository;this.policies=policies;this.catalog=catalog;this.access=access;this.commands=commands;this.audit=audit;this.json=json;
  }
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
  public Assignment get(UUID id){var a=require("read","READ");return repository.get(a.businessId(),a.activeBranchId(),id);}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
  public Page list(UUID after){var a=require("read","READ");var rows=repository.list(a.businessId(),a.activeBranchId(),after);return new Page(rows.stream().limit(50).toList(),rows.size()>50?rows.get(49).id():null);}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
  public List<Event> history(UUID id){var a=require("read","READ");repository.get(a.businessId(),a.activeBranchId(),id);return repository.history(a.businessId(),a.activeBranchId(),id);}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
  public Inspection inspect(UUID product){
    var a=require("read","READ");var at=Instant.now();var assignment=repository.current(a.businessId(),a.activeBranchId(),product,at);
    var policy=policy(assignment.source(),at);var snapshot=catalog.captureTaxAssignment(product,at);matchBasis(snapshot,policy);
    if(!snapshot.configurationDigest().equals(assignment.configurationDigest()))throw new SetupException("TAX_ASSIGNMENT_CATALOG_CHANGED",409);
    var until=assignment.source().validUntil();if(snapshot.priceValidUntil()!=null&&snapshot.priceValidUntil().isBefore(until))until=snapshot.priceValidUntil();
    return new Inspection(assignment.id(),assignment.version(),a.activeBranchId(),product,policy.id(),policy.version(),snapshot.productVersion(),snapshot.configurationDigest(),
        policy.configuration().currencyCode(),policy.configuration().mode().name(),policy.configuration().basis().name(),at,until,"TAX_APPLICABILITY_INSPECTION_ONLY");
  }
  @Transactional(timeout=20)
  public Result create(UUID key,Input input){
    var a=require("manage","MANAGE");var value=normalize(input);if(key==null)throw new SetupException("INVALID_COMMAND",422);
    Runnable authorize=()->require("manage","MANAGE");
    var ref=commands.execute(new LocalCommandExecutor.Command(a.businessId(),a.activeBranchId(),a.userId(),"TAX_ASSIGNMENT_DRAFT",key,"BRANCH",a.activeBranchId(),0,hash(value)),authorize,()->{
      authorize.run();var at=Instant.now().truncatedTo(ChronoUnit.MICROS);var policy=policy(value,at);var snapshot=catalog.captureTaxAssignment(value.productId(),at);matchBasis(snapshot,policy);
      if(snapshot.productVersion()!=value.productVersion())throw new SetupException("CATALOG_VERSION_MISMATCH",412);
      var id=UUID.randomUUID();repository.insert(a.businessId(),new Assignment(id,a.activeBranchId(),value,snapshot.configurationDigest(),a.userId(),at,"DRAFT",0));
      evidence(new Event(UUID.randomUUID(),id,"DRAFTED",-1,0,a.userId(),value.reason(),at));
      return new LocalCommandExecutor.ResultReference("TAX_ASSIGNMENT_DRAFT",id,0);
    });
    authorize.run();return new Result(ref.resourceId(),ref.resourceVersion(),"DRAFT");
  }
  @Transactional(timeout=20)
  public Result approve(UUID key,UUID id,long expected,TaxPolicyModels.Reason input){return transition(key,id,expected,input,true);}
  @Transactional(timeout=20)
  public Result withdraw(UUID key,UUID id,long expected,TaxPolicyModels.Reason input){return transition(key,id,expected,input,false);}
  private Result transition(UUID key,UUID id,long expected,TaxPolicyModels.Reason input,boolean approval){
    String permission=approval?"approve":"withdraw",action=approval?"APPROVE":"WITHDRAW",status=approval?"APPROVED":"WITHDRAWN";
    var a=require(permission,action);
    if(key==null||id==null||expected<0||expected==Long.MAX_VALUE||input==null)throw new SetupException("INVALID_COMMAND",422);
    var reason=text(input.reason(),500);Runnable authorize=()->require(permission,action);
    var ref=commands.execute(new LocalCommandExecutor.Command(a.businessId(),a.activeBranchId(),a.userId(),"TAX_ASSIGNMENT_"+action,key,"TAX_ASSIGNMENT",id,expected,hash(new TaxPolicyModels.Reason(reason))),authorize,()->{
      authorize.run();var before=repository.get(a.businessId(),a.activeBranchId(),id);
      if(before.version()!=expected)throw new SetupException("VERSION_MISMATCH",412);
      if(!before.status().equals(approval?"DRAFT":"APPROVED"))throw new SetupException("INVALID_TAX_ASSIGNMENT_STATE",409);
      var at=Instant.now().truncatedTo(ChronoUnit.MICROS);
      if(approval){
        if(before.createdBy().equals(a.userId()))throw new SetupException("INDEPENDENT_TAX_REVIEWER_REQUIRED",409);
        var policy=policy(before.source(),at);var snapshot=catalog.captureTaxAssignment(before.source().productId(),at);matchBasis(snapshot,policy);
        if(snapshot.productVersion()!=before.source().productVersion()||!snapshot.configurationDigest().equals(before.configurationDigest()))throw new SetupException("TAX_ASSIGNMENT_CATALOG_CHANGED",409);
        if(repository.overlaps(a.businessId(),a.activeBranchId(),before.source()))throw new SetupException("TAX_ASSIGNMENT_PERIOD_OVERLAP",409);
      }
      repository.state(a.businessId(),a.activeBranchId(),id,expected,status);
      evidence(new Event(UUID.randomUUID(),id,status,expected,expected+1,a.userId(),reason,at));
      return new LocalCommandExecutor.ResultReference("TAX_ASSIGNMENT_"+status,id,expected+1);
    });
    authorize.run();return new Result(ref.resourceId(),ref.resourceVersion(),status);
  }
  private TaxPolicyModels.Policy policy(Input source,Instant at){
    var policy=policies.get(ActiveBranchAccess.actor().businessId(),source.policyId());var c=policy.configuration();
    if(!policy.status().equals("APPROVED")||policy.version()!=source.policyVersion())throw new SetupException("TAX_POLICY_NOT_APPROVED",409);
    if(source.validFrom().isBefore(c.validFrom())||source.validUntil().isAfter(c.validUntil()))throw new SetupException("TAX_ASSIGNMENT_OUTSIDE_POLICY_PERIOD",409);
    if(!source.validUntil().isAfter(at))throw new SetupException("TAX_ASSIGNMENT_EXPIRED",409);return policy;
  }
  private static void matchBasis(TaxAssignmentCatalog.Snapshot s,TaxPolicyModels.Policy p){
    boolean inclusive=p.configuration().basis()==com.pos.tax.domain.TaxPolicy.Basis.INCLUSIVE;
    if(s.taxInclusive().isEmpty()||s.taxInclusive().stream().anyMatch(value->value!=inclusive))throw new SetupException("TAX_PRICE_BASIS_MISMATCH",409);
  }
  private void evidence(Event e){
    var a=ActiveBranchAccess.actor();repository.event(a.businessId(),a.activeBranchId(),e);
    audit.appendSetupChange(new AuditRecorder.SetupChange(a.businessId(),a.activeBranchId(),a.userId(),a.authorizationEpoch(),e.id(),e.id(),AuditRecorder.SetupKind.valueOf("TAX_ASSIGNMENT_"+e.action())));
  }
  private BrowserActor require(String permission,String action){var a=ActiveBranchAccess.actor();ActiveBranchAccess.require(access,a,"tax.assignments."+permission,"tax",action);return a;}
  private String hash(Object value){return LocalCommandExecutor.hashCanonicalPayload("tax-assignment-v1:"+json.writeValueAsString(value));}
  private static Input normalize(Input i){
    if(i==null||i.productId()==null||i.policyId()==null||i.productVersion()==null||i.productVersion()<0||i.policyVersion()==null||i.policyVersion()!=1L||i.validFrom()==null||i.validUntil()==null
        ||!i.validUntil().isAfter(i.validFrom())||i.validFrom().getNano()%1000!=0||i.validUntil().getNano()%1000!=0)throw new SetupException("INVALID_TAX_ASSIGNMENT",422);
    return new Input(i.productId(),i.policyId(),i.productVersion(),i.policyVersion(),i.validFrom(),i.validUntil(),text(i.evidenceRef(),200),text(i.reason(),500));
  }
  private static String text(String s,int max){if(s==null||s.isBlank()||s.length()>max||s.codePoints().anyMatch(Character::isISOControl))throw new SetupException("INVALID_TAX_ASSIGNMENT",422);return s.strip();}
}
