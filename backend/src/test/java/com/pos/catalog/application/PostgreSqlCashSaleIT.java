package com.pos.catalog.application;
import static org.junit.jupiter.api.Assertions.*;
import com.pos.PosApplication;
import com.pos.pos.application.CashModels;
import com.pos.pos.infrastructure.CashSaleRepository;
import com.pos.settings.application.ReceiptIssuerIdentity;
import com.pos.catalog.application.CatalogReceiptLabels;
import org.springframework.beans.factory.annotation.Autowired;
import com.pos.pos.application.CashSaleModels.*;
import com.pos.platform.api.SetupException;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
@SpringBootTest(classes=PosApplication.class) @Testcontainers
class PostgreSqlCashSaleIT extends CashSaleWorkflowContract {
 @Container static final PostgreSQLContainer POSTGRES=new PostgreSQLContainer("postgres:17.6");
 @DynamicPropertySource static void properties(DynamicPropertyRegistry r){r.add("spring.datasource.url",POSTGRES::getJdbcUrl);r.add("spring.datasource.username",POSTGRES::getUsername);r.add("spring.datasource.password",POSTGRES::getPassword);}
 @Test void concurrentSameKeyPostsOneInvoiceCashCostAndReceipt()throws Exception{var s=readySession();var p=prep(s,"2");var key=UUID.randomUUID();var body=input(p);var rows=race(()->sales.post(key,p,0,body),()->sales.post(key,p,0,body));assertEquals(rows.getFirst(),rows.getLast());assertEquals(1,count("pos_cash_invoice"));assertEquals(1,count("inventory_sale_issue"));assertEquals(1,count("inventory_sale_cost_event"));assertEquals(1,count("pos_cash_sale_movement"));assertEquals(1,count("pos_cash_receipt"));assertEquals("8",stock.balance(location,variant).onHand());}
 @Test void differentKeysCannotPostTheSamePreparedEconomicSourceTwice()throws Exception{var s=readySession();var p=prep(s,"2");var rows=race(()->attempt(p),()->attempt(p));assertEquals(1,rows.stream().filter("POSTED"::equals).count());assertTrue(rows.contains("CASH_PREPARATION_ALREADY_POSTED"));assertEquals(1,count("pos_cash_invoice"));assertEquals("8",eligibility.read(location,variant).availableToSell());}
 @Test void independentPreparationsForTheLastStockHaveExactlyOneWinner()throws Exception{var s=readySession();var a=prep(s,"10");var b=prep(s,"10");var rows=race(()->attempt(a),()->attempt(b));assertEquals(1,rows.stream().filter("POSTED"::equals).count());assertTrue(rows.contains("INSUFFICIENT_AVAILABLE")||rows.contains("CASH_PREPARATION_STALE"));assertEquals("0",stock.balance(location,variant).onHand());assertEquals("0",stock.valuation(variant).carryingValuePkr());assertEquals(1,count("pos_cash_invoice"));assertEquals(1L,jdbc.sql("select last_number from pos_cash_invoice_counter where tenant_id=? and branch_id=?").params(tenant,branch).query(Long.class).single());}
 @Test void stopVersusPostingSerializesAndCannotAcceptFreshCashAfterStop()throws Exception{var s=readySession();var p=prep(s,"2");var rows=race(()->attempt(p),()->cash.stop(UUID.randomUUID(),s,0,new CashModels.Reason("Stop drawer concurrently")).status());assertTrue(rows.contains("STOPPED"));assertTrue(rows.contains("POSTED")||rows.contains("VERSION_MISMATCH")||rows.contains("CASH_SESSION_NOT_OPEN"));assertEquals("STOPPED",cash.session(s).status());assertEquals(rows.contains("POSTED")?1:0,count("pos_cash_invoice"));}
 @Test void outboxFailureAfterStockCostCashAndReceiptRollsEverythingBackAndOriginalKeyRecovers(){var s=readySession();var p=prep(s,"2");var key=UUID.randomUUID();var body=input(p);int audit=count("audit_event"),commands=count("command_receipt");new TransactionTemplate(transactions).executeWithoutResult(tx->{jdbc.sql("create function test_sale_outbox_failure() returns trigger language plpgsql as $$ begin if new.event_type='CASH_SALE_POSTED' then raise exception 'Injected sale outbox failure';end if;return new;end;$$").update();jdbc.sql("create trigger test_sale_outbox_failure before insert on outbox_event for each row execute function test_sale_outbox_failure()").update();assertThrows(RuntimeException.class,()->sales.post(key,p,0,body));tx.setRollbackOnly();});noSale();assertEquals(0,count("pos_cash_invoice_counter"));assertEquals("10",stock.balance(location,variant).onHand());assertEquals("100",stock.valuation(variant).carryingValuePkr());assertEquals(audit,count("audit_event"));assertEquals(commands,count("command_receipt"));var result=sales.post(key,p,0,body);assertEquals("CS-0000000001",sales.get(result.invoiceId()).displayNumber());}
 @Test void immutableFinancialFactsAndDeferredPartialRawInvoiceAreRejected(){var s=readySession();var p=prep(s,"2");var result=post(p);for(var table:List.of("pos_cash_invoice","inventory_sale_issue","inventory_sale_allocation","inventory_sale_cost_event","pos_cash_sale_movement","pos_cash_receipt"))assertThrows(DataAccessException.class,()->jdbc.sql("delete from "+table+" where tenant_id=?").param(tenant).update());assertThrows(DataAccessException.class,()->jdbc.sql("update pos_cash_receipt set digest=? where tenant_id=?").params("0".repeat(64),tenant).update());assertEquals(result.invoiceId(),sales.receipt(result.invoiceId()).receipt().invoiceId());}

