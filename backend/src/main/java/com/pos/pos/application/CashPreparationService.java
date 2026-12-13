package com.pos.pos.application;
import com.pos.access.application.*;
import com.pos.catalog.application.*;
import com.pos.inventory.application.InventorySalePreparation;
import com.pos.pos.application.CashModels.*;
import com.pos.pos.infrastructure.CashRepository;
import com.pos.settings.application.BranchContextPolicy;
import com.pos.tax.application.CashPreparationTax;
import com.pos.platform.api.SetupException;
import com.pos.platform.idempotency.LocalCommandExecutor;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
@Service
public class CashPreparationService {
  private final CashSessionService sessions;private final CashRepository repository;private final BranchContextPolicy contexts;private final OperationalCatalog catalog;private final CashPreparationTax tax;private final InventorySalePreparation inventory;private final LocalCommandExecutor commands;
  public CashPreparationService(CashSessionService sessions,CashRepository repository,BranchContextPolicy contexts,OperationalCatalog catalog,CashPreparationTax tax,InventorySalePreparation inventory,LocalCommandExecutor commands){this.sessions=sessions;this.repository=repository;this.contexts=contexts;this.catalog=catalog;this.tax=tax;this.inventory=inventory;this.commands=commands;}
  @Transactional(timeout=20) public Result prepare(UUID key,UUID session,long expected,PrepareInput input){
    var a=sessions.require("sales.prepare");CashSessionService.valid(key,expected);var i=normalize(input);Runnable auth=()->{sessions.require("sales.prepare");sessions.owner(repository.session(a.businessId(),a.activeBranchId(),session,false),false);};auth.run();
    var result=commands.execute(new LocalCommandExecutor.Command(a.businessId(),a.activeBranchId(),a.userId(),"CASH_SALE_PREPARE",key,"CASH_SESSION",session,expected,sessions.hash(i)),auth,()->{var at=CashSessionService.now();var facts=facts(session,expected,i,at);var until=CatalogReadinessModels.earliest(at.plusSeconds(300),facts.catalog().validUntil(),facts.tax().validUntil(),facts.stock().validUntil());var id=UUID.randomUUID();repository.preparation(a.businessId(),new Preparation(id,a.activeBranchId(),a.userId(),facts,digest(facts),at,until,i.reason(),0,"CASH_SALE_PREPARATION_ONLY"));var s=repository.session(a.businessId(),a.activeBranchId(),session,false);sessions.event(new Event(UUID.randomUUID(),"CASH_SALE_PREPARED",s.registerId(),session,id,a.userId(),-1,0,i.reason(),at));return new LocalCommandExecutor.ResultReference("CASH_SALE_PREPARATION",id,0);});auth.run();return new Result(result.resourceId(),0,"PREPARED");
  }
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public Preparation get(UUID id){var a=sessions.require("sales.read");var p=repository.preparation(a.businessId(),a.activeBranchId(),id);sessions.owner(repository.session(a.businessId(),a.activeBranchId(),p.facts().sessionId(),false),true);return p;}
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public Current current(UUID id){var p=get(id);return revalidate(p);}
  /** Future atomic posting must call after its local-command serialization; this consumes no money or stock. */
  @Transactional(propagation=Propagation.MANDATORY) public Preparation requireCurrent(UUID id){var a=sessions.require("sales.prepare");var p=repository.preparation(a.businessId(),a.activeBranchId(),id);sessions.owner(repository.session(a.businessId(),a.activeBranchId(),p.facts().sessionId(),false),false);revalidate(p);return p;}
  private Current revalidate(Preparation p){
    sessions.require("sales.prepare");var at=CashSessionService.now();if(!at.isBefore(p.expiresAt()))throw new SetupException("CASH_PREPARATION_EXPIRED",409);var f=p.facts();var now=facts(f.sessionId(),f.sessionVersion(),new PrepareInput(f.locationId(),f.variantId(),f.baseQuantity(),f.receivedCash(),p.reason()),at);if(!digest(now).equals(p.digest()))throw new SetupException("CASH_PREPARATION_STALE",409);return new Current(p.id(),p.digest(),at,"CASH_SALE_PREPARATION_ONLY");
  }
  private Facts facts(UUID id,long expected,PrepareInput input,Instant at){
    var actor=ActiveBranchAccess.actor();var context=contexts.captureForWrite(at);OperationalCatalog.Snapshot item;CashPreparationTax.Quote quoted;
    try{catalog.requireQuantity(input.variantId(),new BigDecimal(input.baseQuantity()));item=catalog.requireOperational(input.variantId(),at);quoted=tax.quote(item,new BigDecimal(item.unitPrice()).multiply(new BigDecimal(input.baseQuantity())).toPlainString(),at);}catch(CatalogException e){throw new SetupException(e.code(),e.status());}catch(com.pos.catalog.domain.CatalogValidationException e){throw new SetupException("INVALID_BASE_QUANTITY",422);}
    if(new BigDecimal(item.unitPrice()).signum()==0)sessions.require("sales.zero_price");
    var session=repository.session(actor.businessId(),actor.activeBranchId(),id,!TransactionSynchronizationManager.isCurrentTransactionReadOnly());sessions.owner(session,false);if(session.version()!=expected)throw new SetupException("VERSION_MISMATCH",412);if(!session.status().equals("OPEN"))throw new SetupException("CASH_SESSION_NOT_OPEN",409);
    if(!context.contextId().equals(session.contextId())||context.contextVersion()!=session.contextVersion()||!context.currencyCode().equals(session.currencyCode())||context.currencyScale()!=session.currencyScale()||!context.timezone().equals(session.timezone()))throw new SetupException("CASH_SESSION_CONTEXT_CHANGED",409);
    var plan=inventory.plan(input.locationId(),input.variantId(),input.baseQuantity());var received=new BigDecimal(input.receivedCash());var payable=new BigDecimal(quoted.gross());if(received.compareTo(payable)<0)throw new SetupException("INSUFFICIENT_PROPOSED_CASH",422);
    return new Facts(id,session.version(),context.contextId(),context.contextVersion(),input.locationId(),input.variantId(),input.baseQuantity(),input.receivedCash(),item,quoted,plan,new BigDecimal(item.unitPrice()).multiply(new BigDecimal(input.baseQuantity())).toPlainString(),received.subtract(payable).setScale(2).toPlainString());
  }
  private String digest(Facts f){return sessions.hash(f);}
  private static PrepareInput normalize(PrepareInput i){if(i==null||i.locationId()==null||i.variantId()==null||i.baseQuantity()==null||!i.baseQuantity().matches("(?:0|[1-9][0-9]{0,13})(?:\\.[0-9]{1,6})?")||new BigDecimal(i.baseQuantity()).signum()<=0)throw new SetupException("INVALID_BASE_QUANTITY",422);return new PrepareInput(i.locationId(),i.variantId(),new BigDecimal(i.baseQuantity()).stripTrailingZeros().toPlainString(),CashSessionService.money(i.receivedCash()),CashSessionService.text(i.reason(),500));}
}
