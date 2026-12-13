package com.pos.compliance.application;

import static org.junit.jupiter.api.Assertions.*;
import com.pos.access.application.*;
import com.pos.catalog.application.*;
import com.pos.catalog.application.CatalogModels.*;
import com.pos.catalog.domain.TrackingPolicy.*;
import com.pos.compliance.application.ComplianceClassificationModels.*;
import com.pos.platform.api.SetupException;
import com.pos.platform.idempotency.LocalCommandExecutor.IdempotencyConflictException;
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

abstract class ComplianceClassificationWorkflowContract {
  @Autowired protected ComplianceClassificationService service;
  @Autowired protected CatalogService catalog;
  @Autowired protected CatalogLifecycleService lifecycle;
  @Autowired protected CatalogPriceService prices;
  @Autowired protected CatalogTradingReadiness.TaxOwner tax;
  @Autowired protected CatalogTradingReadiness.ComplianceOwner compliance;
  @Autowired protected JdbcClient jdbc;
  @Autowired protected PlatformTransactionManager transactions;
  protected UUID tenant,maker,reviewer,role,branch,otherBranch,product,category;
  protected BrowserActor makerActor,reviewerActor;
  protected static final Instant FROM=Instant.parse("2020-01-01T00:00:00Z"),UNTIL=Instant.parse("2100-01-01T00:00:00Z"),REVIEW=Instant.parse("2090-01-01T00:00:00Z");
  @BeforeEach void fixture(){
    tenant=UUID.randomUUID();maker=UUID.randomUUID();reviewer=UUID.randomUUID();role=UUID.randomUUID();branch=UUID.randomUUID();otherBranch=UUID.randomUUID();
    jdbc.sql("insert into business(id,name) values (?,'Classification merchant')").param(tenant).update();
    for(var b:List.of(branch,otherBranch))jdbc.sql("insert into branch(id,business_id,name) values (?,?,'Branch')").params(b,tenant).update();
    jdbc.sql("insert into access_role(id,business_id,name,active,version) values (?,?,'Compliance configuration',true,0)").params(role,tenant).update();
    var permissions=new ArrayList<>(List.of("catalog.readiness.use","catalog.read","catalog.manage","catalog.units.manage","catalog.history.read","barcode.read","barcode.manage"));
    for(var verb:List.of("read","manage","approve","withdraw"))permissions.add("compliance.classifications."+verb);
    for(var permission:permissions)jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(role,permission).update();
    for(var user:List.of(maker,reviewer)){
      jdbc.sql("insert into app_user(id,username,display_name,password_hash,enabled) values (?,?,'Compliance operator','unused',true)").params(user,user.toString()).update();
      jdbc.sql("insert into app_user_business(user_id,business_id,authorization_epoch) values (?,?,1)").params(user,tenant).update();
      for(var b:List.of(branch,otherBranch))jdbc.sql("insert into app_user_branch(user_id,branch_id) values (?,?)").params(user,b).update();
      jdbc.sql("insert into user_role_grant(id,user_id,role_id,scope_kind,branch_id,effective_from,reason,version) values (?,?,?,'ORGANIZATION',null,?,'Classification fixture',0)").params(UUID.randomUUID(),user,role,FROM.atOffset(ZoneOffset.UTC)).update();
    }
    makerActor=actor(maker,branch);reviewerActor=actor(reviewer,branch);auth(makerActor);
    category=catalog.createCategory(UUID.randomUUID(),new CategoryInput("Review category",null,null)).id();
    product=catalog.createProduct(UUID.randomUUID(),new ProductInput("P-"+UUID.randomUUID(),Map.of("en","Review item"),"",category,null,null,ProductType.STOCKED_GOOD)).id();
  }
  protected BrowserActor actor(UUID user,UUID b){return new BrowserActor(user,tenant,b,"Compliance operator",1,List.of(),List.of());}
  protected static void auth(BrowserActor a){SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(a,null,List.of()));}
  @AfterEach void clear(){SecurityContextHolder.clearContext();}
  protected long version(){return catalog.product(product).version();}
  protected Input input(Applicability applicability){return new Input(product,version(),"XX-REGION",applicability,applicability==Applicability.APPLICABLE?"CONTROLLED-EXAMPLE":null,FROM,UNTIL,REVIEW,"official-source/reference","review/evidence","Explicit reviewed applicability");}
  protected Reason reason(){return new Reason("Independent classification review");}
  protected Result draft(){return service.create(UUID.randomUUID(),input(Applicability.NOT_APPLICABLE));}
  protected Result approved(Applicability applicability){var d=service.create(UUID.randomUUID(),input(applicability));auth(reviewerActor);var result=service.approve(UUID.randomUUID(),d.id(),0,reason());auth(makerActor);return result;}
  protected int count(String table){return jdbc.sql("select count(*) from "+table+" where tenant_id=?").param(tenant).query(Integer.class).single();}
  @Test void notApplicableRequiresExplicitIndependentReviewAndDoesNotEnableEitherTradingOwner(){
    assertEquals("COMPLIANCE_CLASSIFICATION_REQUIRED",assertThrows(SetupException.class,()->service.inspect(product)).code());
    var d=draft();assertEquals("INDEPENDENT_COMPLIANCE_REVIEWER_REQUIRED",assertThrows(SetupException.class,()->service.approve(UUID.randomUUID(),d.id(),0,reason())).code());
    auth(reviewerActor);service.approve(UUID.randomUUID(),d.id(),0,reason());var view=service.inspect(product);
    assertEquals(Applicability.NOT_APPLICABLE,view.applicability());assertEquals("NOT_APPLICABLE_REVIEWED",view.requirementsState());assertEquals("COMPLIANCE_CLASSIFICATION_INSPECTION_ONLY",view.scope());assertEquals(REVIEW,view.validUntil());
    var subject=new CatalogTradingReadiness.Subject(tenant,product,version()+1,"0".repeat(64),Instant.now());
    assertEquals("READINESS_COVERAGE_REQUIRED",assertThrows(CatalogException.class,()->new TransactionTemplate(transactions).execute(tx->tax.requireReady(subject))).code());
    assertEquals("READINESS_COVERAGE_REQUIRED",assertThrows(CatalogException.class,()->new TransactionTemplate(transactions).execute(tx->compliance.requireReady(subject))).code());
    assertEquals(0,count("tax_policy"));assertEquals(0,count("tax_assignment"));assertEquals(0,count("catalog_lifecycle_event"));assertEquals(0,count("stock_movements"));
  }
  @Test void applicableClassificationRemainsProfileRequiredAndSupportsTrackedUnreadyProducts(){
    var unit=catalog.createUnit(UUID.randomUUID(),new UnitInput("EA",Dimension.COUNT,0,false)).id();
    var variant=catalog.createVariant(product,0,UUID.randomUUID(),new VariantInput("V-"+UUID.randomUUID(),Map.of(),unit)).id();
    catalog.setVariantUnit(variant,unit,1,UUID.randomUUID(),new VariantUnitInput("1",true,true,false,"Base mapping"));
    catalog.setVariantTracking(variant,2,UUID.randomUUID(),new VariantTrackingInput(BaseKind.PIECE,TrackingMode.LOT,true,365,1,30,false,"Tracked configuration"));
    approved(Applicability.APPLICABLE);assertEquals("PROFILE_REQUIRED",service.inspect(product).requirementsState());assertEquals(0,count("catalog_price_period"));
    assertEquals("UNSUPPORTED_ACTIVATION_TRACKING",assertThrows(CatalogException.class,()->lifecycle.transition(UUID.randomUUID(),product,version(),"ACTIVATE",new CatalogLifecycleModels.ReasonInput("Must remain blocked"))).code());
  }
  @Test void configuredOrdinaryItemStillCannotActivateFromNotApplicableReview(){
    var unit=catalog.createUnit(UUID.randomUUID(),new UnitInput("EA",Dimension.COUNT,0,false)).id();
    var variant=catalog.createVariant(product,0,UUID.randomUUID(),new VariantInput("V-"+UUID.randomUUID(),Map.of(),unit)).id();
    catalog.setVariantUnit(variant,unit,1,UUID.randomUUID(),new VariantUnitInput("1",true,true,false,"Base"));
    catalog.setVariantTracking(variant,2,UUID.randomUUID(),new VariantTrackingInput(BaseKind.PIECE,TrackingMode.NONE,false,null,0,30,false,"Untracked"));
    prices.create(UUID.randomUUID(),new CatalogPriceModels.PriceScheduleInput(variant,unit,null,"100",false,FROM,null));approved(Applicability.NOT_APPLICABLE);
    assertEquals("READINESS_COVERAGE_REQUIRED",assertThrows(CatalogException.class,()->lifecycle.transition(UUID.randomUUID(),product,version(),"ACTIVATE",new CatalogLifecycleModels.ReasonInput("No legal shortcut"))).code());
    assertEquals("DRAFT",catalog.product(product).status());
  }
  @Test void restrictionRemovalNeedsFreshIndependentSourceAndMissingNeverMeansNotApplicable(){
    var restricted=approved(Applicability.APPLICABLE);var ordinary=draft();auth(reviewerActor);
    assertEquals("COMPLIANCE_CLASSIFICATION_PERIOD_OVERLAP",assertThrows(SetupException.class,()->service.approve(UUID.randomUUID(),ordinary.id(),0,reason())).code());
    service.withdraw(UUID.randomUUID(),restricted.id(),1,new Reason("Withdraw obsolete restriction decision"));
    assertEquals("COMPLIANCE_CLASSIFICATION_REQUIRED",assertThrows(SetupException.class,()->service.inspect(product)).code());
    service.approve(UUID.randomUUID(),ordinary.id(),0,reason());assertEquals(Applicability.NOT_APPLICABLE,service.inspect(product).applicability());
  }
  @Test void historicalReceiptsRecoverAfterWithdrawalAndChangedSourceCannotReuseKey(){
    var key=UUID.randomUUID();var source=input(Applicability.NOT_APPLICABLE);var d=service.create(key,source);auth(reviewerActor);var approvalKey=UUID.randomUUID();var approved=service.approve(approvalKey,d.id(),0,reason());
    service.withdraw(UUID.randomUUID(),d.id(),1,new Reason("Stop classification use"));assertEquals(approved,service.approve(approvalKey,d.id(),0,reason()));
    auth(makerActor);assertEquals(d,service.create(key,source));assertEquals("WITHDRAWN",service.get(d.id()).status());
    assertEquals(List.of("DRAFTED","APPROVED","WITHDRAWN"),service.history(d.id()).stream().map(Event::action).toList());
    assertThrows(IdempotencyConflictException.class,()->service.create(key,input(Applicability.APPLICABLE)));
  }
  @Test void taxonomyDriftWithoutParentRevisionChangeBlocksReviewAndInspectionButNotWithdrawal(){
    var d=draft();var before=version();catalog.updateCategory(category,0,UUID.randomUUID(),new CategoryInput("Reclassified",null,"Category review"));assertEquals(before,version());
    auth(reviewerActor);assertEquals("COMPLIANCE_CATALOG_CHANGED",assertThrows(SetupException.class,()->service.approve(UUID.randomUUID(),d.id(),0,reason())).code());
    auth(makerActor);var current=approved(Applicability.NOT_APPLICABLE);catalog.updateCategory(category,1,UUID.randomUUID(),new CategoryInput("Changed again",null,"Another review"));
    assertEquals("COMPLIANCE_CATALOG_CHANGED",assertThrows(SetupException.class,()->service.inspect(product)).code());assertEquals("WITHDRAWN",service.withdraw(UUID.randomUUID(),current.id(),1,reason()).status());
  }
  @Test void missingTrackingIsCapturedAsMissingAndLaterConfigurationRequiresReview(){
    var current=approved(Applicability.NOT_APPLICABLE);var unit=catalog.createUnit(UUID.randomUUID(),new UnitInput("EA",Dimension.COUNT,0,false)).id();
    var variant=catalog.createVariant(product,0,UUID.randomUUID(),new VariantInput("V-"+UUID.randomUUID(),Map.of(),unit)).id();
    assertEquals("COMPLIANCE_CATALOG_CHANGED",assertThrows(SetupException.class,()->service.inspect(product)).code());service.withdraw(UUID.randomUUID(),current.id(),1,reason());
    var fresh=approved(Applicability.APPLICABLE);assertEquals("PROFILE_REQUIRED",service.inspect(product).requirementsState());
    catalog.setVariantTracking(variant,1,UUID.randomUUID(),new VariantTrackingInput(BaseKind.PIECE,TrackingMode.NONE,false,null,0,30,false,"Explicit untracked policy"));
    assertEquals("COMPLIANCE_CATALOG_CHANGED",assertThrows(SetupException.class,()->service.inspect(product)).code());assertEquals(1,service.get(fresh.id()).version());
  }
  @Test void explicitAuthorityDatesReviewDeadlineAndApplicabilityAreMandatory(){
    var i=input(Applicability.NOT_APPLICABLE);
    assertThrows(SetupException.class,()->service.create(UUID.randomUUID(),new Input(product,version(),i.jurisdiction(),i.applicability(),"ORDINARY",FROM,UNTIL,REVIEW,i.authorityRef(),i.evidenceRef(),i.reason())));
    assertThrows(SetupException.class,()->service.create(UUID.randomUUID(),new Input(product,version(),i.jurisdiction(),Applicability.APPLICABLE,null,FROM,UNTIL,REVIEW,i.authorityRef(),i.evidenceRef(),i.reason())));
    assertThrows(SetupException.class,()->service.create(UUID.randomUUID(),new Input(product,version(),i.jurisdiction(),i.applicability(),null,FROM,UNTIL,REVIEW,null,i.evidenceRef(),i.reason())));
    assertEquals("COMPLIANCE_REVIEW_EXPIRED",assertThrows(SetupException.class,()->service.create(UUID.randomUUID(),new Input(product,version(),i.jurisdiction(),i.applicability(),null,FROM,UNTIL,Instant.parse("2021-01-01T00:00:00Z"),i.authorityRef(),i.evidenceRef(),i.reason()))).code());
    assertEquals(0,count("compliance_classification"));
  }
  @Test void branchIsolationAndScopedGrantsNeverBorrowAnotherBranchDecision(){
    var a=approved(Applicability.NOT_APPLICABLE);var source=input(Applicability.APPLICABLE);auth(actor(maker,otherBranch));
    assertEquals("NOT_FOUND",assertThrows(SetupException.class,()->service.get(a.id())).code());assertTrue(service.list(null).items().isEmpty());assertEquals("COMPLIANCE_CLASSIFICATION_REQUIRED",assertThrows(SetupException.class,()->service.inspect(product)).code());
    var d=service.create(UUID.randomUUID(),source);auth(actor(reviewer,otherBranch));service.approve(UUID.randomUUID(),d.id(),0,reason());assertEquals(Applicability.APPLICABLE,service.inspect(product).applicability());
    auth(makerActor);assertEquals(Applicability.NOT_APPLICABLE,service.inspect(product).applicability());
    jdbc.sql("update user_role_grant set scope_kind='BRANCH',branch_id=? where user_id=? and role_id=?").params(branch,maker,role).update();auth(actor(maker,otherBranch));assertThrows(AccessDeniedException.class,()->service.get(d.id()));
  }
  @Test void authorizationLossStaleRevisionsAndUnknownIdsStayFailClosedOnReplay(){
    var key=UUID.randomUUID();var i=input(Applicability.NOT_APPLICABLE);var d=service.create(key,i);auth(reviewerActor);
    assertEquals("VERSION_MISMATCH",assertThrows(SetupException.class,()->service.approve(UUID.randomUUID(),d.id(),1,reason())).code());
    jdbc.sql("delete from app_user_branch where user_id=? and branch_id=?").params(reviewer,branch).update();assertThrows(AccessDeniedException.class,()->service.approve(UUID.randomUUID(),d.id(),0,reason()));
    auth(makerActor);assertEquals("NOT_FOUND",assertThrows(SetupException.class,()->service.create(UUID.randomUUID(),new Input(UUID.randomUUID(),0L,i.jurisdiction(),i.applicability(),null,FROM,UNTIL,REVIEW,i.authorityRef(),i.evidenceRef(),i.reason()))).code());
    jdbc.sql("delete from access_role_permission where role_id=? and permission_code='compliance.classifications.manage'").param(role).update();assertThrows(AccessDeniedException.class,()->service.create(key,i));
    jdbc.sql("update app_user_business set authorization_epoch=2 where user_id=? and business_id=?").params(maker,tenant).update();assertThrows(AccessDeniedException.class,()->service.get(d.id()));
  }
  @Test void futureAndAdjacentClassificationsNeverApplyEarlyOrSelectTheLeastRestrictive(){
    var split=Instant.parse("2050-01-01T00:00:00Z");var review=Instant.parse("2040-01-01T00:00:00Z");var i=input(Applicability.APPLICABLE);
    var a=service.create(UUID.randomUUID(),new Input(product,version(),i.jurisdiction(),i.applicability(),i.classificationCode(),FROM,split,review,i.authorityRef(),i.evidenceRef(),i.reason()));
    var b=service.create(UUID.randomUUID(),new Input(product,version(),"OTHER-REGION",Applicability.NOT_APPLICABLE,null,split,UNTIL,REVIEW,i.authorityRef(),i.evidenceRef(),i.reason()));
    auth(reviewerActor);service.approve(UUID.randomUUID(),a.id(),0,reason());service.approve(UUID.randomUUID(),b.id(),0,reason());assertEquals(a.id(),service.inspect(product).classificationId());
    service.withdraw(UUID.randomUUID(),a.id(),1,reason());assertEquals("COMPLIANCE_CLASSIFICATION_REQUIRED",assertThrows(SetupException.class,()->service.inspect(product)).code());
  }
  @Test void anotherTenantCannotReadOrClassifyUsingForeignProductIds(){
    var d=draft();var source=input(Applicability.NOT_APPLICABLE);var business=UUID.randomUUID();var b=UUID.randomUUID();var r=UUID.randomUUID();
    jdbc.sql("insert into business(id,name) values (?,'Another tenant')").param(business).update();jdbc.sql("insert into branch(id,business_id,name) values (?,?,'Another branch')").params(b,business).update();
    jdbc.sql("insert into app_user_business(user_id,business_id,authorization_epoch) values (?,?,1)").params(maker,business).update();jdbc.sql("insert into app_user_branch(user_id,branch_id) values (?,?)").params(maker,b).update();
    jdbc.sql("insert into access_role(id,business_id,name,active,version) values (?,?,'Other compliance operator',true,0)").params(r,business).update();
    for(var verb:List.of("read","manage"))jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(r,"compliance.classifications."+verb).update();
    jdbc.sql("insert into user_role_grant(id,user_id,role_id,scope_kind,branch_id,effective_from,reason,version) values (?,?,?,'ORGANIZATION',null,?,'Other tenant',0)").params(UUID.randomUUID(),maker,r,FROM.atOffset(ZoneOffset.UTC)).update();
    auth(new BrowserActor(maker,business,b,"Other business",1,List.of(),List.of()));assertEquals("NOT_FOUND",assertThrows(SetupException.class,()->service.get(d.id())).code());assertEquals("NOT_FOUND",assertThrows(SetupException.class,()->service.history(d.id())).code());
    assertTrue(service.list(null).items().isEmpty());assertEquals("NOT_FOUND",assertThrows(SetupException.class,()->service.create(UUID.randomUUID(),source)).code());
  }
  @Test void outerAndAllStageOutboxFailuresRollbackAndRecoverTheOriginalCommands(){
    var key=UUID.randomUUID();var source=input(Applicability.NOT_APPLICABLE);int receipts=count("command_receipt"),audit=count("audit_event");
    new TransactionTemplate(transactions).executeWithoutResult(tx->{service.create(key,source);tx.setRollbackOnly();});assertEquals(0,count("compliance_classification"));assertEquals(receipts,count("command_receipt"));
    final Result[] draft={null};var constraint="classification_fault_"+tenant.toString().replace("-","");
    for(int step=0;step<3;step++){
      var ids=jdbc.sql("select id from outbox_event where tenant_id=?").param(tenant).query(UUID.class).list();var allow=ids.stream().map(id->"'"+id+"'").collect(java.util.stream.Collectors.joining(","));
      jdbc.sql("alter table outbox_event add constraint "+constraint+" check (tenant_id <> '"+tenant+"' or id in ("+allow+"))").update();
      try{if(step==0)assertThrows(RuntimeException.class,()->service.create(key,source));else if(step==1)assertThrows(RuntimeException.class,()->service.approve(key,draft[0].id(),0,reason()));else assertThrows(RuntimeException.class,()->service.withdraw(key,draft[0].id(),1,reason()));}finally{jdbc.sql("alter table outbox_event drop constraint "+constraint).update();}
      assertEquals(receipts+step,count("command_receipt"));assertEquals(audit+step,count("audit_event"));assertEquals(step,count("compliance_classification_event"));
      if(step==0){draft[0]=service.create(key,source);auth(reviewerActor);}else if(step==1)service.approve(key,draft[0].id(),0,reason());else service.withdraw(key,draft[0].id(),1,reason());
    }assertEquals("WITHDRAWN",service.get(draft[0].id()).status());
  }
  @Test void sourcePagesAreBoundedAndUseBranchQualifiedExclusiveCursors(){
    for(int n=0;n<52;n++)draft();var page=service.list(null);assertEquals(50,page.items().size());assertNotNull(page.nextCursor());var tail=service.list(page.nextCursor());assertEquals(2,tail.items().size());assertNull(tail.nextCursor());
    assertEquals(52,java.util.stream.Stream.concat(page.items().stream(),tail.items().stream()).map(Classification::id).distinct().count());auth(actor(maker,otherBranch));assertTrue(service.list(null).items().isEmpty());
  }
}
