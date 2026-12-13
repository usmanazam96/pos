package com.pos.catalog.application;
import static org.junit.jupiter.api.Assertions.*;
import com.pos.PosApplication;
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
/** Actual V45 owner commands and evidence first; then forward migration, without copying/disabling guards. */
@SpringBootTest(classes=PosApplication.class,properties="spring.flyway.target=45") @Testcontainers
class PostgreSqlCashPrerequisiteUpgradeIT extends RealReadinessFixture {
 @Container static final PostgreSQLContainer POSTGRES=new PostgreSQLContainer("postgres:17.6");
 @DynamicPropertySource static void properties(DynamicPropertyRegistry r){r.add("spring.datasource.url",POSTGRES::getJdbcUrl);r.add("spring.datasource.username",POSTGRES::getUsername);r.add("spring.datasource.password",POSTGRES::getPassword);}
 @Autowired LocationService locations;@Autowired OpeningStockService openings;@Autowired OpeningPostingService stock;@Autowired OperationalEligibilityService eligibility;@Autowired OperationalEligibilityRepository reviews;@Autowired LocalCommandExecutor commands;@Autowired AuditRecorder audit;@Autowired AccessPolicy access;
 @Test void populatedV45UpgradePreservesApprovedReceiptSuitabilityAndExcludesLaterInbound(){
  for(var permission:List.of("inventory.locations.manage","inventory.adjust.policy.manage","inventory.adjust.approve","inventory.adjust.post","inventory.cost.read","inventory.read","inventory.history.read","inventory.eligibility.read","inventory.eligibility.manage","inventory.eligibility.approve","inventory.eligibility.withdraw","inventory.availability.read","inventory.availability.use"))jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(role,permission).update();
  as(user,branch);var location=locations.create(UUID.randomUUID(),new LocationModels.Input("SALE","Sale floor",LocationModels.Type.SELLABLE,"Explicit location")).id();stock.configure(UUID.randomUUID(),new OpeningPostingModels.PolicyInput("1000","Opening ceiling"));approveCoverage();issue(CatalogReadinessModels.Intent.ACTIVATE);transition("ACTIVATE");postOpening(location,"10");
  var tx=new TransactionTemplate(transactions);var captured=tx.execute(s->lifecycle.requireOperational(variant,Instant.now()));var id=UUID.randomUUID();var at=Instant.now().truncatedTo(ChronoUnit.MICROS);var draftKey=UUID.randomUUID();as(user,branch);
  tx.executeWithoutResult(s->commands.execute(new LocalCommandExecutor.Command(tenant,branch,user,"ELIGIBILITY_DRAFT",draftKey,"INVENTORY_LOCATION",location,1,LocalCommandExecutor.hashCanonicalPayload("legacy-source-v1")),()->ActiveBranchAccess.require(access,ActiveBranchAccess.actor(),"inventory.eligibility.manage","inventory","ELIGIBILITY_MANAGE"),()->{
    jdbc.sql("""
      insert into inventory_eligibility_review(id,tenant_id,branch_id,pool_id,pool_version,balance_version,physical_quantity,movement_count,base_unit_id,product_version,catalog_digest,valid_until,next_review_at,authority_ref,evidence_ref,reason,created_by,created_at,status,version)
      select ?,tenant_id,branch_id,id,version,version,10,1,base_unit_id,?,?,?,?,'authority','evidence','Legacy reviewed stock',?,?,'DRAFT',0 from stock_pools where tenant_id=? and branch_id=? and location_id=? and variant_id=?
      """).params(id,captured.productVersion(),captured.configurationDigest(),UNTIL.atOffset(ZoneOffset.UTC),REVIEW.atOffset(ZoneOffset.UTC),user,at.atOffset(ZoneOffset.UTC),tenant,branch,location,variant).update();
    evidence(new Event(UUID.randomUUID(),id,"DRAFTED",-1,0,user,"Legacy reviewed stock",at));return new LocalCommandExecutor.ResultReference("ELIGIBILITY_DRAFT",id,0);
  }));as(reviewer,branch);var approvalKey=UUID.randomUUID();
  tx.executeWithoutResult(s->commands.execute(new LocalCommandExecutor.Command(tenant,branch,reviewer,"ELIGIBILITY_APPROVE",approvalKey,"INVENTORY_ELIGIBILITY",id,0,LocalCommandExecutor.hashCanonicalPayload("legacy-approval-v1")),()->ActiveBranchAccess.require(access,ActiveBranchAccess.actor(),"inventory.eligibility.approve","inventory","ELIGIBILITY_APPROVE"),()->{reviews.state(tenant,branch,id,0,"APPROVED");evidence(new Event(UUID.randomUUID(),id,"APPROVED",0,1,reviewer,"Independent legacy review",Instant.now().truncatedTo(ChronoUnit.MICROS)));return new LocalCommandExecutor.ResultReference("ELIGIBILITY_APPROVED",id,1);}));
  postOpening(location,"3");var receipts=count("command_receipt");var events=count("inventory_eligibility_event");var latest=Flyway.configure().dataSource(POSTGRES.getJdbcUrl(),POSTGRES.getUsername(),POSTGRES.getPassword()).locations("classpath:db/migration","classpath:db/vendor/postgresql").load();assertEquals(8,latest.migrate().migrationsExecuted);latest.validate();assertEquals("53",latest.info().current().getVersion().toString());
  as(user,branch);var now=eligibility.read(location,variant);assertEquals("13",now.physicalOnHand());assertEquals("10",now.eligibleOnHand());assertTrue(now.reasonCodes().contains("UNREVIEWED_INBOUND"));assertEquals(1,count("inventory_eligibility_receipt"));assertEquals("APPROVED",eligibility.get(id).status());assertEquals(events,count("inventory_eligibility_event"));assertEquals(receipts,count("command_receipt"));assertEquals(0,count("pos_cash_session"));assertEquals(0,count("pos_cash_preparation"));assertEquals(0,jdbc.sql("select count(*) from access_role_permission where role_id=? and permission_code like 'pos.cash.%'").param(role).query(Integer.class).single());assertEquals(0,latest.migrate().migrationsExecuted);
 }
 private void evidence(Event e){reviews.event(tenant,branch,e);audit.appendEligibilityChange(new AuditRecorder.EligibilityChange(tenant,branch,ActiveBranchAccess.actor().userId(),1,e.id(),"ELIGIBILITY_"+e.action()));}
 private void postOpening(UUID location,String quantity){as(user,branch);var source=openings.propose(UUID.randomUUID(),new OpeningStockModels.Input(location,variant,quantity,"0","evidence","Known untracked opening"));as(reviewer,branch);openings.approve(UUID.randomUUID(),source.id(),0,new OpeningStockModels.ApprovalInput("Independent count"));stock.post(UUID.randomUUID(),source.id(),1,new OpeningPostingModels.PostInput("Post count"));as(user,branch);}
}
