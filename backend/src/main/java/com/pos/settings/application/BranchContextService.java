package com.pos.settings.application;

import com.pos.access.application.*;
import com.pos.platform.api.SetupException;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.idempotency.LocalCommandExecutor;
import com.pos.settings.application.BranchContextModels.*;
import com.pos.settings.infrastructure.BranchContextRepository;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.json.JsonMapper;

/** Authoritative reviewed context facts. Tax/compliance and trading publication remain separate owners. */
@Service
public class BranchContextService implements BranchContextPolicy, BranchContextReadiness {
  private final BranchContextRepository repository;private final BranchRegionPolicy regions;private final AccessPolicy access;
  private final LocalCommandExecutor commands;private final AuditRecorder audit;private final JsonMapper json;private final Clock clock;
  @Autowired public BranchContextService(BranchContextRepository repository,BranchRegionPolicy regions,AccessPolicy access,LocalCommandExecutor commands,AuditRecorder audit,JsonMapper json){this(repository,regions,access,commands,audit,json,Clock.systemUTC());}
  BranchContextService(BranchContextRepository repository,BranchRegionPolicy regions,AccessPolicy access,LocalCommandExecutor commands,AuditRecorder audit,JsonMapper json,Clock clock){this.repository=repository;this.regions=regions;this.access=access;this.commands=commands;this.audit=audit;this.json=json;this.clock=clock;}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public Context get(UUID id){var a=require("read","READ");return repository.get(a.businessId(),a.activeBranchId(),id);}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public Page list(UUID after){var a=require("read","READ");var rows=repository.list(a.businessId(),a.activeBranchId(),after);return new Page(rows.stream().limit(50).toList(),rows.size()>50?rows.get(49).id():null);}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public List<Event> history(UUID id){var a=require("read","READ");repository.get(a.businessId(),a.activeBranchId(),id);return repository.history(a.businessId(),a.activeBranchId(),id);}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public Snapshot current(){require("read","READ");return capture();}
  @Override @Transactional(propagation=Propagation.MANDATORY)
  public Snapshot capture(){
    var a=ActiveBranchAccess.actor();var at=now();var c=repository.current(a.businessId(),a.activeBranchId(),at);live(c.source(),at);region(c,a);
    var i=c.source();var until=i.nextReviewAt().isBefore(i.validUntil())?i.nextReviewAt():i.validUntil();
    return new Snapshot(c.id(),c.version(),a.activeBranchId(),i.jurisdiction(),i.currencyCode(),i.currencyScale(),c.regionId(),c.regionVersion(),c.timezone(),i.validFrom(),at,until,"BRANCH_CONTEXT_FACTS_ONLY");
  }
  @Override @Transactional(propagation=Propagation.MANDATORY)
  public Snapshot captureForWrite(){return captureForWrite(now());}
  @Override @Transactional(propagation=Propagation.MANDATORY)
  public Snapshot captureForWrite(Instant at){
    var a=ActiveBranchAccess.actor();var c=repository.currentReadiness(a.businessId(),a.activeBranchId(),at);live(c.source(),at);region(c,a);var i=c.source();
    return new Snapshot(c.id(),c.version(),a.activeBranchId(),i.jurisdiction(),i.currencyCode(),i.currencyScale(),c.regionId(),c.regionVersion(),c.timezone(),i.validFrom(),at,i.nextReviewAt().isBefore(i.validUntil())?i.nextReviewAt():i.validUntil(),"BRANCH_CONTEXT_FACTS_ONLY");
  }
  @Override @Transactional(propagation=Propagation.MANDATORY)
  public Snapshot requireMatch(String jurisdiction,String currencyCode,int currencyScale){
    var snapshot=capture();
    if(!snapshot.jurisdiction().equals(jurisdiction))throw new SetupException("BRANCH_CONTEXT_JURISDICTION_MISMATCH",409);
    if(!snapshot.currencyCode().equals(currencyCode)||snapshot.currencyScale()!=currencyScale)throw new SetupException("BRANCH_CONTEXT_CURRENCY_MISMATCH",409);
    return snapshot;
  }
  @Override @Transactional(propagation=Propagation.MANDATORY)
  public Snapshot captureReadiness(BrowserActor actor,UUID branch,Instant at){
    ReadinessAccess.branch(access,actor,branch);var c=repository.currentReadiness(actor.businessId(),branch,at);live(c.source(),at);
    var region=regions.captureReadiness(actor,branch);
    if(!region.id().equals(c.regionId())||region.version()!=c.regionVersion()||!region.timezone().equals(c.timezone()))throw new SetupException("BRANCH_CONTEXT_REGION_CHANGED",409);
    var i=c.source();var until=i.nextReviewAt().isBefore(i.validUntil())?i.nextReviewAt():i.validUntil();
    return new Snapshot(c.id(),c.version(),branch,i.jurisdiction(),i.currencyCode(),i.currencyScale(),c.regionId(),c.regionVersion(),c.timezone(),i.validFrom(),at,until,"BRANCH_CONTEXT_FACTS_ONLY");
  }
  @Transactional(timeout=20) public Result create(UUID key,Input input){
    var a=require("manage","MANAGE");var value=normalize(input);if(key==null)throw new SetupException("INVALID_COMMAND",422);Runnable authorize=()->require("manage","MANAGE");
    var ref=commands.execute(new LocalCommandExecutor.Command(a.businessId(),a.activeBranchId(),a.userId(),"BRANCH_CONTEXT_DRAFT",key,"BRANCH",a.activeBranchId(),0,hash(value)),authorize,()->{
      authorize.run();var at=now();live(value,at);var region=regions.capture(a);var id=UUID.randomUUID();
      repository.insert(a.businessId(),new Context(id,a.activeBranchId(),value,region.id(),region.version(),region.timezone(),a.userId(),at,"DRAFT",0));
      evidence(new Event(UUID.randomUUID(),id,"DRAFTED",-1,0,a.userId(),value.reason(),at));return new LocalCommandExecutor.ResultReference("BRANCH_CONTEXT_DRAFT",id,0);
    });authorize.run();return new Result(ref.resourceId(),ref.resourceVersion(),"DRAFT");
  }
  @Transactional(timeout=20) public Result approve(UUID key,UUID id,long expected,Reason reason){return transition(key,id,expected,reason,true);}
  @Transactional(timeout=20) public Result withdraw(UUID key,UUID id,long expected,Reason reason){return transition(key,id,expected,reason,false);}
  private Result transition(UUID key,UUID id,long expected,Reason input,boolean approval){
    String permission=approval?"approve":"withdraw",action=approval?"APPROVE":"WITHDRAW",status=approval?"APPROVED":"WITHDRAWN";var a=require(permission,action);
    if(key==null||id==null||expected<0||expected==Long.MAX_VALUE||input==null)throw new SetupException("INVALID_COMMAND",422);var reason=text(input.reason(),500);Runnable authorize=()->require(permission,action);
    var ref=commands.execute(new LocalCommandExecutor.Command(a.businessId(),a.activeBranchId(),a.userId(),"BRANCH_CONTEXT_"+action,key,"BRANCH_CONTEXT",id,expected,hash(new Reason(reason))),authorize,()->{
      authorize.run();var before=repository.get(a.businessId(),a.activeBranchId(),id);
      if(before.version()!=expected)throw new SetupException("VERSION_MISMATCH",412);
      if(!before.status().equals(approval?"DRAFT":"APPROVED"))throw new SetupException("INVALID_BRANCH_CONTEXT_STATE",409);var at=now();
      if(approval){
        if(before.createdBy().equals(a.userId()))throw new SetupException("INDEPENDENT_BRANCH_CONTEXT_REVIEWER_REQUIRED",409);live(before.source(),at);region(before,a);
        if(repository.overlaps(a.businessId(),a.activeBranchId(),before.source()))throw new SetupException("BRANCH_CONTEXT_PERIOD_OVERLAP",409);
      }
      repository.state(a.businessId(),a.activeBranchId(),id,expected,status);evidence(new Event(UUID.randomUUID(),id,status,expected,expected+1,a.userId(),reason,at));return new LocalCommandExecutor.ResultReference("BRANCH_CONTEXT_"+status,id,expected+1);
    });authorize.run();return new Result(ref.resourceId(),ref.resourceVersion(),status);
  }
  private void region(Context c,BrowserActor a){var current=regions.capture(a);if(!current.id().equals(c.regionId())||current.version()!=c.regionVersion()||!current.timezone().equals(c.timezone()))throw new SetupException("BRANCH_CONTEXT_REGION_CHANGED",409);}
  private void evidence(Event e){var a=ActiveBranchAccess.actor();repository.event(a.businessId(),a.activeBranchId(),e);audit.appendSetupChange(new AuditRecorder.SetupChange(a.businessId(),a.activeBranchId(),a.userId(),a.authorizationEpoch(),e.id(),e.id(),AuditRecorder.SetupKind.valueOf("BRANCH_CONTEXT_"+e.action())));}
  private BrowserActor require(String p,String action){var a=ActiveBranchAccess.actor();ActiveBranchAccess.require(access,a,"settings.context."+p,"settings","CONTEXT_"+action);return a;}
  private Instant now(){return clock.instant().truncatedTo(ChronoUnit.MICROS);}
  private String hash(Object value){return LocalCommandExecutor.hashCanonicalPayload("branch-context-v1:"+json.writeValueAsString(value));}
  private static void live(Input i,Instant at){if(!at.isBefore(i.validUntil()))throw new SetupException("BRANCH_CONTEXT_EXPIRED",409);if(!at.isBefore(i.nextReviewAt()))throw new SetupException("BRANCH_CONTEXT_REVIEW_EXPIRED",409);}
  private static Input normalize(Input i){
    if(i==null||i.validFrom()==null||i.validUntil()==null||i.nextReviewAt()==null||!i.validUntil().isAfter(i.validFrom())||!i.nextReviewAt().isAfter(i.validFrom())||i.nextReviewAt().isAfter(i.validUntil())
      ||i.validFrom().getNano()%1000!=0||i.validUntil().getNano()%1000!=0||i.nextReviewAt().getNano()%1000!=0)throw new SetupException("INVALID_BRANCH_CONTEXT",422);
    var jurisdiction=text(i.jurisdiction(),120).toUpperCase(Locale.ROOT).replaceAll(" +"," ");if(!jurisdiction.matches("[A-Z0-9][A-Z0-9_.:/ -]{0,119}"))throw new SetupException("INVALID_BRANCH_CONTEXT_JURISDICTION",422);
    var currency=text(i.currencyCode(),3).toUpperCase(Locale.ROOT);
    if(!currency.equals("PKR")||i.currencyScale()==null||i.currencyScale()!=2)throw new SetupException("UNSUPPORTED_BRANCH_CURRENCY",422);
    return new Input(jurisdiction,currency,i.currencyScale(),i.validFrom(),i.validUntil(),i.nextReviewAt(),text(i.authorityRef(),200),text(i.evidenceRef(),200),text(i.reason(),500));
  }
  private static String text(String s,int max){if(s==null||s.isBlank()||s.length()>max||s.codePoints().anyMatch(Character::isISOControl))throw new SetupException("INVALID_BRANCH_CONTEXT",422);return s.strip();}
}
