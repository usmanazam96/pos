package com.pos.catalog.application;
import static org.junit.jupiter.api.Assertions.*;
import com.pos.pos.application.*;
import com.pos.pos.application.CashModels.*;
import com.pos.platform.api.SetupException;
import com.pos.inventory.application.InventorySalePreparation;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.support.TransactionTemplate;
abstract class CashPrerequisitesWorkflowContract extends OperationalEligibilityWorkflowContract {
  @Autowired protected CashSessionService cash;
  @Autowired protected CashPreparationService preparations;
  @Autowired protected InventorySalePreparation plans;
  @BeforeEach void cashGrants(){for(var p:List.of("registers.read","registers.manage","sessions.open","sessions.read","sessions.read_all","sessions.stop","sessions.stop_any","sales.prepare","sales.read","sales.zero_price"))jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(role,"pos.cash."+p).update();}
  @Override protected List<UUID> configured(boolean price,boolean barcode){var ids=super.configured(false,barcode);if(price)prices.create(UUID.randomUUID(),new CatalogPriceModels.PriceScheduleInput(ids.get(1),unit,null,"100",false,FROM,null));return ids;}
  protected UUID register(){as(user,branch);return cash.create(UUID.randomUUID(),new RegisterInput("TILL-"+UUID.randomUUID().toString().substring(0,8),"Main till","Explicit drawer ownership")).id();}
  protected UUID session(){var register=register();return cash.open(UUID.randomUUID(),register,0,new OpenInput("100","Counted opening float")).id();}
  protected UUID readySession(){prepare();approveEligibility();return session();}
  protected PrepareInput saleInput(){return new PrepareInput(location,variant,"2","300","Prepare intended all-cash base-unit sale");}
  protected Result prepared(UUID s){return preparations.prepare(UUID.randomUUID(),s,0,saleInput());}
  @Test void ownsExactOpeningFloatAndOneUnsettledRegisterWithoutInventingRevenue(){
    var r=register();var key=UUID.randomUUID();var input=new OpenInput("100.10","Opening float counted");var opened=cash.open(key,r,0,input);assertEquals(opened,cash.open(key,r,0,input));var s=cash.session(opened.id());assertEquals(user,s.ownerId());assertEquals("100.10",s.openingFloat());assertEquals("PKR",s.currencyCode());assertEquals("Asia/Karachi",s.timezone());assertEquals(s.openedAt().atZone(java.time.ZoneId.of(s.timezone())).toLocalDate(),s.businessDate());assertEquals(opened.id(),cash.current(r).id());assertEquals(1,count("pos_cash_movement"));assertEquals("100.10",jdbc.sql("select amount from pos_cash_movement where tenant_id=?").param(tenant).query(java.math.BigDecimal.class).single().setScale(2).toPlainString());assertEquals("CASH_REGISTER_UNSETTLED",assertThrows(SetupException.class,()->cash.open(UUID.randomUUID(),r,0,new OpenInput("0","Other operator"))).code());assertEquals(0,count("pos_cash_preparation"));assertEquals(0,count("stock_movements"));
  }
  @Test void stopIsOwnerControlledAndIndependentOfTradingContextButNotSettlement(){
    var r=register();var key=UUID.randomUUID();var i=new OpenInput("0","Zero opening float");var s=cash.open(key,r,0,i);as(reviewer,branch);contexts.withdraw(UUID.randomUUID(),contextIds.get(branch),1,new com.pos.settings.application.BranchContextModels.Reason("Withdraw authority"));as(user,branch);var stopped=cash.stop(UUID.randomUUID(),s.id(),0,new Reason("Stop accepting cash"));assertEquals("STOPPED",stopped.status());assertEquals(s,cash.open(key,r,0,i));assertEquals("STOPPED",cash.session(s.id()).status());assertEquals(1,count("pos_cash_movement"));
  }
  @Test void preparationCapturesCashRatePriceAndReceiptPlanWithoutPostingOrHoldingStock(){
    var s=readySession();var receipts=count("command_receipt");var p=preparations.get(prepared(s).id());assertEquals("CASH_SALE_PREPARATION_ONLY",p.scope());assertEquals("200",new java.math.BigDecimal(p.facts().exactExtendedAmount()).stripTrailingZeros().toPlainString());assertEquals("200.00",p.facts().tax().net());assertEquals("36.00",p.facts().tax().tax());assertEquals("236.00",p.facts().tax().gross());assertEquals("18",p.facts().tax().ratePercent());assertEquals("64.00",p.facts().change());assertEquals(1,p.facts().stock().allocations().size());assertEquals("2",p.facts().stock().allocations().getFirst().baseQuantity());assertEquals("10",p.facts().stock().eligibleOnHand());assertEquals("100.00",cash.session(s).openingFloat());assertEquals(1,count("pos_cash_movement"));assertEquals("10",eligibility.read(location,variant).availableToSell());assertEquals(1,count("stock_movements"));assertEquals(receipts+1,count("command_receipt"));int audit=count("audit_event"),outbox=count("outbox_event"),commands=count("command_receipt");assertEquals(p.digest(),preparations.current(p.id()).digest());assertEquals(audit,count("audit_event"));assertEquals(outbox,count("outbox_event"));assertEquals(commands,count("command_receipt"));
  }
  @Test void multiplePreparationsDoNotReserveAndOriginalRecoverySurvivesStoppedSession(){
    var s=readySession();var key=UUID.randomUUID();var p=preparations.prepare(key,s,0,saleInput());assertNotEquals(p.id(),prepared(s).id());assertEquals("10",eligibility.read(location,variant).availableToSell());cash.stop(UUID.randomUUID(),s,0,new Reason("Stop till"));assertEquals(p,preparations.prepare(key,s,0,saleInput()));assertEquals("VERSION_MISMATCH",assertThrows(SetupException.class,()->preparations.current(p.id())).code());assertEquals("CASH_SALE_PREPARATION_ONLY",preparations.get(p.id()).scope());
  }
  @Test void newUnreviewedReceiptsStayExcludedAndInvalidatePreparedWatermark(){
    var s=readySession();var p=prepared(s);postOpening(location,"3");var a=eligibility.read(location,variant);assertEquals("13",a.physicalOnHand());assertEquals("10",a.availableToSell());assertTrue(a.reasonCodes().contains("UNREVIEWED_INBOUND"));assertEquals("CASH_PREPARATION_STALE",assertThrows(SetupException.class,()->preparations.current(p.id())).code());var newer=preparations.get(prepared(s).id());assertEquals("10",newer.facts().stock().eligibleOnHand());assertEquals(1,newer.facts().stock().allocations().size());
  }
  @Test void ownershipBranchAndLivePermissionLossProtectCashAndPreparation(){
    var s=readySession();var p=prepared(s);jdbc.sql("delete from access_role_permission where role_id=? and permission_code in('pos.cash.sessions.read_all','pos.cash.sessions.stop_any')").param(role).update();as(reviewer,branch);assertThrows(AccessDeniedException.class,()->cash.session(s));assertThrows(AccessDeniedException.class,()->prepared(s));assertThrows(AccessDeniedException.class,()->cash.stop(UUID.randomUUID(),s,0,new Reason("Another drawer")));as(user,otherBranch);assertEquals("CASH_SESSION_NOT_FOUND",assertThrows(SetupException.class,()->cash.session(s)).code());as(user,branch);jdbc.sql("delete from access_role_permission where role_id=? and permission_code='pos.cash.sales.prepare'").param(role).update();assertThrows(AccessDeniedException.class,()->preparations.current(p.id()));
  }
  @Test void suspendedTaxAndApplicableComplianceNeverBecomePreparationOverrides(){
    var s=readySession();var p=prepared(s);as(reviewer,branch);policies.suspend(UUID.randomUUID(),policy,1,new com.pos.tax.application.TaxPolicyModels.Reason("Suspend source"));as(user,branch);assertEquals("TAX_POLICY_NOT_APPROVED",assertThrows(SetupException.class,()->prepared(s)).code());assertEquals("TAX_POLICY_NOT_APPROVED",assertThrows(SetupException.class,()->preparations.current(p.id())).code());assertEquals(1,count("pos_cash_preparation"));assertEquals("10",stock.balance(location,variant).onHand());cash.stop(UUID.randomUUID(),s,0,new Reason("Safety stop"));
  }
  @Test void invalidAmountsInsufficientStockAndShortCashLeaveNoPreparedFacts(){
    var s=readySession();int audit=count("audit_event"),receipts=count("command_receipt");for(var qty:List.of("0","-1","1.5","1e1","11"))assertThrows(SetupException.class,()->preparations.prepare(UUID.randomUUID(),s,0,new PrepareInput(location,variant,qty,"300","Invalid quantity")));assertEquals("INSUFFICIENT_PROPOSED_CASH",assertThrows(SetupException.class,()->preparations.prepare(UUID.randomUUID(),s,0,new PrepareInput(location,variant,"2","235.99","Short cash"))).code());for(var amount:List.of("-1","1.001","1e2",""))assertThrows(SetupException.class,()->cash.open(UUID.randomUUID(),register(),0,new OpenInput(amount,"Invalid cash")));assertEquals(0,count("pos_cash_preparation"));assertEquals(receipts+4,count("command_receipt"));assertEquals(audit+4,count("audit_event"));
  }
  @Test void wholePreparationRollbackDoesNotMoveCashOrStockOrLeavePartialEvidence(){
    var s=readySession();int audit=count("audit_event"),receipts=count("command_receipt");new TransactionTemplate(transactions).executeWithoutResult(tx->{prepared(s);assertEquals(1,count("pos_cash_preparation"));tx.setRollbackOnly();});assertEquals(0,count("pos_cash_preparation"));assertEquals(audit,count("audit_event"));assertEquals(receipts,count("command_receipt"));assertEquals(1,count("pos_cash_movement"));assertEquals(1,count("stock_movements"));
  }
}
