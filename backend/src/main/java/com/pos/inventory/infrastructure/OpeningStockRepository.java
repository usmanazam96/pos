package com.pos.inventory.infrastructure;

import com.pos.catalog.application.OpeningStockCatalog.Capture;
import com.pos.inventory.application.OpeningStockModels.Approval;
import com.pos.inventory.application.OpeningStockModels.Source;
import com.pos.platform.api.SetupException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class OpeningStockRepository {
  private final JdbcClient jdbc;
  public OpeningStockRepository(JdbcClient jdbc) { this.jdbc = jdbc; }

  public Source source(UUID tenant, UUID branch, UUID id) {
    return jdbc.sql("select * from inventory_opening_source where tenant_id = ? and branch_id = ? and id = ?")
        .params(tenant, branch, id).query((rs, row) -> map(rs)).optional()
        .orElseThrow(() -> new SetupException("OPENING_NOT_FOUND", 404));
  }
  public Approval approval(UUID tenant, UUID branch, UUID source) {
    return jdbc.sql("select * from inventory_opening_approval where tenant_id = ? and branch_id = ? and source_id = ?")
        .params(tenant, branch, source).query((rs, row) -> new Approval(rs.getObject("id", UUID.class), source,
            rs.getObject("actor_id", UUID.class), rs.getString("reason"),
            rs.getObject("approved_at", OffsetDateTime.class).toInstant())).optional().orElse(null);
  }
  public void insert(UUID tenant, Source s) {
    var c = s.catalog();
    jdbc.sql("""
        insert into inventory_opening_source (id,tenant_id,branch_id,location_id,variant_id,product_id,
          base_unit_id,product_version,unit_version,tracking_policy_id,tracking_version,base_kind,
          base_quantity,total_cost_pkr,evidence_reference,reason,actor_id,region_id,region_version,
          timezone,business_date,captured_at)
        values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
        """).params(s.id(), tenant, s.branchId(), s.locationId(), c.variantId(), c.productId(), c.baseUnitId(),
            c.productVersion(), c.unitVersion(), c.trackingPolicyId(), c.trackingVersion(), c.baseKind(),
            new java.math.BigDecimal(s.baseQuantity()), new java.math.BigDecimal(s.totalCostPkr()),
            s.evidenceReference(), s.reason(), s.proposerId(), s.regionId(), s.regionVersion(), s.timezone(),
            s.businessDate(), s.capturedAt().atOffset(ZoneOffset.UTC)).update();
  }
  public void insert(UUID tenant, UUID branch, Approval a) {
    jdbc.sql("insert into inventory_opening_approval (id,tenant_id,branch_id,source_id,actor_id,reason,approved_at) values (?,?,?,?,?,?,?)")
        .params(a.id(), tenant, branch, a.sourceId(), a.approverId(), a.reason(), a.approvedAt().atOffset(ZoneOffset.UTC)).update();
  }
  private Source map(ResultSet rs) throws SQLException {
    var catalog = new Capture(rs.getObject("variant_id", UUID.class), rs.getObject("product_id", UUID.class),
        rs.getObject("base_unit_id", UUID.class), rs.getLong("product_version"), rs.getLong("unit_version"),
        rs.getObject("tracking_policy_id", UUID.class), rs.getLong("tracking_version"), rs.getString("base_kind"));
    return new Source(rs.getObject("id", UUID.class), rs.getObject("branch_id", UUID.class),
        rs.getObject("location_id", UUID.class), catalog, rs.getBigDecimal("base_quantity").stripTrailingZeros().toPlainString(),
        rs.getBigDecimal("total_cost_pkr").stripTrailingZeros().toPlainString(), rs.getString("evidence_reference"),
        rs.getString("reason"), rs.getObject("actor_id", UUID.class), rs.getObject("region_id", UUID.class),
        rs.getLong("region_version"), rs.getString("timezone"), rs.getObject("business_date", LocalDate.class),
        rs.getObject("captured_at", OffsetDateTime.class).toInstant());
  }
}
