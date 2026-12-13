package com.pos.inventory.infrastructure;
import com.pos.inventory.application.OperationalEligibilityModels.*;
import com.pos.inventory.domain.StockAmounts;
import com.pos.platform.api.SetupException;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
@Repository
public class OperationalEligibilityRepository {
  private final JdbcClient jdbc;
  public OperationalEligibilityRepository(JdbcClient jdbc){this.jdbc=jdbc;}
  public Stock stock(UUID tenant,UUID branch,UUID location,UUID variant,boolean lock){
    var pool=jdbc.sql("select id from stock_pools where tenant_id=? and branch_id=? and location_id=? and variant_id=?"+(lock?" for update":"")).params(tenant,branch,location,variant).query(UUID.class).optional();if(pool.isEmpty())return null;
    return jdbc.sql("""
      select p.id,p.base_unit_id,p.version pool_version,b.version balance_version,b.on_hand,
        (select count(*) from inventory_movement_ledger m where m.tenant_id=p.tenant_id and m.branch_id=p.branch_id and m.pool_id=p.id) movement_count,
        (select sum(m.base_quantity) from inventory_movement_ledger m where m.tenant_id=p.tenant_id and m.branch_id=p.branch_id and m.pool_id=p.id) movement_quantity
      from stock_pools p join inventory_balances b on b.tenant_id=p.tenant_id and b.branch_id=p.branch_id and b.pool_id=p.id and b.segment_key='UNTRACKED'
      where p.tenant_id=? and p.branch_id=? and p.id=?
      """).params(tenant,branch,pool.get()).query((r,n)->new Stock(pool.get(),location,variant,r.getObject("base_unit_id",UUID.class),r.getLong("pool_version"),r.getLong("balance_version"),StockAmounts.text(r.getBigDecimal("on_hand")),r.getLong("movement_count"),r.getBigDecimal("movement_quantity")==null?null:StockAmounts.text(r.getBigDecimal("movement_quantity")))).optional().orElseThrow(()->new SetupException("STOCK_SOURCE_INCOMPLETE",409));
  }
  public void insert(UUID tenant,Review r){var s=r.stock();var i=r.source();jdbc.sql("""
      insert into inventory_eligibility_review(id,tenant_id,branch_id,pool_id,pool_version,balance_version,physical_quantity,movement_count,base_unit_id,product_version,catalog_digest,valid_until,next_review_at,authority_ref,evidence_ref,reason,created_by,created_at,coverage_count,status,version)
      values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,'DRAFT',0)
      """).params(r.id(),tenant,r.branchId(),s.poolId(),s.poolVersion(),s.balanceVersion(),new java.math.BigDecimal(s.physicalOnHand()),s.movementCount(),s.baseUnitId(),r.productVersion(),r.catalogDigest(),utc(i.validUntil()),utc(i.nextReviewAt()),i.authorityRef(),i.evidenceRef(),i.reason(),r.createdBy(),utc(r.createdAt()),receiptCount(tenant,r.branchId(),s.poolId())).update();captureReceipts(tenant,r);}
  public void captureReceipts(UUID tenant,Review r){
    if(receiptCount(tenant,r.branchId(),r.stock().poolId())>1000)throw new SetupException("ELIGIBILITY_RECEIPT_LIMIT",409);
    jdbc.sql("insert into inventory_eligibility_receipt(tenant_id,branch_id,review_id,movement_id,base_quantity,consumed_at_capture) select m.tenant_id,m.branch_id,?,m.id,m.base_quantity,(select coalesce(sum(a.base_quantity),0) from inventory_sale_allocation a where a.tenant_id=m.tenant_id and a.branch_id=m.branch_id and a.receipt_movement_id=m.id) from stock_movements m where m.tenant_id=? and m.branch_id=? and m.pool_id=? and m.operation='OPENING'").params(r.id(),tenant,r.branchId(),r.stock().poolId()).update();
  }
  public List<com.pos.inventory.application.InventorySalePreparation.Receipt> receipts(UUID tenant,UUID branch,UUID review){return jdbc.sql("select p.movement_id,p.base_quantity-(select coalesce(sum(a.base_quantity),0) from inventory_sale_allocation a where a.tenant_id=p.tenant_id and a.branch_id=p.branch_id and a.receipt_movement_id=p.movement_id) base_quantity from inventory_eligibility_receipt p join stock_movements m on m.tenant_id=p.tenant_id and m.branch_id=p.branch_id and m.id=p.movement_id where p.tenant_id=? and p.branch_id=? and p.review_id=? order by m.occurred_at,m.id limit 1001").params(tenant,branch,review).query((r,n)->new com.pos.inventory.application.InventorySalePreparation.Receipt(r.getObject("movement_id",UUID.class),StockAmounts.text(r.getBigDecimal("base_quantity")))).list();}
  private long receiptCount(UUID t,UUID b,UUID pool){return jdbc.sql("select count(*) from stock_movements where tenant_id=? and branch_id=? and pool_id=? and operation='OPENING'").params(t,b,pool).query(Long.class).single();}
  public boolean coverageComplete(UUID t,UUID b,UUID review){return jdbc.sql("select count(*) from inventory_eligibility_review r where r.tenant_id=? and r.branch_id=? and r.id=? and coalesce(r.coverage_count,r.movement_count) between 1 and 1000 and coalesce(r.coverage_count,r.movement_count)=(select count(*) from inventory_eligibility_receipt p where p.tenant_id=r.tenant_id and p.branch_id=r.branch_id and p.review_id=r.id) and r.physical_quantity=(select sum(p.base_quantity-p.consumed_at_capture) from inventory_eligibility_receipt p where p.tenant_id=r.tenant_id and p.branch_id=r.branch_id and p.review_id=r.id)").params(t,b,review).query(Integer.class).single()==1;}
  public void lockCost(UUID t,UUID b,UUID variant){jdbc.sql("select version from inventory_cost_pools where tenant_id=? and branch_id=? and variant_id=? for update").params(t,b,variant).query(Long.class).optional().orElseThrow(()->new SetupException("COST_RECONCILIATION_REQUIRED",409));}
  public Review get(UUID tenant,UUID branch,UUID id){return jdbc.sql(select()+" where r.tenant_id=? and r.branch_id=? and r.id=?").params(tenant,branch,id).query(this::row).optional().orElseThrow(()->new SetupException("NOT_FOUND",404));}
  public Review current(UUID tenant,UUID branch,UUID pool,boolean lock){
    if(lock)jdbc.sql("select id from inventory_eligibility_review where tenant_id=? and branch_id=? and pool_id=? and status='APPROVED' for update").params(tenant,branch,pool).query(UUID.class).list();
    var rows=jdbc.sql(select()+" where r.tenant_id=? and r.branch_id=? and r.pool_id=? and r.status='APPROVED' order by r.id limit 2").params(tenant,branch,pool).query(this::row).list();if(rows.size()>1)throw new SetupException("AMBIGUOUS_ELIGIBILITY_REVIEW",409);return rows.isEmpty()?null:rows.getFirst();
  }
  public void state(UUID tenant,UUID branch,UUID id,long expected,String status){if(jdbc.sql("update inventory_eligibility_review set status=?,version=version+1 where tenant_id=? and branch_id=? and id=? and version=?").params(status,tenant,branch,id,expected).update()!=1)throw new SetupException("VERSION_MISMATCH",412);}
  public void event(UUID tenant,UUID branch,Event e){jdbc.sql("insert into inventory_eligibility_event(id,tenant_id,branch_id,review_id,action,from_version,to_version,actor_id,reason,occurred_at) values(?,?,?,?,?,?,?,?,?,?)").params(e.id(),tenant,branch,e.reviewId(),e.action(),e.fromVersion(),e.toVersion(),e.actorId(),e.reason(),utc(e.occurredAt())).update();}
  public List<Event> history(UUID tenant,UUID branch,UUID id){return jdbc.sql("select * from inventory_eligibility_event where tenant_id=? and branch_id=? and review_id=? order by to_version limit 3").params(tenant,branch,id).query((r,n)->new Event(r.getObject("id",UUID.class),id,r.getString("action"),r.getLong("from_version"),r.getLong("to_version"),r.getObject("actor_id",UUID.class),r.getString("reason"),time(r,"occurred_at"))).list();}
  private static String select(){return "select r.*,p.location_id,p.variant_id from inventory_eligibility_review r join stock_pools p on p.tenant_id=r.tenant_id and p.branch_id=r.branch_id and p.id=r.pool_id";}
  private Review row(ResultSet r,int n)throws SQLException{var q=StockAmounts.text(r.getBigDecimal("physical_quantity"));return new Review(r.getObject("id",UUID.class),r.getObject("branch_id",UUID.class),new Stock(r.getObject("pool_id",UUID.class),r.getObject("location_id",UUID.class),r.getObject("variant_id",UUID.class),r.getObject("base_unit_id",UUID.class),r.getLong("pool_version"),r.getLong("balance_version"),q,r.getLong("movement_count"),q),r.getLong("product_version"),r.getString("catalog_digest"),new Input(time(r,"valid_until"),time(r,"next_review_at"),r.getString("authority_ref"),r.getString("evidence_ref"),r.getString("reason")),r.getObject("created_by",UUID.class),time(r,"created_at"),r.getString("status"),r.getLong("version"));}
  private static Instant time(ResultSet r,String c)throws SQLException{return r.getObject(c,OffsetDateTime.class).toInstant();}
  private static OffsetDateTime utc(Instant i){return i.atOffset(ZoneOffset.UTC);}
}
