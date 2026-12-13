package com.pos.catalog.application;
import static org.junit.jupiter.api.Assertions.*;
import com.pos.hardware.application.*;
import com.pos.hardware.application.DeviceProfileModels.*;
import com.pos.hardware.application.HardwareModels.*;
import com.pos.platform.idempotency.LocalCommandExecutor;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.support.TransactionTemplate;

abstract class DeviceProfileWorkflowContract extends HardwareWorkflowContract {
 @Autowired protected DeviceProfileService profiles;
 @BeforeEach void profileGrants(){for(var p:List.of("read","manage","approve","withdraw"))jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(role,"hardware.profiles."+p).update();}
 protected Input profileInput(UUID d){return new Input(d,Preset.BROWSER_A4_RECEIPT_V1,"Test-only Edge/Windows/driver/font versions; A4 portrait 100%, one copy, headers off","synthetic-fixture-only","a".repeat(64),Instant.now().minusSeconds(60).truncatedTo(java.time.temporal.ChronoUnit.SECONDS),Instant.now().plusSeconds(3600).truncatedTo(java.time.temporal.ChronoUnit.SECONDS),Set.of(Check.FULL_RECEIPT_READABLE,Check.TOTALS_AND_COPY_LABEL,Check.PAPER_ALIGNMENT),"Synthetic test evidence, not physical acceptance");}
 protected Reason profileReason(){return new Reason("Independent test-only evidence review");}
 protected UUID draftProfile(){return profiles.create(UUID.randomUUID(),profileInput(printer(register()))).id();}
 @Test void profileEvidenceIsImmutableIndependentAndRecoverableAfterWithdrawal(){
  var d=printer(register());var input=profileInput(d);var key=UUID.randomUUID();var first=profiles.create(key,input);assertEquals(first,profiles.create(key,input));assertEquals("PROFILE_DRAFT",profiles.review(first.id()).reasonCode());
  fail("INDEPENDENT_PROFILE_REVIEW_REQUIRED",()->profiles.approve(UUID.randomUUID(),first.id(),0,profileReason()));as(reviewer,branch);var approveKey=UUID.randomUUID();var approved=profiles.approve(approveKey,first.id(),0,profileReason());assertEquals("REVIEWED_OPERATOR_EVIDENCE",profiles.review(first.id()).reasonCode());
  profiles.withdraw(UUID.randomUUID(),first.id(),1,new Reason("Retire calibration"));assertEquals(approved,profiles.approve(approveKey,first.id(),0,profileReason()));assertEquals("PROFILE_WITHDRAWN",profiles.review(first.id()).reasonCode());
  as(user,branch);assertEquals(first,profiles.create(key,input));assertEquals(3,profiles.history(first.id()).size());assertEquals(1,profiles.list(d).size());assertEquals(input.evidenceDigest(),profiles.get(first.id()).evidenceDigest());assertEquals("DECLARED_MANUAL_CHANNEL_ONLY",hardware.device(d).scope());assertEquals(0,count("hw_receipt_job"));assertEquals(0,count("pos_cash_invoice"));
 }
 @Test void profileValidationRequiresSupportedDeviceChecksAndActualEvidenceWindow(){
  var scanner=hardware.register(UUID.randomUUID(),deviceInput(register(),Kind.SCANNER)).id();fail("DEVICE_PROFILE_MISMATCH",()->profiles.create(UUID.randomUUID(),profileInput(scanner)));
  var i=profileInput(scanner);var scan=new Input(scanner,Preset.HID_BASE_UNIT_V1,i.environment(),i.evidenceReference(),i.evidenceDigest(),i.testedAt(),i.validUntil(),Set.of(Check.BASE_BARCODE_EXACT,Check.UNKNOWN_CODE_REFUSED,Check.ALTERNATE_UNIT_REFUSED),i.reason());assertEquals("DRAFT",profiles.create(UUID.randomUUID(),scan).status());
  fail("PROFILE_TEST_CHECKS_REQUIRED",()->profiles.create(UUID.randomUUID(),new Input(scanner,scan.preset(),scan.environment(),scan.evidenceReference(),scan.evidenceDigest(),scan.testedAt(),scan.validUntil(),Set.of(Check.BASE_BARCODE_EXACT),scan.reason())));
  fail("INVALID_PROFILE_TEST_WINDOW",()->profiles.create(UUID.randomUUID(),new Input(scanner,scan.preset(),scan.environment(),scan.evidenceReference(),scan.evidenceDigest(),scan.testedAt(),scan.testedAt().plusSeconds(1),scan.passedChecks(),scan.reason())));
 }
 @Test void deviceWithdrawalBlocksFreshApprovalButNotProfileWithdrawalOrHistoricalRecovery(){
  var d=printer(register());var id=profiles.create(UUID.randomUUID(),profileInput(d)).id();hardware.withdraw(UUID.randomUUID(),d,0,new Reason("Device removed"));as(reviewer,branch);
  fail("DEVICE_WITHDRAWN",()->profiles.approve(UUID.randomUUID(),id,0,profileReason()));assertEquals("DEVICE_WITHDRAWN",profiles.review(id).reasonCode());profiles.withdraw(UUID.randomUUID(),id,0,profileReason());assertEquals(2,profiles.history(id).size());
 }
 @Test void profileKeysBindCanonicalEvidenceAndRollbackLeavesNoPartialOwner(){
  var input=profileInput(printer(register()));var key=UUID.randomUUID();int receipts=count("command_receipt"),audit=count("audit_event"),outbox=count("outbox_event");
  new TransactionTemplate(transactions).executeWithoutResult(tx->{profiles.create(key,input);tx.setRollbackOnly();});assertEquals(0,count("hw_device_profile"));assertEquals(0,count("hw_profile_event"));assertEquals(receipts,count("command_receipt"));assertEquals(audit,count("audit_event"));assertEquals(outbox,count("outbox_event"));
  var first=profiles.create(key,input);var reordered=new Input(input.deviceId(),input.preset(),input.environment(),input.evidenceReference(),input.evidenceDigest(),input.testedAt(),input.validUntil(),new LinkedHashSet<>(List.of(Check.TOTALS_AND_COPY_LABEL,Check.PAPER_ALIGNMENT,Check.FULL_RECEIPT_READABLE)),input.reason());assertEquals(first,profiles.create(key,reordered));
  assertThrows(LocalCommandExecutor.IdempotencyConflictException.class,()->profiles.create(key,new Input(input.deviceId(),input.preset(),"Different driver",input.evidenceReference(),input.evidenceDigest(),input.testedAt(),input.validUntil(),input.passedChecks(),input.reason())));
 }
 @Test void scopedProfileReadsAndReplayAlwaysRequireCurrentGrants(){
  var id=draftProfile();as(user,otherBranch);fail("DEVICE_PROFILE_NOT_FOUND",()->profiles.get(id));fail("DEVICE_PROFILE_NOT_FOUND",()->profiles.history(id));fail("DEVICE_PROFILE_NOT_FOUND",()->profiles.review(id));as(user,branch);
  var key=UUID.randomUUID();as(reviewer,branch);profiles.approve(key,id,0,profileReason());jdbc.sql("delete from access_role_permission where role_id=? and permission_code='hardware.profiles.approve'").param(role).update();assertThrows(AccessDeniedException.class,()->profiles.approve(key,id,0,profileReason()));
  jdbc.sql("delete from access_role_permission where role_id=? and permission_code='hardware.profiles.read'").param(role).update();assertThrows(AccessDeniedException.class,()->profiles.get(id));
 }
 @Test void profileReviewNeverCreatesJobsOrChangesLiveScannerAndFinancialGates(){
  var sale=sold();var d=printer(sale.register());var root=printJob(sale,d);hardware.handoff(UUID.randomUUID(),root,0,printReason());var frozen=hardware.artifact(root);var id=profiles.create(UUID.randomUUID(),profileInput(d)).id();as(reviewer,branch);profiles.approve(UUID.randomUUID(),id,0,profileReason());profiles.withdraw(UUID.randomUUID(),id,1,profileReason());as(user,branch);assertEquals(frozen,hardware.artifact(root));assertEquals(1,count("pos_cash_invoice"));assertEquals(1,count("hw_receipt_job"));assertEquals(1,hardware.job(root).attemptCount());assertEquals("8",stock.balance(location,variant).onHand());
 }

