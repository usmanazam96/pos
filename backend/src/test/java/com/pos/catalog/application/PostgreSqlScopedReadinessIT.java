package com.pos.catalog.application;

import static org.junit.jupiter.api.Assertions.*;
import com.pos.PosApplication;
import com.pos.catalog.application.CatalogReadinessModels.*;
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
class PostgreSqlScopedReadinessIT extends ScopedReadinessWorkflowContract {
  @Container static final PostgreSQLContainer POSTGRES=new PostgreSQLContainer("postgres:17.6");
  @DynamicPropertySource static void properties(DynamicPropertyRegistry r){r.add("spring.datasource.url",POSTGRES::getJdbcUrl);r.add("spring.datasource.username",POSTGRES::getUsername);r.add("spring.datasource.password",POSTGRES::getPassword);}
  @Test void sameKeyConcurrentIssueRecoversOneAtomicPairedDecision()throws Exception{
    approveCoverage();var key=UUID.randomUUID();var v=version();var input=new IssueInput(coverage,1L,Intent.ACTIVATE);var results=race(()->issuer.issue(key,product,v,input),()->issuer.issue(key,product,v,input));
    assertEquals(results.getFirst(),results.getLast());assertEquals(1,count("catalog_readiness_bundle"));assertEquals(2,count("catalog_readiness_decision"));assertEquals(4,count("catalog_readiness_pin"));transition("ACTIVATE");assertEquals(product,barcode().productId());
  }
  @Test void differentKeysRecordSeparateImmutableBundlesWithNoMixedPair()throws Exception{
    approveCoverage();var v=version();var input=new IssueInput(coverage,1L,Intent.ACTIVATE);var results=race(()->issuer.issue(UUID.randomUUID(),product,v,input),()->issuer.issue(UUID.randomUUID(),product,v,input));assertNotEquals(results.getFirst().id(),results.getLast().id());assertEquals(2,count("catalog_readiness_bundle"));assertEquals(4,count("catalog_readiness_decision"));transition("ACTIVATE");assertEquals(product,barcode().productId());
  }
  @Test void overlappingCoverageReviewRaceHasOneWinner()throws Exception{
    var a=draftCoverage();var b=draftCoverage();var rows=raceAs(reviewer,()->attempt(a),()->attempt(b));assertEquals(1,rows.stream().filter("APPROVED"::equals).count());assertTrue(rows.contains("READINESS_COVERAGE_OVERLAP"));
  }
  private String attempt(UUID id){try{return scopes.transition(UUID.randomUUID(),id,0,new Reason("Independent parallel review"),true).status();}catch(CatalogException e){return e.code();}}
  @Test void databaseGuardsPreserveCoveragePinsDecisionsAndAtomicPairs(){
    approveCoverage();var b=issuer.get(issue(Intent.ACTIVATE).id());
    for(var table:List.of("catalog_readiness_coverage_branch","catalog_readiness_coverage_event","catalog_readiness_decision","catalog_readiness_pin","catalog_readiness_bundle")){
      assertThrows(DataAccessException.class,()->jdbc.sql("delete from "+table+" where tenant_id=?").param(tenant).update());
    }
    assertThrows(DataAccessException.class,()->jdbc.sql("update catalog_readiness_coverage set authority_ref='changed' where tenant_id=?").param(tenant).update());
    assertThrows(DataAccessException.class,()->jdbc.sql("update catalog_readiness_decision set configuration_digest=? where tenant_id=?").params("0".repeat(64),tenant).update());
    assertThrows(RuntimeException.class,()->new TransactionTemplate(transactions).executeWithoutResult(tx->jdbc.sql("""
      insert into catalog_readiness_decision(id,tenant_id,kind,bundle_id,coverage_id,coverage_version,product_id,target_version,configuration_digest,issued_by,issued_at,valid_from,valid_until,version)
      select ?,tenant_id,kind,?,coverage_id,coverage_version,product_id,target_version,configuration_digest,issued_by,issued_at,valid_from,valid_until,version from catalog_readiness_decision where tenant_id=? and id=?
      """).params(UUID.randomUUID(),UUID.randomUUID(),tenant,b.taxDecisionId()).update()));
    assertEquals(2,count("catalog_readiness_decision"));assertEquals(1,count("catalog_readiness_bundle"));
  }
  @Test void databaseRejectsMissingBranchesAndSelfReview(){
    var id=draftCoverage();assertThrows(RuntimeException.class,()->new TransactionTemplate(transactions).executeWithoutResult(tx->{
      jdbc.sql("update catalog_readiness_coverage set status='APPROVED',version=1 where tenant_id=? and id=?").params(tenant,id).update();
      jdbc.sql("insert into catalog_readiness_coverage_event(id,tenant_id,coverage_id,action,from_version,to_version,actor_id,reason,occurred_at) values(?,?,?,'APPROVED',0,1,?,'Self review',current_timestamp)").params(UUID.randomUUID(),tenant,id,user).update();
    }));
    assertThrows(RuntimeException.class,()->new TransactionTemplate(transactions).executeWithoutResult(tx->jdbc.sql("""
      insert into catalog_readiness_coverage(id,tenant_id,product_id,product_version,branch_count,valid_from,valid_until,next_review_at,authority_ref,evidence_ref,reason,created_by,created_at,status,version)
      select ?,tenant_id,product_id,product_version,branch_count,valid_from,valid_until,next_review_at,authority_ref,evidence_ref,reason,created_by,current_timestamp,'DRAFT',0 from catalog_readiness_coverage where tenant_id=? and id=?
      """).params(UUID.randomUUID(),tenant,id).update()));assertEquals("DRAFT",scopes.get(id).status());
  }
  @Test void populatedV42UpgradePreservesUnapprovedCoverageAndDoesNotIssueDecisions(){
    var id=draftCoverage();var db="readiness_upgrade_"+UUID.randomUUID().toString().replace("-","");jdbc.sql("create database "+db).update();var ds=new DriverManagerDataSource("jdbc:postgresql://"+POSTGRES.getHost()+":"+POSTGRES.getMappedPort(5432)+"/"+db,POSTGRES.getUsername(),POSTGRES.getPassword());
    Flyway.configure().dataSource(ds).locations("classpath:db/migration","classpath:db/vendor/postgresql").target("42").load().migrate();var target=JdbcClient.create(ds);
    copy(target,"business","id='"+tenant+"'");copy(target,"app_user","id in ('"+user+"','"+reviewer+"')");copy(target,"app_user_business","business_id='"+tenant+"'");copy(target,"branch","business_id='"+tenant+"'");copy(target,"app_user_branch","user_id in ('"+user+"','"+reviewer+"')");
    // Only the minimal catalog/coverage declaration is copied. No source approval is synthesized.
    copy(target,"catalog_category","tenant_id='"+tenant+"'");copy(target,"catalog_product","tenant_id='"+tenant+"'");
    for(var table:List.of("catalog_readiness_coverage","catalog_readiness_coverage_branch","catalog_readiness_coverage_event"))copy(target,table,"tenant_id='"+tenant+"'");
    var latest=Flyway.configure().dataSource(ds).locations("classpath:db/migration","classpath:db/vendor/postgresql").load();assertEquals(11,latest.migrate().migrationsExecuted);latest.validate();assertEquals("53",latest.info().current().getVersion().toString());assertEquals("DRAFT",target.sql("select status from catalog_readiness_coverage where id=?").param(id).query(String.class).single());assertEquals(2,target.sql("select count(*) from catalog_readiness_coverage_branch").query(Integer.class).single());assertEquals(0,target.sql("select count(*) from catalog_readiness_decision").query(Integer.class).single());assertEquals(0,target.sql("select count(*) from user_role_grant").query(Integer.class).single());assertEquals(0,latest.migrate().migrationsExecuted);
  }

