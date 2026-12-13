package com.pos.settings.infrastructure;

import com.pos.settings.application.BranchContextModels.*;
import com.pos.platform.api.SetupException;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class BranchContextRepository {
  private final JdbcClient jdbc;
  public BranchContextRepository(JdbcClient jdbc){this.jdbc=jdbc;}
  public Context get(UUID tenant,UUID branch,UUID id){return jdbc.sql("select * from branch_context where tenant_id=? and branch_id=? and id=?").params(tenant,branch,id).query(this::row).optional().orElseThrow(()->new SetupException("NOT_FOUND",404));}
  public List<Context> list(UUID tenant,UUID branch,UUID after){return jdbc.sql("select * from branch_context where tenant_id=? and branch_id=? and (cast(? as uuid) is null or id>cast(? as uuid)) order by id limit 51").params(tenant,branch,after,after).query(this::row).list();}
  public Context current(UUID tenant,UUID branch,Instant at){return current(tenant,branch,at,false);}
  public Context currentReadiness(UUID tenant,UUID branch,Instant at){return current(tenant,branch,at,!org.springframework.transaction.support.TransactionSynchronizationManager.isCurrentTransactionReadOnly());}
  private Context current(UUID tenant,UUID branch,Instant at,boolean lock){
    var rows=jdbc.sql("select * from branch_context where tenant_id=? and branch_id=? and status='APPROVED' and valid_from<=? and valid_until>? order by id limit 2"+(lock?" for update":"")).params(tenant,branch,utc(at),utc(at)).query(this::row).list();
    if(rows.isEmpty())throw new SetupException("BRANCH_CONTEXT_REQUIRED",409);if(rows.size()!=1)throw new SetupException("AMBIGUOUS_BRANCH_CONTEXT",409);return rows.getFirst();
  }
  public boolean overlaps(UUID tenant,UUID branch,Input i){return jdbc.sql("select count(*) from branch_context where tenant_id=? and branch_id=? and status='APPROVED' and valid_from<? and valid_until>?").params(tenant,branch,utc(i.validUntil()),utc(i.validFrom())).query(Long.class).single()>0;}
  public void insert(UUID tenant,Context c){var i=c.source();jdbc.sql("""
      insert into branch_context(id,tenant_id,branch_id,jurisdiction,currency_code,currency_scale,region_id,region_version,timezone,
        valid_from,valid_until,next_review_at,authority_ref,evidence_ref,reason,created_by,created_at,status,version)
      values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,'DRAFT',0)
      """).params(c.id(),tenant,c.branchId(),i.jurisdiction(),i.currencyCode(),i.currencyScale(),c.regionId(),c.regionVersion(),c.timezone(),utc(i.validFrom()),utc(i.validUntil()),utc(i.nextReviewAt()),i.authorityRef(),i.evidenceRef(),i.reason(),c.createdBy(),utc(c.createdAt())).update();}
  public void state(UUID tenant,UUID branch,UUID id,long expected,String status){if(jdbc.sql("update branch_context set status=?,version=version+1 where tenant_id=? and branch_id=? and id=? and version=?").params(status,tenant,branch,id,expected).update()!=1)throw new SetupException("VERSION_MISMATCH",412);}
  public void event(UUID tenant,UUID branch,Event e){jdbc.sql("insert into branch_context_event(id,tenant_id,branch_id,context_id,action,from_version,to_version,actor_id,reason,occurred_at) values (?,?,?,?,?,?,?,?,?,?)").params(e.id(),tenant,branch,e.contextId(),e.action(),e.fromVersion(),e.toVersion(),e.actorId(),e.reason(),utc(e.occurredAt())).update();}
  public List<Event> history(UUID tenant,UUID branch,UUID id){return jdbc.sql("select * from branch_context_event where tenant_id=? and branch_id=? and context_id=? order by to_version limit 3").params(tenant,branch,id).query((r,n)->new Event(r.getObject("id",UUID.class),id,r.getString("action"),r.getLong("from_version"),r.getLong("to_version"),r.getObject("actor_id",UUID.class),r.getString("reason"),time(r,"occurred_at"))).list();}
  private Context row(ResultSet r,int n)throws SQLException{
    var i=new Input(r.getString("jurisdiction"),r.getString("currency_code"),r.getInt("currency_scale"),time(r,"valid_from"),time(r,"valid_until"),time(r,"next_review_at"),r.getString("authority_ref"),r.getString("evidence_ref"),r.getString("reason"));
    return new Context(r.getObject("id",UUID.class),r.getObject("branch_id",UUID.class),i,r.getObject("region_id",UUID.class),r.getLong("region_version"),r.getString("timezone"),r.getObject("created_by",UUID.class),time(r,"created_at"),r.getString("status"),r.getLong("version"));
  }
  private static Instant time(ResultSet r,String column)throws SQLException{return r.getObject(column,OffsetDateTime.class).toInstant();}
  private static OffsetDateTime utc(Instant time){return time.atOffset(ZoneOffset.UTC);}
}
