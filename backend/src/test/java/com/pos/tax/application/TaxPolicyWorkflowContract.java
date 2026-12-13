package com.pos.tax.application;

import static org.junit.jupiter.api.Assertions.*;
import com.pos.access.application.BrowserActor;
import com.pos.platform.api.SetupException;
import com.pos.platform.idempotency.LocalCommandExecutor.IdempotencyConflictException;
import com.pos.tax.application.TaxPolicyModels.*;
import com.pos.tax.domain.TaxPolicy.*;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

abstract class TaxPolicyWorkflowContract {
  @Autowired protected TaxPolicyService service;
  @Autowired protected JdbcClient jdbc;
  @Autowired protected PlatformTransactionManager transactions;
  protected UUID tenant,maker,reviewer,role;
  protected BrowserActor makerActor,reviewerActor;
  @BeforeEach void setup() {
    tenant=UUID.randomUUID();maker=UUID.randomUUID();reviewer=UUID.randomUUID();role=UUID.randomUUID();
    jdbc.sql("insert into business(id,name) values (?,'Tax configuration merchant')").param(tenant).update();
    jdbc.sql("insert into access_role(id,business_id,name,active,version) values (?,?,'Tax configuration',true,0)").params(role,tenant).update();
    for(var p:List.of("read","manage","approve","suspend"))jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(role,"tax.policies."+p).update();
    for(var id:List.of(maker,reviewer)) {
      jdbc.sql("insert into app_user(id,username,display_name,password_hash,enabled) values (?,?,'Tax administrator','unused',true)").params(id,id.toString()).update();
      jdbc.sql("insert into app_user_business(user_id,business_id,authorization_epoch) values (?,?,1)").params(id,tenant).update();
      jdbc.sql("insert into user_role_grant(id,user_id,role_id,scope_kind,branch_id,effective_from,reason,version) values (?,?,?,'ORGANIZATION',null,?,'Test authorization',0)")
          .params(UUID.randomUUID(),id,role,java.time.OffsetDateTime.parse("2020-01-01T00:00:00Z")).update();
    }
    makerActor=new BrowserActor(maker,tenant,null,"Maker",1,List.of(),List.of());reviewerActor=new BrowserActor(reviewer,tenant,null,"Reviewer",1,List.of(),List.of());auth(makerActor);
  }
  @AfterEach void clear(){SecurityContextHolder.clearContext();}
  protected static void auth(BrowserActor a){SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(a,null,List.of()));}
  protected Input input(Mode mode,String scope,Instant from,Instant until) {
    return new Input("XX-REGION",scope,"USD",mode,Basis.EXCLUSIVE,2,RoundingMode.HALF_UP,mode==Mode.DISABLED?null:"18.000000",
        mode==Mode.DISABLED?null:"5",mode==Mode.DISABLED?null:"0",from,until,"policy-review/reference","Configured from reviewed source");
  }
  protected Input input(){return input(Mode.CONFIGURED,"GENERAL",Instant.parse("2020-01-01T00:00:00Z"),Instant.parse("2100-01-01T00:00:00Z"));}
  protected Result draft(){return service.create(UUID.randomUUID(),input());}
  protected int count(String table){return jdbc.sql("select count(*) from "+table+" where tenant_id=?").param(tenant).query(Integer.class).single();}
  @Test void persistsExactTenderRatesAndExplicitDisabledModeWithOriginalCreateRecovery() {
    var key=UUID.randomUUID();var input=input();var result=service.create(key,input);
    assertEquals(result,service.create(key,input));assertEquals("DRAFT",result.status());
    var saved=service.get(result.id());assertEquals("18",saved.configuration().cashRate());assertEquals("5",saved.configuration().cardRate());assertEquals("0",saved.configuration().onlineRate());
    var off=service.create(UUID.randomUUID(),input(Mode.DISABLED,"OTHER",input.validFrom(),input.validUntil()));
    assertNull(service.get(off.id()).configuration().cashRate());
    auth(reviewerActor);assertEquals("APPROVED",service.approve(UUID.randomUUID(),off.id(),0,new Reason("No-tax policy independently reviewed")).status());
    assertEquals(2,count("tax_policy"));assertEquals(3,count("tax_policy_event"));assertEquals(3,count("audit_event"));assertEquals(3,count("outbox_event"));assertEquals(3,count("command_receipt"));
  }
  @Test void independentApprovalSuspensionAndOriginalReceiptReplayPreserveHistory() {
    var draft=draft();var reason=new Reason("Independent review");
    assertEquals("INDEPENDENT_TAX_REVIEWER_REQUIRED",assertThrows(SetupException.class,()->service.approve(UUID.randomUUID(),draft.id(),0,reason)).code());
    auth(reviewerActor);var key=UUID.randomUUID();var approved=service.approve(key,draft.id(),0,reason);assertEquals(1,approved.version());
    auth(makerActor);var suspended=service.suspend(UUID.randomUUID(),draft.id(),1,new Reason("Withdraw configuration"));assertEquals(2,suspended.version());
    auth(reviewerActor);assertEquals(approved,service.approve(key,draft.id(),0,reason));assertEquals("SUSPENDED",service.get(draft.id()).status());
    assertEquals(List.of("DRAFTED","APPROVED","SUSPENDED"),service.history(draft.id()).stream().map(Event::action).toList());
    assertThrows(IdempotencyConflictException.class,()->service.approve(key,draft.id(),0,new Reason("Changed reason")));
    assertEquals("INVALID_TAX_POLICY_STATE",assertThrows(SetupException.class,()->service.approve(UUID.randomUUID(),draft.id(),2,reason)).code());
  }
  @Test void overlappingApprovalsAreBlockedButAdjacentPeriodsAndDistinctScopesAreAllowed() {
    var first=draft();var second=draft();var other=service.create(UUID.randomUUID(),input(Mode.DISABLED,"OTHER",input().validFrom(),input().validUntil()));
    var adjacent=service.create(UUID.randomUUID(),input(Mode.CONFIGURED,"GENERAL",Instant.parse("2100-01-01T00:00:00Z"),Instant.parse("2101-01-01T00:00:00Z")));
    auth(reviewerActor);service.approve(UUID.randomUUID(),first.id(),0,new Reason("Reviewed"));
    assertEquals("TAX_POLICY_PERIOD_OVERLAP",assertThrows(SetupException.class,()->service.approve(UUID.randomUUID(),second.id(),0,new Reason("Reviewed"))).code());
    service.approve(UUID.randomUUID(),other.id(),0,new Reason("Reviewed"));service.approve(UUID.randomUUID(),adjacent.id(),0,new Reason("Reviewed"));
    service.suspend(UUID.randomUUID(),first.id(),1,new Reason("Superseded by separately reviewed replacement"));
    assertEquals("APPROVED",service.approve(UUID.randomUUID(),second.id(),0,new Reason("Replacement independently reviewed")).status());
  }
  @Test void staleVersionsMissingGrantsEpochChangesAndTenantHidingRemainEnforcedOnReplay() {
    var key=UUID.randomUUID();var d=service.create(key,input());auth(reviewerActor);
    assertEquals("VERSION_MISMATCH",assertThrows(SetupException.class,()->service.approve(UUID.randomUUID(),d.id(),1,new Reason("Reviewed"))).code());
    jdbc.sql("delete from access_role_permission where role_id=? and permission_code='tax.policies.approve'").param(role).update();
    assertThrows(AccessDeniedException.class,()->service.approve(UUID.randomUUID(),d.id(),0,new Reason("Reviewed")));
    auth(makerActor);jdbc.sql("delete from access_role_permission where role_id=? and permission_code='tax.policies.manage'").param(role).update();
    assertThrows(AccessDeniedException.class,()->service.create(key,input()));
    assertEquals("NOT_FOUND",assertThrows(SetupException.class,()->service.get(UUID.randomUUID())).code());
    var foreign=UUID.randomUUID();jdbc.sql("insert into business(id,name) values (?,'Another tenant')").param(foreign).update();
    jdbc.sql("insert into app_user_business(user_id,business_id,authorization_epoch) values (?,?,1)").params(maker,foreign).update();
    var foreignRole=UUID.randomUUID();
    jdbc.sql("insert into access_role(id,business_id,name,active,version) values (?,?,'Foreign reader',true,0)").params(foreignRole,foreign).update();
    jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,'tax.policies.read')").param(foreignRole).update();
    jdbc.sql("insert into user_role_grant(id,user_id,role_id,scope_kind,branch_id,effective_from,reason,version) values (?,?,?,'ORGANIZATION',null,?,'Foreign reader',0)")
        .params(UUID.randomUUID(),maker,foreignRole,java.time.OffsetDateTime.parse("2020-01-01T00:00:00Z")).update();
    auth(new BrowserActor(maker,foreign,null,"Other business",1,List.of(),List.of()));
    assertEquals("NOT_FOUND",assertThrows(SetupException.class,()->service.get(d.id())).code());
    assertEquals("NOT_FOUND",assertThrows(SetupException.class,()->service.history(d.id())).code());assertTrue(service.list(null).items().isEmpty());
    auth(makerActor);
    jdbc.sql("update app_user_business set authorization_epoch=2 where user_id=? and business_id=?").params(maker,tenant).update();
    assertThrows(AccessDeniedException.class,()->service.get(d.id()));
  }
  @Test void invalidPoliciesNeverCreatePartialConfigurationOrInventTenderRates() {
    var i=input();
    var partial=new Input(i.jurisdiction(),i.scopeKey(),i.currencyCode(),i.mode(),i.basis(),i.currencyScale(),i.rounding(),"18",null,"0",i.validFrom(),i.validUntil(),i.evidenceRef(),i.reason());
    assertEquals("ALL_TENDER_TAX_RATES_REQUIRED",assertThrows(SetupException.class,()->service.create(UUID.randomUUID(),partial)).code());
    var disabled=new Input(i.jurisdiction(),i.scopeKey(),i.currencyCode(),Mode.DISABLED,i.basis(),i.currencyScale(),i.rounding(),"0",null,null,i.validFrom(),i.validUntil(),i.evidenceRef(),i.reason());
    assertEquals("DISABLED_TAX_HAS_RATES",assertThrows(SetupException.class,()->service.create(UUID.randomUUID(),disabled)).code());
    assertEquals("TAX_POLICY_EXPIRED",assertThrows(SetupException.class,()->service.create(UUID.randomUUID(),input(Mode.DISABLED,"OLD",Instant.parse("2000-01-01T00:00:00Z"),Instant.parse("2001-01-01T00:00:00Z")))).code());
    assertEquals(0,count("tax_policy"));assertEquals(0,count("command_receipt"));
  }
  @Test void outerRollbackAndOutboxFailureUndoPolicyDecisionAndOriginalKeyCanRecover() {
    var key=UUID.randomUUID();new TransactionTemplate(transactions).executeWithoutResult(tx->{service.create(key,input());tx.setRollbackOnly();});
    assertEquals(0,count("tax_policy"));assertEquals(0,count("audit_event"));assertEquals(0,count("command_receipt"));
    var constraint="fail_tax_"+tenant.toString().replace("-","");
    jdbc.sql("alter table outbox_event add constraint "+constraint+" check (event_type <> 'TAX_POLICY_CHANGED' or tenant_id <> '"+tenant+"')").update();
    try {assertThrows(RuntimeException.class,()->service.create(key,input()));} finally {jdbc.sql("alter table outbox_event drop constraint "+constraint).update();}
    assertEquals(0,count("tax_policy"));assertEquals(0,count("tax_policy_event"));assertEquals(0,count("audit_event"));assertEquals(0,count("command_receipt"));
    assertEquals("DRAFT",service.create(key,input()).status());
  }
  @Test void branchOnlyGrantsCannotConfigureOrganizationTaxPolicies() {
    var d=draft();var branch=UUID.randomUUID();
    jdbc.sql("insert into branch(id,business_id,name) values (?,?,'Branch')").params(branch,tenant).update();
    jdbc.sql("insert into app_user_branch(user_id,branch_id) values (?,?)").params(maker,branch).update();
    jdbc.sql("update user_role_grant set scope_kind='BRANCH',branch_id=? where user_id=? and role_id=?").params(branch,maker,role).update();
    auth(new BrowserActor(maker,tenant,branch,"Branch administrator",1,List.of(new com.pos.access.application.BrowserSessionService.BranchOption(branch,"Branch")),List.of()));
    assertThrows(AccessDeniedException.class,()->service.create(UUID.randomUUID(),input()));
    assertThrows(AccessDeniedException.class,()->service.get(d.id()));
    assertEquals(1,count("tax_policy"));
  }
  @Test void approvalAndSuspensionOutboxFailuresRollbackTheirOriginalDecisionAndRetryWithSameKey() {
    var d=draft();auth(reviewerActor);var approveKey=UUID.randomUUID();var suspendKey=UUID.randomUUID();
    String constraint="fail_decision_"+tenant.toString().replace("-","");
    for(boolean approving:List.of(true,false)) {
      var ids=jdbc.sql("select id from outbox_event where tenant_id=?").param(tenant).query(UUID.class).list();
      var allow=ids.stream().map(id->"'"+id+"'").collect(java.util.stream.Collectors.joining(","));
      jdbc.sql("alter table outbox_event add constraint "+constraint+" check (event_type <> 'TAX_POLICY_CHANGED' or tenant_id <> '"+tenant+"' or id in ("+allow+"))").update();
      try {
        if(approving)assertThrows(RuntimeException.class,()->service.approve(approveKey,d.id(),0,new Reason("Independent review")));
        else assertThrows(RuntimeException.class,()->service.suspend(suspendKey,d.id(),1,new Reason("Emergency withdrawal")));
      }finally{jdbc.sql("alter table outbox_event drop constraint "+constraint).update();}
      assertEquals(approving?"DRAFT":"APPROVED",service.get(d.id()).status());
      assertEquals(approving?1:2,count("command_receipt"));assertEquals(approving?1:2,count("tax_policy_event"));
      if(approving)service.approve(approveKey,d.id(),0,new Reason("Independent review"));
      else service.suspend(suspendKey,d.id(),1,new Reason("Emergency withdrawal"));
    }
    assertEquals("SUSPENDED",service.get(d.id()).status());assertEquals(3,count("tax_policy_event"));
  }
  @Test void listIsBoundedAndUsesTenantQualifiedUuidCursor() {
    for(int n=0;n<52;n++)service.create(UUID.randomUUID(),input());
    var first=service.list(null);assertEquals(50,first.items().size());assertNotNull(first.nextCursor());
    var second=service.list(first.nextCursor());assertEquals(2,second.items().size());assertNull(second.nextCursor());
    assertEquals(52,java.util.stream.Stream.concat(first.items().stream(),second.items().stream()).map(Policy::id).distinct().count());
  }
}
