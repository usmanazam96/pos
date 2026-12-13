package com.pos.settings.application;

import static org.junit.jupiter.api.Assertions.*;
import com.pos.PosApplication;
import com.pos.platform.api.SetupException;
import com.pos.settings.application.BranchContextModels.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;

@SpringBootTest(classes=PosApplication.class)
@Testcontainers
class PostgreSqlBranchContextIT extends BranchContextWorkflowContract {
  @Container static final PostgreSQLContainer POSTGRES=new PostgreSQLContainer("postgres:17.6");
  @DynamicPropertySource static void properties(DynamicPropertyRegistry r){r.add("spring.datasource.url",POSTGRES::getJdbcUrl);r.add("spring.datasource.username",POSTGRES::getUsername);r.add("spring.datasource.password",POSTGRES::getPassword);}
  @Test void concurrentSameKeyReviewReturnsOneOriginalAssignmentDecision()throws Exception{
    var d=draft();var key=UUID.randomUUID();var rows=race(()->service.approve(key,d.id(),0,reason()),()->service.approve(key,d.id(),0,reason()));
    assertEquals(rows.getFirst(),rows.getLast());assertEquals(2,count("branch_context_event"));
  }
  @Test void differentKeysAndOverlappingSourcesCannotDoubleApprove()throws Exception{
    var d=draft();var rows=race(()->attempt(d.id()),()->attempt(d.id()));assertEquals(1,rows.stream().filter("APPROVED"::equals).count());assertTrue(rows.contains("VERSION_MISMATCH"));
    auth(reviewerActor);service.withdraw(UUID.randomUUID(),d.id(),1,reason());auth(makerActor);
    var a=draft();var b=draft();var overlap=race(()->attempt(a.id()),()->attempt(b.id()));assertEquals(1,overlap.stream().filter("APPROVED"::equals).count());assertTrue(overlap.contains("BRANCH_CONTEXT_PERIOD_OVERLAP"));
  }
  @Test void immutableSourcesEventsAndDeferredCompleteStateRejectPartialWrites(){
    var d=draft();
    assertThrows(DataAccessException.class,()->jdbc.sql("update branch_context set jurisdiction=? where tenant_id=? and id=?").params("CHANGED",tenant,d.id()).update());
    assertThrows(DataAccessException.class,()->jdbc.sql("delete from branch_context_event where tenant_id=?").param(tenant).update());
    assertThrows(DataAccessException.class,()->jdbc.sql("delete from branch_context where tenant_id=?").param(tenant).update());
    assertThrows(RuntimeException.class,()->new TransactionTemplate(transactions).executeWithoutResult(tx->jdbc.sql("update branch_context set status='APPROVED',version=1 where tenant_id=? and id=?").params(tenant,d.id()).update()));
    assertEquals("DRAFT",service.get(d.id()).status());auth(reviewerActor);service.approve(UUID.randomUUID(),d.id(),0,reason());
  }
  @Test void databaseRejectsSelfReviewAndOverlapRegardlessOfPolicyLabels(){
    var d=draft();
    assertThrows(RuntimeException.class,()->new TransactionTemplate(transactions).executeWithoutResult(tx->{
      jdbc.sql("update branch_context set status='APPROVED',version=1 where tenant_id=? and id=?").params(tenant,d.id()).update();
      jdbc.sql("insert into branch_context_event(id,tenant_id,branch_id,context_id,action,from_version,to_version,actor_id,reason,occurred_at) values (?,?,?,?,'APPROVED',0,1,?,'Self review',current_timestamp)")
          .params(UUID.randomUUID(),tenant,branch,d.id(),maker).update();
    }));
    var other=draft();auth(reviewerActor);service.approve(UUID.randomUUID(),d.id(),0,reason());
    assertThrows(DataAccessException.class,()->jdbc.sql("update branch_context set status='APPROVED',version=1 where tenant_id=? and id=?").params(tenant,other.id()).update());
  }
  @Test void rawSourcesCannotSelectForeignCurrencyOrAnotherBranchTimezone(){
    var d=draft();var source=service.get(d.id());
    var foreignRegion=jdbc.sql("select id from branch_region where tenant_id=? and branch_id=?").params(tenant,otherBranch).query(UUID.class).single();
    for(boolean currency:List.of(true,false))new TransactionTemplate(transactions).executeWithoutResult(tx->{
      assertThrows(DataAccessException.class,()->jdbc.sql("""
          insert into branch_context(id,tenant_id,branch_id,jurisdiction,currency_code,currency_scale,region_id,region_version,timezone,
            valid_from,valid_until,next_review_at,authority_ref,evidence_ref,reason,created_by,created_at,status,version)
          select ?,tenant_id,branch_id,jurisdiction,?,currency_scale,?,region_version,timezone,
            valid_from,valid_until,next_review_at,authority_ref,evidence_ref,reason,created_by,created_at,'DRAFT',0
          from branch_context where tenant_id=? and id=?
          """).params(UUID.randomUUID(),currency?"USD":"PKR",currency?source.regionId():foreignRegion,tenant,d.id()).update());
      tx.setRollbackOnly();
    });assertEquals(1,count("branch_context"));
  }
  @Test void populatedV40UpgradePreservesRegionCurrencyAndEvidenceWithoutApproval(){
    var key=UUID.randomUUID();var d=service.create(key,input());var source=service.get(d.id());
    var db="context_upgrade_"+UUID.randomUUID().toString().replace("-","");jdbc.sql("create database "+db).update();
    var ds=new DriverManagerDataSource("jdbc:postgresql://"+POSTGRES.getHost()+":"+POSTGRES.getMappedPort(5432)+"/"+db,POSTGRES.getUsername(),POSTGRES.getPassword());
    Flyway.configure().dataSource(ds).locations("classpath:db/migration","classpath:db/vendor/postgresql").target("40").load().migrate();
    var target=JdbcClient.create(ds);copy(target,"business","id='"+tenant+"'");copy(target,"app_user","id in ('"+maker+"','"+reviewer+"')");copy(target,"app_user_business","business_id='"+tenant+"'");copy(target,"branch","business_id='"+tenant+"'");copy(target,"app_user_branch","user_id in ('"+maker+"','"+reviewer+"')");
    for(var table:List.of("branch_region","branch_context","branch_context_event","audit_stream","audit_event","outbox_event","command_receipt"))copy(target,table,"tenant_id='"+tenant+"'");
    var latest=Flyway.configure().dataSource(ds).locations("classpath:db/migration","classpath:db/vendor/postgresql").load();assertEquals(13,latest.migrate().migrationsExecuted);latest.validate();assertEquals("53",latest.info().current().getVersion().toString());
    assertEquals("DRAFT",target.sql("select status from branch_context where id=?").param(d.id()).query(String.class).single());assertEquals("PKR",target.sql("select currency_code from branch_context where id=?").param(d.id()).query(String.class).single());
    assertEquals(source.regionId(),target.sql("select region_id from branch_context where id=?").param(d.id()).query(UUID.class).single());assertEquals(source.timezone(),target.sql("select timezone from branch_context where id=?").param(d.id()).query(String.class).single());
    assertEquals(1,target.sql("select count(*) from branch_context_event").query(Integer.class).single());assertEquals(key,target.sql("select command_key from command_receipt where result_id=?").param(d.id()).query(UUID.class).single());
    assertEquals(0,target.sql("select count(*) from user_role_grant").query(Integer.class).single());assertEquals(0,latest.migrate().migrationsExecuted);
  }
  private void copy(JdbcClient target,String table,String where){
    jdbc.sql("select * from "+table+" where "+where).query((r,n)->{
      var columns=new ArrayList<String>();var values=new ArrayList<Object>();for(int c=1;c<=r.getMetaData().getColumnCount();c++){columns.add(r.getMetaData().getColumnName(c));values.add(r.getObject(c));}
      target.sql("insert into "+table+"("+String.join(",",columns)+") values ("+String.join(",",Collections.nCopies(columns.size(),"?"))+")").params(values).update();return 1;
    }).list();
  }
  private String attempt(UUID id){try{return service.approve(UUID.randomUUID(),id,0,reason()).status();}catch(SetupException e){return e.code();}}
  private <T> List<T> race(Supplier<T>a,Supplier<T>b)throws Exception{
    try(var pool=Executors.newFixedThreadPool(2)){var gate=new CountDownLatch(1);var futures=new ArrayList<Future<T>>();for(var work:List.of(a,b))futures.add(pool.submit(()->{auth(reviewerActor);try{gate.await();return work.get();}finally{clear();}}));gate.countDown();return List.of(futures.getFirst().get(30,TimeUnit.SECONDS),futures.getLast().get(30,TimeUnit.SECONDS));}
  }
}
