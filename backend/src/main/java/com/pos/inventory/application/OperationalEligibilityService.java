package com.pos.inventory.application;
import com.pos.access.application.*;
import com.pos.catalog.application.*;
import com.pos.inventory.application.OperationalEligibilityModels.*;
import com.pos.inventory.infrastructure.*;
import com.pos.platform.api.SetupException;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.idempotency.LocalCommandExecutor;
import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.json.JsonMapper;

/** Opening-only, untracked inventory owner. Never stores a second balance or treats missing facts as zero. */
@Service
public class OperationalEligibilityService implements OperationalEligibility, InventorySalePreparation {
  private final OperationalEligibilityRepository repository;private final LocationRepository locations;private final OperationalCatalog catalog;private final AccessPolicy access;private final LocalCommandExecutor commands;private final AuditRecorder audit;private final JsonMapper json;
  public OperationalEligibilityService(OperationalEligibilityRepository repository,LocationRepository locations,OperationalCatalog catalog,AccessPolicy access,LocalCommandExecutor commands,AuditRecorder audit,JsonMapper json){this.repository=repository;this.locations=locations;this.catalog=catalog;this.access=access;this.commands=commands;this.audit=audit;this.json=json;}
  private BrowserActor require(String verb){var a=ActiveBranchAccess.actor();ActiveBranchAccess.require(access,a,"inventory.eligibility."+verb,"inventory","ELIGIBILITY_"+verb.toUpperCase(Locale.ROOT));return a;}
  private BrowserActor availability(String verb){var a=ActiveBranchAccess.actor();ActiveBranchAccess.require(access,a,"inventory.availability."+verb,"inventory","AVAILABILITY_"+verb.toUpperCase(Locale.ROOT));return a;}
  private OperationalCatalog.Snapshot live(UUID variant,Instant at){try{return catalog.requireOperational(variant,at);}catch(CatalogException e){throw new SetupException(e.code(),e.status());}}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public Review get(UUID id){var a=require("read");return repository.get(a.businessId(),a.activeBranchId(),id);}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public List<Event> history(UUID id){var a=require("read");repository.get(a.businessId(),a.activeBranchId(),id);return repository.history(a.businessId(),a.activeBranchId(),id);}
  @Transactional(timeout=20) public Result create(UUID key,UUID location,UUID variant,long expectedPoolVersion,Input input){
    var a=require("manage");valid(key,expectedPoolVersion);var i=normalize(input);Runnable authorize=()->{require("manage");locations.read(a.businessId(),a.activeBranchId(),location);};authorize.run();
    var result=commands.execute(new LocalCommandExecutor.Command(a.businessId(),a.activeBranchId(),a.userId(),"ELIGIBILITY_DRAFT",key,"INVENTORY_LOCATION",location,expectedPoolVersion,hash(List.of(variant,i))),authorize,()->{
      var at=now();var c=live(variant,at);var l=locations.read(a.businessId(),a.activeBranchId(),location);sellable(l);var s=requiredStock(a,location,variant,true);sound(s);if(new BigDecimal(s.physicalOnHand()).signum()==0)throw new SetupException("NO_STOCK_TO_REVIEW",409);if(s.poolVersion()!=expectedPoolVersion)throw new SetupException("VERSION_MISMATCH",412);if(!s.baseUnitId().equals(c.baseUnitId()))throw new SetupException("STOCK_UNIT_CHANGED",409);period(i,at);
      var id=UUID.randomUUID();repository.insert(a.businessId(),new Review(id,a.activeBranchId(),s,c.productVersion(),c.configurationDigest(),i,a.userId(),at,"DRAFT",0));event(new Event(UUID.randomUUID(),id,"DRAFTED",-1,0,a.userId(),i.reason(),at));return new LocalCommandExecutor.ResultReference("ELIGIBILITY_DRAFT",id,0);
    });authorize.run();return new Result(result.resourceId(),result.resourceVersion(),"DRAFT");
  }
  @Transactional(timeout=20) public Result transition(UUID key,UUID id,long expected,Reason input,boolean approve){
    var verb=approve?"approve":"withdraw";var a=require(verb);valid(key,expected);if(input==null)throw new SetupException("INVALID_ELIGIBILITY_INPUT",422);var reason=text(input.reason(),500);var status=approve?"APPROVED":"WITHDRAWN";Runnable authorize=()->{require(verb);repository.get(a.businessId(),a.activeBranchId(),id);};
    var result=commands.execute(new LocalCommandExecutor.Command(a.businessId(),a.activeBranchId(),a.userId(),"ELIGIBILITY_"+(approve?"APPROVE":"WITHDRAW"),key,"INVENTORY_ELIGIBILITY",id,expected,hash(new Reason(reason))),authorize,()->{
      var r=repository.get(a.businessId(),a.activeBranchId(),id);if(r.version()!=expected)throw new SetupException("VERSION_MISMATCH",412);if(!r.status().equals(approve?"DRAFT":"APPROVED"))throw new SetupException("INVALID_ELIGIBILITY_STATE",409);var at=now();
      if(approve){if(r.createdBy().equals(a.userId()))throw new SetupException("INDEPENDENT_ELIGIBILITY_REVIEWER_REQUIRED",409);var c=live(r.stock().variantId(),at);sellable(locations.read(a.businessId(),a.activeBranchId(),r.stock().locationId()));var s=requiredStock(a,r.stock().locationId(),r.stock().variantId(),true);sound(s);matches(r,s,c);period(r.source(),at);if(repository.current(a.businessId(),a.activeBranchId(),s.poolId(),true)!=null)throw new SetupException("ELIGIBILITY_REVIEW_EXISTS",409);}
      repository.state(a.businessId(),a.activeBranchId(),id,expected,status);event(new Event(UUID.randomUUID(),id,status,expected,expected+1,a.userId(),reason,at));return new LocalCommandExecutor.ResultReference("ELIGIBILITY_"+status,id,expected+1);
    });authorize.run();return new Result(result.resourceId(),result.resourceVersion(),status);
  }
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public Availability read(UUID location,UUID variant){availability("read");return evaluate(location,variant,false);}
  @Override @Transactional(propagation=Propagation.MANDATORY) public Availability requireAvailable(UUID location,UUID variant,String baseQuantity){
    availability("use");if(org.springframework.transaction.support.TransactionSynchronizationManager.isCurrentTransactionReadOnly())throw new SetupException("WRITE_TRANSACTION_REQUIRED",409);
    if(baseQuantity==null||!baseQuantity.matches("(?:0|[1-9][0-9]{0,13})(?:\\.[0-9]{1,6})?")||new BigDecimal(baseQuantity).signum()<=0)throw new SetupException("INVALID_BASE_QUANTITY",422);
    try{catalog.requireQuantity(variant,new BigDecimal(baseQuantity));}catch(com.pos.catalog.domain.CatalogValidationException e){throw new SetupException("INVALID_BASE_QUANTITY",422);}catch(CatalogException e){throw new SetupException(e.code(),e.status());}
    var result=evaluate(location,variant,true);if(!result.completeness().equals("CURRENT_ON_HAND_COMPLETE"))throw new SetupException("AVAILABILITY_UNKNOWN",409);if(result.availableToSell()==null||new BigDecimal(result.availableToSell()).compareTo(new BigDecimal(baseQuantity))<0||!List.of("AVAILABLE","OUT").contains(result.status()))throw new SetupException("INSUFFICIENT_AVAILABLE",409);
    return result;
  }
  @Override @Transactional(propagation=Propagation.MANDATORY) public InventorySalePreparation.Plan plan(UUID location,UUID variant,String quantity){
    // A preparation is not a reservation. The future posting transaction must obtain a fresh plan and consume it atomically.
    var a=availability("use");Availability current;
    if(org.springframework.transaction.support.TransactionSynchronizationManager.isCurrentTransactionReadOnly()){
      try{catalog.requireQuantity(variant,new BigDecimal(quantity));}catch(com.pos.catalog.domain.CatalogValidationException e){throw new SetupException("INVALID_BASE_QUANTITY",422);}
      current=evaluate(location,variant,false);if(!current.completeness().equals("CURRENT_ON_HAND_COMPLETE"))throw new SetupException("AVAILABILITY_UNKNOWN",409);
    }else {repository.lockCost(a.businessId(),a.activeBranchId(),variant);current=requireAvailable(location,variant,quantity);}
    var remaining=new BigDecimal(quantity);if(remaining.signum()<=0||remaining.compareTo(new BigDecimal(current.availableToSell()))>0)throw new SetupException("INSUFFICIENT_AVAILABLE",409);
    var allocations=new ArrayList<InventorySalePreparation.Allocation>();for(var receipt:repository.receipts(a.businessId(),a.activeBranchId(),current.eligibilityReviewId())){if(remaining.signum()==0)break;var before=new BigDecimal(receipt.baseQuantity());if(before.signum()==0)continue;var used=remaining.min(before);allocations.add(new InventorySalePreparation.Allocation(receipt.movementId(),receipt.baseQuantity(),com.pos.inventory.domain.StockAmounts.text(used)));remaining=remaining.subtract(used);}
    if(remaining.signum()!=0)throw new SetupException("ELIGIBILITY_RECEIPT_COVERAGE_INCOMPLETE",409);
    var source=current.source();return new InventorySalePreparation.Plan(source.poolId(),source.poolVersion(),source.balanceVersion(),current.eligibilityReviewId(),current.eligibilityVersion(),current.eligibleOnHand(),quantity,allocations,current.validUntil());
  }
  private Availability evaluate(UUID location,UUID variant,boolean lock){
    var a=ActiveBranchAccess.actor();var l=locations.read(a.businessId(),a.activeBranchId(),location);var at=now();OperationalCatalog.Snapshot c=live(variant,at);String failure=null;
    var s=repository.stock(a.businessId(),a.activeBranchId(),location,variant,lock);Review r=null;String status="UNKNOWN",eligible=null,available=null;var reasons=new ArrayList<String>();Instant until=null;
    if(s==null)reasons.add("STOCK_NOT_INITIALIZED");else{
      try{sound(s);}catch(SetupException e){failure=e.code();}
      if(l.type()!=LocationModels.Type.SELLABLE){status="BLOCKED";eligible="0";available="0";reasons.add("LOCATION_NOT_SELLABLE");}
      if(failure!=null)reasons.add(failure);
      if(failure==null&&l.type()==LocationModels.Type.SELLABLE){
        r=repository.current(a.businessId(),a.activeBranchId(),s.poolId(),lock);
        try{if(r==null)throw new SetupException("ELIGIBILITY_REVIEW_REQUIRED",409);matches(r,s,c);period(r.source(),at);var remaining=repository.receipts(a.businessId(),a.activeBranchId(),r.id()).stream().map(x->new BigDecimal(x.baseQuantity())).reduce(BigDecimal.ZERO,BigDecimal::add);status=remaining.signum()==0?"OUT":"AVAILABLE";eligible=com.pos.inventory.domain.StockAmounts.text(remaining);available=eligible;if(new BigDecimal(s.physicalOnHand()).compareTo(new BigDecimal(eligible))>0)reasons.add("UNREVIEWED_INBOUND");until=CatalogReadinessModels.earliest(r.source().validUntil(),r.source().nextReviewAt(),c.validUntil());}catch(SetupException e){reasons.add(e.code());}
      }
    }
    return new Availability(a.activeBranchId(),location,variant,s==null?c.baseUnitId():s.baseUnitId(),s==null?null:s.physicalOnHand(),eligible,"0",available,null,null,null,status,reasons,at,until,s,r==null?null:r.id(),r==null?null:r.version(),c.taxDecisionId(),c.complianceDecisionId(),status.equals("AVAILABLE")||status.equals("OUT")?"CURRENT_ON_HAND_COMPLETE":"INCOMPLETE","REVIEWED_RECEIPT_REMAINDER_NO_RESERVATION_WRITES");
  }
  private Stock requiredStock(BrowserActor a,UUID location,UUID variant,boolean lock){var s=repository.stock(a.businessId(),a.activeBranchId(),location,variant,lock);if(s==null)throw new SetupException("STOCK_NOT_INITIALIZED",409);return s;}
  private static void sound(Stock s){if(s.movementCount()<1||s.movementQuantity()==null||new BigDecimal(s.physicalOnHand()).compareTo(new BigDecimal(s.movementQuantity()))!=0||s.poolVersion()!=s.balanceVersion()||s.poolVersion()!=s.movementCount())throw new SetupException("STOCK_SOURCE_INCOMPLETE",409);}
  private void matches(Review r,Stock s,OperationalCatalog.Snapshot c){
    if(!r.stock().poolId().equals(s.poolId())||!r.stock().baseUnitId().equals(s.baseUnitId())||s.poolVersion()<r.stock().poolVersion())throw new SetupException("ELIGIBILITY_STOCK_CHANGED",409);
    var a=ActiveBranchAccess.actor();var receipts=repository.receipts(a.businessId(),a.activeBranchId(),r.id());var total=receipts.stream().map(x->new BigDecimal(x.baseQuantity())).reduce(BigDecimal.ZERO,BigDecimal::add);
    if(receipts.size()>1000||!repository.coverageComplete(a.businessId(),a.activeBranchId(),r.id())||receipts.stream().anyMatch(x->new BigDecimal(x.baseQuantity()).signum()<0)||total.compareTo(new BigDecimal(s.physicalOnHand()))>0)throw new SetupException("ELIGIBILITY_RECEIPT_COVERAGE_INCOMPLETE",409);
    if(r.productVersion()!=c.productVersion()||!r.catalogDigest().equals(c.configurationDigest())||!s.baseUnitId().equals(c.baseUnitId()))throw new SetupException("ELIGIBILITY_CATALOG_CHANGED",409);
  }
  private static void sellable(LocationModels.Location l){if(l.type()!=LocationModels.Type.SELLABLE)throw new SetupException("LOCATION_NOT_SELLABLE",409);}
  private void event(Event e){var a=ActiveBranchAccess.actor();repository.event(a.businessId(),a.activeBranchId(),e);audit.appendEligibilityChange(new AuditRecorder.EligibilityChange(a.businessId(),a.activeBranchId(),a.userId(),a.authorizationEpoch(),e.id(),"ELIGIBILITY_"+e.action()));}
  private String hash(Object x){return LocalCommandExecutor.hashCanonicalPayload("inventory-eligibility-v1:"+json.writeValueAsString(x));}
  private static Instant now(){return Instant.now().truncatedTo(ChronoUnit.MICROS);}
  private static void valid(UUID key,long expected){if(key==null||expected<0||expected==Long.MAX_VALUE)throw new SetupException("INVALID_ELIGIBILITY_INPUT",422);}
  private static String text(String s,int n){if(s==null||s.isBlank()||s.length()>n||s.codePoints().anyMatch(Character::isISOControl))throw new SetupException("INVALID_ELIGIBILITY_INPUT",422);return s.strip();}
  private static void period(Input i,Instant at){if(!at.isBefore(i.validUntil())||!at.isBefore(i.nextReviewAt()))throw new SetupException("ELIGIBILITY_REVIEW_EXPIRED",409);}
  private static Input normalize(Input i){if(i==null||i.validUntil()==null||i.nextReviewAt()==null||i.nextReviewAt().isAfter(i.validUntil())||i.validUntil().getNano()%1000!=0||i.nextReviewAt().getNano()%1000!=0)throw new SetupException("INVALID_ELIGIBILITY_INPUT",422);return new Input(i.validUntil(),i.nextReviewAt(),text(i.authorityRef(),200),text(i.evidenceRef(),200),text(i.reason(),500));}
}
