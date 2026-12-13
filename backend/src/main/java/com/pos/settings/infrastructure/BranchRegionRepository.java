package com.pos.settings.infrastructure;

import com.pos.platform.api.SetupException;
import com.pos.settings.application.BranchRegionModels.Region;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class BranchRegionRepository {
  private final JdbcClient jdbc;
  public BranchRegionRepository(JdbcClient jdbc) { this.jdbc = jdbc; }
  public boolean exists(UUID tenant, UUID branch) {
    return jdbc.sql("select count(*) from branch_region where tenant_id = ? and branch_id = ?")
        .params(tenant, branch).query(Integer.class).single() == 1;
  }
  public void insert(UUID tenant, Region region) {
    jdbc.sql("insert into branch_region (id,tenant_id,branch_id,timezone,reason,actor_id,version,created_at) values (?,?,?,?,?,?,0,?)")
        .params(region.id(), tenant, region.branchId(), region.timezone(), region.reason(), region.actorId(), region.createdAt().atOffset(ZoneOffset.UTC)).update();
  }
  public Region read(UUID tenant, UUID branch) {
    return jdbc.sql("select * from branch_region where tenant_id = ? and branch_id = ?").params(tenant, branch)
        .query((rs, row) -> new Region(rs.getObject("id", UUID.class), rs.getObject("branch_id", UUID.class),
            rs.getString("timezone"), rs.getString("reason"), rs.getObject("actor_id", UUID.class), rs.getLong("version"),
            rs.getObject("created_at", OffsetDateTime.class).toInstant())).optional()
        .orElseThrow(() -> new SetupException("BRANCH_REGION_NOT_FOUND", 404));
  }
}
