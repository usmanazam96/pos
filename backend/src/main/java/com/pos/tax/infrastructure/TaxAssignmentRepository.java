package com.pos.tax.infrastructure;

import com.pos.tax.application.TaxAssignmentModels.*;
import com.pos.platform.api.SetupException;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class TaxAssignmentRepository {
  private final JdbcClient jdbc;
  public TaxAssignmentRepository(JdbcClient jdbc){this.jdbc=jdbc;}
  public Assignment get(UUID tenant,UUID branch,UUID id){
    return jdbc.sql("select * from tax_assignment where tenant_id=? and branch_id=? and id=?").params(tenant,branch,id).query(this::row).optional().orElseThrow(()->new SetupException("NOT_FOUND",404));
  }
  public List<Assignment> list(UUID tenant,UUID branch,UUID after){
    return jdbc.sql("select * from tax_assignment where tenant_id=? and branch_id=? and (cast(? as uuid) is null or id>cast(? as uuid)) order by id limit 51")
        .params(tenant,branch,after,after).query(this::row).list();
  }
  public Assignment current(UUID tenant,UUID branch,UUID product,Instant at){return current(tenant,branch,product,at,false);}
  public Assignment currentReadiness(UUID tenant,UUID branch,UUID product,Instant at){return current(tenant,branch,product,at,!org.springframework.transaction.support.TransactionSynchronizationManager.isCurrentTransactionReadOnly());}
  private Assignment current(UUID tenant,UUID branch,UUID product,Instant at,boolean lock){
    var rows=jdbc.sql("select * from tax_assignment where tenant_id=? and branch_id=? and product_id=? and status='APPROVED' and valid_from<=? and valid_until>? order by id limit 2"+(lock?" for update":""))
        .params(tenant,branch,product,utc(at),utc(at)).query(this::row).list();
    if(rows.isEmpty())throw new SetupException("TAX_ASSIGNMENT_REQUIRED",409);
    if(rows.size()!=1)throw new SetupException("AMBIGUOUS_TAX_ASSIGNMENT",409);return rows.getFirst();
  }
  public boolean overlaps(UUID tenant,UUID branch,Input c){
    return jdbc.sql("select count(*) from tax_assignment where tenant_id=? and branch_id=? and product_id=? and status='APPROVED' and valid_from<? and valid_until>?")
        .params(tenant,branch,c.productId(),utc(c.validUntil()),utc(c.validFrom())).query(Long.class).single()>0;
  }
  public void insert(UUID tenant,Assignment a){
    var c=a.source();
    jdbc.sql("""
        insert into tax_assignment(id,tenant_id,branch_id,product_id,policy_id,policy_version,product_version,configuration_digest,
          valid_from,valid_until,evidence_ref,reason,created_by,created_at,status,version)
        values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,'DRAFT',0)
        """).params(a.id(),tenant,a.branchId(),c.productId(),c.policyId(),c.policyVersion(),c.productVersion(),a.configurationDigest(),utc(c.validFrom()),utc(c.validUntil()),
            c.evidenceRef(),c.reason(),a.createdBy(),utc(a.createdAt())).update();
  }
  public void state(UUID tenant,UUID branch,UUID id,long expected,String status){
    if(jdbc.sql("update tax_assignment set status=?,version=version+1 where tenant_id=? and branch_id=? and id=? and version=?").params(status,tenant,branch,id,expected).update()!=1)
      throw new SetupException("VERSION_MISMATCH",412);
  }
  public void event(UUID tenant,UUID branch,Event e){
    jdbc.sql("insert into tax_assignment_event(id,tenant_id,branch_id,assignment_id,action,from_version,to_version,actor_id,reason,occurred_at) values (?,?,?,?,?,?,?,?,?,?)")
        .params(e.id(),tenant,branch,e.assignmentId(),e.action(),e.fromVersion(),e.toVersion(),e.actorId(),e.reason(),utc(e.occurredAt())).update();
  }
  public List<Event> history(UUID tenant,UUID branch,UUID id){
    return jdbc.sql("select * from tax_assignment_event where tenant_id=? and branch_id=? and assignment_id=? order by to_version limit 3").params(tenant,branch,id)
        .query((r,n)->new Event(r.getObject("id",UUID.class),id,r.getString("action"),r.getLong("from_version"),r.getLong("to_version"),r.getObject("actor_id",UUID.class),r.getString("reason"),time(r,"occurred_at"))).list();
  }
  private Assignment row(ResultSet r,int n)throws SQLException{
    var c=new Input(r.getObject("product_id",UUID.class),r.getObject("policy_id",UUID.class),r.getLong("product_version"),r.getLong("policy_version"),
        time(r,"valid_from"),time(r,"valid_until"),r.getString("evidence_ref"),r.getString("reason"));
    return new Assignment(r.getObject("id",UUID.class),r.getObject("branch_id",UUID.class),c,r.getString("configuration_digest"),r.getObject("created_by",UUID.class),time(r,"created_at"),r.getString("status"),r.getLong("version"));
  }
  private static Instant time(ResultSet r,String name)throws SQLException{return r.getObject(name,OffsetDateTime.class).toInstant();}
  private static OffsetDateTime utc(Instant i){return i.atOffset(ZoneOffset.UTC);}
}
