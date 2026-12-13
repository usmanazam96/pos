package com.pos.compliance.application;

import com.pos.access.application.*;
import com.pos.catalog.application.ComplianceClassificationCatalog;
import com.pos.compliance.application.ComplianceClassificationModels.*;
import com.pos.compliance.infrastructure.ComplianceClassificationRepository;
import com.pos.platform.api.SetupException;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.idempotency.LocalCommandExecutor;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.json.JsonMapper;

/** Reviewed applicability records only; no profile satisfaction or trading proof is manufactured. */
@Service
public class ComplianceClassificationService {
  private final ComplianceClassificationRepository repository;private final ComplianceClassificationCatalog catalog;private final AccessPolicy access;
  private final LocalCommandExecutor commands;private final AuditRecorder audit;private final JsonMapper json;private final Clock clock;
  @Autowired public ComplianceClassificationService(ComplianceClassificationRepository repository,ComplianceClassificationCatalog catalog,AccessPolicy access,LocalCommandExecutor commands,AuditRecorder audit,JsonMapper json){this(repository,catalog,access,commands,audit,json,Clock.systemUTC());}
  ComplianceClassificationService(ComplianceClassificationRepository repository,ComplianceClassificationCatalog catalog,AccessPolicy access,LocalCommandExecutor commands,AuditRecorder audit,JsonMapper json,Clock clock){this.repository=repository;this.catalog=catalog;this.access=access;this.commands=commands;this.audit=audit;this.json=json;this.clock=clock;}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public Classification get(UUID id){var a=require("read","READ");return repository.get(a.businessId(),a.activeBranchId(),id);}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public Page list(UUID after){var a=require("read","READ");var rows=repository.list(a.businessId(),a.activeBranchId(),after);return new Page(rows.stream().limit(50).toList(),rows.size()>50?rows.get(49).id():null);}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public List<Event> history(UUID id){var a=require("read","READ");repository.get(a.businessId(),a.activeBranchId(),id);return repository.history(a.businessId(),a.activeBranchId(),id);}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public Inspection inspect(UUID product){
    var a=require("read","READ");var at=now();var c=repository.current(a.businessId(),a.activeBranchId(),product,at);live(c.source(),at);
    var snapshot=catalog.captureClassification(product);
    if(!snapshot.configurationDigest().equals(c.configurationDigest()))throw new SetupException("COMPLIANCE_CATALOG_CHANGED",409);
    var i=c.source();var until=i.nextReviewAt().isBefore(i.validUntil())?i.nextReviewAt():i.validUntil();
    return new Inspection(c.id(),c.version(),a.activeBranchId(),product,snapshot.productVersion(),c.configurationDigest(),i.jurisdiction(),i.applicability(),i.classificationCode(),
        i.applicability()==Applicability.APPLICABLE?"PROFILE_REQUIRED":"NOT_APPLICABLE_REVIEWED",at,until,"COMPLIANCE_CLASSIFICATION_INSPECTION_ONLY");
  }
  @Transactional(timeout=20) public Result create(UUID key,Input input){
    var a=require("manage","MANAGE");var value=normalize(input);if(key==null)throw new SetupException("INVALID_COMMAND",422);Runnable authorize=()->require("manage","MANAGE");
    var ref=commands.execute(new LocalCommandExecutor.Command(a.businessId(),a.activeBranchId(),a.userId(),"COMPLIANCE_CLASSIFICATION_DRAFT",key,"BRANCH",a.activeBranchId(),0,hash(value)),authorize,()->{
      authorize.run();var at=now();live(value,at);var capture=catalog.captureClassification(value.productId());
      if(capture.productVersion()!=value.productVersion())throw new SetupException("CATALOG_VERSION_MISMATCH",412);
      var id=UUID.randomUUID();repository.insert(a.businessId(),new Classification(id,a.activeBranchId(),value,capture.configurationDigest(),a.userId(),at,"DRAFT",0));
      evidence(new Event(UUID.randomUUID(),id,"DRAFTED",-1,0,a.userId(),value.reason(),at));return new LocalCommandExecutor.ResultReference("COMPLIANCE_CLASSIFICATION_DRAFT",id,0);
    });authorize.run();return new Result(ref.resourceId(),ref.resourceVersion(),"DRAFT");
  }
  @Transactional(timeout=20) public Result approve(UUID key,UUID id,long expected,Reason reason){return transition(key,id,expected,reason,true);}
  @Transactional(timeout=20) public Result withdraw(UUID key,UUID id,long expected,Reason reason){return transition(key,id,expected,reason,false);}
  private Result transition(UUID key,UUID id,long expected,Reason input,boolean approval){
    String permission=approval?"approve":"withdraw",action=approval?"APPROVE":"WITHDRAW",status=approval?"APPROVED":"WITHDRAWN";var a=require(permission,action);
    if(key==null||id==null||expected<0||expected==Long.MAX_VALUE||input==null)throw new SetupException("INVALID_COMMAND",422);var reason=text(input.reason(),500);Runnable authorize=()->require(permission,action);
    var ref=commands.execute(new LocalCommandExecutor.Command(a.businessId(),a.activeBranchId(),a.userId(),"COMPLIANCE_CLASSIFICATION_"+action,key,"COMPLIANCE_CLASSIFICATION",id,expected,hash(new Reason(reason))),authorize,()->{
      authorize.run();var before=repository.get(a.businessId(),a.activeBranchId(),id);
      if(before.version()!=expected)throw new SetupException("VERSION_MISMATCH",412);
      if(!before.status().equals(approval?"DRAFT":"APPROVED"))throw new SetupException("INVALID_COMPLIANCE_CLASSIFICATION_STATE",409);var at=now();
      if(approval){
        if(before.createdBy().equals(a.userId()))throw new SetupException("INDEPENDENT_COMPLIANCE_REVIEWER_REQUIRED",409);live(before.source(),at);
        var capture=catalog.captureClassification(before.source().productId());
        if(capture.productVersion()!=before.source().productVersion()||!capture.configurationDigest().equals(before.configurationDigest()))throw new SetupException("COMPLIANCE_CATALOG_CHANGED",409);
        if(repository.overlaps(a.businessId(),a.activeBranchId(),before.source()))throw new SetupException("COMPLIANCE_CLASSIFICATION_PERIOD_OVERLAP",409);
      }
      repository.state(a.businessId(),a.activeBranchId(),id,expected,status);evidence(new Event(UUID.randomUUID(),id,status,expected,expected+1,a.userId(),reason,at));return new LocalCommandExecutor.ResultReference("COMPLIANCE_CLASSIFICATION_"+status,id,expected+1);
    });authorize.run();return new Result(ref.resourceId(),ref.resourceVersion(),status);
  }
  private void evidence(Event e){var a=ActiveBranchAccess.actor();repository.event(a.businessId(),a.activeBranchId(),e);audit.appendSetupChange(new AuditRecorder.SetupChange(a.businessId(),a.activeBranchId(),a.userId(),a.authorizationEpoch(),e.id(),e.id(),AuditRecorder.SetupKind.valueOf("COMPLIANCE_CLASSIFICATION_"+e.action())));}
  private BrowserActor require(String p,String action){var a=ActiveBranchAccess.actor();ActiveBranchAccess.require(access,a,"compliance.classifications."+p,"compliance",action);return a;}
  private Instant now(){return clock.instant().truncatedTo(ChronoUnit.MICROS);}
  private String hash(Object value){return LocalCommandExecutor.hashCanonicalPayload("compliance-classification-v1:"+json.writeValueAsString(value));}
  private static void live(Input i,Instant at){
    if(!at.isBefore(i.validUntil()))throw new SetupException("COMPLIANCE_CLASSIFICATION_EXPIRED",409);
    if(!at.isBefore(i.nextReviewAt()))throw new SetupException("COMPLIANCE_REVIEW_EXPIRED",409);
  }
  private static Input normalize(Input i){
    if(i==null||i.productId()==null||i.productVersion()==null||i.productVersion()<0||i.applicability()==null||i.validFrom()==null||i.validUntil()==null||i.nextReviewAt()==null
      ||!i.validUntil().isAfter(i.validFrom())||!i.nextReviewAt().isAfter(i.validFrom())||i.nextReviewAt().isAfter(i.validUntil())
      ||i.validFrom().getNano()%1000!=0||i.validUntil().getNano()%1000!=0||i.nextReviewAt().getNano()%1000!=0)throw new SetupException("INVALID_COMPLIANCE_CLASSIFICATION",422);
    var jurisdiction=text(i.jurisdiction(),120).toUpperCase(Locale.ROOT).replaceAll(" +"," ");
    if(!jurisdiction.matches("[A-Z0-9][A-Z0-9_.:/ -]{0,119}"))throw new SetupException("INVALID_COMPLIANCE_JURISDICTION",422);
    String code=null;
    if(i.applicability()==Applicability.APPLICABLE){code=text(i.classificationCode(),64).toUpperCase(Locale.ROOT);if(!code.matches("[A-Z0-9][A-Z0-9_.:-]{0,63}"))throw new SetupException("INVALID_COMPLIANCE_CODE",422);}
    else if(i.classificationCode()!=null)throw new SetupException("NOT_APPLICABLE_HAS_CLASSIFICATION_CODE",422);
    return new Input(i.productId(),i.productVersion(),jurisdiction,i.applicability(),code,i.validFrom(),i.validUntil(),i.nextReviewAt(),text(i.authorityRef(),200),text(i.evidenceRef(),200),text(i.reason(),500));
  }
  private static String text(String s,int max){if(s==null||s.isBlank()||s.length()>max||s.codePoints().anyMatch(Character::isISOControl))throw new SetupException("INVALID_COMPLIANCE_CLASSIFICATION",422);return s.strip();}
}
