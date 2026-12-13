package com.pos.catalog.application;
import static org.junit.jupiter.api.Assertions.*;
import com.pos.hardware.application.*;
import com.pos.hardware.application.HardwareModels.*;
import com.pos.platform.api.SetupException;
import com.pos.platform.idempotency.LocalCommandExecutor;
import com.pos.pos.application.CashModels;
import com.pos.tax.application.TaxPolicyModels;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.support.TransactionTemplate;

abstract class HardwareWorkflowContract extends CashSaleWorkflowContract {
  @Autowired protected HardwareService hardware;
  @Autowired protected com.pos.hardware.infrastructure.HardwareRepository hardwareRows;
  protected static final List<String> HARDWARE = List.of("devices.read","devices.manage","scanner.use","print.read","print.request","print.handoff","print.copy");
  @BeforeEach void hardwareGrants(){for(var permission:HARDWARE)jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(role,"hardware."+permission).update();}
  protected RegisterInput deviceInput(UUID register,Kind kind){return new RegisterInput(register,kind,"DEVICE-"+UUID.randomUUID().toString().substring(0,8),"Declared manual device","Acceptance model","Explicit manual channel registration");}
  protected UUID printer(UUID register){return hardware.register(UUID.randomUUID(),deviceInput(register,Kind.RECEIPT_PRINTER)).id();}
  protected record Sale(UUID session,UUID register,UUID invoice) {}
  protected Sale sold(){var session=readySession();var register=cash.session(session).registerId();var invoice=post(prepared(session).id()).invoiceId();return new Sale(session,register,invoice);}
  protected UUID printJob(Sale sale,UUID device){return hardware.request(UUID.randomUUID(),sale.invoice(),0,new PrintInput(device,"Print immutable committed receipt")).id();}
  protected Reason printReason(){return new Reason("Operator explicitly requested browser handoff");}
  protected String fail(String code,org.junit.jupiter.api.function.Executable action){assertEquals(code,assertThrows(SetupException.class,action).code());return code;}