 @Test void authorizedForeignTenantCannotReadOrApproveLocalProfile(){
  var id=draftProfile();var t=UUID.randomUUID();var b=UUID.randomUUID();var r=UUID.randomUUID();
  jdbc.sql("insert into business(id,name) values (?,'Other profile tenant')").param(t).update();jdbc.sql("insert into branch(id,business_id,name) values (?,?,'Other branch')").params(b,t).update();
  jdbc.sql("insert into app_user_business(user_id,business_id,authorization_epoch) values (?,?,1)").params(user,t).update();jdbc.sql("insert into app_user_branch(user_id,branch_id) values (?,?)").params(user,b).update();
  jdbc.sql("insert into access_role(id,business_id,name,active,version) values (?,?,'Other profile reviewer',true,0)").params(r,t).update();for(var code:List.of("hardware.profiles.read","hardware.profiles.approve"))jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(r,code).update();
  jdbc.sql("insert into user_role_grant(id,user_id,role_id,scope_kind,branch_id,effective_from,reason,version) values (?,?,?,'ORGANIZATION',null,?,'Other tenant',0)").params(UUID.randomUUID(),user,r,FROM.atOffset(ZoneOffset.UTC)).update();
  authenticate(new com.pos.access.application.BrowserActor(user,t,b,"Foreign reviewer",1,List.of(),List.of()));fail("DEVICE_PROFILE_NOT_FOUND",()->profiles.get(id));fail("DEVICE_PROFILE_NOT_FOUND",()->profiles.approve(UUID.randomUUID(),id,0,profileReason()));as(user,branch);assertEquals("DRAFT",profiles.get(id).status());
 }
}
