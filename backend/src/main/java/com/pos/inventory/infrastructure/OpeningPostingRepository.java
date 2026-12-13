package com.pos.inventory.infrastructure;

import com.pos.inventory.application.OpeningPostingModels.*;
import com.pos.inventory.application.OpeningStockModels.Source;
import com.pos.inventory.domain.StockAmounts;
import com.pos.platform.api.SetupException;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** All mutation calls run after the command owner's tenant mutex; costing precedes stock scope. */
@Repository
public class OpeningPostingRepository {
  private final JdbcClient jdbc;
  public OpeningPostingRepository(JdbcClient jdbc) { this.jdbc = jdbc; }

  public Policy policy(UUID tenant, UUID branch) {
    return jdbc.sql("select * from inventory_opening_policy where tenant_id = ? and branch_id = ?")
        .params(tenant, branch).query((rs, row) -> new Policy(rs.getObject("id", UUID.class), branch,
            decimal(rs, "maximum_branch_value_pkr"), rs.getString("reason"), rs.getObject("actor_id", UUID.class),
            rs.getObject("created_at", OffsetDateTime.class).toInstant())).optional().orElse(null);
  }
  public void insert(UUID tenant, Policy policy) {
    jdbc.sql("insert into inventory_opening_policy(id,tenant_id,branch_id,maximum_branch_value_pkr,reason,actor_id,created_at) values (?,?,?,?,?,?,?)")
        .params(policy.id(), tenant, policy.branchId(), new BigDecimal(policy.maximumBranchValuePkr()), policy.reason(),
            policy.actorId(), policy.createdAt().atOffset(ZoneOffset.UTC)).update();
  }
  public Posting posting(UUID tenant, UUID branch, UUID source) {
    return jdbc.sql("select * from inventory_opening_posting where tenant_id = ? and branch_id = ? and source_id = ?")
        .params(tenant, branch, source).query((rs, row) -> new Posting(rs.getObject("id", UUID.class), source,
            rs.getObject("approval_id", UUID.class), rs.getObject("policy_id", UUID.class), rs.getObject("actor_id", UUID.class),
            rs.getString("reason"), rs.getObject("posted_at", OffsetDateTime.class).toInstant())).optional().orElse(null);
  }
  public BigDecimal branchPostedValue(UUID tenant, UUID branch) {
    return jdbc.sql("select coalesce(sum(accepted_value_pkr),0) from inventory_cost_events where tenant_id = ? and branch_id = ?")
        .params(tenant, branch).query(BigDecimal.class).single();
  }
  public void post(UUID tenant, UUID branch, Source source, Posting posting) {
    jdbc.sql("insert into inventory_opening_posting(id,tenant_id,branch_id,source_id,approval_id,policy_id,actor_id,reason,posted_at) values (?,?,?,?,?,?,?,?,?)")
        .params(posting.id(), tenant, branch, source.id(), posting.approvalId(), posting.policyId(), posting.actorId(),
            posting.reason(), posting.postedAt().atOffset(ZoneOffset.UTC)).update();

    var variant = source.catalog().variantId();
    jdbc.sql("""
        insert into inventory_cost_pools(tenant_id,branch_id,variant_id,owned_quantity,carrying_value_pkr,version)
        select ?,?,?,0,0,0 where not exists (select 1 from inventory_cost_pools where tenant_id = ? and branch_id = ? and variant_id = ?)
        """).params(tenant, branch, variant, tenant, branch, variant).update();
    var oldCost = jdbc.sql("select owned_quantity,carrying_value_pkr,version from inventory_cost_pools where tenant_id = ? and branch_id = ? and variant_id = ? for update")
        .params(tenant, branch, variant).query((rs, row) -> new Cost(rs.getBigDecimal("owned_quantity"), rs.getBigDecimal("carrying_value_pkr"), rs.getLong("version"))).single();
    var quantity = new BigDecimal(source.baseQuantity()); var value = new BigDecimal(source.totalCostPkr());
    var owned = StockAmounts.quantity(oldCost.quantity().add(quantity));
    var carrying = StockAmounts.value(oldCost.value().add(value)); var average = StockAmounts.average(owned, carrying);

    jdbc.sql("""
        insert into stock_pools(id,tenant_id,branch_id,location_id,variant_id,base_unit_id,version)
        select ?,?,?,?,?,?,0 where not exists (select 1 from stock_pools where tenant_id = ? and branch_id = ? and location_id = ? and variant_id = ?)
        """).params(UUID.randomUUID(), tenant, branch, source.locationId(), variant, source.catalog().baseUnitId(), tenant, branch, source.locationId(), variant).update();
    var pool = jdbc.sql("select id from stock_pools where tenant_id = ? and branch_id = ? and location_id = ? and variant_id = ? for update")
        .params(tenant, branch, source.locationId(), variant).query(UUID.class).single();
    jdbc.sql("""
        insert into inventory_balances(tenant_id,branch_id,pool_id,segment_key,on_hand,version)
        select ?,?,?,'UNTRACKED',0,0 where not exists (select 1 from inventory_balances where tenant_id = ? and branch_id = ? and pool_id = ? and segment_key = 'UNTRACKED')
        """).params(tenant, branch, pool, tenant, branch, pool).update();
    var oldQuantity = jdbc.sql("select on_hand from inventory_balances where tenant_id = ? and branch_id = ? and pool_id = ? and segment_key = 'UNTRACKED' for update")
        .params(tenant, branch, pool).query(BigDecimal.class).single();
    var onHand = StockAmounts.quantity(oldQuantity.add(quantity));
    jdbc.sql("""
        insert into stock_movements(id,tenant_id,branch_id,posting_id,source_type,source_id,source_version,line_id,
          operation,allocation_ordinal,pool_id,location_id,variant_id,base_unit_id,base_quantity,base_factor,
          unit_version,tracking_version,business_date,timezone,occurred_at,actor_id,reason)
        values (?,?,?,?,'OPENING_SOURCE',?,1,?,'OPENING',0,?,?,?,?,?,1,?,?,?,?,?,?,?)
        """).params(posting.id(), tenant, branch, posting.id(), source.id(), source.id(), pool, source.locationId(), variant,
            source.catalog().baseUnitId(), quantity, source.catalog().unitVersion(), source.catalog().trackingVersion(),
            posting.postedAt().atZone(ZoneId.of(source.timezone())).toLocalDate(), source.timezone(),
            posting.postedAt().atOffset(ZoneOffset.UTC), posting.actorId(), posting.reason()).update();
    jdbc.sql("""
        insert into inventory_cost_events(id,tenant_id,branch_id,variant_id,movement_id,base_quantity,accepted_value_pkr,
          quantity_after,carrying_value_after_pkr,average_base_cost_pkr,average_residual_pkr,pool_version)
        values (?,?,?,?,?,?,?,?,?,?,?,?)
        """).params(posting.id(), tenant, branch, variant, posting.id(), quantity, value, owned, carrying,
            average.quotient(), average.residual(), oldCost.version() + 1).update();
    jdbc.sql("update inventory_cost_pools set owned_quantity = ?,carrying_value_pkr = ?,version = version + 1 where tenant_id = ? and branch_id = ? and variant_id = ?")
        .params(owned, carrying, tenant, branch, variant).update();
    jdbc.sql("update stock_pools set version = version + 1 where tenant_id = ? and branch_id = ? and id = ?").params(tenant, branch, pool).update();
    jdbc.sql("update inventory_balances set on_hand = ?,version = version + 1 where tenant_id = ? and branch_id = ? and pool_id = ? and segment_key = 'UNTRACKED'")
        .params(onHand, tenant, branch, pool).update();
  }
  public Balance balance(UUID tenant, UUID branch, UUID location, UUID variant) {
    return jdbc.sql("""
        select b.on_hand,b.version,p.base_unit_id from stock_pools p
        join inventory_balances b on b.tenant_id = p.tenant_id and b.branch_id = p.branch_id and b.pool_id = p.id and b.segment_key = 'UNTRACKED'
        where p.tenant_id = ? and p.branch_id = ? and p.location_id = ? and p.variant_id = ?
        """).params(tenant, branch, location, variant).query((rs, row) -> new Balance(location, variant, rs.getObject("base_unit_id", UUID.class),
            "UNTRACKED", decimal(rs, "on_hand"), rs.getLong("version"))).optional().orElseThrow(() -> new SetupException("STOCK_BALANCE_NOT_FOUND", 404));
  }
  public Valuation valuation(UUID tenant, UUID branch, UUID variant) {
    return jdbc.sql("select * from inventory_cost_pools where tenant_id = ? and branch_id = ? and variant_id = ?")
        .params(tenant, branch, variant).query((rs, row) -> {
          var average = StockAmounts.average(rs.getBigDecimal("owned_quantity"), rs.getBigDecimal("carrying_value_pkr"));
          return new Valuation(branch, variant, decimal(rs, "owned_quantity"), decimal(rs, "carrying_value_pkr"),
              StockAmounts.text(average.quotient()), StockAmounts.text(average.residual()), rs.getLong("version"));
        }).optional().orElseThrow(() -> new SetupException("STOCK_VALUATION_NOT_FOUND", 404));
  }
  public Movement movement(UUID tenant, UUID branch, UUID id) {
    return jdbc.sql("select * from stock_movements where tenant_id = ? and branch_id = ? and id = ?")
        .params(tenant, branch, id).query((rs, row) -> new Movement(id, rs.getObject("source_id", UUID.class), rs.getObject("posting_id", UUID.class),
            rs.getObject("location_id", UUID.class), rs.getObject("variant_id", UUID.class), rs.getObject("base_unit_id", UUID.class),
            decimal(rs, "base_quantity"), decimal(rs, "base_factor"), rs.getLong("unit_version"), rs.getLong("tracking_version"),
            rs.getObject("business_date", LocalDate.class), rs.getString("timezone"), rs.getObject("occurred_at", OffsetDateTime.class).toInstant(),
            rs.getObject("actor_id", UUID.class), rs.getString("reason"))).optional().orElseThrow(() -> new SetupException("STOCK_MOVEMENT_NOT_FOUND", 404));
  }
  private static String decimal(ResultSet rs, String column) throws SQLException { return StockAmounts.text(rs.getBigDecimal(column)); }
  private record Cost(BigDecimal quantity, BigDecimal value, long version) {}
}
