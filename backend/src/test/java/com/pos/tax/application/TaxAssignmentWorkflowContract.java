package com.pos.tax.application;

import static org.junit.jupiter.api.Assertions.*;
import com.pos.access.application.*;
import com.pos.catalog.application.*;
import com.pos.catalog.application.CatalogModels.*;
import com.pos.catalog.domain.TrackingPolicy.*;
import com.pos.platform.api.SetupException;
import com.pos.platform.idempotency.LocalCommandExecutor.IdempotencyConflictException;
import com.pos.tax.application.TaxAssignmentModels.*;
import com.pos.tax.domain.TaxPolicy.*;
import java.math.RoundingMode;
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

abstract class TaxAssignmentWorkflowContract {
  @Autowired protected TaxAssignmentService assignments;
  @Autowired protected TaxPolicyService policies;
  @Autowired protected CatalogService catalog;
  @Autowired protected CatalogPriceService prices;
  @Autowired protected CatalogLifecycleService lifecycle;
  @Autowired protected JdbcClient jdbc;
  @Autowired protected PlatformTransactionManager transactions;
  protected UUID tenant,maker,reviewer,role,branch,otherBranch,product,variant,unit,policy;
  protected BrowserActor makerActor,reviewerActor;
  protected static final Instant FROM=Instant.parse("2020-01-01T00:00:00Z"),UNTIL=Instant.parse("2100-01-01T00:00:00Z");
  @BeforeEach void fixture(){
    tenant=UUID.randomUUID();maker=UUID.randomUUID();reviewer=UUID.randomUUID();role=UUID.randomUUID();branch=UUID.randomUUID();otherBranch=UUID.randomUUID();
    jdbc.sql("insert into business(id,name) values (?,'Tax assignment merchant')").param(tenant).update();
    for(var b:List.of(branch,otherBranch))jdbc.sql("insert into branch(id,business_id,name) values (?,?,'Branch')").params(b,tenant).update();
    jdbc.sql("insert into access_role(id,business_id,name,active,version) values (?,?,'Assignment test role',true,0)").params(role,tenant).update();
    var permissions=new ArrayList<>(List.of("catalog.readiness.use","catalog.read","catalog.manage","catalog.units.manage","catalog.history.read","barcode.read","barcode.manage"));
    for(var verb:List.of("read","manage","approve","suspend"))permissions.add("tax.policies."+verb);
    for(var verb:List.of("read","manage","approve","withdraw"))permissions.add("tax.assignments."+verb);
    for(var permission:permissions)jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(role,permission).update();
    for(var user:List.of(maker,reviewer)){
      jdbc.sql("insert into app_user(id,username,display_name,password_hash,enabled) values (?,?,'Tax operator','unused',true)").params(user,user.toString()).update();
      jdbc.sql("insert into app_user_business(user_id,business_id,authorization_epoch) values (?,?,1)").params(user,tenant).update();
      for(var b:List.of(branch,otherBranch))jdbc.sql("insert into app_user_branch(user_id,branch_id) values (?,?)").params(user,b).update();
      jdbc.sql("insert into user_role_grant(id,user_id,role_id,scope_kind,branch_id,effective_from,reason,version) values (?,?,?,'ORGANIZATION',null,?,'Assignment fixture',0)")
          .params(UUID.randomUUID(),user,role,FROM.atOffset(ZoneOffset.UTC)).update();
    }
    makerActor=actor(maker,branch);reviewerActor=actor(reviewer,branch);auth(makerActor);
    var category=catalog.createCategory(UUID.randomUUID(),new CategoryInput("Tax item",null,null)).id();
    unit=catalog.createUnit(UUID.randomUUID(),new UnitInput("EA",Dimension.COUNT,0,false)).id();
    product=catalog.createProduct(UUID.randomUUID(),new ProductInput("P-"+UUID.randomUUID(),Map.of("en","Tax item"),"",category,null,null,ProductType.STOCKED_GOOD)).id();
    variant=catalog.createVariant(product,0,UUID.randomUUID(),new VariantInput("V-"+UUID.randomUUID(),Map.of(),unit)).id();
    catalog.setVariantUnit(variant,unit,1,UUID.randomUUID(),new VariantUnitInput("1",true,true,false,"Base sale mapping"));
    catalog.setVariantTracking(variant,2,UUID.randomUUID(),new VariantTrackingInput(BaseKind.PIECE,TrackingMode.NONE,false,null,0,30,false,"Untracked"));
    prices.create(UUID.randomUUID(),new CatalogPriceModels.PriceScheduleInput(variant,unit,null,"100",false,FROM,null));
    policy=approvedPolicy(Mode.CONFIGURED,Basis.EXCLUSIVE,"GENERAL");auth(makerActor);
  }
  protected BrowserActor actor(UUID user,UUID b){return new BrowserActor(user,tenant,b,"Tax operator",1,List.of(),List.of());}
  protected static void auth(BrowserActor a){SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(a,null,List.of()));}
  @AfterEach void clear(){SecurityContextHolder.clearContext();}
  protected UUID approvedPolicy(Mode mode,Basis basis,String scope){
    auth(makerActor);var p=policies.create(UUID.randomUUID(),new TaxPolicyModels.Input("XX-REGION",scope,"USD",mode,basis,2,RoundingMode.HALF_UP,
        mode==Mode.DISABLED?null:"18",mode==Mode.DISABLED?null:"5",mode==Mode.DISABLED?null:"0",FROM,UNTIL,"policy/reference","Reviewed source"));
    auth(reviewerActor);policies.approve(UUID.randomUUID(),p.id(),0,new TaxPolicyModels.Reason("Independent policy review"));auth(makerActor);return p.id();
  }
  protected long productVersion(){return catalog.product(product).version();}
  protected Input input(){return new Input(product,policy,productVersion(),1L,FROM,UNTIL,"assignment/reference","Explicit branch/product applicability");}
  protected TaxPolicyModels.Reason reason(){return new TaxPolicyModels.Reason("Independent applicability review");}
  protected Result draft(){return assignments.create(UUID.randomUUID(),input());}
  protected Result approved(){var d=draft();auth(reviewerActor);var result=assignments.approve(UUID.randomUUID(),d.id(),0,reason());auth(makerActor);return result;}
  protected int count(String table){return jdbc.sql("select count(*) from "+table+" where tenant_id=?").param(tenant).query(Integer.class).single();}
  @Test void capturesExactProductBranchPolicyAndIndependentApprovalWithoutActivationAuthority(){
    var d=draft();var stored=assignments.get(d.id());assertEquals(branch,stored.branchId());assertEquals(policy,stored.source().policyId());assertEquals(productVersion(),stored.source().productVersion());
    assertTrue(stored.configurationDigest().matches("[0-9a-f]{64}"));
    assertEquals("INDEPENDENT_TAX_REVIEWER_REQUIRED",assertThrows(SetupException.class,()->assignments.approve(UUID.randomUUID(),d.id(),0,reason())).code());
    auth(reviewerActor);assignments.approve(UUID.randomUUID(),d.id(),0,reason());
    var view=assignments.inspect(product);assertEquals("TAX_APPLICABILITY_INSPECTION_ONLY",view.scope());assertEquals("CONFIGURED",view.mode());assertEquals(policy,view.policyId());
    assertEquals("READINESS_COVERAGE_REQUIRED",assertThrows(CatalogException.class,()->lifecycle.transition(UUID.randomUUID(),product,productVersion(),"ACTIVATE",new CatalogLifecycleModels.ReasonInput("No bypass"))).code());
    assertEquals("DRAFT",catalog.product(product).status());assertEquals(0,count("catalog_lifecycle_event"));assertEquals(0,count("stock_movements"));
  }
  @Test void disabledPolicyNeedsExplicitIndependentlyReviewedAssignmentAndNeverMeansMissing(){
    assertEquals("TAX_ASSIGNMENT_REQUIRED",assertThrows(SetupException.class,()->assignments.inspect(product)).code());
    policy=approvedPolicy(Mode.DISABLED,Basis.EXCLUSIVE,"NO-TAX");var a=approved();
    assertEquals("DISABLED",assignments.inspect(product).mode());assertEquals(2,assignments.history(a.id()).size());
  }
  @Test void originalReceiptsReplayAfterWithdrawalAndPolicySuspensionWithoutReapproving(){
    var createKey=UUID.randomUUID();var input=input();var d=assignments.create(createKey,input);auth(reviewerActor);var key=UUID.randomUUID();
    var result=assignments.approve(key,d.id(),0,reason());policies.suspend(UUID.randomUUID(),policy,1,new TaxPolicyModels.Reason("Policy withdrawn"));
    assertEquals("TAX_POLICY_NOT_APPROVED",assertThrows(SetupException.class,()->assignments.inspect(product)).code());
    var w=assignments.withdraw(UUID.randomUUID(),d.id(),1,new TaxPolicyModels.Reason("Withdraw applicability"));assertEquals(2,w.version());
    assertEquals(result,assignments.approve(key,d.id(),0,reason()));auth(makerActor);assertEquals(d,assignments.create(createKey,input));
    assertEquals(List.of("DRAFTED","APPROVED","WITHDRAWN"),assignments.history(d.id()).stream().map(Event::action).toList());
    assertEquals("WITHDRAWN",assignments.get(d.id()).status());
  }
  @Test void catalogChangesBlockReviewAndInspectionButNeverBlockWithdrawal(){
    var d=draft();catalog.setVariantUnit(variant,unit,productVersion(),UUID.randomUUID(),new VariantUnitInput("1",true,true,false,"Revised mapping"));
    auth(reviewerActor);assertEquals("TAX_ASSIGNMENT_CATALOG_CHANGED",assertThrows(SetupException.class,()->assignments.approve(UUID.randomUUID(),d.id(),0,reason())).code());
    auth(makerActor);var active=approved();catalog.setMasterStatus(Kind.UNIT,unit,0,UUID.randomUUID(),new MasterStatusInput(false,"Unit no longer usable"));
    assertEquals("INACTIVE_UNIT",assertThrows(SetupException.class,()->assignments.inspect(product)).code());
    assertEquals("WITHDRAWN",assignments.withdraw(UUID.randomUUID(),active.id(),1,new TaxPolicyModels.Reason("Safety withdrawal")).status());
  }
  @Test void taxonomyRevisionsInvalidateApplicabilityEvenWhenParentProductRevisionDoesNotChange(){
    var d=draft();var category=catalog.product(product).categoryId();var version=productVersion();
    catalog.updateCategory(category,0,UUID.randomUUID(),new CategoryInput("Reclassified item",null,"Reviewed category change"));assertEquals(version,productVersion());
    auth(reviewerActor);assertEquals("TAX_ASSIGNMENT_CATALOG_CHANGED",assertThrows(SetupException.class,()->assignments.approve(UUID.randomUUID(),d.id(),0,reason())).code());
    auth(makerActor);var current=approved();catalog.updateCategory(category,1,UUID.randomUUID(),new CategoryInput("New classification",null,"Another classification change"));
    assertEquals("TAX_ASSIGNMENT_CATALOG_CHANGED",assertThrows(SetupException.class,()->assignments.inspect(product)).code());
    assertEquals("WITHDRAWN",assignments.withdraw(UUID.randomUUID(),current.id(),1,reason()).status());
  }
  @Test void policyVersionBasisAndPeriodAreExplicitAndStaleProductCaptureIsRejected(){
    var i=input();var wrongVersion=new Input(product,policy,i.productVersion()+1,1L,FROM,UNTIL,i.evidenceRef(),i.reason());
    assertEquals("CATALOG_VERSION_MISMATCH",assertThrows(SetupException.class,()->assignments.create(UUID.randomUUID(),wrongVersion)).code());
    var outside=new Input(product,policy,i.productVersion(),1L,FROM.minusSeconds(1),UNTIL,i.evidenceRef(),i.reason());
    assertEquals("TAX_ASSIGNMENT_OUTSIDE_POLICY_PERIOD",assertThrows(SetupException.class,()->assignments.create(UUID.randomUUID(),outside)).code());
    var inclusive=approvedPolicy(Mode.CONFIGURED,Basis.INCLUSIVE,"INCLUSIVE");
    assertEquals("TAX_PRICE_BASIS_MISMATCH",assertThrows(SetupException.class,()->assignments.create(UUID.randomUUID(),new Input(product,inclusive,i.productVersion(),1L,FROM,UNTIL,i.evidenceRef(),i.reason()))).code());
    assertEquals(0,count("tax_assignment"));
  }
  @Test void overlapCannotHideBehindDifferentPolicyScopeAndAdjacentFuturePeriodIsAllowed(){
    var split=Instant.parse("2090-01-01T00:00:00Z");
    var first=assignments.create(UUID.randomUUID(),new Input(product,policy,productVersion(),1L,FROM,split,"source","First interval"));
    var adjacent=assignments.create(UUID.randomUUID(),new Input(product,policy,productVersion(),1L,split,UNTIL,"source","Adjacent future interval"));
    var another=approvedPolicy(Mode.DISABLED,Basis.EXCLUSIVE,"OTHER");
    var second=assignments.create(UUID.randomUUID(),new Input(product,another,productVersion(),1L,FROM,UNTIL,"source","Explicit alternative"));
    auth(reviewerActor);assignments.approve(UUID.randomUUID(),first.id(),0,reason());assignments.approve(UUID.randomUUID(),adjacent.id(),0,reason());
    assertEquals("TAX_ASSIGNMENT_PERIOD_OVERLAP",assertThrows(SetupException.class,()->assignments.approve(UUID.randomUUID(),second.id(),0,reason())).code());
    assignments.withdraw(UUID.randomUUID(),first.id(),1,new TaxPolicyModels.Reason("Replace"));assignments.withdraw(UUID.randomUUID(),adjacent.id(),1,new TaxPolicyModels.Reason("Replace future interval"));assignments.approve(UUID.randomUUID(),second.id(),0,reason());
    assertEquals("DISABLED",assignments.inspect(product).mode());
  }
  @Test void selectedBranchTenantMembershipEpochAndLiveGrantsFenceReadsCommandsAndReplay(){
    var key=UUID.randomUUID();var i=input();var d=assignments.create(key,i);
    auth(actor(maker,otherBranch));assertThrows(IdempotencyConflictException.class,()->assignments.create(key,i));assertEquals("NOT_FOUND",assertThrows(SetupException.class,()->assignments.get(d.id())).code());assertTrue(assignments.list(null).items().isEmpty());
    assertEquals("TAX_ASSIGNMENT_REQUIRED",assertThrows(SetupException.class,()->assignments.inspect(product)).code());
    auth(makerActor);jdbc.sql("delete from access_role_permission where role_id=? and permission_code='tax.assignments.manage'").param(role).update();
    assertThrows(AccessDeniedException.class,()->assignments.create(key,i));
    jdbc.sql("update app_user_business set authorization_epoch=2 where user_id=? and business_id=?").params(maker,tenant).update();assertThrows(AccessDeniedException.class,()->assignments.get(d.id()));
    auth(reviewerActor);jdbc.sql("delete from app_user_branch where user_id=? and branch_id=?").params(reviewer,branch).update();assertThrows(AccessDeniedException.class,()->assignments.approve(UUID.randomUUID(),d.id(),0,reason()));
  }
  @Test void branchSpecificGrantsAndIndependentBranchAssignmentsNeverFallBackToAnotherBranch(){
    var a=approved();auth(makerActor);var i=input();
    auth(actor(maker,otherBranch));var b=assignments.create(UUID.randomUUID(),i);auth(actor(reviewer,otherBranch));assignments.approve(UUID.randomUUID(),b.id(),0,reason());
    assertEquals(b.id(),assignments.inspect(product).assignmentId());auth(makerActor);assertEquals(a.id(),assignments.inspect(product).assignmentId());
    jdbc.sql("update user_role_grant set scope_kind='BRANCH',branch_id=? where user_id=? and role_id=?").params(branch,maker,role).update();
    assertEquals(a.id(),assignments.get(a.id()).id());auth(actor(maker,otherBranch));assertThrows(AccessDeniedException.class,()->assignments.get(b.id()));
  }
  @Test void suspendedPolicyBlocksFreshSourcesAndPendingReviewWithoutChangingExistingHistory(){
    var d=draft();auth(reviewerActor);policies.suspend(UUID.randomUUID(),policy,1,new TaxPolicyModels.Reason("Stop policy use"));
    assertEquals("TAX_POLICY_NOT_APPROVED",assertThrows(SetupException.class,()->assignments.approve(UUID.randomUUID(),d.id(),0,reason())).code());
    auth(makerActor);assertEquals("TAX_POLICY_NOT_APPROVED",assertThrows(SetupException.class,()->assignments.create(UUID.randomUUID(),input())).code());
    assertEquals("DRAFT",assignments.get(d.id()).status());assertEquals(1,assignments.history(d.id()).size());
  }
  @Test void crossTenantScopeAndForeignOwnerReferencesRemainHidden(){
    var d=draft();var foreign=UUID.randomUUID();var b=UUID.randomUUID();var r=UUID.randomUUID();
    jdbc.sql("insert into business(id,name) values (?,'Other business')").param(foreign).update();
    jdbc.sql("insert into branch(id,business_id,name) values (?,?,'Other branch')").params(b,foreign).update();
    jdbc.sql("insert into app_user_business(user_id,business_id,authorization_epoch) values (?,?,1)").params(maker,foreign).update();
    jdbc.sql("insert into app_user_branch(user_id,branch_id) values (?,?)").params(maker,b).update();
    jdbc.sql("insert into access_role(id,business_id,name,active,version) values (?,?,'Other tenant role',true,0)").params(r,foreign).update();
    for(var p:List.of("tax.assignments.read","tax.assignments.manage"))jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(r,p).update();
    jdbc.sql("insert into user_role_grant(id,user_id,role_id,scope_kind,branch_id,effective_from,reason,version) values (?,?,?,'ORGANIZATION',null,?,'Other tenant',0)")
        .params(UUID.randomUUID(),maker,r,FROM.atOffset(ZoneOffset.UTC)).update();
    var source=input();auth(new BrowserActor(maker,foreign,b,"Other tenant",1,List.of(),List.of()));
    assertEquals("NOT_FOUND",assertThrows(SetupException.class,()->assignments.get(d.id())).code());assertEquals("NOT_FOUND",assertThrows(SetupException.class,()->assignments.history(d.id())).code());
    assertTrue(assignments.list(null).items().isEmpty());assertEquals("NOT_FOUND",assertThrows(SetupException.class,()->assignments.create(UUID.randomUUID(),source)).code());
  }
  @Test void assignmentPagesAreBoundedWithExclusiveBranchQualifiedCursor(){
    for(int n=0;n<52;n++)draft();var page=assignments.list(null);assertEquals(50,page.items().size());assertNotNull(page.nextCursor());
    var tail=assignments.list(page.nextCursor());assertEquals(2,tail.items().size());assertNull(tail.nextCursor());
    assertEquals(52,java.util.stream.Stream.concat(page.items().stream(),tail.items().stream()).map(Assignment::id).distinct().count());
    auth(actor(maker,otherBranch));assertTrue(assignments.list(null).items().isEmpty());
  }
  @Test void originalKeyPayloadStaleAssignmentRevisionAndUnknownOwnerIdsFailSafely(){
    var key=UUID.randomUUID();var i=input();var d=assignments.create(key,i);
    assertThrows(IdempotencyConflictException.class,()->assignments.create(key,new Input(product,policy,productVersion(),1L,FROM,UNTIL,"different",i.reason())));
    auth(reviewerActor);assertEquals("VERSION_MISMATCH",assertThrows(SetupException.class,()->assignments.approve(UUID.randomUUID(),d.id(),1,reason())).code());
    auth(makerActor);assertEquals("NOT_FOUND",assertThrows(SetupException.class,()->assignments.create(UUID.randomUUID(),new Input(UUID.randomUUID(),policy,0L,1L,FROM,UNTIL,"source","Unknown product"))).code());
    assertEquals("NOT_FOUND",assertThrows(SetupException.class,()->assignments.create(UUID.randomUUID(),new Input(product,UUID.randomUUID(),productVersion(),1L,FROM,UNTIL,"source","Unknown policy"))).code());
  }
  @Test void createApproveWithdrawOutboxFailuresRollbackAndRetryOriginalKeys(){
    var key=UUID.randomUUID();var i=input();int receipts=count("command_receipt"),audit=count("audit_event");
    new TransactionTemplate(transactions).executeWithoutResult(tx->{assignments.create(key,i);tx.setRollbackOnly();});assertEquals(0,count("tax_assignment"));assertEquals(receipts,count("command_receipt"));
    final Result[] draft={null};String constraint="assignment_fault_"+tenant.toString().replace("-","");
    for(int step=0;step<3;step++){
      var ids=jdbc.sql("select id from outbox_event where tenant_id=?").param(tenant).query(UUID.class).list();var allow=ids.stream().map(id->"'"+id+"'").collect(java.util.stream.Collectors.joining(","));
      jdbc.sql("alter table outbox_event add constraint "+constraint+" check (tenant_id <> '"+tenant+"' or id in ("+allow+"))").update();
      try{
        if(step==0)assertThrows(RuntimeException.class,()->assignments.create(key,i));
        else if(step==1)assertThrows(RuntimeException.class,()->assignments.approve(key,draft[0].id(),0,reason()));
        else assertThrows(RuntimeException.class,()->assignments.withdraw(key,draft[0].id(),1,reason()));
      }finally{jdbc.sql("alter table outbox_event drop constraint "+constraint).update();}
      assertEquals(receipts+step,count("command_receipt"));assertEquals(audit+step,count("audit_event"));assertEquals(step,count("tax_assignment_event"));
      if(step==0){draft[0]=assignments.create(key,i);auth(reviewerActor);}else if(step==1)assignments.approve(key,draft[0].id(),0,reason());else assignments.withdraw(key,draft[0].id(),1,reason());
    }
    assertEquals("WITHDRAWN",assignments.get(draft[0].id()).status());
  }
}
