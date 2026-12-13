package com.pos.catalog.application;
import com.pos.access.application.*;
import com.pos.catalog.application.CatalogReadinessModels.*;
import com.pos.catalog.application.CatalogTradingReadiness.Subject;
import com.pos.catalog.infrastructure.*;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.idempotency.LocalCommandExecutor;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.json.JsonMapper;

@Service
public class CatalogReadinessScopeService implements CatalogReadinessDecisionPolicy {
  private final CatalogReadinessRepository repository;private final CatalogRepository catalog;private final AccessPolicy access;private final LocalCommandExecutor commands;private final AuditRecorder audit;private final JsonMapper json;
  public CatalogReadinessScopeService(CatalogReadinessRepository repository,CatalogRepository catalog,AccessPolicy access,LocalCommandExecutor commands,AuditRecorder audit,JsonMapper json){this.repository=repository;this.catalog=catalog;this.access=access;this.commands=commands;this.audit=audit;this.json=json;}
  public void permission(String p){ReadinessAccess.require(access,"catalog.readiness."+p,"READINESS_"+p.toUpperCase(Locale.ROOT),null);}
  public void members(Coverage c,String p){for(var b:c.source().branchIds())ReadinessAccess.require(access,"catalog.readiness."+p,"READINESS_"+p.toUpperCase(Locale.ROOT),b);}
  public Scope scope(Coverage c,Instant at){
    if(!c.status().equals("APPROVED")||at.isBefore(c.source().validFrom())||!at.isBefore(c.source().validUntil()))throw new CatalogException("READINESS_COVERAGE_REQUIRED",409);
    if(!at.isBefore(c.source().nextReviewAt()))throw new CatalogException("READINESS_COVERAGE_REVIEW_EXPIRED",409);
    return new Scope(ReadinessAccess.actor().businessId(),c.id(),c.productId(),c.version(),c.source().branchIds(),c.source().validFrom(),CatalogReadinessModels.earliest(c.source().validUntil(),c.source().nextReviewAt()));
  }
  public Coverage forUse(UUID id){permission("use");var c=repository.coverage(ReadinessAccess.actor().businessId(),id);members(c,"use");var a=ReadinessAccess.actor();if(a.activeBranchId()!=null&&!c.source().branchIds().contains(a.activeBranchId()))throw new CatalogException("BRANCH_OUTSIDE_READINESS_COVERAGE",409);return c;}
  @Override @Transactional(propagation=Propagation.MANDATORY)
  public Decision require(Subject subject,String kind){
    permission("use");var a=ReadinessAccess.actor();if(!a.businessId().equals(subject.tenantId()))throw new org.springframework.security.access.AccessDeniedException("Readiness tenant mismatch");
    var c=repository.current(a.businessId(),subject.productId(),subject.at());repository.lockCoverage(a.businessId(),c.id());c=forUse(c.id());var scope=scope(c,subject.at());var bundle=repository.latest(a.businessId(),subject,c.id());
    if(!subject.at().isBefore(bundle.validUntil()))throw new CatalogException("READINESS_DECISION_EXPIRED",409);
    var decision=repository.decision(a.businessId(),kind.equals("TAX")?bundle.taxDecisionId():bundle.complianceDecisionId(),bundle,scope);
    if(!decision.kind().equals(kind)||subject.at().isBefore(decision.validFrom())||!subject.at().isBefore(decision.validUntil()))throw new CatalogException("READINESS_DECISION_EXPIRED",409);return decision;
  }
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public Coverage get(UUID id){permission("read");var c=repository.coverage(ReadinessAccess.actor().businessId(),id);members(c,"read");return c;}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public CoveragePage list(UUID product,UUID after){permission("read");catalog.product(ReadinessAccess.actor().businessId(),product);var rows=repository.list(ReadinessAccess.actor().businessId(),product,after);rows.forEach(c->members(c,"read"));return new CoveragePage(rows.stream().limit(50).toList(),rows.size()>50?rows.get(49).id():null);}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public Scope current(UUID product){permission("read");var at=Instant.now();var c=repository.current(ReadinessAccess.actor().businessId(),product,at);members(c,"read");return scope(c,at);}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public List<Event> history(UUID id){get(id);return repository.history(ReadinessAccess.actor().businessId(),id);}
  @Transactional(timeout=20) public Result create(UUID key,UUID product,long expected,CoverageInput input){
    permission("manage");var i=normalize(input);validCommand(key,expected);var a=ReadinessAccess.actor();Runnable authorize=()->{permission("manage");for(var b:i.branchIds())ReadinessAccess.require(access,"catalog.readiness.manage","READINESS_MANAGE",b);};
    var r=commands.execute(new LocalCommandExecutor.Command(a.businessId(),null,a.userId(),"READINESS_COVERAGE_DRAFT",key,"CATALOG_PRODUCT",product,expected,hash(i)),authorize,()->{
      authorize.run();var p=catalog.product(a.businessId(),product);if(p.version()!=expected)throw new CatalogException("VERSION_MISMATCH",412);if(p.status().equals("DISCONTINUED"))throw new CatalogException("INVALID_PRODUCT_STATE",409);var at=now();live(i,at);
      var id=UUID.randomUUID();repository.insert(a.businessId(),new Coverage(id,product,expected,i,a.userId(),at,"DRAFT",0));event(new Event(UUID.randomUUID(),id,"DRAFTED",-1,0,a.userId(),i.reason(),at));return new LocalCommandExecutor.ResultReference("READINESS_COVERAGE_DRAFT",id,0);
    });authorize.run();return new Result(r.resourceId(),r.resourceVersion(),"DRAFT");
  }
  @Transactional(timeout=20) public Result transition(UUID key,UUID id,long expected,Reason input,boolean approve){
    String p=approve?"approve":"withdraw",action=approve?"APPROVE":"WITHDRAW",status=approve?"APPROVED":"WITHDRAWN";permission(p);validCommand(key,expected);if(input==null)throw new CatalogException("INVALID_READINESS_INPUT",422);var reason=text(input.reason(),500);var a=ReadinessAccess.actor();Runnable authorize=()->{permission(p);members(repository.coverage(a.businessId(),id),p);};
    var r=commands.execute(new LocalCommandExecutor.Command(a.businessId(),null,a.userId(),"READINESS_COVERAGE_"+action,key,"READINESS_COVERAGE",id,expected,hash(new Reason(reason))),authorize,()->{
      var c=repository.coverage(a.businessId(),id);if(c.version()!=expected)throw new CatalogException("VERSION_MISMATCH",412);if(!c.status().equals(approve?"DRAFT":"APPROVED"))throw new CatalogException("INVALID_READINESS_COVERAGE_STATE",409);var at=now();
      if(approve){if(c.createdBy().equals(a.userId()))throw new CatalogException("INDEPENDENT_READINESS_REVIEWER_REQUIRED",409);live(c.source(),at);var product=catalog.product(a.businessId(),c.productId());if(product.status().equals("DISCONTINUED"))throw new CatalogException("INVALID_PRODUCT_STATE",409);if(product.version()!=c.productVersion())throw new CatalogException("READINESS_CATALOG_CHANGED",409);if(repository.overlaps(a.businessId(),c))throw new CatalogException("READINESS_COVERAGE_OVERLAP",409);}
      repository.state(a.businessId(),id,expected,status);event(new Event(UUID.randomUUID(),id,status,expected,expected+1,a.userId(),reason,at));return new LocalCommandExecutor.ResultReference("READINESS_COVERAGE_"+status,id,expected+1);
    });authorize.run();return new Result(r.resourceId(),r.resourceVersion(),status);
  }
  private void event(Event e){var a=ReadinessAccess.actor();repository.event(a.businessId(),e);audit.appendReadinessChange(new AuditRecorder.ReadinessChange(a.businessId(),a.userId(),a.authorizationEpoch(),e.id(),"READINESS_COVERAGE_"+e.action()));}
  private String hash(Object i){return LocalCommandExecutor.hashCanonicalPayload("catalog-readiness-scope-v1:"+json.writeValueAsString(i));}
  static void validCommand(UUID key,long expected){if(key==null||expected<0||expected==Long.MAX_VALUE)throw new CatalogException("INVALID_READINESS_INPUT",422);}
  static Instant now(){return Instant.now().truncatedTo(ChronoUnit.MICROS);}
  private static void live(CoverageInput i,Instant at){if(!at.isBefore(i.validUntil())||!at.isBefore(i.nextReviewAt()))throw new CatalogException("READINESS_COVERAGE_EXPIRED",409);}
  static String text(String s,int max){if(s==null||s.isBlank()||s.length()>max||s.codePoints().anyMatch(Character::isISOControl))throw new CatalogException("INVALID_READINESS_INPUT",422);return s.strip();}
  private static CoverageInput normalize(CoverageInput i){
    if(i==null||i.branchIds()==null||i.branchIds().isEmpty()||i.branchIds().size()>20||i.branchIds().stream().anyMatch(Objects::isNull)||new HashSet<>(i.branchIds()).size()!=i.branchIds().size()||i.validFrom()==null||i.validUntil()==null||i.nextReviewAt()==null||!i.validUntil().isAfter(i.validFrom())||!i.nextReviewAt().isAfter(i.validFrom())||i.nextReviewAt().isAfter(i.validUntil())||i.validFrom().getNano()%1000!=0||i.validUntil().getNano()%1000!=0||i.nextReviewAt().getNano()%1000!=0)throw new CatalogException("INVALID_READINESS_COVERAGE",422);
    return new CoverageInput(i.branchIds().stream().sorted(Comparator.comparing(UUID::toString)).toList(),i.validFrom(),i.validUntil(),i.nextReviewAt(),text(i.authorityRef(),200),text(i.evidenceRef(),200),text(i.reason(),500));
  }
}
