package com.pos.tax.application;

import static org.junit.jupiter.api.Assertions.*;
import com.pos.PosApplication;
import com.pos.platform.api.SetupException;
import com.pos.tax.application.TaxPolicyModels.*;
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
class PostgreSqlTaxPolicyIT extends TaxPolicyWorkflowContract {
  @Container static final PostgreSQLContainer POSTGRES=new PostgreSQLContainer("postgres:17.6");
  @DynamicPropertySource static void properties(DynamicPropertyRegistry r){r.add("spring.datasource.url",POSTGRES::getJdbcUrl);r.add("spring.datasource.username",POSTGRES::getUsername);r.add("spring.datasource.password",POSTGRES::getPassword);}
  @Test void concurrentSameKeyApprovalCommitsOneIndependentDecision() throws Exception {
    var d=draft();var key=UUID.randomUUID();var results=race(()->service.approve(key,d.id(),0,new Reason("Independent review")),()->service.approve(key,d.id(),0,new Reason("Independent review")));
    assertEquals(results.getFirst(),results.getLast());assertEquals(2,count("tax_policy_event"));assertEquals(2,count("command_receipt"));
  }
  @Test void differentKeysForSameRevisionAndOverlappingPoliciesHaveOnlyOneWinner() throws Exception {
    var d=draft();var outcomes=race(()->attempt(d.id(),0),()->attempt(d.id(),0));assertEquals(1,outcomes.stream().filter("APPROVED"::equals).count());assertTrue(outcomes.contains("VERSION_MISMATCH"));
    auth(reviewerActor);service.suspend(UUID.randomUUID(),d.id(),1,new Reason("Withdraw first policy"));auth(makerActor);
    var a=draft();var b=draft();var competing=race(()->attempt(a.id(),0),()->attempt(b.id(),0));
    assertEquals(1,competing.stream().filter("APPROVED"::equals).count());assertTrue(competing.contains("TAX_POLICY_PERIOD_OVERLAP"));
  }
  @Test void immutableFactsAndDeferredGuardsRejectDirectMutationsAndPartialTransitions() {
    var d=draft();
    assertThrows(DataAccessException.class,()->jdbc.sql("update tax_policy set card_rate=1 where tenant_id=? and id=?").params(tenant,d.id()).update());
    assertThrows(DataAccessException.class,()->jdbc.sql("delete from tax_policy_event where tenant_id=?").param(tenant).update());
    assertThrows(DataAccessException.class,()->jdbc.sql("delete from tax_policy where tenant_id=?").param(tenant).update());
    assertThrows(RuntimeException.class,()->new TransactionTemplate(transactions).executeWithoutResult(tx->jdbc.sql("update tax_policy set status='APPROVED',version=1 where tenant_id=? and id=?").params(tenant,d.id()).update()));
    assertEquals("DRAFT",service.get(d.id()).status());
    auth(reviewerActor);service.approve(UUID.randomUUID(),d.id(),0,new Reason("Legitimate review"));assertEquals("APPROVED",service.get(d.id()).status());
  }
  @Test void databaseRejectsSelfApprovalEvenWithForgedEventAndOverlappingApprovedRows() {
    var d=draft();
    assertThrows(RuntimeException.class,()->new TransactionTemplate(transactions).executeWithoutResult(tx->{
      jdbc.sql("update tax_policy set status='APPROVED',version=1 where tenant_id=? and id=?").params(tenant,d.id()).update();
      jdbc.sql("insert into tax_policy_event(id,tenant_id,policy_id,action,from_version,to_version,actor_id,reason,occurred_at) values (?,?,?,'APPROVED',0,1,?,'Forged self review',current_timestamp)").params(UUID.randomUUID(),tenant,d.id(),maker).update();
    }));
    assertEquals("DRAFT",service.get(d.id()).status());var other=draft();auth(reviewerActor);service.approve(UUID.randomUUID(),d.id(),0,new Reason("Reviewed"));
    assertThrows(DataAccessException.class,()->jdbc.sql("update tax_policy set status='APPROVED',version=1 where tenant_id=? and id=?").params(tenant,other.id()).update());
  }
  @Test void rawSourcesCannotEvadeNormalizedScopeExclusionWithCaseOrInvalidLabels() {
    var d=draft();
    for(var label:List.of("xx-region","XX%REGION"))new TransactionTemplate(transactions).executeWithoutResult(tx->{
      assertThrows(DataAccessException.class,()->jdbc.sql("""
          insert into tax_policy(id,tenant_id,jurisdiction,scope_key,currency_code,mode,basis,currency_scale,rounding,
            cash_rate,card_rate,online_rate,valid_from,valid_until,evidence_ref,reason,created_by,created_at,status,version)
          select ?,tenant_id,?,scope_key,currency_code,mode,basis,currency_scale,rounding,
            cash_rate,card_rate,online_rate,valid_from,valid_until,evidence_ref,reason,created_by,created_at,'DRAFT',0
          from tax_policy where tenant_id=? and id=?
          """).params(UUID.randomUUID(),label,tenant,d.id()).update());
      tx.setRollbackOnly();
    });
    assertEquals(1,count("tax_policy"));
  }
  @Test void populatedV34UpgradePreservesDraftRatesEvidenceAndOriginalReceiptWithoutApprovingAnything() throws Exception {
    var key=UUID.randomUUID();var d=service.create(key,input());var db="tax_upgrade_"+UUID.randomUUID().toString().replace("-","");
    jdbc.sql("create database "+db).update();
    var ds=new DriverManagerDataSource(POSTGRES.getJdbcUrl().replace("/"+POSTGRES.getDatabaseName(),"/"+db),POSTGRES.getUsername(),POSTGRES.getPassword());
    var legacy=Flyway.configure().dataSource(ds).locations("classpath:db/migration","classpath:db/vendor/postgresql").target("34").load();legacy.migrate();
    var target=JdbcClient.create(ds);
    for(var table:List.of("business","app_user","app_user_business","tax_policy","tax_policy_event","audit_stream","audit_event","outbox_event","command_receipt")) {
      String where=table.equals("business")?"id='"+tenant+"'":table.equals("app_user")?"id in ('"+maker+"','"+reviewer+"')":table.equals("app_user_business")?"business_id='"+tenant+"'":"tenant_id='"+tenant+"'";
      jdbc.sql("select * from "+table+" where "+where).query((rs,n)->{
        var columns=new ArrayList<String>();var values=new ArrayList<Object>();
        for(int c=1;c<=rs.getMetaData().getColumnCount();c++){columns.add(rs.getMetaData().getColumnName(c));values.add(rs.getObject(c));}
        target.sql("insert into "+table+"("+String.join(",",columns)+") values ("+String.join(",",Collections.nCopies(columns.size(),"?"))+")").params(values).update();return 1;
      }).list();
    }
    var latest=Flyway.configure().dataSource(ds).locations("classpath:db/migration","classpath:db/vendor/postgresql").load();
    assertEquals(19,latest.migrate().migrationsExecuted);assertEquals("53",latest.info().current().getVersion().toString());latest.validate();
    assertEquals("DRAFT",target.sql("select status from tax_policy where id=?").param(d.id()).query(String.class).single());
    assertEquals(0,target.sql("select count(*) from tax_policy where status<>'DRAFT'").query(Integer.class).single());
    assertEquals("5.000000",target.sql("select card_rate from tax_policy where id=?").param(d.id()).query(java.math.BigDecimal.class).single().toPlainString());
    assertEquals(key,target.sql("select command_key from command_receipt where result_id=?").param(d.id()).query(UUID.class).single());
    assertEquals(1,target.sql("select count(*) from tax_policy_event").query(Integer.class).single());
    assertEquals(0,target.sql("select count(*) from user_role_grant").query(Integer.class).single());assertEquals(0,latest.migrate().migrationsExecuted);
  }
  private String attempt(UUID id,long version){try{return service.approve(UUID.randomUUID(),id,version,new Reason("Concurrent independent review")).status();}catch(SetupException e){return e.code();}}
  private <T> List<T> race(Supplier<T> a,Supplier<T> b) throws Exception {
    try(var pool=Executors.newFixedThreadPool(2)) {
      var gate=new CountDownLatch(1);var tasks=new ArrayList<Future<T>>();
      for(var work:List.of(a,b))tasks.add(pool.submit(()->{auth(reviewerActor);try{gate.await();return work.get();}finally{clear();}}));
      gate.countDown();return List.of(tasks.getFirst().get(30,TimeUnit.SECONDS),tasks.getLast().get(30,TimeUnit.SECONDS));
    }
  }
}
