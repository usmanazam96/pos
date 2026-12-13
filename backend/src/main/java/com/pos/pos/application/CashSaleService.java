package com.pos.pos.application;
import com.pos.access.application.*;
import com.pos.catalog.application.*;
import com.pos.inventory.application.InventoryCashSaleIssue;
import com.pos.pos.application.CashSaleModels.*;
import com.pos.pos.infrastructure.*;
import com.pos.settings.application.BranchContextPolicy;
import com.pos.settings.application.ReceiptIssuerIdentity;
import com.pos.platform.api.SetupException;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.idempotency.LocalCommandExecutor;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
@Service
public class CashSaleService {
 private final CashSessionService sessions;private final CashPreparationService preparations;private final CashRepository cash;private final CashSaleRepository repository;private final OperationalCatalog catalog;private final CatalogReceiptLabels labels;private final BranchContextPolicy contexts;private final InventoryCashSaleIssue inventory;private final LocalCommandExecutor commands;private final AuditRecorder audit;private final ReceiptIssuerIdentity issuerIdentity;
 public CashSaleService(CashSessionService sessions,CashPreparationService preparations,CashRepository cash,CashSaleRepository repository,OperationalCatalog catalog,CatalogReceiptLabels labels,BranchContextPolicy contexts,InventoryCashSaleIssue inventory,LocalCommandExecutor commands,AuditRecorder audit,ReceiptIssuerIdentity issuerIdentity){this.sessions=sessions;this.preparations=preparations;this.cash=cash;this.repository=repository;this.catalog=catalog;this.labels=labels;this.contexts=contexts;this.inventory=inventory;this.commands=commands;this.audit=audit;this.issuerIdentity=issuerIdentity;}
 @Transactional(timeout=20) public Result post(UUID key,UUID preparation,long expected,Input input){
  var a=sessions.require("sales.post");CashSessionService.valid(key,expected);if(input==null||input.preparationDigest()==null||!input.preparationDigest().matches("[0-9a-f]{64}"))throw new SetupException("INVALID_CASH_SALE_INPUT",422);var i=new Input(input.preparationDigest(),CashSessionService.text(input.reason(),500));Runnable auth=()->{sessions.require("sales.post");var p=cash.preparation(a.businessId(),a.activeBranchId(),preparation);sessions.owner(cash.session(a.businessId(),a.activeBranchId(),p.facts().sessionId(),false),false);};auth.run();
  var result=commands.execute(new LocalCommandExecutor.Command(a.businessId(),a.activeBranchId(),a.userId(),"CASH_SALE_POST",key,"CASH_PREPARATION",preparation,expected,sessions.hash(i)),auth,()->{
   var original=cash.preparation(a.businessId(),a.activeBranchId(),preparation);if(original.version()!=expected)throw new SetupException("VERSION_MISMATCH",412);if(repository.byPreparation(a.businessId(),a.activeBranchId(),preparation)!=null)throw new SetupException("CASH_PREPARATION_ALREADY_POSTED",409);if(!original.digest().equals(i.preparationDigest()))throw new SetupException("CASH_PREPARATION_DIGEST_MISMATCH",409);
   // Safety/readiness precede the document counter, cash scope, costing and stock locks. Subsequent checks reenter the same held owner scope.
   var start=CashSessionService.now();contexts.captureForWrite(start);try{catalog.requireOperational(original.facts().variantId(),start);}catch(CatalogException e){throw new SetupException(e.code(),e.status());}
   var number=repository.number(a.businessId(),a.activeBranchId());var p=preparations.requireCurrent(preparation);var session=cash.session(a.businessId(),a.activeBranchId(),p.facts().sessionId(),false);var item=labels.capture(p.facts().variantId());var identity=issuerIdentity.capture();var register=cash.register(a.businessId(),a.activeBranchId(),session.registerId());var issuer=new Issuer(identity.businessName(),identity.branchName(),register.code(),register.name());var at=CashSessionService.now();if(!at.isBefore(p.expiresAt()))throw new SetupException("CASH_PREPARATION_EXPIRED",409);
   var invoice=new Invoice(UUID.randomUUID(),a.activeBranchId(),number,"CS-"+String.format(Locale.ROOT,"%010d",number),preparation,p.digest(),session.id(),a.userId(),at,at.atZone(ZoneId.of(session.timezone())).toLocalDate(),session.timezone(),session.currencyCode(),p.facts(),item,issuer,i.reason(),0);
   repository.insert(a.businessId(),invoice);inventory.issue(invoice.id());repository.cash(a.businessId(),invoice);
   var f=invoice.facts();var receipt=new Receipt(invoice.id(),invoice.displayNumber(),invoice.branchId(),session.registerId(),invoice.ownerId(),at,invoice.businessDate(),invoice.timezone(),invoice.currencyCode(),issuer,item,f.variantId(),f.catalog().baseUnitId(),f.baseQuantity(),f.catalog().unitPrice(),f.tax().net(),f.tax().tax(),f.tax().gross(),f.receivedCash(),f.change(),f.tax().ratePercent(),f.tax().basis(),f.tax().mode(),f.tax().policyId(),f.tax().policyVersion(),f.tax().rounding(),"POSTED_CASH_SALE_RECEIPT");repository.receipt(a.businessId(),a.activeBranchId(),receipt);
   audit.appendCashSale(new AuditRecorder.CashSale(a.businessId(),a.activeBranchId(),a.userId(),a.authorizationEpoch(),invoice.id()));return new LocalCommandExecutor.ResultReference("CASH_INVOICE",invoice.id(),0);
  });auth.run();return new Result(result.resourceId(),result.resourceVersion(),"POSTED");
 }
 @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public Invoice get(UUID id){var a=sessions.require("sales.read");var i=repository.invoice(a.businessId(),a.activeBranchId(),id);sessions.owner(cash.session(a.businessId(),a.activeBranchId(),i.sessionId(),false),true);return i;}
 @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ) public ReceiptDocument receipt(UUID id){get(id);var a=ActiveBranchAccess.actor();return repository.receipt(a.businessId(),a.activeBranchId(),id);}
}
