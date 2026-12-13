package com.pos.settings.application;

import static org.junit.jupiter.api.Assertions.*;
import com.pos.access.application.*;
import com.pos.catalog.application.*;
import com.pos.platform.api.SetupException;
import com.pos.platform.idempotency.LocalCommandExecutor.IdempotencyConflictException;
import com.pos.settings.application.BranchContextModels.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

abstract class BranchContextWorkflowContract {
  @Autowired protected BranchContextService service;
  @Autowired protected BranchContextPolicy policy;
  @Autowired protected BranchRegionService regions;
  @Autowired protected CatalogTradingReadiness.TaxOwner tax;
  @Autowired protected CatalogTradingReadiness.ComplianceOwner compliance;
  @Autowired protected JdbcClient jdbc;
  @Autowired protected PlatformTransactionManager transactions;
  protected UUID tenant,maker,reviewer,role,branch,otherBranch;
  protected BrowserActor makerActor,reviewerActor;
  protected static final Instant FROM=Instant.parse("2020-01-01T00:00:00Z"),UNTIL=Instant.parse("2100-01-01T00:00:00Z"),REVIEW=Instant.parse("2090-01-01T00:00:00Z");
  @BeforeEach void fixture(){
    tenant=UUID.randomUUID();maker=UUID.randomUUID();reviewer=UUID.randomUUID();role=UUID.randomUUID();branch=UUID.randomUUID();otherBranch=UUID.randomUUID();
    jdbc.sql("insert into business(id,name) values (?,'Context merchant')").param(tenant).update();for(var b:List.of(branch,otherBranch))jdbc.sql("insert into branch(id,business_id,name) values (?,?,'Branch')").params(b,tenant).update();
    jdbc.sql("insert into access_role(id,business_id,name,active,version) values (?,?,'Context administrators',true,0)").params(role,tenant).update();
    var permissions=new ArrayList<>(List.of("catalog.readiness.use","settings.read","settings.regional.manage"));for(var verb:List.of("read","manage","approve","withdraw"))permissions.add("settings.context."+verb);
    for(var permission:permissions)jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(role,permission).update();
    for(var user:List.of(maker,reviewer)){
      jdbc.sql("insert into app_user(id,username,display_name,password_hash,enabled) values (?,?,'Context operator','unused',true)").params(user,user.toString()).update();jdbc.sql("insert into app_user_business(user_id,business_id,authorization_epoch) values (?,?,1)").params(user,tenant).update();
      for(var b:List.of(branch,otherBranch))jdbc.sql("insert into app_user_branch(user_id,branch_id) values (?,?)").params(user,b).update();
      jdbc.sql("insert into user_role_grant(id,user_id,role_id,scope_kind,branch_id,effective_from,reason,version) values (?,?,?,'ORGANIZATION',null,?,'Context fixture',0)").params(UUID.randomUUID(),user,role,FROM.atOffset(ZoneOffset.UTC)).update();
    }
    makerActor=actor(maker,branch);reviewerActor=actor(reviewer,branch);auth(makerActor);regions.configure(UUID.randomUUID(),new BranchRegionModels.Input("Asia/Karachi","Explicit existing timezone"));
    auth(actor(maker,otherBranch));regions.configure(UUID.randomUUID(),new BranchRegionModels.Input("UTC","Other branch timezone"));auth(makerActor);
  }
  protected BrowserActor actor(UUID user,UUID b){return new BrowserActor(user,tenant,b,"Context operator",1,List.of(),List.of());}
  protected static void auth(BrowserActor a){SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(a,null,List.of()));}
  @AfterEach void clear(){SecurityContextHolder.clearContext();}
  protected Input input(){return new Input("XX-REGION","PKR",2,FROM,UNTIL,REVIEW,"reviewed-authority/reference","context/evidence","Explicit branch scope");}
  protected Reason reason(){return new Reason("Independent context review");}
  protected Result draft(){return service.create(UUID.randomUUID(),input());}
  protected Result approved(){var d=draft();auth(reviewerActor);var result=service.approve(UUID.randomUUID(),d.id(),0,reason());auth(makerActor);return result;}
  protected int count(String table){return jdbc.sql("select count(*) from "+table+" where tenant_id=?").param(tenant).query(Integer.class).single();}
  @Test void capturesExistingTimezoneAndExplicitCurrencyWithoutIssuingTradingProof(){
    assertEquals("BRANCH_CONTEXT_REQUIRED",assertThrows(SetupException.class,()->service.current()).code());var d=draft();var source=service.get(d.id());assertEquals(regions.read().id(),source.regionId());assertEquals("Asia/Karachi",source.timezone());assertEquals(0,source.regionVersion());
    assertEquals("INDEPENDENT_BRANCH_CONTEXT_REVIEWER_REQUIRED",assertThrows(SetupException.class,()->service.approve(UUID.randomUUID(),d.id(),0,reason())).code());auth(reviewerActor);service.approve(UUID.randomUUID(),d.id(),0,reason());
    var current=service.current();assertEquals("PKR",current.currencyCode());assertEquals(2,current.currencyScale());assertEquals(REVIEW,current.validUntil());assertEquals("BRANCH_CONTEXT_FACTS_ONLY",current.scope());
    var subject=new CatalogTradingReadiness.Subject(tenant,UUID.randomUUID(),1,"0".repeat(64),Instant.now());
    assertEquals("READINESS_COVERAGE_REQUIRED",assertThrows(CatalogException.class,()->new TransactionTemplate(transactions).execute(tx->tax.requireReady(subject))).code());assertEquals("READINESS_COVERAGE_REQUIRED",assertThrows(CatalogException.class,()->new TransactionTemplate(transactions).execute(tx->compliance.requireReady(subject))).code());
    assertEquals(0,count("tax_policy"));assertEquals(0,count("tax_assignment"));assertEquals(0,count("compliance_classification"));assertEquals(0,count("catalog_lifecycle_event"));assertEquals(0,count("stock_movements"));
  }
  @Test void authoritativeInternalFactsRequireExactJurisdictionCurrencyAndTransaction(){
    var d=approved();var tx=new TransactionTemplate(transactions);assertEquals(d.id(),tx.execute(status->policy.requireMatch("XX-REGION","PKR",2)).contextId());
    assertEquals("BRANCH_CONTEXT_JURISDICTION_MISMATCH",assertThrows(SetupException.class,()->tx.execute(status->policy.requireMatch("OTHER","PKR",2))).code());
    assertEquals("BRANCH_CONTEXT_CURRENCY_MISMATCH",assertThrows(SetupException.class,()->tx.execute(status->policy.requireMatch("XX-REGION","USD",2))).code());
    assertEquals("BRANCH_CONTEXT_CURRENCY_MISMATCH",assertThrows(SetupException.class,()->tx.execute(status->policy.requireMatch("XX-REGION","PKR",3))).code());
    assertThrows(org.springframework.transaction.IllegalTransactionStateException.class,()->policy.capture());
    assertThrows(org.springframework.transaction.IllegalTransactionStateException.class,()->policy.requireMatch("XX-REGION","PKR",2));
  }
  @Test void rejectsImplicitCurrencyForeignLedgerCurrencyPrecisionAndOverdueReview(){
    var i=input();for(var currency:List.of("USD","EUR"))assertEquals("UNSUPPORTED_BRANCH_CURRENCY",assertThrows(SetupException.class,()->service.create(UUID.randomUUID(),new Input(i.jurisdiction(),currency,2,FROM,UNTIL,REVIEW,i.authorityRef(),i.evidenceRef(),i.reason()))).code());
    assertEquals("UNSUPPORTED_BRANCH_CURRENCY",assertThrows(SetupException.class,()->service.create(UUID.randomUUID(),new Input(i.jurisdiction(),"PKR",3,FROM,UNTIL,REVIEW,i.authorityRef(),i.evidenceRef(),i.reason()))).code());
    assertThrows(SetupException.class,()->service.create(UUID.randomUUID(),new Input(i.jurisdiction(),null,2,FROM,UNTIL,REVIEW,i.authorityRef(),i.evidenceRef(),i.reason())));
    assertEquals("BRANCH_CONTEXT_REVIEW_EXPIRED",assertThrows(SetupException.class,()->service.create(UUID.randomUUID(),new Input(i.jurisdiction(),"PKR",2,FROM,UNTIL,Instant.parse("2021-01-01T00:00:00Z"),i.authorityRef(),i.evidenceRef(),i.reason()))).code());assertEquals(0,count("branch_context"));
  }
  @Test void timezoneIsARequiredOwnedPrerequisiteNeverInferredFromJurisdiction(){
    var missing=UUID.randomUUID();jdbc.sql("insert into branch(id,business_id,name) values (?,?,'No timezone')").params(missing,tenant).update();jdbc.sql("insert into app_user_branch(user_id,branch_id) values (?,?)").params(maker,missing).update();auth(actor(maker,missing));
    assertEquals("BRANCH_REGION_REQUIRED",assertThrows(SetupException.class,()->service.create(UUID.randomUUID(),input())).code());assertEquals(0,count("branch_context"));
  }
  @Test void originalReceiptsSurviveWithdrawalAndChangedSourceCannotReuseKey(){
    var key=UUID.randomUUID();var d=service.create(key,input());auth(reviewerActor);var approvalKey=UUID.randomUUID();var approved=service.approve(approvalKey,d.id(),0,reason());
    service.withdraw(UUID.randomUUID(),d.id(),1,new Reason("Stop use"));assertEquals(approved,service.approve(approvalKey,d.id(),0,reason()));assertEquals("BRANCH_CONTEXT_REQUIRED",assertThrows(SetupException.class,()->service.current()).code());
    auth(makerActor);assertEquals(d,service.create(key,input()));assertEquals("WITHDRAWN",service.get(d.id()).status());assertEquals(List.of("DRAFTED","APPROVED","WITHDRAWN"),service.history(d.id()).stream().map(Event::action).toList());
    var i=input();assertThrows(IdempotencyConflictException.class,()->service.create(key,new Input("OTHER",i.currencyCode(),i.currencyScale(),FROM,UNTIL,REVIEW,i.authorityRef(),i.evidenceRef(),i.reason())));
  }
  @Test void contextsCannotOverlapThroughDifferentLabelsAndAdjacentFutureContextDoesNotApplyEarly(){
    var i=input();var split=Instant.parse("2050-01-01T00:00:00Z");var review=Instant.parse("2040-01-01T00:00:00Z");
    var a=service.create(UUID.randomUUID(),new Input("REGION-A","PKR",2,FROM,split,review,i.authorityRef(),i.evidenceRef(),i.reason()));
    var b=service.create(UUID.randomUUID(),new Input("REGION-B","PKR",2,split,UNTIL,REVIEW,i.authorityRef(),i.evidenceRef(),i.reason()));var overlap=draft();
    auth(reviewerActor);service.approve(UUID.randomUUID(),a.id(),0,reason());service.approve(UUID.randomUUID(),b.id(),0,reason());
    assertEquals("BRANCH_CONTEXT_PERIOD_OVERLAP",assertThrows(SetupException.class,()->service.approve(UUID.randomUUID(),overlap.id(),0,reason())).code());assertEquals(a.id(),service.current().contextId());
    service.withdraw(UUID.randomUUID(),a.id(),1,reason());assertEquals("BRANCH_CONTEXT_REQUIRED",assertThrows(SetupException.class,()->service.current()).code());
  }
  @Test void branchesAreIndependentAndBranchOnlyGrantsCannotBorrowAnotherBranchContext(){
    var a=approved();auth(actor(maker,otherBranch));assertEquals("NOT_FOUND",assertThrows(SetupException.class,()->service.get(a.id())).code());assertTrue(service.list(null).items().isEmpty());var b=approvedForOtherBranch();
    assertEquals("UTC",service.current().timezone());assertEquals(b.id(),service.current().contextId());auth(makerActor);assertEquals(a.id(),service.current().contextId());
    jdbc.sql("update user_role_grant set scope_kind='BRANCH',branch_id=? where user_id=? and role_id=?").params(branch,maker,role).update();auth(actor(maker,otherBranch));assertThrows(AccessDeniedException.class,()->service.get(b.id()));
  }
  private Result approvedForOtherBranch(){var d=draft();auth(actor(reviewer,otherBranch));var result=service.approve(UUID.randomUUID(),d.id(),0,reason());auth(actor(maker,otherBranch));return result;}
  @Test void lostGrantsMembershipEpochAndStaleRevisionsBlockFreshCommandsAndReplay(){
    var key=UUID.randomUUID();var d=service.create(key,input());auth(reviewerActor);assertEquals("VERSION_MISMATCH",assertThrows(SetupException.class,()->service.approve(UUID.randomUUID(),d.id(),1,reason())).code());
    jdbc.sql("delete from app_user_branch where user_id=? and branch_id=?").params(reviewer,branch).update();assertThrows(AccessDeniedException.class,()->service.approve(UUID.randomUUID(),d.id(),0,reason()));
    auth(makerActor);jdbc.sql("delete from access_role_permission where role_id=? and permission_code='settings.context.manage'").param(role).update();assertThrows(AccessDeniedException.class,()->service.create(key,input()));
    jdbc.sql("update app_user_business set authorization_epoch=2 where user_id=? and business_id=?").params(maker,tenant).update();assertThrows(AccessDeniedException.class,()->service.get(d.id()));
  }
  @Test void anotherTenantCannotReadOrReviewContextSources(){
    var d=draft();var business=UUID.randomUUID();var b=UUID.randomUUID();var r=UUID.randomUUID();jdbc.sql("insert into business(id,name) values (?,'Other business')").param(business).update();jdbc.sql("insert into branch(id,business_id,name) values (?,?,'Other branch')").params(b,business).update();
    jdbc.sql("insert into app_user_business(user_id,business_id,authorization_epoch) values (?,?,1)").params(maker,business).update();jdbc.sql("insert into app_user_branch(user_id,branch_id) values (?,?)").params(maker,b).update();jdbc.sql("insert into access_role(id,business_id,name,active,version) values (?,?,'Other context reader',true,0)").params(r,business).update();jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,'settings.context.read')").param(r).update();
    jdbc.sql("insert into user_role_grant(id,user_id,role_id,scope_kind,branch_id,effective_from,reason,version) values (?,?,?,'ORGANIZATION',null,?,'Other tenant',0)").params(UUID.randomUUID(),maker,r,FROM.atOffset(ZoneOffset.UTC)).update();
    auth(new BrowserActor(maker,business,b,"Other context",1,List.of(),List.of()));assertEquals("NOT_FOUND",assertThrows(SetupException.class,()->service.get(d.id())).code());assertEquals("NOT_FOUND",assertThrows(SetupException.class,()->service.history(d.id())).code());assertTrue(service.list(null).items().isEmpty());
  }
  @Test void outerAndAllStageOutboxFailuresRollbackAndRetryOriginalCommands(){
    var key=UUID.randomUUID();int receipts=count("command_receipt"),audit=count("audit_event");new TransactionTemplate(transactions).executeWithoutResult(tx->{service.create(key,input());tx.setRollbackOnly();});assertEquals(0,count("branch_context"));assertEquals(receipts,count("command_receipt"));
    final Result[] source={null};var constraint="context_fault_"+tenant.toString().replace("-","");
    for(int step=0;step<3;step++){
      var ids=jdbc.sql("select id from outbox_event where tenant_id=?").param(tenant).query(UUID.class).list();var allow=ids.stream().map(id->"'"+id+"'").collect(java.util.stream.Collectors.joining(","));jdbc.sql("alter table outbox_event add constraint "+constraint+" check (tenant_id <> '"+tenant+"' or id in ("+allow+"))").update();
      try{if(step==0)assertThrows(RuntimeException.class,()->service.create(key,input()));else if(step==1)assertThrows(RuntimeException.class,()->service.approve(key,source[0].id(),0,reason()));else assertThrows(RuntimeException.class,()->service.withdraw(key,source[0].id(),1,reason()));}finally{jdbc.sql("alter table outbox_event drop constraint "+constraint).update();}
      assertEquals(receipts+step,count("command_receipt"));assertEquals(audit+step,count("audit_event"));assertEquals(step,count("branch_context_event"));
      if(step==0){source[0]=service.create(key,input());auth(reviewerActor);}else if(step==1)service.approve(key,source[0].id(),0,reason());else service.withdraw(key,source[0].id(),1,reason());
    }assertEquals("WITHDRAWN",service.get(source[0].id()).status());
  }
  @Test void pagesAreBoundedWithExclusiveBranchQualifiedCursor(){for(int n=0;n<52;n++)draft();var page=service.list(null);assertEquals(50,page.items().size());assertNotNull(page.nextCursor());var tail=service.list(page.nextCursor());assertEquals(2,tail.items().size());assertNull(tail.nextCursor());assertEquals(52,java.util.stream.Stream.concat(page.items().stream(),tail.items().stream()).map(Context::id).distinct().count());}
}
