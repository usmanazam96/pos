package com.pos.catalog.application;
import static org.junit.jupiter.api.Assertions.*;
import com.pos.PosApplication;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.test.context.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import com.pos.hardware.application.HardwareModels.*;
@SpringBootTest(classes=PosApplication.class)
@Testcontainers
class PostgreSqlHardwareIT extends DeviceProfileWorkflowContract {
 @Container static final PostgreSQLContainer POSTGRES=new PostgreSQLContainer("postgres:17.6");
 @DynamicPropertySource static void properties(DynamicPropertyRegistry r){r.add("spring.datasource.url",POSTGRES::getJdbcUrl);r.add("spring.datasource.username",POSTGRES::getUsername);r.add("spring.datasource.password",POSTGRES::getPassword);}
 private List<Object> race(Supplier<Object> a,Supplier<Object> b)throws Exception{var gate=new CountDownLatch(1);try(var pool=Executors.newFixedThreadPool(2)){var x=pool.submit(()->{as(user,branch);gate.await();return a.get();});var y=pool.submit(()->{as(user,branch);gate.await();return b.get();});gate.countDown();return List.of(x.get(30,TimeUnit.SECONDS),y.get(30,TimeUnit.SECONDS));}}
 @Test void sameKeyConcurrentOriginalPrintRequestsRecoverOneJob()throws Exception{var sale=sold();var device=printer(sale.register());var key=UUID.randomUUID();var input=new PrintInput(device,"Original receipt");var rows=race(()->hardware.request(key,sale.invoice(),0,input),()->hardware.request(key,sale.invoice(),0,input));assertEquals(rows.getFirst(),rows.getLast());assertEquals(1,count("hw_receipt_job"));assertEquals(1,count("pos_cash_invoice"));}
 @Test void differentKeysCannotCreateTwoOriginalJobs()throws Exception{var sale=sold();var device=printer(sale.register());Supplier<Object> create=()->{try{return hardware.request(UUID.randomUUID(),sale.invoice(),0,new PrintInput(device,"Original receipt")).status();}catch(com.pos.platform.api.SetupException e){return e.code();}};var rows=race(create,create);assertTrue(rows.contains("QUEUED"));assertTrue(rows.contains("ORIGINAL_PRINT_JOB_EXISTS"));assertEquals(1,count("hw_receipt_job"));}
 @Test void copiesAllocateSequentialDistinctIdentitiesAndHandoffHasOneWinner()throws Exception{var sale=sold();var device=printer(sale.register());var root=printJob(sale,device);hardware.handoff(UUID.randomUUID(),root,0,printReason());Supplier<Object> copy=()->hardware.copy(UUID.randomUUID(),root,1,new CopyInput(device,true,"Explicit copy"));var rows=race(copy,copy);var numbers=rows.stream().map(v->((Result)v).copyNumber()).sorted().toList();assertEquals(List.of(1,2),numbers);var id=((Result)rows.getFirst()).id();Supplier<Object> handoff=()->{try{return hardware.handoff(UUID.randomUUID(),id,0,printReason()).status();}catch(com.pos.platform.api.SetupException e){return e.code();}};var attempts=race(handoff,handoff);assertTrue(attempts.contains("DELIVERY_UNCERTAIN"));assertTrue(attempts.contains("VERSION_MISMATCH"));assertEquals(1,hardware.job(id).attemptCount());}
 @Test void outboxFailureRollsBackHandoffAndItsDurableAttempt(){var sale=sold();var device=printer(sale.register());var root=printJob(sale,device);var key=UUID.randomUUID();int events=count("hw_event"),receipts=count("command_receipt");new TransactionTemplate(transactions).executeWithoutResult(tx->{jdbc.sql("create function test_hardware_outbox_failure() returns trigger language plpgsql as $$ begin if new.event_type='HARDWARE_CHANGED' then raise exception 'Injected hardware outbox failure';end if;return new;end;$$").update();jdbc.sql("create trigger test_hardware_outbox_failure before insert on outbox_event for each row execute function test_hardware_outbox_failure()").update();assertThrows(RuntimeException.class,()->hardware.handoff(key,root,0,printReason()));tx.setRollbackOnly();});assertEquals("QUEUED",hardware.job(root).state());assertEquals(events,count("hw_event"));assertEquals(receipts,count("command_receipt"));hardware.handoff(key,root,0,printReason());assertEquals(1,hardware.job(root).attemptCount());}
 @Test void rawFactTamperingAndUncertainResetCannotBypassTheOwners(){var sale=sold();var device=printer(sale.register());var root=printJob(sale,device);assertThrows(DataAccessException.class,()->jdbc.sql("update hw_owned_device set register_id=? where id=?").params(register(),device).update());assertThrows(DataAccessException.class,()->jdbc.sql("update hw_receipt_job set receipt_digest=? where id=?").params("0".repeat(64),root).update());hardware.handoff(UUID.randomUUID(),root,0,printReason());assertThrows(DataAccessException.class,()->jdbc.sql("update hw_receipt_job set state='QUEUED',version=0,attempt_count=0,handoff_id=null where id=?").param(root).update());for(var table:List.of("hw_owned_device","hw_receipt_job","hw_event"))assertThrows(DataAccessException.class,()->jdbc.sql("delete from "+table+" where tenant_id=?").param(tenant).update());assertEquals(1,count("pos_cash_invoice"));}
 @Test void rawRegistrationWithoutCoupledEvidenceCannotCommit(){var register=register();var device=new Device(UUID.randomUUID(),branch,register,Kind.SCANNER,"HID_KEYBOARD","RAW","Raw device","Model","REGISTERED",0,user,java.time.Instant.now(),"Raw attempt","DECLARED_MANUAL_CHANNEL_ONLY");assertThrows(RuntimeException.class,()->new TransactionTemplate(transactions).executeWithoutResult(tx->hardwareRows.insert(tenant,device)));assertEquals(0,count("hw_owned_device"));}
 @Test void jobWithoutEvidenceAndUnacknowledgedUncertainCopyCannotCommit(){
  var sale=sold();var device=printer(sale.register());var source=sales.receipt(sale.invoice());
  var raw=new Job(UUID.randomUUID(),branch,sale.invoice(),sale.register(),device,0,source.digest(),0,null,false,null,"QUEUED",0,null,0,user,java.time.Instant.now(),"Raw incomplete job","BROWSER_DIALOG",1);
  assertThrows(RuntimeException.class,()->new TransactionTemplate(transactions).executeWithoutResult(tx->hardwareRows.insert(tenant,raw)));assertEquals(0,count("hw_receipt_job"));
  var root=printJob(sale,device);hardware.handoff(UUID.randomUUID(),root,0,printReason());var copy=new Job(UUID.randomUUID(),branch,sale.invoice(),sale.register(),device,0,source.digest(),1,root,false,1L,"QUEUED",0,null,0,user,java.time.Instant.now(),"Raw uncertain copy without acknowledgement","BROWSER_DIALOG",1);
  assertThrows(DataAccessException.class,()->hardwareRows.insert(tenant,copy));assertEquals(1,count("hw_receipt_job"));assertEquals(1,count("pos_cash_invoice"));
 }
 @Test void withdrawalVersusHandoffSerializesWithoutResetOrSilentReroute()throws Exception{
  var sale=sold();var device=printer(sale.register());var root=printJob(sale,device);
  var rows=race(()->hardware.withdraw(UUID.randomUUID(),device,0,new Reason("Concurrent withdrawal")).status(),()->{try{return hardware.handoff(UUID.randomUUID(),root,0,printReason()).status();}catch(com.pos.platform.api.SetupException e){return e.code();}});
  assertTrue(rows.contains("WITHDRAWN"));assertTrue(rows.contains("DELIVERY_UNCERTAIN")||rows.contains("DEVICE_WITHDRAWN"));assertEquals(rows.contains("DELIVERY_UNCERTAIN")?1:0,hardware.job(root).attemptCount());assertEquals(device,hardware.job(root).deviceId());assertEquals(1,count("pos_cash_invoice"));
 }


