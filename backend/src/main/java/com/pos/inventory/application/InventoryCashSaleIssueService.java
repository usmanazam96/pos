package com.pos.inventory.application;
import com.pos.access.application.*;
import com.pos.catalog.application.OpeningStockCatalog;
import com.pos.inventory.infrastructure.InventorySaleIssueRepository;
import com.pos.platform.api.SetupException;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
@Service
public class InventoryCashSaleIssueService implements InventoryCashSaleIssue {
 private final InventorySaleIssueRepository repository;private final CashSaleIssueSource source;private final InventorySalePreparation plans;private final OpeningStockCatalog catalog;private final AccessPolicy access;
 public InventoryCashSaleIssueService(InventorySaleIssueRepository repository,CashSaleIssueSource source,InventorySalePreparation plans,OpeningStockCatalog catalog,AccessPolicy access){this.repository=repository;this.source=source;this.plans=plans;this.catalog=catalog;this.access=access;}
 @Override @Transactional(propagation=Propagation.MANDATORY) public Result issue(UUID id){
  var a=ActiveBranchAccess.actor();ActiveBranchAccess.require(access,a,"inventory.sale.issue","inventory","SALE_ISSUE");var i=source.requireInvoice(id);if(repository.exists(a.businessId(),a.activeBranchId(),id))throw new SetupException("SALE_STOCK_ALREADY_ISSUED",409);var f=i;var plan=plans.plan(f.locationId(),f.variantId(),f.baseQuantity());if(!plan.equals(f.stock()))throw new SetupException("CASH_PREPARATION_STALE",409);var semantics=catalog.capture(f.variantId(),new BigDecimal(f.baseQuantity()));if(!semantics.baseUnitId().equals(f.baseUnitId()))throw new SetupException("STOCK_UNIT_CHANGED",409);repository.issue(a.businessId(),i,semantics);return new Result(id,id);
 }
}
