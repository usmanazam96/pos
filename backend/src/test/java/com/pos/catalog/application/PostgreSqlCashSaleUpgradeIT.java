package com.pos.catalog.application;
import static org.junit.jupiter.api.Assertions.*;
import com.pos.PosApplication;
import com.pos.pos.application.*;
import com.pos.pos.infrastructure.CashRepository;
import com.pos.tax.application.CashPreparationTax;
import tools.jackson.databind.json.JsonMapper;
import com.pos.access.application.*;
import com.pos.inventory.application.*;
import com.pos.inventory.application.OperationalEligibilityModels.Event;
import com.pos.inventory.infrastructure.OperationalEligibilityRepository;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.idempotency.LocalCommandExecutor;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
/** Actual guarded V47 stock/cash/preparation facts first; then migration and posting without copying or disabling guards. */
@SpringBootTest(classes=PosApplication.class,properties="spring.flyway.target=47") @Testcontainers
class PostgreSqlCashSaleUpgradeIT extends RealReadinessFixture {
 @Container static final PostgreSQLContainer POSTGRES=new PostgreSQLContainer("postgres:17.6");
 @DynamicPropertySource static void properties(DynamicPropertyRegistry r){r.add("spring.datasource.url",POSTGRES::getJdbcUrl);r.add("spring.datasource.username",POSTGRES::getUsername);r.add("spring.datasource.password",POSTGRES::getPassword);}
 @Autowired LocationService locations;@Autowired OpeningStockService openings;@Autowired OpeningPostingService stock;@Autowired OperationalEligibilityService eligibility;@Autowired OperationalEligibilityRepository reviews;@Autowired LocalCommandExecutor commands;@Autowired AuditRecorder audit;@Autowired AccessPolicy access;
 @Autowired CashSessionService cash;@Autowired CashPreparationService preparations;@Autowired CashSaleService sales;@Autowired CashRepository cashRows;@Autowired CashPreparationTax tax;@Autowired JsonMapper json;
 @Override protected List<UUID> configured(boolean price,boolean barcode){var ids=super.configured(false,barcode);if(price)prices.create(UUID.randomUUID(),new CatalogPriceModels.PriceScheduleInput(ids.get(1),unit,null,"100",false,FROM,null));return ids;}
 @Test void populatedV47PreparedCashSourcePostsAfterUpgradeAndPreservesOriginalRecovery(){
  for(var permission:List.of("inventory.locations.manage","inventory.adjust.policy.manage","inventory.adjust.approve","inventory.adjust.post","inventory.cost.read","inventory.read","inventory.history.read","inventory.eligibility.read","inventory.eligibility.manage","inventory.eligibility.approve","inventory.eligibility.withdraw","inventory.availability.read","inventory.availability.use"))jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(role,permission).update();
  for(var p:List.of("registers.read","registers.manage","sessions.open","sessions.read","sessions.read_all","sessions.stop","sessions.stop_any","sales.prepare","sales.read","sales.zero_price"))jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(role,"pos.cash."+p).update();
  as(user,branch);var location=locations.create(UUID.randomUUID(),new LocationModels.Input("SALE","Sale floor",LocationModels.Type.SELLABLE,"Explicit location")).id();stock.configure(UUID.randomUUID(),new OpeningPostingModels.PolicyInput("1000","Opening ceiling"));approveCoverage();issue(CatalogReadinessModels.Intent.ACTIVATE);transition("ACTIVATE");postOpening(location,"10");
  var tx=new TransactionTemplate(transactions);var captured=tx.execute(s->lifecycle.requireOperational(variant,Instant.now()));var id=UUID.randomUUID();var at=Instant.now().truncatedTo(ChronoUnit.MICROS);var draftKey=UUID.randomUUID();as(user,branch);
  tx.executeWithoutResult(s->commands.execute(new LocalCommandExecutor.Command(tenant,branch,user,"ELIGIBILITY_DRAFT",draftKey,"INVENTORY_LOCATION",location,1,LocalCommandExecutor.hashCanonicalPayload("legacy-source-v1")),()->ActiveBranchAccess.require(access,ActiveBranchAccess.actor(),"inventory.eligibility.manage","inventory","ELIGIBILITY_MANAGE"),()->{
    jdbc.sql("""
      insert into inventory_eligibility_review(id,tenant_id,branch_id,pool_id,pool_version,balance_version,physical_quantity,movement_count,base_unit_id,product_version,catalog_digest,valid_until,next_review_at,authority_ref,evidence_ref,reason,created_by,created_at,status,version)
      select ?,tenant_id,branch_id,id,version,version,10,1,base_unit_id,?,?,?,?,'authority','evidence','Legacy reviewed stock',?,?,'DRAFT',0 from stock_pools where tenant_id=? and branch_id=? and location_id=? and variant_id=?
      """).params(id,captured.productVersion(),captured.configurationDigest(),UNTIL.atOffset(ZoneOffset.UTC),REVIEW.atOffset(ZoneOffset.UTC),user,at.atOffset(ZoneOffset.UTC),tenant,branch,location,variant).update();
    jdbc.sql("insert into inventory_eligibility_receipt(tenant_id,branch_id,review_id,movement_id,base_quantity) select tenant_id,branch_id,?,id,base_quantity from stock_movements where tenant_id=? and branch_id=? and location_id=? and variant_id=?").params(id,tenant,branch,location,variant).update();
    evidence(new Event(UUID.randomUUID(),id,"DRAFTED",-1,0,user,"Legacy reviewed stock",at));return new LocalCommandExecutor.ResultReference("ELIGIBILITY_DRAFT",id,0);
  }));as(reviewer,branch);var approvalKey=UUID.randomUUID();
  tx.executeWithoutResult(s->commands.execute(new LocalCommandExecutor.Command(tenant,branch,reviewer,"ELIGIBILITY_APPROVE",approvalKey,"INVENTORY_ELIGIBILITY",id,0,LocalCommandExecutor.hashCanonicalPayload("legacy-approval-v1")),()->ActiveBranchAccess.require(access,ActiveBranchAccess.actor(),"inventory.eligibility.approve","inventory","ELIGIBILITY_APPROVE"),()->{reviews.state(tenant,branch,id,0,"APPROVED");evidence(new Event(UUID.randomUUID(),id,"APPROVED",0,1,reviewer,"Independent legacy review",Instant.now().truncatedTo(ChronoUnit.MICROS)));return new LocalCommandExecutor.ResultReference("ELIGIBILITY_APPROVED",id,1);}));
  as(user,branch);var register=cash.create(UUID.randomUUID(),new CashModels.RegisterInput("LEGACY-TILL","Legacy till","Explicit drawer")).id();var session=cash.open(UUID.randomUUID(),register,0,new CashModels.OpenInput("100","Counted float")).id();var cashSession=cash.session(session);var prepareKey=UUID.randomUUID();var prep=UUID.randomUUID();var prepInput=new CashModels.PrepareInput(location,variant,"2","300.00","Legacy CASH preparation");
  tx.executeWithoutResult(status->commands.execute(new LocalCommandExecutor.Command(tenant,branch,user,"CASH_SALE_PREPARE",prepareKey,"CASH_SESSION",session,0,LocalCommandExecutor.hashCanonicalPayload("pos-cash-v1:"+json.writeValueAsString(prepInput))),()->ActiveBranchAccess.require(access,ActiveBranchAccess.actor(),"pos.cash.sales.prepare","pos","CASH_SALES_PREPARE"),()->{
    var now=Instant.now().truncatedTo(ChronoUnit.MICROS);var item=lifecycle.requireOperational(variant,now);var quote=tax.quote(item,"200",now);var pool=jdbc.sql("select id from stock_pools where tenant_id=? and branch_id=? and location_id=? and variant_id=?").params(tenant,branch,location,variant).query(UUID.class).single();var movement=jdbc.sql("select id from stock_movements where tenant_id=? and branch_id=? and pool_id=?").params(tenant,branch,pool).query(UUID.class).single();
    var plan=new InventorySalePreparation.Plan(pool,1,1,id,1,"10","2",List.of(new InventorySalePreparation.Allocation(movement,"10","2")),REVIEW);var facts=new CashModels.Facts(session,0,cashSession.contextId(),1,location,variant,"2","300.00",item,quote,plan,"200","64.00");var digest=LocalCommandExecutor.hashCanonicalPayload("pos-cash-v1:"+json.writeValueAsString(facts));cashRows.preparation(tenant,new CashModels.Preparation(prep,branch,user,facts,digest,now,now.plusSeconds(300),prepInput.reason(),0,"CASH_SALE_PREPARATION_ONLY"));var event=UUID.randomUUID();cashRows.event(tenant,branch,new CashModels.Event(event,"CASH_SALE_PREPARED",register,session,prep,user,-1,0,prepInput.reason(),now));audit.appendCashChange(new AuditRecorder.CashChange(tenant,branch,user,1,event,"CASH_SALE_PREPARED"));return new LocalCommandExecutor.ResultReference("CASH_SALE_PREPARATION",prep,0);
  }));var receiptCount=count("command_receipt");
  var latest=Flyway.configure().dataSource(POSTGRES.getJdbcUrl(),POSTGRES.getUsername(),POSTGRES.getPassword()).locations("classpath:db/migration","classpath:db/vendor/postgresql").load();assertEquals(6,latest.migrate().migrationsExecuted);latest.validate();assertEquals("53",latest.info().current().getVersion().toString());assertEquals(0,count("pos_cash_invoice"));assertEquals(0,count("inventory_sale_issue"));assertEquals(receiptCount,count("command_receipt"));assertEquals(0,jdbc.sql("select count(*) from access_role_permission where role_id=? and permission_code in('pos.cash.sales.post','inventory.sale.issue')").param(role).query(Integer.class).single());
  assertEquals(prep,preparations.prepare(prepareKey,session,0,prepInput).id());for(var permission:List.of("pos.cash.sales.post","inventory.sale.issue"))jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(role,permission).update();var postKey=UUID.randomUUID();var input=new CashSaleModels.Input(preparations.get(prep).digest(),"Confirm legacy prepared cash");var posted=sales.post(postKey,prep,0,input);assertEquals(posted,sales.post(postKey,prep,0,input));assertEquals("8",stock.balance(location,variant).onHand());assertEquals("8",eligibility.read(location,variant).eligibleOnHand());assertEquals("80",stock.valuation(variant).carryingValuePkr());assertEquals("236.00",sales.receipt(posted.invoiceId()).receipt().gross());assertEquals(0,latest.migrate().migrationsExecuted);

 }
 private void evidence(Event e){reviews.event(tenant,branch,e);audit.appendEligibilityChange(new AuditRecorder.EligibilityChange(tenant,branch,ActiveBranchAccess.actor().userId(),1,e.id(),"ELIGIBILITY_"+e.action()));}
 private void postOpening(UUID location,String quantity){as(user,branch);var source=openings.propose(UUID.randomUUID(),new OpeningStockModels.Input(location,variant,quantity,new java.math.BigDecimal(quantity).multiply(java.math.BigDecimal.TEN).toPlainString(),"evidence","Known untracked opening"));as(reviewer,branch);openings.approve(UUID.randomUUID(),source.id(),0,new OpeningStockModels.ApprovalInput("Independent count"));stock.post(UUID.randomUUID(),source.id(),1,new OpeningPostingModels.PostInput("Post count"));as(user,branch);}
}