 @Test void profileApprovalAndDeviceWithdrawalSerializeWithoutStalePositiveReview()throws Exception{
  var d=printer(register());var id=profiles.create(UUID.randomUUID(),profileInput(d)).id();
  var rows=race(()->{as(reviewer,branch);try{return profiles.approve(UUID.randomUUID(),id,0,profileReason()).status();}catch(com.pos.platform.api.SetupException e){return e.code();}},()->hardware.withdraw(UUID.randomUUID(),d,0,new Reason("Concurrent retirement")).status());
  assertTrue(rows.contains("WITHDRAWN"));assertTrue(rows.contains("APPROVED")||rows.contains("DEVICE_WITHDRAWN"));assertEquals("DEVICE_WITHDRAWN",profiles.review(id).reasonCode());
 }
 @Test void sameKeyConcurrentProfileSubmissionAndReviewHaveOneEvidenceChain()throws Exception{
  var input=profileInput(printer(register()));var key=UUID.randomUUID();var created=race(()->profiles.create(key,input),()->profiles.create(key,input));assertEquals(created.getFirst(),created.getLast());var id=((Result)created.getFirst()).id();var approvalKey=UUID.randomUUID();
  var approved=race(()->{as(reviewer,branch);return profiles.approve(approvalKey,id,0,profileReason());},()->{as(reviewer,branch);return profiles.approve(approvalKey,id,0,profileReason());});assertEquals(approved.getFirst(),approved.getLast());assertEquals(1,count("hw_device_profile"));assertEquals(2,count("hw_profile_event"));
 }
 @Test void incompleteProfileEvidenceAndRawMutationCannotCommit(){
  var id=draftProfile();assertThrows(DataAccessException.class,()->jdbc.sql("update hw_device_profile set environment='Tampered' where id=?").param(id).update());
  assertThrows(RuntimeException.class,()->new TransactionTemplate(transactions).executeWithoutResult(tx->jdbc.sql("update hw_device_profile set status='APPROVED',version=1 where id=?").param(id).update()));
  for(var table:List.of("hw_device_profile","hw_profile_event"))assertThrows(DataAccessException.class,()->jdbc.sql("delete from "+table+" where tenant_id=?").param(tenant).update());assertEquals("DRAFT",profiles.get(id).status());
 }
 @Test void profileOutboxFailureRollsBackReviewAndItsOriginalCommand(){
  var id=draftProfile();var key=UUID.randomUUID();as(reviewer,branch);int commands=count("command_receipt"),events=count("hw_profile_event");
  new TransactionTemplate(transactions).executeWithoutResult(tx->{jdbc.sql("create function test_profile_outbox_failure() returns trigger language plpgsql as $$ begin if new.event_type='HARDWARE_CHANGED' then raise exception 'Injected failure';end if;return new;end;$$").update();jdbc.sql("create trigger test_profile_outbox_failure before insert on outbox_event for each row execute function test_profile_outbox_failure()").update();assertThrows(RuntimeException.class,()->profiles.approve(key,id,0,profileReason()));tx.setRollbackOnly();});
  assertEquals("DRAFT",profiles.get(id).status());assertEquals(commands,count("command_receipt"));assertEquals(events,count("hw_profile_event"));assertEquals("APPROVED",profiles.approve(key,id,0,profileReason()).status());
 }

 @Test void differentProfileApprovalKeysHaveOneWinnerAndWithdrawalIsTerminal()throws Exception{
  var id=draftProfile();Supplier<Object> approve=()->{as(reviewer,branch);try{return profiles.approve(UUID.randomUUID(),id,0,profileReason()).status();}catch(com.pos.platform.api.SetupException e){return e.code();}};
  var outcomes=race(approve,approve);assertTrue(outcomes.contains("APPROVED"));assertTrue(outcomes.contains("VERSION_MISMATCH"));as(reviewer,branch);profiles.withdraw(UUID.randomUUID(),id,1,profileReason());fail("INVALID_PROFILE_STATE",()->profiles.approve(UUID.randomUUID(),id,2,profileReason()));assertEquals(3,profiles.history(id).size());
 }
}
