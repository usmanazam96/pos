package com.pos.tax.infrastructure;

import com.pos.tax.application.TaxPolicyModels.*;
import com.pos.tax.domain.TaxPolicy.*;
import com.pos.platform.api.SetupException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class TaxPolicyRepository {
  private final JdbcClient jdbc;
  public TaxPolicyRepository(JdbcClient jdbc) { this.jdbc=jdbc; }
  public Policy get(UUID tenant,UUID id) {
    return jdbc.sql("select * from tax_policy where tenant_id=? and id=?").params(tenant,id).query(this::row).optional()
        .orElseThrow(() -> new SetupException("NOT_FOUND",404));
  }
  public Policy getReadiness(UUID tenant,UUID id) {
    var lock=!org.springframework.transaction.support.TransactionSynchronizationManager.isCurrentTransactionReadOnly();
    return jdbc.sql("select * from tax_policy where tenant_id=? and id=?"+(lock?" for update":"")).params(tenant,id).query(this::row).optional().orElseThrow(()->new SetupException("NOT_FOUND",404));
  }
  public List<Policy> list(UUID tenant, UUID after) {
    return jdbc.sql("select * from tax_policy where tenant_id=? and (cast(? as uuid) is null or id>cast(? as uuid)) order by id limit 51")
        .params(tenant,after,after).query(this::row).list();
  }
  public List<Event> history(UUID tenant,UUID id) {
    return jdbc.sql("select * from tax_policy_event where tenant_id=? and policy_id=? order by to_version limit 3").params(tenant,id)
        .query((rs,n)->new Event(rs.getObject("id",UUID.class),id,rs.getString("action"),rs.getLong("from_version"),rs.getLong("to_version"),
            rs.getObject("actor_id",UUID.class),rs.getString("reason"),time(rs,"occurred_at"))).list();
  }
  public void insert(UUID tenant,Policy p) {
    var c=p.configuration();
    jdbc.sql("""
        insert into tax_policy(id,tenant_id,jurisdiction,scope_key,currency_code,mode,basis,currency_scale,rounding,
          cash_rate,card_rate,online_rate,valid_from,valid_until,evidence_ref,reason,created_by,created_at,status,version)
        values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,'DRAFT',0)
        """).params(p.id(),tenant,c.jurisdiction(),c.scopeKey(),c.currencyCode(),c.mode().name(),c.basis().name(),c.currencyScale(),c.rounding().name(),
            decimal(c.cashRate()),decimal(c.cardRate()),decimal(c.onlineRate()),utc(c.validFrom()),utc(c.validUntil()),c.evidenceRef(),c.reason(),p.createdBy(),utc(p.createdAt())).update();
  }
  public boolean overlaps(UUID tenant,Input c) {
    return jdbc.sql("""
        select count(*) from tax_policy where tenant_id=? and jurisdiction=? and scope_key=? and currency_code=?
          and status='APPROVED' and valid_from<? and valid_until>?
        """).params(tenant,c.jurisdiction(),c.scopeKey(),c.currencyCode(),utc(c.validUntil()),utc(c.validFrom())).query(Long.class).single()>0;
  }
  public void state(UUID tenant,UUID id,long version,String status) {
    if(jdbc.sql("update tax_policy set status=?,version=version+1 where tenant_id=? and id=? and version=?")
        .params(status,tenant,id,version).update()!=1) throw new SetupException("VERSION_MISMATCH",412);
  }
  public void event(UUID tenant,Event e) {
    jdbc.sql("insert into tax_policy_event(id,tenant_id,policy_id,action,from_version,to_version,actor_id,reason,occurred_at) values (?,?,?,?,?,?,?,?,?)")
        .params(e.id(),tenant,e.policyId(),e.action(),e.fromVersion(),e.toVersion(),e.actorId(),e.reason(),utc(e.occurredAt())).update();
  }
  private Policy row(ResultSet r,int n) throws SQLException {
    var input=new Input(r.getString("jurisdiction"),r.getString("scope_key"),r.getString("currency_code"),Mode.valueOf(r.getString("mode")),
        Basis.valueOf(r.getString("basis")),r.getInt("currency_scale"),RoundingMode.valueOf(r.getString("rounding")),
        rate(r,"cash_rate"),rate(r,"card_rate"),rate(r,"online_rate"),time(r,"valid_from"),time(r,"valid_until"),r.getString("evidence_ref"),r.getString("reason"));
    return new Policy(r.getObject("id",UUID.class),input,r.getObject("created_by",UUID.class),time(r,"created_at"),r.getString("status"),r.getLong("version"));
  }
  private static String rate(ResultSet r,String name) throws SQLException { var v=r.getBigDecimal(name);return v==null?null:v.stripTrailingZeros().toPlainString(); }
  private static BigDecimal decimal(String s) { return s==null?null:new BigDecimal(s); }
  private static Instant time(ResultSet r,String name) throws SQLException { return r.getObject(name,OffsetDateTime.class).toInstant(); }
  private static OffsetDateTime utc(Instant v) { return v.atOffset(ZoneOffset.UTC); }
}