 @Autowired ReceiptIssuerIdentity issuerIdentity;
 @Autowired CashSaleRepository rawSales;@Autowired CatalogReceiptLabels receiptLabels;
 private Invoice rawInvoice(UUID p,long number){var source=preparations.requireCurrent(p);var session=cash.session(source.facts().sessionId());var at=java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);return new Invoice(UUID.randomUUID(),branch,number,"CS-"+String.format(java.util.Locale.ROOT,"%010d",number),p,source.digest(),session.id(),user,at,at.atZone(java.time.ZoneId.of(session.timezone())).toLocalDate(),session.timezone(),"PKR",source.facts(),receiptLabels.capture(variant),new Issuer(issuerIdentity.capture().businessName(),issuerIdentity.capture().branchName(),cash.register(session.registerId()).code(),cash.register(session.registerId()).name()),"Raw guarded source",0);}
 @Test void deferredCompletenessRejectsAnOtherwiseValidInvoiceWithoutItsFinancialChildren(){var s=readySession();var p=prep(s,"2");assertThrows(RuntimeException.class,()->new TransactionTemplate(transactions).executeWithoutResult(tx->{var n=rawSales.number(tenant,branch);rawSales.insert(tenant,rawInvoice(p,n));}));noSale();assertEquals(0,count("pos_cash_invoice_counter"));assertEquals("10",stock.balance(location,variant).onHand());assertEquals("CS-0000000001",sales.get(post(p).invoiceId()).displayNumber());}
 @Test void databaseRejectsStaleTaxApprovalEvenWhenClientHasOldPreparedFacts(){var s=readySession();var p=prep(s,"2");var invoice=new TransactionTemplate(transactions).execute(tx->rawInvoice(p,1));as(reviewer,branch);policies.suspend(UUID.randomUUID(),policy,1,new com.pos.tax.application.TaxPolicyModels.Reason("Suspend tax owner"));as(user,branch);new TransactionTemplate(transactions).executeWithoutResult(tx->{rawSales.number(tenant,branch);assertThrows(DataAccessException.class,()->rawSales.insert(tenant,invoice));tx.setRollbackOnly();});noSale();assertEquals("10",stock.balance(location,variant).onHand());}

 @Test void databaseCashGuardsMatchExactJavaRoundingAcrossWideValuesAndModes(){
  for(var amount:List.of("0.01","1.00","1.01","999999999999999.99"))for(var rate:List.of("18","99.999999","0.000001","5.123456"))for(var basis:com.pos.tax.domain.TaxPolicy.Basis.values())for(var mode:List.of(java.math.RoundingMode.HALF_UP,java.math.RoundingMode.HALF_EVEN,java.math.RoundingMode.DOWN)){
   var policy=new com.pos.tax.domain.TaxPolicy(com.pos.tax.domain.TaxPolicy.Mode.CONFIGURED,basis,2,mode,Map.of(com.pos.tax.domain.TaxPolicy.Tender.CASH,new java.math.BigDecimal(rate)));var expected=policy.quote(amount,com.pos.tax.domain.TaxPolicy.Tender.CASH);var actual=jdbc.sql("select cash_sale_tax(cast(? as numeric),cast(? as numeric),?,?)").params(amount,rate,basis.name(),mode.name()).query(java.math.BigDecimal.class).single();assertEquals(0,new java.math.BigDecimal(expected.tax()).compareTo(actual),amount+" "+rate+" "+basis+" "+mode);
  }
  for(var amount:List.of("0.005","0.015","0.025","99999999999999999.125"))for(var mode:List.of(java.math.RoundingMode.HALF_UP,java.math.RoundingMode.HALF_EVEN,java.math.RoundingMode.DOWN)){var actual=jdbc.sql("select cash_sale_round(cast(? as numeric),2,?)").params(amount,mode.name()).query(java.math.BigDecimal.class).single();assertEquals(0,new java.math.BigDecimal(amount).setScale(2,mode).compareTo(actual));}
 }
 @Test void databaseCostGuardQuotientsMatchExactEightPlaceDownwardJavaDivision(){
  for(var value:List.of("9999999999999999.12345677","1","0.00000001"))for(var quantity:List.of("2","3","99999999999999.999999")){
   var expected=new java.math.BigDecimal(value).divide(new java.math.BigDecimal(quantity),8,java.math.RoundingMode.DOWN);var actual=jdbc.sql("select inventory_cost_quotient(cast(? as numeric),cast(? as numeric))").params(value,quantity).query(java.math.BigDecimal.class).single();assertEquals(0,expected.compareTo(actual),value+" / "+quantity);
  }
 }
 private String attempt(UUID p){try{return post(p).status();}catch(SetupException e){return e.code();}}
 private <T> List<T> race(Supplier<T> a,Supplier<T> b)throws Exception{var start=new CountDownLatch(1);try(var pool=Executors.newFixedThreadPool(2)){var x=pool.submit(()->run(start,a));var y=pool.submit(()->run(start,b));start.countDown();return List.of(x.get(60,TimeUnit.SECONDS),y.get(60,TimeUnit.SECONDS));}}
 private <T>T run(CountDownLatch start,Supplier<T> task)throws Exception{as(user,branch);try{assertTrue(start.await(10,TimeUnit.SECONDS));return task.get();}finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}}
}
