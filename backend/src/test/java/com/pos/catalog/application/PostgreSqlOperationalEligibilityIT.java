package com.pos.catalog.application;
import static org.junit.jupiter.api.Assertions.*;
import com.pos.PosApplication;
import com.pos.inventory.application.OperationalEligibilityModels.*;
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
@SpringBootTest(classes=PosApplication.class) @Testcontainers
class PostgreSqlOperationalEligibilityIT extends OperationalEligibilityWorkflowContract {
  @Container static final PostgreSQLContainer POSTGRES=new PostgreSQLContainer("postgres:17.6");
  @DynamicPropertySource static void properties(DynamicPropertyRegistry r){r.add("spring.datasource.url",POSTGRES::getJdbcUrl);r.add("spring.datasource.username",POSTGRES::getUsername);r.add("spring.datasource.password",POSTGRES::getPassword);}
  @Test void sameKeyParallelReviewRecoversOneOriginalDecision()throws Exception{
    prepare();var d=draftEligibility();var key=UUID.randomUUID();var reason=new Reason("Independent parallel review");var rows=race(reviewer,()->eligibility.transition(key,d.id(),0,reason,true),()->eligibility.transition(key,d.id(),0,reason,true));assertEquals(rows.getFirst(),rows.getLast());assertEquals(2,count("inventory_eligibility_event"));as(user,branch);assertEquals("10",eligibility.read(location,variant).availableToSell());
  }
  @Test void competingReviewsCannotApproveTwiceForTheSamePool()throws Exception{
    prepare();var a=draftEligibility();var b=draftEligibility();var rows=race(reviewer,()->attempt(a.id()),()->attempt(b.id()));assertEquals(1,rows.stream().filter("APPROVED"::equals).count());assertTrue(rows.contains("ELIGIBILITY_REVIEW_EXISTS"));
  }
  private String attempt(UUID id){try{return eligibility.transition(UUID.randomUUID(),id,0,new Reason("Independent parallel review"),true).status();}catch(com.pos.platform.api.SetupException e){return e.code();}}
  @Test void immutableSourcesAndDeferredEvidenceRejectRawPartialApproval(){
    prepare();var d=draftEligibility();assertThrows(DataAccessException.class,()->jdbc.sql("update inventory_eligibility_review set physical_quantity=99 where tenant_id=? and id=?").params(tenant,d.id()).update());assertThrows(DataAccessException.class,()->jdbc.sql("delete from inventory_eligibility_event where tenant_id=?").param(tenant).update());assertThrows(DataAccessException.class,()->jdbc.sql("delete from inventory_eligibility_review where tenant_id=?").param(tenant).update());
    assertThrows(RuntimeException.class,()->new TransactionTemplate(transactions).executeWithoutResult(tx->jdbc.sql("update inventory_eligibility_review set status='APPROVED',version=1 where tenant_id=? and id=?").params(tenant,d.id()).update()));assertEquals("DRAFT",eligibility.get(d.id()).status());
    assertThrows(RuntimeException.class,()->new TransactionTemplate(transactions).executeWithoutResult(tx->{jdbc.sql("update inventory_eligibility_review set status='APPROVED',version=1 where tenant_id=? and id=?").params(tenant,d.id()).update();jdbc.sql("insert into inventory_eligibility_event(id,tenant_id,branch_id,review_id,action,from_version,to_version,actor_id,reason,occurred_at) values(?,?,?,?,'APPROVED',0,1,?,'Self review',current_timestamp)").params(UUID.randomUUID(),tenant,branch,d.id(),user).update();}));
  }
  @Test void failedOutboxRollsBackSourceEventAuditAndOriginalReceipt(){
    prepare();int before=count("audit_event"),receipts=count("command_receipt");new TransactionTemplate(transactions).executeWithoutResult(tx->{
      jdbc.sql("create function test_eligibility_outbox_failure() returns trigger language plpgsql as $$ begin if new.event_type='ELIGIBILITY_DRAFTED' then raise exception 'Injected outbox failure';end if;return new;end;$$").update();jdbc.sql("create trigger test_eligibility_outbox_failure before insert on outbox_event for each row execute function test_eligibility_outbox_failure()").update();assertThrows(RuntimeException.class,()->draftEligibility());tx.setRollbackOnly();
    });assertEquals(0,count("inventory_eligibility_review"));assertEquals(0,count("inventory_eligibility_event"));assertEquals(before,count("audit_event"));assertEquals(receipts,count("command_receipt"));
  }
  @Test void lockedWriteGuardSerializesWithSafetyWithdrawal()throws Exception{
    prepare();var review=approveEligibility();var checked=new CountDownLatch(1);var release=new CountDownLatch(1);var withdrawing=new CountDownLatch(1);
    try(var pool=Executors.newFixedThreadPool(2)){
      var guard=pool.submit(()->{as(user,branch);try{return new TransactionTemplate(transactions).execute(tx->{var result=eligibility.requireAvailable(location,variant,"1");checked.countDown();try{assertTrue(release.await(15,TimeUnit.SECONDS));}catch(InterruptedException e){throw new IllegalStateException(e);}return result;});}finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}});
      assertTrue(checked.await(15,TimeUnit.SECONDS));var withdraw=pool.submit(()->{as(reviewer,branch);try{withdrawing.countDown();return eligibility.transition(UUID.randomUUID(),review.id(),1,new Reason("Safety withdrawal"),false);}finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}});assertTrue(withdrawing.await(5,TimeUnit.SECONDS));try{assertThrows(TimeoutException.class,()->withdraw.get(300,TimeUnit.MILLISECONDS));}finally{release.countDown();}assertNotNull(guard.get(15,TimeUnit.SECONDS));assertEquals("WITHDRAWN",withdraw.get(15,TimeUnit.SECONDS).status());
    }finally{release.countDown();}as(user,branch);assertNull(eligibility.read(location,variant).availableToSell());assertEquals("10",stock.balance(location,variant).onHand());
  }
  @Test void populatedV44UpgradePreservesStockReviewWithoutEnablingTrading(){
    prepare();var review=draftEligibility();var db="eligibility_upgrade_"+UUID.randomUUID().toString().replace("-","");jdbc.sql("create database "+db).update();var ds=new DriverManagerDataSource("jdbc:postgresql://"+POSTGRES.getHost()+":"+POSTGRES.getMappedPort(5432)+"/"+db,POSTGRES.getUsername(),POSTGRES.getPassword());
    Flyway.configure().dataSource(ds).locations("classpath:db/migration","classpath:db/vendor/postgresql").target("44").load().migrate();var target=JdbcClient.create(ds);
    copy(target,"business","id='"+tenant+"'");copy(target,"app_user","id in ('"+user+"','"+reviewer+"')");copy(target,"app_user_business","business_id='"+tenant+"'");copy(target,"branch","business_id='"+tenant+"'");copy(target,"app_user_branch","user_id in ('"+user+"','"+reviewer+"')");
    for(var table:List.of("catalog_category","catalog_unit","catalog_product","catalog_variant","branch_region","inventory_location","stock_pools","inventory_eligibility_review","inventory_eligibility_event"))copy(target,table,"tenant_id='"+tenant+"'");
    var latest=Flyway.configure().dataSource(ds).locations("classpath:db/migration","classpath:db/vendor/postgresql").load();assertEquals(9,latest.migrate().migrationsExecuted);latest.validate();assertEquals("53",latest.info().current().getVersion().toString());assertEquals("DRAFT",target.sql("select status from inventory_eligibility_review where id=?").param(review.id()).query(String.class).single());assertEquals(0,target.sql("select count(*) from user_role_grant").query(Integer.class).single());assertEquals(0,target.sql("select count(*) from catalog_readiness_bundle").query(Integer.class).single());assertEquals(0,latest.migrate().migrationsExecuted);
  }
  @Test void databaseCannotApproveStockAfterTaxPolicySuspension(){
    prepare();var d=draftEligibility();as(reviewer,branch);policies.suspend(UUID.randomUUID(),policy,1,new com.pos.tax.application.TaxPolicyModels.Reason("Suspend legal source"));
    assertThrows(DataAccessException.class,()->jdbc.sql("update inventory_eligibility_review set status='APPROVED',version=1 where tenant_id=? and branch_id=? and id=?").params(tenant,branch,d.id()).update());assertEquals("DRAFT",eligibility.get(d.id()).status());assertEquals("10",stock.balance(location,variant).onHand());
  }
  private void copy(JdbcClient target,String table,String where){jdbc.sql("select * from "+table+" where "+where).query((r,n)->{var columns=new ArrayList<String>();var values=new ArrayList<Object>();for(int c=1;c<=r.getMetaData().getColumnCount();c++){var name=r.getMetaData().getColumnName(c);if(table.equals("inventory_eligibility_review")&&name.equalsIgnoreCase("coverage_count"))continue;columns.add(name);values.add(r.getObject(c));}target.sql("insert into "+table+"("+String.join(",",columns)+") values("+String.join(",",Collections.nCopies(columns.size(),"?"))+")").params(values).update();return 1;}).list();}
  private <T> List<T> race(UUID actor,Supplier<T> a,Supplier<T> b)throws Exception{var start=new CountDownLatch(1);try(var pool=Executors.newFixedThreadPool(2)){var x=pool.submit(()->run(actor,start,a));var y=pool.submit(()->run(actor,start,b));start.countDown();return List.of(x.get(45,TimeUnit.SECONDS),y.get(45,TimeUnit.SECONDS));}}
  private <T> T run(UUID actor,CountDownLatch start,Supplier<T> task)throws Exception{as(actor,branch);try{assertTrue(start.await(10,TimeUnit.SECONDS));return task.get();}finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}}
}
