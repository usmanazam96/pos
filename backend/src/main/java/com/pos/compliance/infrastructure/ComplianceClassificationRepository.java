package com.pos.compliance.infrastructure;

import com.pos.compliance.application.ComplianceClassificationModels.*;
import com.pos.platform.api.SetupException;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ComplianceClassificationRepository {
  private final JdbcClient jdbc;
  public ComplianceClassificationRepository(JdbcClient jdbc){this.jdbc=jdbc;}
  public Classification get(UUID tenant,UUID branch,UUID id){return jdbc.sql("select * from compliance_classification where tenant_id=? and branch_id=? and id=?").params(tenant,branch,id).query(this::row).optional().orElseThrow(()->new SetupException("NOT_FOUND",404));}
  public List<Classification> list(UUID tenant,UUID branch,UUID after){return jdbc.sql("select * from compliance_classification where tenant_id=? and branch_id=? and (cast(? as uuid) is null or id>cast(? as uuid)) order by id limit 51").params(tenant,branch,after,after).query(this::row).list();}
  public Classification current(UUID tenant,UUID branch,UUID product,Instant at){return current(tenant,branch,product,at,false);}
  public Classification currentReadiness(UUID tenant,UUID branch,UUID product,Instant at){return current(tenant,branch,product,at,!org.springframework.transaction.support.TransactionSynchronizationManager.isCurrentTransactionReadOnly());}
  private Classification current(UUID tenant,UUID branch,UUID product,Instant at,boolean lock){
    var rows=jdbc.sql("select * from compliance_classification where tenant_id=? and branch_id=? and product_id=? and status='APPROVED' and valid_from<=? and valid_until>? order by id limit 2"+(lock?" for update":""))
        .params(tenant,branch,product,utc(at),utc(at)).query(this::row).list();
    if(rows.isEmpty())throw new SetupException("COMPLIANCE_CLASSIFICATION_REQUIRED",409);
    if(rows.size()!=1)throw new SetupException("AMBIGUOUS_COMPLIANCE_CLASSIFICATION",409);return rows.getFirst();
  }
  public boolean overlaps(UUID tenant,UUID branch,Input input){return jdbc.sql("select count(*) from compliance_classification where tenant_id=? and branch_id=? and product_id=? and status='APPROVED' and valid_from<? and valid_until>?").params(tenant,branch,input.productId(),utc(input.validUntil()),utc(input.validFrom())).query(Long.class).single()>0;}
  public void insert(UUID tenant,Classification c){var i=c.source();jdbc.sql("""
      insert into compliance_classification(id,tenant_id,branch_id,product_id,product_version,configuration_digest,jurisdiction,applicability,classification_code,
        valid_from,valid_until,next_review_at,authority_ref,evidence_ref,reason,created_by,created_at,status,version)
      values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,'DRAFT',0)
      """).params(c.id(),tenant,c.branchId(),i.productId(),i.productVersion(),c.configurationDigest(),i.jurisdiction(),i.applicability().name(),i.classificationCode(),utc(i.validFrom()),utc(i.validUntil()),utc(i.nextReviewAt()),i.authorityRef(),i.evidenceRef(),i.reason(),c.createdBy(),utc(c.createdAt())).update();}
  public void state(UUID tenant,UUID branch,UUID id,long expected,String status){if(jdbc.sql("update compliance_classification set status=?,version=version+1 where tenant_id=? and branch_id=? and id=? and version=?").params(status,tenant,branch,id,expected).update()!=1)throw new SetupException("VERSION_MISMATCH",412);}
  public void event(UUID tenant,UUID branch,Event e){jdbc.sql("insert into compliance_classification_event(id,tenant_id,branch_id,classification_id,action,from_version,to_version,actor_id,reason,occurred_at) values (?,?,?,?,?,?,?,?,?,?)").params(e.id(),tenant,branch,e.classificationId(),e.action(),e.fromVersion(),e.toVersion(),e.actorId(),e.reason(),utc(e.occurredAt())).update();}
  public List<Event> history(UUID tenant,UUID branch,UUID id){return jdbc.sql("select * from compliance_classification_event where tenant_id=? and branch_id=? and classification_id=? order by to_version limit 3").params(tenant,branch,id).query((r,n)->new Event(r.getObject("id",UUID.class),id,r.getString("action"),r.getLong("from_version"),r.getLong("to_version"),r.getObject("actor_id",UUID.class),r.getString("reason"),time(r,"occurred_at"))).list();}
  private Classification row(ResultSet r,int n)throws SQLException{
    var i=new Input(r.getObject("product_id",UUID.class),r.getLong("product_version"),r.getString("jurisdiction"),Applicability.valueOf(r.getString("applicability")),r.getString("classification_code"),time(r,"valid_from"),time(r,"valid_until"),time(r,"next_review_at"),r.getString("authority_ref"),r.getString("evidence_ref"),r.getString("reason"));
    return new Classification(r.getObject("id",UUID.class),r.getObject("branch_id",UUID.class),i,r.getString("configuration_digest"),r.getObject("created_by",UUID.class),time(r,"created_at"),r.getString("status"),r.getLong("version"));
  }
  private static Instant time(ResultSet r,String column)throws SQLException{return r.getObject(column,OffsetDateTime.class).toInstant();}
  private static OffsetDateTime utc(Instant time){return time.atOffset(ZoneOffset.UTC);}
}
