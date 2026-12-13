package com.pos.inventory.infrastructure;

import com.pos.inventory.application.LocationModels.Location;
import com.pos.inventory.application.LocationModels.Type;
import com.pos.platform.api.SetupException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class LocationRepository {
  private final JdbcClient jdbc;
  public LocationRepository(JdbcClient jdbc) { this.jdbc = jdbc; }
  public List<Location> list(UUID tenant, UUID branch) {
    return jdbc.sql("select * from inventory_location where tenant_id = ? and branch_id = ? order by code,id limit 100")
        .params(tenant, branch).query((rs, row) -> map(rs)).list();
  }
  public Location read(UUID tenant, UUID branch, UUID id) {
    return jdbc.sql("select * from inventory_location where tenant_id = ? and branch_id = ? and id = ?")
        .params(tenant, branch, id).query((rs, row) -> map(rs)).optional().orElseThrow(() -> new SetupException("LOCATION_NOT_FOUND", 404));
  }
  public void insert(UUID tenant, Location location) {
    var current = list(tenant, location.branchId());
    if (current.size() >= 100) throw new SetupException("LOCATION_LIMIT_REACHED", 409);
    if (current.stream().anyMatch(item -> item.code().equals(location.code()))) throw new SetupException("LOCATION_CODE_EXISTS", 409);
    jdbc.sql("insert into inventory_location (id,tenant_id,branch_id,code,name,location_type,reason,actor_id,version,created_at) values (?,?,?,?,?,?,?,?,0,?)")
        .params(location.id(), tenant, location.branchId(), location.code(), location.name(), location.type().name(),
            location.reason(), location.actorId(), location.createdAt().atOffset(ZoneOffset.UTC)).update();
  }
  private Location map(ResultSet rs) throws SQLException {
    return new Location(rs.getObject("id", UUID.class), rs.getObject("branch_id", UUID.class), rs.getString("code"), rs.getString("name"),
        Type.valueOf(rs.getString("location_type")), rs.getString("reason"), rs.getObject("actor_id", UUID.class), rs.getLong("version"),
        rs.getObject("created_at", OffsetDateTime.class).toInstant());
  }
}
