package com.pos.pos.infrastructure;
import com.pos.pos.application.CashModels.*;
import com.pos.platform.api.SetupException;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;
@Repository
public class CashRepository {
  private final JdbcClient jdbc;private final JsonMapper json;
  public CashRepository(JdbcClient jdbc,JsonMapper json){this.jdbc=jdbc;this.json=json;}
  public void register(UUID t,Register r){jdbc.sql("insert into pos_cash_register(id,tenant_id,branch_id,code,name,reason,created_by,created_at,version) values(?,?,?,?,?,?,?,?,0)").params(r.id(),t,r.branchId(),r.code(),r.name(),r.reason(),r.createdBy(),utc(r.createdAt())).update();}
  public List<Register> registers(UUID t,UUID b){return jdbc.sql("select * from pos_cash_register where tenant_id=? and branch_id=? order by code,id limit 100").params(t,b).query(this::registerRow).list();}
  public Register register(UUID t,UUID b,UUID id){return jdbc.sql("select * from pos_cash_register where tenant_id=? and branch_id=? and id=?").params(t,b,id).query(this::registerRow).optional().orElseThrow(()->new SetupException("CASH_REGISTER_NOT_FOUND",404));}
  public UUID unsettled(UUID t,UUID b,UUID register){return jdbc.sql("select id from pos_cash_session where tenant_id=? and branch_id=? and register_id=? order by opened_at desc,id desc limit 1").params(t,b,register).query(UUID.class).optional().orElse(null);}
  public void open(UUID t,Session s){jdbc.sql("""
    insert into pos_cash_session(id,tenant_id,branch_id,register_id,owner_id,opening_float,context_id,context_version,currency_code,currency_scale,timezone,business_date,opened_at,reason,status,version)
    values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,'OPEN',0)
    """).params(s.id(),t,s.branchId(),s.registerId(),s.ownerId(),new java.math.BigDecimal(s.openingFloat()),s.contextId(),s.contextVersion(),s.currencyCode(),s.currencyScale(),s.timezone(),s.businessDate(),utc(s.openedAt()),s.reason()).update();
    jdbc.sql("insert into pos_cash_movement(id,tenant_id,branch_id,session_id,kind,amount,currency_code,actor_id,occurred_at) values(?,?,?,?,'OPENING_FLOAT',?,'PKR',?,?)").params(s.id(),t,s.branchId(),s.id(),new java.math.BigDecimal(s.openingFloat()),s.ownerId(),utc(s.openedAt())).update();
  }
  public Session session(UUID t,UUID b,UUID id,boolean lock){return jdbc.sql("select * from pos_cash_session where tenant_id=? and branch_id=? and id=?"+(lock?" for update":"")).params(t,b,id).query(this::sessionRow).optional().orElseThrow(()->new SetupException("CASH_SESSION_NOT_FOUND",404));}
  public void stop(UUID t,UUID b,UUID id,long v){if(jdbc.sql("update pos_cash_session set status='STOPPED',version=1 where tenant_id=? and branch_id=? and id=? and status='OPEN' and version=?").params(t,b,id,v).update()!=1)throw new SetupException("VERSION_MISMATCH",412);}
  public void preparation(UUID t,Preparation p){var f=p.facts();jdbc.sql("insert into pos_cash_preparation(id,tenant_id,branch_id,session_id,session_version,owner_id,location_id,variant_id,base_quantity,received_cash,net,tax,gross,change_due,snapshot,digest,created_at,expires_at,reason,version) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,0)").params(p.id(),t,p.branchId(),f.sessionId(),f.sessionVersion(),p.ownerId(),f.locationId(),f.variantId(),new java.math.BigDecimal(f.baseQuantity()),new java.math.BigDecimal(f.receivedCash()),new java.math.BigDecimal(f.tax().net()),new java.math.BigDecimal(f.tax().tax()),new java.math.BigDecimal(f.tax().gross()),new java.math.BigDecimal(f.change()),json.writeValueAsString(f),p.digest(),utc(p.createdAt()),utc(p.expiresAt()),p.reason()).update();}
  public Preparation preparation(UUID t,UUID b,UUID id){return jdbc.sql("select * from pos_cash_preparation where tenant_id=? and branch_id=? and id=?").params(t,b,id).query((r,n)->new Preparation(id,b,r.getObject("owner_id",UUID.class),json.readValue(r.getString("snapshot"),Facts.class),r.getString("digest"),time(r,"created_at"),time(r,"expires_at"),r.getString("reason"),r.getLong("version"),"CASH_SALE_PREPARATION_ONLY")).optional().orElseThrow(()->new SetupException("CASH_PREPARATION_NOT_FOUND",404));}
  public void event(UUID t,UUID b,Event e){jdbc.sql("insert into pos_cash_event(id,tenant_id,branch_id,action,register_id,session_id,preparation_id,actor_id,from_version,to_version,reason,occurred_at) values(?,?,?,?,?,?,?,?,?,?,?,?)").params(e.id(),t,b,e.action(),e.registerId(),e.sessionId(),e.preparationId(),e.actorId(),e.fromVersion(),e.toVersion(),e.reason(),utc(e.occurredAt())).update();}
  private Register registerRow(ResultSet r,int n)throws SQLException{return new Register(r.getObject("id",UUID.class),r.getObject("branch_id",UUID.class),r.getString("code"),r.getString("name"),r.getString("reason"),r.getObject("created_by",UUID.class),time(r,"created_at"),r.getLong("version"));}
  private Session sessionRow(ResultSet r,int n)throws SQLException{return new Session(r.getObject("id",UUID.class),r.getObject("branch_id",UUID.class),r.getObject("register_id",UUID.class),r.getObject("owner_id",UUID.class),r.getBigDecimal("opening_float").setScale(2).toPlainString(),r.getObject("context_id",UUID.class),r.getLong("context_version"),r.getString("currency_code"),r.getInt("currency_scale"),r.getString("timezone"),r.getObject("business_date",LocalDate.class),time(r,"opened_at"),r.getString("reason"),r.getString("status"),r.getLong("version"));}
  private static Instant time(ResultSet r,String c)throws SQLException{return r.getObject(c,OffsetDateTime.class).toInstant();}
  private static OffsetDateTime utc(Instant i){return i.atOffset(ZoneOffset.UTC);}
}
