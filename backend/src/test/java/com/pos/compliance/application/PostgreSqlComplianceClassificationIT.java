package com.pos.compliance.application;

import static org.junit.jupiter.api.Assertions.*;
import com.pos.PosApplication;
import com.pos.platform.api.SetupException;
import com.pos.compliance.application.ComplianceClassificationModels.*;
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
class PostgreSqlComplianceClassificationIT extends ComplianceClassificationWorkflowContract {
  @Container static final PostgreSQLContainer POSTGRES=new PostgreSQLContainer("postgres:17.6");
  @DynamicPropertySource static void properties(DynamicPropertyRegistry r){r.add("spring.datasource.url",POSTGRES::getJdbcUrl);r.add("spring.datasource.username",POSTGRES::getUsername);r.add("spring.datasource.password",POSTGRES::getPassword);}
  @Test void concurrentSameKeyReviewReturnsOneOriginalAssignmentDecision()throws Exception{
    var d=draft();var key=UUID.randomUUID();var rows=race(()->service.approve(key,d.id(),0,reason()),()->service.approve(key,d.id(),0,reason()));
    assertEquals(rows.getFirst(),rows.getLast());assertEquals(2,count("compliance_classification_event"));
  }
  @Test void differentKeysAndOverlappingSourcesCannotDoubleApprove()throws Exception{
    var d=draft();var rows=race(()->attempt(d.id()),()->attempt(d.id()));assertEquals(1,rows.stream().filter("APPROVED"::equals).count());assertTrue(rows.contains("VERSION_MISMATCH"));
    auth(reviewerActor);service.withdraw(UUID.randomUUID(),d.id(),1,reason());auth(makerActor);
    var a=draft();var b=draft();var overlap=race(()->attempt(a.id()),()->attempt(b.id()));assertEquals(1,overlap.stream().filter("APPROVED"::equals).count());assertTrue(overlap.contains("COMPLIANCE_CLASSIFICATION_PERIOD_OVERLAP"));
  }
  @Test void immutableSourcesEventsAndDeferredCompleteStateRejectPartialWrites(){
    var d=draft();
    assertThrows(DataAccessException.class,()->jdbc.sql("update compliance_classification set configuration_digest=? where tenant_id=? and id=?").params("0".repeat(64),tenant,d.id()).update());
    assertThrows(DataAccessException.class,()->jdbc.sql("delete from compliance_classification_event where tenant_id=?").param(tenant).update());
    assertThrows(DataAccessException.class,()->jdbc.sql("delete from compliance_classification where tenant_id=?").param(tenant).update());
    assertThrows(RuntimeException.class,()->new TransactionTemplate(transactions).executeWithoutResult(tx->jdbc.sql("update compliance_classification set status='APPROVED',version=1 where tenant_id=? and id=?").params(tenant,d.id()).update()));
    assertEquals("DRAFT",service.get(d.id()).status());auth(reviewerActor);service.approve(UUID.randomUUID(),d.id(),0,reason());
  }
  @Test void databaseRejectsSelfReviewAndOverlapRegardlessOfPolicyLabels(){
    var d=draft();
    assertThrows(RuntimeException.class,()->new TransactionTemplate(transactions).executeWithoutResult(tx->{
      jdbc.sql("update compliance_classification set status='APPROVED',version=1 where tenant_id=? and id=?").params(tenant,d.id()).update();
      jdbc.sql("insert into compliance_classification_event(id,tenant_id,branch_id,classification_id,action,from_version,to_version,actor_id,reason,occurred_at) values (?,?,?,?,'APPROVED',0,1,?,'Self review',current_timestamp)")
          .params(UUID.randomUUID(),tenant,branch,d.id(),maker).update();
    }));
    var other=draft();auth(reviewerActor);service.approve(UUID.randomUUID(),d.id(),0,reason());
    assertThrows(DataAccessException.class,()->jdbc.sql("update compliance_classification set status='APPROVED',version=1 where tenant_id=? and id=?").params(tenant,other.id()).update());
  }
  @Test void populatedV38UpgradePreservesNotApplicableSourceAndEvidenceWithoutApproval(){
    var key=UUID.randomUUID();var d=service.create(key,input(Applicability.NOT_APPLICABLE));var source=service.get(d.id());
    var db="classification_upgrade_"+UUID.randomUUID().toString().replace("-","");jdbc.sql("create database "+db).update();
    var ds=new DriverManagerDataSource("jdbc:postgresql://"+POSTGRES.getHost()+":"+POSTGRES.getMappedPort(5432)+"/"+db,POSTGRES.getUsername(),POSTGRES.getPassword());
    Flyway.configure().dataSource(ds).locations("classpath:db/migration","classpath:db/vendor/postgresql").target("38").load().migrate();
    var target=JdbcClient.create(ds);copy(target,"business","id='"+tenant+"'");copy(target,"app_user","id in ('"+maker+"','"+reviewer+"')");copy(target,"app_user_business","business_id='"+tenant+"'");copy(target,"branch","business_id='"+tenant+"'");copy(target,"app_user_branch","user_id in ('"+maker+"','"+reviewer+"')");
    for(var table:List.of("catalog_category","catalog_product","catalog_sku_identity","catalog_change","compliance_classification","compliance_classification_event","audit_stream","audit_event","outbox_event","command_receipt"))copy(target,table,"tenant_id='"+tenant+"'");
    var latest=Flyway.configure().dataSource(ds).locations("classpath:db/migration","classpath:db/vendor/postgresql").load();assertEquals(15,latest.migrate().migrationsExecuted);latest.validate();
    assertEquals("53",latest.info().current().getVersion().toString());assertEquals(source.configurationDigest(),target.sql("select configuration_digest from compliance_classification where id=?").param(d.id()).query(String.class).single());
    assertEquals("DRAFT",target.sql("select status from compliance_classification where id=?").param(d.id()).query(String.class).single());
    assertEquals("NOT_APPLICABLE",target.sql("select applicability from compliance_classification where id=?").param(d.id()).query(String.class).single());
    assertEquals(1,target.sql("select count(*) from compliance_classification_event").query(Integer.class).single());assertEquals(key,target.sql("select command_key from command_receipt where result_id=?").param(d.id()).query(UUID.class).single());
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