  @Test void rawCompliancePinCannotBypassApplicableProfileControls(){
    activate();var b=jdbc.sql("select compliance_decision_id from catalog_readiness_bundle where tenant_id=?").param(tenant).query(UUID.class).single();as(reviewer,otherBranch);classifications.withdraw(UUID.randomUUID(),classificationIds.get(otherBranch),1,new com.pos.compliance.application.ComplianceClassificationModels.Reason("Reclassify"));var applicable=classification(otherBranch,com.pos.compliance.application.ComplianceClassificationModels.Applicability.APPLICABLE);
    new TransactionTemplate(transactions).executeWithoutResult(tx->{
      var id=UUID.randomUUID();jdbc.sql("""
        insert into catalog_readiness_decision(id,tenant_id,kind,bundle_id,coverage_id,coverage_version,product_id,target_version,configuration_digest,issued_by,issued_at,valid_from,valid_until,version)
        select ?,tenant_id,kind,?,coverage_id,coverage_version,product_id,target_version,configuration_digest,issued_by,issued_at,valid_from,valid_until,version from catalog_readiness_decision where tenant_id=? and id=?
        """).params(id,UUID.randomUUID(),tenant,b).update();
      assertThrows(DataAccessException.class,()->jdbc.sql("""
        insert into catalog_readiness_pin(tenant_id,decision_id,kind,coverage_id,branch_id,context_id,context_version,tax_assignment_id,tax_policy_id,tax_policy_version,classification_id,source_version,source_digest,jurisdiction,currency_code,currency_scale,valid_from,valid_until)
        select tenant_id,?,kind,coverage_id,branch_id,context_id,context_version,tax_assignment_id,tax_policy_id,tax_policy_version,?,source_version,source_digest,jurisdiction,currency_code,currency_scale,valid_from,valid_until from catalog_readiness_pin where tenant_id=? and decision_id=? and branch_id=?
        """).params(id,applicable,tenant,b,otherBranch).update());tx.setRollbackOnly();
    });assertEquals(2,count("catalog_readiness_decision"));
  }

