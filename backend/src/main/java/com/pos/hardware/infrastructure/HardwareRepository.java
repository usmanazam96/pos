package com.pos.hardware.infrastructure;
import com.pos.hardware.application.HardwareModels.*;
import com.pos.platform.api.SetupException;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
@Repository
public class HardwareRepository {
  private final JdbcClient jdbc;
  public HardwareRepository(JdbcClient jdbc){this.jdbc=jdbc;}
  public boolean codeExists(UUID t,UUID b,String code){return jdbc.sql("select count(*) from hw_owned_device where tenant_id=? and branch_id=? and code=?").params(t,b,code).query(Integer.class).single()>0;}
  public List<Device> devices(UUID t,UUID b,UUID register){return jdbc.sql("select * from hw_owned_device where tenant_id=? and branch_id=? and register_id=? order by created_at,id limit 100").params(t,b,register).query(this::deviceRow).list();}
  public Device device(UUID t,UUID b,UUID id){return jdbc.sql("select * from hw_owned_device where tenant_id=? and branch_id=? and id=?").params(t,b,id).query(this::deviceRow).optional().orElseThrow(()->new SetupException("HARDWARE_DEVICE_NOT_FOUND",404));}
  public void insert(UUID t,Device d){jdbc.sql("insert into hw_owned_device(id,tenant_id,branch_id,register_id,kind,transport,code,name,model,reason,status,version,active_register_id,created_by,created_at) values(?,?,?,?,?,?,?,?,?,?,'REGISTERED',0,?,?,?)").params(d.id(),t,d.branchId(),d.registerId(),d.kind().name(),d.transport(),d.code(),d.name(),d.model(),d.reason(),d.registerId(),d.createdBy(),utc(d.createdAt())).update();}
  public void withdraw(UUID t,UUID b,UUID id){jdbc.sql("update hw_owned_device set status='WITHDRAWN',active_register_id=null,version=1 where tenant_id=? and branch_id=? and id=? and version=0").params(t,b,id).update();}
  public List<Job> jobs(UUID t,UUID b,UUID invoice){return jdbc.sql("select * from hw_receipt_job where tenant_id=? and branch_id=? and invoice_id=? order by copy_number limit 100").params(t,b,invoice).query(this::jobRow).list();}
  public Job job(UUID t,UUID b,UUID id){return jdbc.sql("select * from hw_receipt_job where tenant_id=? and branch_id=? and id=?").params(t,b,id).query(this::jobRow).optional().orElseThrow(()->new SetupException("PRINT_JOB_NOT_FOUND",404));}
  public void insert(UUID t,Job j){jdbc.sql("insert into hw_receipt_job(id,tenant_id,branch_id,invoice_id,register_id,device_id,receipt_version,receipt_digest,copy_number,original_job_id,uncertain_acknowledged,observed_original_version,state,attempt_count,handoff_id,version,created_by,created_at,reason,channel,template_version) values(?,?,?,?,?,?,0,?,?,?,?,?,'QUEUED',0,null,0,?,?,?,'BROWSER_DIALOG',1)").params(j.id(),t,j.branchId(),j.invoiceId(),j.registerId(),j.deviceId(),j.receiptDigest(),j.copyNumber(),j.originalJobId(),j.uncertainAcknowledged(),j.observedOriginalVersion(),j.createdBy(),utc(j.createdAt()),j.reason()).update();}
  public void handoff(UUID t,UUID b,UUID id,UUID attempt){jdbc.sql("update hw_receipt_job set state='DELIVERY_UNCERTAIN',attempt_count=1,handoff_id=?,version=1 where tenant_id=? and branch_id=? and id=? and version=0").params(attempt,t,b,id).update();}
  public void event(UUID t,UUID b,Event e){jdbc.sql("insert into hw_event(id,tenant_id,branch_id,device_id,job_id,action,from_version,to_version,actor_id,occurred_at,reason) values(?,?,?,?,?,?,?,?,?,?,?)").params(e.id(),t,b,e.deviceId(),e.jobId(),e.action(),e.fromVersion(),e.toVersion(),e.actorId(),utc(e.occurredAt()),e.reason()).update();}
  public List<Event> history(UUID t,UUID b,UUID id,boolean job){return jdbc.sql("select * from hw_event where tenant_id=? and branch_id=? and "+(job?"job_id":"device_id")+"=? "+(job?"":"and job_id is null ")+"order by occurred_at,id limit 300").params(t,b,id).query((r,n)->new Event(r.getObject("id",UUID.class),r.getObject("device_id",UUID.class),r.getObject("job_id",UUID.class),r.getString("action"),r.getLong("from_version"),r.getLong("to_version"),r.getObject("actor_id",UUID.class),time(r,"occurred_at"),r.getString("reason"))).list();}
  private Device deviceRow(ResultSet r,int n)throws SQLException{return new Device(r.getObject("id",UUID.class),r.getObject("branch_id",UUID.class),r.getObject("register_id",UUID.class),Kind.valueOf(r.getString("kind")),r.getString("transport"),r.getString("code"),r.getString("name"),r.getString("model"),r.getString("status"),r.getLong("version"),r.getObject("created_by",UUID.class),time(r,"created_at"),r.getString("reason"),"DECLARED_MANUAL_CHANNEL_ONLY");}
  private Job jobRow(ResultSet r,int n)throws SQLException{return new Job(r.getObject("id",UUID.class),r.getObject("branch_id",UUID.class),r.getObject("invoice_id",UUID.class),r.getObject("register_id",UUID.class),r.getObject("device_id",UUID.class),r.getLong("receipt_version"),r.getString("receipt_digest"),r.getInt("copy_number"),r.getObject("original_job_id",UUID.class),r.getBoolean("uncertain_acknowledged"),r.getObject("observed_original_version",Long.class),r.getString("state"),r.getInt("attempt_count"),r.getObject("handoff_id",UUID.class),r.getLong("version"),r.getObject("created_by",UUID.class),time(r,"created_at"),r.getString("reason"),r.getString("channel"),r.getInt("template_version"));}
  private static Instant time(ResultSet r,String column)throws SQLException{return r.getObject(column,OffsetDateTime.class).toInstant();}
  private static OffsetDateTime utc(Instant at){return at.atOffset(ZoneOffset.UTC);}
}
