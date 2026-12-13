package com.pos.catalog.application;
import static org.junit.jupiter.api.Assertions.*;
import com.pos.PosApplication;
import com.pos.pos.application.CashModels.*;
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
class PostgreSqlCashPrerequisitesIT extends CashPrerequisitesWorkflowContract {
 @Container static final PostgreSQLContainer POSTGRES=new PostgreSQLContainer("postgres:17.6");
 @DynamicPropertySource static void properties(DynamicPropertyRegistry r){r.add("spring.datasource.url",POSTGRES::getJdbcUrl);r.add("spring.datasource.username",POSTGRES::getUsername);r.add("spring.datasource.password",POSTGRES::getPassword);}
 @Test void sameKeyOpeningRaceBooksOneOriginalFloat()throws Exception{var r=register();var key=UUID.randomUUID();var i=new OpenInput("10.25","Counted opening float");var rows=race(()->cash.open(key,r,0,i),()->cash.open(key,r,0,i));assertEquals(rows.getFirst(),rows.getLast());assertEquals(1,count("pos_cash_movement"));assertEquals(1,count("pos_cash_session"));}
 @Test void differentOpeningKeysCannotCreateTwoUnsettledDrawers()throws Exception{var r=register();var rows=race(()->openAttempt(r),()->openAttempt(r));assertEquals(1,rows.stream().filter("OPEN"::equals).count());assertTrue(rows.contains("CASH_REGISTER_UNSETTLED"));}
 private String openAttempt(UUID r){try{return cash.open(UUID.randomUUID(),r,0,new OpenInput("0","Open drawer")).status();}catch(SetupException e){return e.code();}}
 @Test void sameKeyPreparationRaceReturnsOneSnapshotAndNoDoubleMovement()throws Exception{var s=readySession();var key=UUID.randomUUID();var rows=race(()->preparations.prepare(key,s,0,saleInput()),()->preparations.prepare(key,s,0,saleInput()));assertEquals(rows.getFirst(),rows.getLast());assertEquals(1,count("pos_cash_preparation"));assertEquals(1,count("pos_cash_movement"));assertEquals(1,count("stock_movements"));}
 @Test void preparationVersusStopHasNoFreshSuccessAfterStoppedSession()throws Exception{var s=readySession();var rows=race(()->{try{return prepared(s).status();}catch(SetupException e){return e.code();}},()->cash.stop(UUID.randomUUID(),s,0,new Reason("Stop drawer concurrently")).status());assertTrue(rows.contains("STOPPED"));assertTrue(rows.contains("PREPARED")||rows.contains("VERSION_MISMATCH"));assertEquals("STOPPED",cash.session(s).status());assertEquals(1,count("pos_cash_movement"));assertEquals(1,count("stock_movements"));}
 @Test void immutableCashFactsAndIncompleteRawStopAreRejected(){var s=readySession();var p=prepared(s);for(var table:List.of("pos_cash_movement","pos_cash_preparation","pos_cash_event","pos_cash_register","inventory_eligibility_receipt"))assertThrows(DataAccessException.class,()->jdbc.sql("delete from "+table+" where tenant_id=?").param(tenant).update());assertThrows(DataAccessException.class,()->jdbc.sql("update pos_cash_session set opening_float=99 where tenant_id=? and id=?").params(tenant,s).update());assertThrows(RuntimeException.class,()->new TransactionTemplate(transactions).executeWithoutResult(tx->jdbc.sql("update pos_cash_session set status='STOPPED',version=1 where tenant_id=? and id=?").params(tenant,s).update()));assertEquals("OPEN",cash.session(s).status());assertEquals(p.id(),preparations.current(p.id()).id());}
 @Test void failedPreparationOutboxRollsBackEveryPreparationFact(){var s=readySession();int audit=count("audit_event"),receipts=count("command_receipt");new TransactionTemplate(transactions).executeWithoutResult(tx->{jdbc.sql("create function test_cash_outbox_failure() returns trigger language plpgsql as $$ begin if new.event_type='CASH_SALE_PREPARED' then raise exception 'Injected cash outbox failure';end if;return new;end;$$").update();jdbc.sql("create trigger test_cash_outbox_failure before insert on outbox_event for each row execute function test_cash_outbox_failure()").update();assertThrows(RuntimeException.class,()->prepared(s));tx.setRollbackOnly();});assertEquals(0,count("pos_cash_preparation"));assertEquals(audit,count("audit_event"));assertEquals(receipts,count("command_receipt"));assertEquals(1,count("pos_cash_movement"));assertEquals(1,count("stock_movements"));}
 private <T> List<T> race(Supplier<T> a,Supplier<T> b)throws Exception{var start=new CountDownLatch(1);try(var pool=Executors.newFixedThreadPool(2)){var x=pool.submit(()->run(start,a));var y=pool.submit(()->run(start,b));start.countDown();return List.of(x.get(45,TimeUnit.SECONDS),y.get(45,TimeUnit.SECONDS));}}
 private <T>T run(CountDownLatch start,Supplier<T> task)throws Exception{as(user,branch);try{assertTrue(start.await(10,TimeUnit.SECONDS));return task.get();}finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}}
}
