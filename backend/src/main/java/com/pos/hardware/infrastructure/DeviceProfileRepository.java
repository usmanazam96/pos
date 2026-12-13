package com.pos.hardware.infrastructure;

import com.pos.hardware.application.DeviceProfileModels.*;
import com.pos.platform.api.SetupException;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class DeviceProfileRepository {
  private final JdbcClient jdbc;
  public DeviceProfileRepository(JdbcClient jdbc) { this.jdbc=jdbc; }
  public Profile get(UUID t,UUID b,UUID id) {
    return jdbc.sql("select * from hw_device_profile where tenant_id=? and branch_id=? and id=?")
        .params(t,b,id).query(this::row).optional().orElseThrow(()->new SetupException("DEVICE_PROFILE_NOT_FOUND",404));
  }
  public List<Profile> list(UUID t,UUID b,UUID device) {
    return jdbc.sql("select * from hw_device_profile where tenant_id=? and branch_id=? and device_id=? order by created_at,id limit 100")
        .params(t,b,device).query(this::row).list();
  }
  public void insert(UUID t,Profile p) {
    jdbc.sql("insert into hw_device_profile(id,tenant_id,branch_id,device_id,preset,environment,evidence_reference,evidence_digest,tested_at,valid_until,passed_checks,status,version,created_by,created_at,reason) values(?,?,?,?,?,?,?,?,?,?,?,'DRAFT',0,?,?,?)")
        .params(p.id(),t,p.branchId(),p.deviceId(),p.preset().name(),p.environment(),p.evidenceReference(),p.evidenceDigest(),utc(p.testedAt()),utc(p.validUntil()),checks(p.passedChecks()),p.createdBy(),utc(p.createdAt()),p.reason()).update();
  }
  public void transition(UUID t,UUID b,UUID id,long version,String status) {
    if(jdbc.sql("update hw_device_profile set status=?,version=version+1 where tenant_id=? and branch_id=? and id=? and version=?")
        .params(status,t,b,id,version).update()!=1)throw new SetupException("VERSION_MISMATCH",412);
  }
  public void event(UUID t,UUID b,Event e) {
    jdbc.sql("insert into hw_profile_event(id,tenant_id,branch_id,profile_id,actor_id,action,from_version,to_version,occurred_at,reason) values(?,?,?,?,?,?,?,?,?,?)")
        .params(e.id(),t,b,e.profileId(),e.actorId(),e.action(),e.fromVersion(),e.toVersion(),utc(e.occurredAt()),e.reason()).update();
  }
  public List<Event> history(UUID t,UUID b,UUID id) {
    return jdbc.sql("select * from hw_profile_event where tenant_id=? and branch_id=? and profile_id=? order by to_version")
        .params(t,b,id).query((r,n)->new Event(r.getObject("id",UUID.class),r.getObject("profile_id",UUID.class),r.getObject("actor_id",UUID.class),r.getString("action"),r.getLong("from_version"),r.getLong("to_version"),time(r,"occurred_at"),r.getString("reason"))).list();
  }
  public static String checks(Set<Check> checks) { return checks.stream().map(Enum::name).sorted().collect(Collectors.joining(",")); }
  private Profile row(ResultSet r,int n)throws SQLException {
    var checks=Arrays.stream(r.getString("passed_checks").split(",")).map(Check::valueOf).collect(Collectors.toSet());
    return new Profile(r.getObject("id",UUID.class),r.getObject("branch_id",UUID.class),r.getObject("device_id",UUID.class),Preset.valueOf(r.getString("preset")),r.getString("environment"),r.getString("evidence_reference"),r.getString("evidence_digest"),time(r,"tested_at"),time(r,"valid_until"),checks,r.getString("status"),r.getLong("version"),r.getObject("created_by",UUID.class),time(r,"created_at"),r.getString("reason"));
  }
  private static Instant time(ResultSet r,String c)throws SQLException { return r.getObject(c,OffsetDateTime.class).toInstant(); }
  private static OffsetDateTime utc(Instant at) { return at.atOffset(ZoneOffset.UTC); }
}
