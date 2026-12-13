package com.pos.inventory.infrastructure;
import com.pos.inventory.application.*;
import com.pos.inventory.domain.StockAmounts;
import com.pos.inventory.application.CashSaleIssueSource.Source;
import com.pos.catalog.application.OpeningStockCatalog;
import com.pos.platform.api.SetupException;
import java.math.*;
import java.time.ZoneOffset;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
@Repository
public class InventorySaleIssueRepository {
 private final JdbcClient jdbc;
 public InventorySaleIssueRepository(JdbcClient jdbc){this.jdbc=jdbc;}
 public boolean exists(UUID t,UUID b,UUID invoice){return jdbc.sql("select count(*) from inventory_sale_issue where tenant_id=? and branch_id=? and invoice_id=?").params(t,b,invoice).query(Integer.class).single()>0;}
 public void issue(UUID t,Source invoice,OpeningStockCatalog.Capture semantics){
  var b=invoice.branchId();var f=invoice;var q=new BigDecimal(f.baseQuantity());
  var cost=jdbc.sql("select owned_quantity,carrying_value_pkr,version from inventory_cost_pools where tenant_id=? and branch_id=? and variant_id=? for update").params(t,b,f.variantId()).query((r,n)->new Cost(r.getBigDecimal("owned_quantity"),r.getBigDecimal("carrying_value_pkr"),r.getLong("version"))).optional().orElseThrow(()->new SetupException("COST_RECONCILIATION_REQUIRED",409));
  if(cost.quantity().compareTo(q)<0||cost.quantity().signum()<=0)throw new SetupException("COST_RECONCILIATION_REQUIRED",409);
  var value=q.compareTo(cost.quantity())==0?cost.value():cost.value().multiply(q).divide(cost.quantity(),8,RoundingMode.DOWN);
  var afterQ=StockAmounts.quantity(cost.quantity().subtract(q));var afterV=StockAmounts.value(cost.value().subtract(value));var avg=StockAmounts.average(afterQ,afterV);
  var balance=jdbc.sql("select on_hand,version from inventory_balances where tenant_id=? and branch_id=? and pool_id=? and segment_key='UNTRACKED' for update").params(t,b,f.stock().poolId()).query((r,n)->new Balance(r.getBigDecimal("on_hand"),r.getLong("version"))).single();
  var version=jdbc.sql("select version from stock_pools where tenant_id=? and branch_id=? and id=? for update").params(t,b,f.stock().poolId()).query(Long.class).single();if(version!=f.stock().poolVersion()||balance.version()!=f.stock().balanceVersion()||balance.quantity().compareTo(q)<0)throw new SetupException("CASH_PREPARATION_STALE",409);
  jdbc.sql("""
   insert into inventory_sale_issue(id,tenant_id,branch_id,invoice_id,pool_id,location_id,variant_id,base_unit_id,base_quantity,review_id,stock_version,balance_version,quantity_after,unit_version,tracking_version,business_date,timezone,actor_id,occurred_at)
   values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
   """).params(invoice.id(),t,b,invoice.id(),f.stock().poolId(),f.locationId(),f.variantId(),f.baseUnitId(),q,f.stock().eligibilityReviewId(),version+1,balance.version()+1,balance.quantity().subtract(q),semantics.unitVersion(),semantics.trackingVersion(),invoice.businessDate(),invoice.timezone(),invoice.ownerId(),invoice.postedAt().atOffset(ZoneOffset.UTC)).update();
  for(var a:f.stock().allocations())jdbc.sql("insert into inventory_sale_allocation(tenant_id,branch_id,issue_id,review_id,receipt_movement_id,available_before,base_quantity) values(?,?,?,?,?,?,?)").params(t,b,invoice.id(),f.stock().eligibilityReviewId(),a.movementId(),new BigDecimal(a.availableBefore()),new BigDecimal(a.baseQuantity())).update();
  jdbc.sql("""
   insert into inventory_sale_cost_event(id,tenant_id,branch_id,variant_id,base_quantity,issued_value_pkr,quantity_before,value_before_pkr,quantity_after,carrying_value_after_pkr,average_base_cost_pkr,average_residual_pkr,pool_version)
   values(?,?,?,?,?,?,?,?,?,?,?,?,?)
   """).params(invoice.id(),t,b,f.variantId(),q,value,cost.quantity(),cost.value(),afterQ,afterV,avg.quotient(),avg.residual(),cost.version()+1).update();
  if(jdbc.sql("update inventory_cost_pools set owned_quantity=?,carrying_value_pkr=?,version=version+1 where tenant_id=? and branch_id=? and variant_id=? and version=?").params(afterQ,afterV,t,b,f.variantId(),cost.version()).update()!=1)throw new SetupException("COST_RECONCILIATION_REQUIRED",409);
  if(jdbc.sql("update stock_pools set version=version+1 where tenant_id=? and branch_id=? and id=? and version=?").params(t,b,f.stock().poolId(),version).update()!=1)throw new SetupException("CASH_PREPARATION_STALE",409);
  if(jdbc.sql("update inventory_balances set on_hand=?,version=version+1 where tenant_id=? and branch_id=? and pool_id=? and segment_key='UNTRACKED' and version=?").params(balance.quantity().subtract(q),t,b,f.stock().poolId(),balance.version()).update()!=1)throw new SetupException("CASH_PREPARATION_STALE",409);
 }
 private record Cost(BigDecimal quantity,BigDecimal value,long version){}
 private record Balance(BigDecimal quantity,long version){}
}