  @Test void sourceWithdrawalWaitsForIssuanceTransactionAndThenBlocksFreshUse()throws Exception{
    approveCoverage();var issued=new CountDownLatch(1);var finish=new CountDownLatch(1);var withdrawing=new CountDownLatch(1);var v=version();
    try(var pool=Executors.newFixedThreadPool(2)){
      var issueTask=pool.submit(()->{as(user,null);try{return new TransactionTemplate(transactions).execute(tx->{var result=issuer.issue(UUID.randomUUID(),product,v,new IssueInput(coverage,1L,Intent.ACTIVATE));issued.countDown();try{assertTrue(finish.await(15,TimeUnit.SECONDS));}catch(InterruptedException e){throw new IllegalStateException(e);}return result;});}finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}});
      assertTrue(issued.await(15,TimeUnit.SECONDS));var withdrawTask=pool.submit(()->{as(reviewer,otherBranch);try{withdrawing.countDown();return contexts.withdraw(UUID.randomUUID(),contextIds.get(otherBranch),1,new com.pos.settings.application.BranchContextModels.Reason("Withdraw concurrently"));}finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}});
      assertTrue(withdrawing.await(5,TimeUnit.SECONDS));try{assertThrows(TimeoutException.class,()->withdrawTask.get(300,TimeUnit.MILLISECONDS));}finally{finish.countDown();}
      assertNotNull(issueTask.get(15,TimeUnit.SECONDS));assertEquals("WITHDRAWN",withdrawTask.get(15,TimeUnit.SECONDS).status());
    }finally{finish.countDown();}as(user,null);denied("BRANCH_CONTEXT_REQUIRED",()->transition("ACTIVATE"));assertEquals("DRAFT",lifecycle.state(product).status());
  }
  private void copy(JdbcClient target,String table,String where){jdbc.sql("select * from "+table+" where "+where).query((r,n)->{var columns=new ArrayList<String>();var values=new ArrayList<Object>();for(int c=1;c<=r.getMetaData().getColumnCount();c++){columns.add(r.getMetaData().getColumnName(c));values.add(r.getObject(c));}target.sql("insert into "+table+"("+String.join(",",columns)+") values("+String.join(",",Collections.nCopies(columns.size(),"?"))+")").params(values).update();return 1;}).list();}
  private <T> List<T> race(Supplier<T> a,Supplier<T> b)throws Exception{return raceAs(user,a,b);}
  private <T> List<T> raceAs(UUID u,Supplier<T> a,Supplier<T> b)throws Exception{
    var latch=new CountDownLatch(1);try(var pool=Executors.newFixedThreadPool(2)){
      var x=pool.submit(()->{as(u,null);try{assertTrue(latch.await(10,TimeUnit.SECONDS));return a.get();}finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}});
      var y=pool.submit(()->{as(u,null);try{assertTrue(latch.await(10,TimeUnit.SECONDS));return b.get();}finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}});latch.countDown();return List.of(x.get(45,TimeUnit.SECONDS),y.get(45,TimeUnit.SECONDS));
    }
  }
}