  @Test void declaredDevicesHaveExclusiveRegisterOwnershipAndTerminalWithdrawalWithOriginalRecovery(){
    var register=register();var input=deviceInput(register,Kind.SCANNER);var key=UUID.randomUUID();var first=hardware.register(key,input);assertEquals(first,hardware.register(key,input));
    fail("REGISTER_DEVICE_ALREADY_BOUND",()->hardware.register(UUID.randomUUID(),deviceInput(register,Kind.SCANNER)));
    assertEquals("HID_KEYBOARD",hardware.device(first.id()).transport());assertEquals("DECLARED_MANUAL_CHANNEL_ONLY",hardware.device(first.id()).scope());
    hardware.withdraw(UUID.randomUUID(),first.id(),0,new Reason("Retire scanner independently of trading gates"));assertEquals(first,hardware.register(key,input));
    fail("DEVICE_CODE_RESERVED",()->hardware.register(UUID.randomUUID(),input));var replacement=hardware.register(UUID.randomUUID(),deviceInput(register,Kind.SCANNER));assertNotEquals(first.id(),replacement.id());
    assertEquals(2,hardware.deviceHistory(first.id()).size());printer(register);assertEquals(3,hardware.devices(register).size());
  }
  @Test void ownedScannerReadsUseRealLiveBaseIdentityAndNeverPrepareOrPost(){
    var session=readySession();var scanner=hardware.register(UUID.randomUUID(),deviceInput(cash.session(session).registerId(),Kind.SCANNER)).id();int receipts=count("command_receipt"),audit=count("audit_event");
    var identity=hardware.resolve(scanner,new ScanInput(EAN,"EAN_13"));assertEquals(variant,identity.variantId());assertEquals(unit,identity.baseUnitId());assertEquals("DECLARED_SCANNER_BASE_IDENTITY_ONLY",identity.scope());
    assertEquals(receipts,count("command_receipt"));assertEquals(audit,count("audit_event"));assertEquals(0,count("pos_cash_preparation"));assertEquals(0,count("pos_cash_invoice"));
    as(reviewer,branch);assertThrows(AccessDeniedException.class,()->hardware.resolve(scanner,new ScanInput(EAN,"EAN_13")));as(user,branch);
    cash.stop(UUID.randomUUID(),session,0,new CashModels.Reason("Stop scanner use"));fail("CASH_SESSION_NOT_OPEN",()->hardware.resolve(scanner,new ScanInput(EAN,"EAN_13")));
  }
  @Test void scannerWithdrawalAndApplicableComplianceRemainIndependentFailClosedGates(){
    var session=readySession();var scanner=hardware.register(UUID.randomUUID(),deviceInput(cash.session(session).registerId(),Kind.SCANNER)).id();
    as(reviewer,otherBranch);classifications.withdraw(UUID.randomUUID(),classificationIds.get(otherBranch),1,new com.pos.compliance.application.ComplianceClassificationModels.Reason("Reclassify"));classification(otherBranch,com.pos.compliance.application.ComplianceClassificationModels.Applicability.APPLICABLE);as(user,branch);
    assertEquals("COMPLIANCE_PROFILE_CONTROLS_REQUIRED",assertThrows(CatalogException.class,()->hardware.resolve(scanner,new ScanInput(EAN,"EAN_13"))).code());
    hardware.withdraw(UUID.randomUUID(),scanner,0,new Reason("Withdrawal requires no working readiness"));fail("DEVICE_WITHDRAWN",()->hardware.resolve(scanner,new ScanInput(EAN,"EAN_13")));
    assertEquals(0,count("pos_cash_invoice"));
  }
  @Test void scannerRejectsFactorOneAlternateUnitThroughRealActiveCatalogOwners(){
    as(user,branch);var configured=configured(false,false);product=configured.getFirst();variant=configured.getLast();
    var alternate=catalog.createUnit(UUID.randomUUID(),new CatalogModels.UnitInput("ALT",CatalogModels.Dimension.COUNT,0,false)).id();
    catalog.setVariantUnit(variant,alternate,version(),UUID.randomUUID(),new CatalogModels.VariantUnitInput("1",true,true,false,"Factor one alternate"));
    catalog.assignDraftBarcode(variant,version(),UUID.randomUUID(),new CatalogModels.DraftBarcodeInput(alternate,"012345678905","UPC_A","Explicit alternate barcode"));
    prices.create(UUID.randomUUID(),new CatalogPriceModels.PriceScheduleInput(variant,unit,null,"100",false,FROM,null));prices.create(UUID.randomUUID(),new CatalogPriceModels.PriceScheduleInput(variant,alternate,null,"100",false,FROM,null));
    assignCurrentPolicy(policy);for(var b:List.of(branch,otherBranch))classification(b,com.pos.compliance.application.ComplianceClassificationModels.Applicability.NOT_APPLICABLE);as(user,branch);activate();var session=session();
    var scanner=hardware.register(UUID.randomUUID(),deviceInput(cash.session(session).registerId(),Kind.SCANNER)).id();fail("SCANNER_ALTERNATE_UNIT_UNSUPPORTED",()->hardware.resolve(scanner,new ScanInput("012345678905","UPC_A")));assertEquals(0,count("pos_cash_invoice"));
  }
  @Test void originalPrintJobIsUniqueAndExactSourcePinnedWithoutChangingTheSale(){
    var sale=sold();var device=printer(sale.register());assertEquals("notRequested",hardware.discover(sale.invoice()).state());var key=UUID.randomUUID();var input=new PrintInput(device,"Original receipt");
    var first=hardware.request(key,sale.invoice(),0,input);assertEquals(first,hardware.request(key,sale.invoice(),0,input));fail("ORIGINAL_PRINT_JOB_EXISTS",()->hardware.request(UUID.randomUUID(),sale.invoice(),0,input));
    assertEquals("jobs",hardware.discover(sale.invoice()).state());var job=hardware.job(first.id());assertEquals(0,job.copyNumber());assertEquals(0,job.attemptCount());assertNull(job.handoffId());assertEquals(sales.receipt(sale.invoice()).digest(),job.receiptDigest());
    fail("PRINT_HANDOFF_REQUIRED",()->hardware.artifact(job.id()));assertEquals(1,count("pos_cash_invoice"));assertEquals("8",stock.balance(location,variant).onHand());assertEquals(1,hardware.jobHistory(job.id()).size());assertEquals(1,hardware.deviceHistory(device).size());
  }
  @Test void handoffIsDurablyUncertainAndOnlyOriginalCommandRecoveryCanRepeatIt(){
    var sale=sold();var device=printer(sale.register());var id=printJob(sale,device);var key=UUID.randomUUID();var result=hardware.handoff(key,id,0,printReason());var attempt=hardware.job(id).handoffId();
    assertEquals("DELIVERY_UNCERTAIN",result.status());assertNotNull(attempt);assertEquals(result,hardware.handoff(key,id,0,printReason()));assertEquals(attempt,hardware.job(id).handoffId());assertEquals(1,hardware.job(id).attemptCount());
    fail("VERSION_MISMATCH",()->hardware.handoff(UUID.randomUUID(),id,0,printReason()));fail("PRINT_DELIVERY_UNCERTAIN",()->hardware.handoff(UUID.randomUUID(),id,1,printReason()));
    assertThrows(LocalCommandExecutor.IdempotencyConflictException.class,()->hardware.handoff(key,id,0,new Reason("Changed reason")));
    var artifact=hardware.artifact(id);assertEquals("236.00",artifact.receipt().path("gross").asText());assertEquals("64.00",artifact.receipt().path("change").asText());assertEquals("BROWSER_HANDOFF_ONLY_NOT_PHYSICAL_OUTPUT",artifact.deliveryEvidence());assertEquals(2,hardware.jobHistory(id).size());
  }
  @Test void originalRecoveryAndFrozenArtifactSurviveStopTaxSuspensionAndDeviceWithdrawal(){
    var sale=sold();var device=printer(sale.register());var requestKey=UUID.randomUUID();var request=new PrintInput(device,"Original receipt");var created=hardware.request(requestKey,sale.invoice(),0,request);var handoffKey=UUID.randomUUID();var handed=hardware.handoff(handoffKey,created.id(),0,printReason());var artifact=hardware.artifact(created.id());
    cash.stop(UUID.randomUUID(),sale.session(),0,new CashModels.Reason("Stop after committed sale"));as(reviewer,branch);policies.suspend(UUID.randomUUID(),policy,1,new TaxPolicyModels.Reason("Suspend after committed sale"));as(user,branch);hardware.withdraw(UUID.randomUUID(),device,0,new Reason("Retire possible-output device"));
    jdbc.sql("update business set name='Changed merchant' where id=?").param(tenant).update();assertEquals(created,hardware.request(requestKey,sale.invoice(),0,request));assertEquals(handed,hardware.handoff(handoffKey,created.id(),0,printReason()));assertEquals(artifact,hardware.artifact(created.id()));
    assertEquals(1,count("pos_cash_invoice"));assertEquals(1,count("inventory_sale_issue"));assertEquals(1,count("pos_cash_sale_movement"));
    jdbc.sql("delete from access_role_permission where role_id=? and permission_code='hardware.print.request'").param(role).update();assertThrows(AccessDeniedException.class,()->hardware.request(requestKey,sale.invoice(),0,request));
    jdbc.sql("delete from access_role_permission where role_id=? and permission_code='hardware.print.handoff'").param(role).update();assertThrows(AccessDeniedException.class,()->hardware.handoff(handoffKey,created.id(),0,printReason()));assertEquals(artifact,hardware.artifact(created.id()));
  }
  @Test void uncertainOriginalRequiresReviewedVersionAndExplicitCopyAcknowledgement(){
    var sale=sold();var device=printer(sale.register());var root=printJob(sale,device);hardware.handoff(UUID.randomUUID(),root,0,printReason());
    fail("UNCERTAIN_DELIVERY_ACKNOWLEDGEMENT_REQUIRED",()->hardware.copy(UUID.randomUUID(),root,1,new CopyInput(device,false,"Copy")));
    fail("VERSION_MISMATCH",()->hardware.copy(UUID.randomUUID(),root,0,new CopyInput(device,true,"Copy")));
    var key=UUID.randomUUID();var input=new CopyInput(device,true,"Inspected uncertain original; request labelled copy");var copy=hardware.copy(key,root,1,input);assertEquals(copy,hardware.copy(key,root,1,input));assertEquals(1,copy.copyNumber());
    var row=hardware.job(copy.id());assertTrue(row.uncertainAcknowledged());assertEquals(1L,row.observedOriginalVersion());assertEquals(root,row.originalJobId());hardware.handoff(UUID.randomUUID(),copy.id(),0,printReason());assertEquals(1,hardware.artifact(copy.id()).copyNumber());assertEquals("COPY 1",hardware.artifact(copy.id()).copyLabel());
    fail("ORIGINAL_PRINT_JOB_REQUIRED",()->hardware.copy(UUID.randomUUID(),copy.id(),1,new CopyInput(device,true,"Copy of copy")));assertEquals(2,hardware.discover(sale.invoice()).jobs().size());assertEquals(1,count("pos_cash_invoice"));
  }
  @Test void queuedJobCannotRerouteSilentlyAndWithdrawnTargetNeedsAnExplicitNewCopy(){
    var sale=sold();var device=printer(sale.register());var root=printJob(sale,device);hardware.withdraw(UUID.randomUUID(),device,0,new Reason("Unplugged before handoff"));
    fail("DEVICE_WITHDRAWN",()->hardware.handoff(UUID.randomUUID(),root,0,printReason()));assertEquals("QUEUED",hardware.job(root).state());assertEquals(0,hardware.job(root).attemptCount());
    var replacement=printer(sale.register());var copy=hardware.copy(UUID.randomUUID(),root,0,new CopyInput(replacement,false,"Explicit replacement copy"));assertEquals(1,copy.copyNumber());hardware.handoff(UUID.randomUUID(),copy.id(),0,printReason());assertEquals(replacement,hardware.job(copy.id()).deviceId());assertEquals(device,hardware.job(root).deviceId());
  }
  @Test void receiptAndDeviceScopesNeverExpandSourceAccessOrCurrentPermissions(){
    var sale=sold();var device=printer(sale.register());var root=printJob(sale,device);var other=register();var wrong=printer(other);
    fail("DEVICE_REGISTER_MISMATCH",()->hardware.copy(UUID.randomUUID(),root,0,new CopyInput(wrong,false,"Wrong till")));
    as(user,otherBranch);fail("PRINT_JOB_NOT_FOUND",()->hardware.job(root));fail("HARDWARE_DEVICE_NOT_FOUND",()->hardware.device(device));as(user,branch);
    jdbc.sql("delete from access_role_permission where role_id=? and permission_code='pos.cash.sales.read'").param(role).update();assertThrows(AccessDeniedException.class,()->hardware.job(root));assertThrows(AccessDeniedException.class,()->hardware.discover(sale.invoice()));
  }
  @Test void anotherAuthorizedTenantCannotReadDeviceJobOrReceiptDiscovery(){
    var sale=sold();var device=printer(sale.register());var job=printJob(sale,device);var t=UUID.randomUUID();var b=UUID.randomUUID();var r=UUID.randomUUID();
    jdbc.sql("insert into business(id,name) values (?,'Other tenant')").param(t).update();jdbc.sql("insert into branch(id,business_id,name) values (?,?,'Other branch')").params(b,t).update();
    jdbc.sql("insert into app_user_business(user_id,business_id,authorization_epoch) values (?,?,1)").params(user,t).update();jdbc.sql("insert into app_user_branch(user_id,branch_id) values (?,?)").params(user,b).update();
    jdbc.sql("insert into access_role(id,business_id,name,active,version) values (?,?,'Other scoped reader',true,0)").params(r,t).update();for(var code:List.of("hardware.devices.read","hardware.print.read","pos.cash.sales.read"))jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(r,code).update();
    jdbc.sql("insert into user_role_grant(id,user_id,role_id,scope_kind,branch_id,effective_from,reason,version) values (?,?,?,'ORGANIZATION',null,?,'Other tenant reader',0)").params(UUID.randomUUID(),user,r,FROM.atOffset(java.time.ZoneOffset.UTC)).update();
    authenticate(new com.pos.access.application.BrowserActor(user,t,b,"Other reader",1,List.of(),List.of()));fail("HARDWARE_DEVICE_NOT_FOUND",()->hardware.device(device));fail("PRINT_JOB_NOT_FOUND",()->hardware.job(job));fail("CASH_INVOICE_NOT_FOUND",()->hardware.discover(sale.invoice()));as(user,branch);
  }
  @Test void rollbackRestoresQueuedHandoffAndOriginalKeyCanRetryWithoutAnotherAttempt(){
    var sale=sold();var device=printer(sale.register());var root=printJob(sale,device);var key=UUID.randomUUID();int commands=count("command_receipt"),events=count("hw_event"),audit=count("audit_event"),outbox=count("outbox_event");
    new TransactionTemplate(transactions).executeWithoutResult(tx->{hardware.handoff(key,root,0,printReason());tx.setRollbackOnly();});assertEquals("QUEUED",hardware.job(root).state());assertEquals(commands,count("command_receipt"));assertEquals(events,count("hw_event"));assertEquals(audit,count("audit_event"));assertEquals(outbox,count("outbox_event"));
    hardware.handoff(key,root,0,printReason());assertEquals(1,hardware.job(root).attemptCount());assertEquals(2,hardware.jobHistory(root).size());assertEquals(1,count("pos_cash_invoice"));
  }
}
