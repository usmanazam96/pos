package com.pos.catalog.application;
import static org.junit.jupiter.api.Assertions.*;
import com.pos.inventory.application.*;
import com.pos.inventory.application.OperationalEligibilityModels.*;
import com.pos.platform.api.SetupException;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.support.TransactionTemplate;

abstract class OperationalEligibilityWorkflowContract extends ScopedReadinessWorkflowContract {
  @Autowired protected OperationalEligibilityService eligibility;
  @Autowired protected LocationService locations;
  @Autowired protected OpeningStockService openings;
  @Autowired protected OpeningPostingService stock;
  protected UUID location;
  @BeforeEach void inventoryGrants(){
    var permissions=new ArrayList<>(List.of("inventory.locations.manage","inventory.adjust.policy.manage","inventory.adjust.approve","inventory.adjust.post","inventory.cost.read","inventory.read","inventory.history.read"));
    for(var v:List.of("read","manage","approve","withdraw"))permissions.add("inventory.eligibility."+v);
    for(var v:List.of("read","use"))permissions.add("inventory.availability."+v);
    for(var permission:permissions)jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(role,permission).update();
    as(user,branch);location=locations.create(UUID.randomUUID(),new LocationModels.Input("SALE","Sale floor",LocationModels.Type.SELLABLE,"Explicit location")).id();stock.configure(UUID.randomUUID(),new OpeningPostingModels.PolicyInput("1000","Opening ceiling"));as(user,null);
  }
  protected void prepare(){activate();postOpening(location,"10");as(user,branch);}
  protected void postOpening(UUID l,String quantity){as(user,branch);var source=openings.propose(UUID.randomUUID(),new OpeningStockModels.Input(l,variant,quantity,"0","count/evidence","Known untracked opening"));as(reviewer,branch);openings.approve(UUID.randomUUID(),source.id(),0,new OpeningStockModels.ApprovalInput("Independent count review"));stock.post(UUID.randomUUID(),source.id(),1,new OpeningPostingModels.PostInput("Post approved count"));as(user,branch);}
  protected Input eligibilityInput(){return new Input(UNTIL,REVIEW,"stock safety authority","stock suitability evidence","Untracked opening stock reviewed for operational use");}
  protected long poolVersion(){return stock.balance(location,variant).version();}
  protected Result draftEligibility(){return eligibility.create(UUID.randomUUID(),location,variant,poolVersion(),eligibilityInput());}
  protected Result approveEligibility(){var d=draftEligibility();as(reviewer,branch);var result=eligibility.transition(UUID.randomUUID(),d.id(),0,new Reason("Independent stock suitability review"),true);as(user,branch);return result;}
  @Test void reconciledPhysicalStockNeedsIndependentEligibilityAndReadsHaveNoSideEffects(){
    prepare();var unknown=eligibility.read(location,variant);assertEquals("10",unknown.physicalOnHand());assertNull(unknown.availableToSell());assertEquals("UNKNOWN",unknown.status());assertTrue(unknown.reasonCodes().contains("ELIGIBILITY_REVIEW_REQUIRED"));
    var d=draftEligibility();assertEquals("INDEPENDENT_ELIGIBILITY_REVIEWER_REQUIRED",assertThrows(SetupException.class,()->eligibility.transition(UUID.randomUUID(),d.id(),0,new Reason("Self review"),true)).code());as(reviewer,branch);eligibility.transition(UUID.randomUUID(),d.id(),0,new Reason("Independent review"),true);as(user,branch);
    int audit=count("audit_event"),receipts=count("command_receipt"),outbox=count("outbox_event");var a=eligibility.read(location,variant);assertEquals("AVAILABLE",a.status());assertEquals("10",a.eligibleOnHand());assertEquals("10",a.availableToSell());assertEquals("0",a.activeCommitments());assertNull(a.confirmedIncoming());assertNull(a.projectedAvailable());assertEquals(REVIEW,a.validUntil());assertNotNull(a.taxDecisionId());assertNotNull(a.complianceDecisionId());assertEquals(audit,count("audit_event"));assertEquals(receipts,count("command_receipt"));assertEquals(outbox,count("outbox_event"));assertEquals(1,count("stock_movements"));
  }
  @Test void writeGuardRequiresTransactionExactPrecisionAndSufficientCurrentStock(){
    prepare();approveEligibility();assertThrows(org.springframework.transaction.IllegalTransactionStateException.class,()->eligibility.requireAvailable(location,variant,"1"));var tx=new TransactionTemplate(transactions);assertEquals("10",tx.execute(s->eligibility.requireAvailable(location,variant,"10")).availableToSell());assertEquals("INSUFFICIENT_AVAILABLE",assertThrows(SetupException.class,()->tx.execute(s->eligibility.requireAvailable(location,variant,"11"))).code());for(var quantity:List.of("0","-1","1.5","1e1"))assertEquals("INVALID_BASE_QUANTITY",assertThrows(SetupException.class,()->tx.execute(s->eligibility.requireAvailable(location,variant,quantity))).code());assertEquals("10",stock.balance(location,variant).onHand());
  }
  @Test void newStockInvalidatesReviewAndRequiresExplicitWithdrawalAndReview(){
    prepare();var r=approveEligibility();postOpening(location,"2");var a=eligibility.read(location,variant);assertEquals("12",a.physicalOnHand());assertEquals("10",a.availableToSell());assertTrue(a.reasonCodes().contains("UNREVIEWED_INBOUND"));var d=draftEligibility();as(reviewer,branch);assertEquals("ELIGIBILITY_REVIEW_EXISTS",assertThrows(SetupException.class,()->eligibility.transition(UUID.randomUUID(),d.id(),0,new Reason("Review newer stock"),true)).code());eligibility.transition(UUID.randomUUID(),r.id(),1,new Reason("Retire old watermark"),false);eligibility.transition(UUID.randomUUID(),d.id(),0,new Reason("Review new stock"),true);assertEquals("12",eligibility.read(location,variant).availableToSell());
  }
  @Test void quarantineAndMissingPoolsNeverMasqueradeAsSellableOrKnownZero(){
    prepare();var empty=locations.create(UUID.randomUUID(),new LocationModels.Input("EMPTY","Empty floor",LocationModels.Type.SELLABLE,"Uninitialized stock")).id();assertNull(eligibility.read(empty,variant).physicalOnHand());assertEquals("UNKNOWN",eligibility.read(empty,variant).status());var q=locations.create(UUID.randomUUID(),new LocationModels.Input("HOLD","Quarantine",LocationModels.Type.QUARANTINE,"Physical hold")).id();postOpening(q,"3");var a=eligibility.read(q,variant);assertEquals("3",a.physicalOnHand());assertEquals("0",a.eligibleOnHand());assertEquals("BLOCKED",a.status());assertEquals("LOCATION_NOT_SELLABLE",assertThrows(SetupException.class,()->eligibility.create(UUID.randomUUID(),q,variant,1,eligibilityInput())).code());
  }
  @Test void suspendedTaxAndApplicableComplianceCannotBorrowStockApproval(){
    prepare();approveEligibility();as(reviewer,otherBranch);classifications.withdraw(UUID.randomUUID(),classificationIds.get(otherBranch),1,new com.pos.compliance.application.ComplianceClassificationModels.Reason("Reclassify"));classification(otherBranch,com.pos.compliance.application.ComplianceClassificationModels.Applicability.APPLICABLE);as(user,branch);assertEquals("COMPLIANCE_PROFILE_CONTROLS_REQUIRED",assertThrows(SetupException.class,()->eligibility.read(location,variant)).code());assertEquals("10",stock.balance(location,variant).onHand());assertEquals("COMPLIANCE_PROFILE_CONTROLS_REQUIRED",assertThrows(SetupException.class,()->new TransactionTemplate(transactions).execute(s->eligibility.requireAvailable(location,variant,"1"))).code());
  }
  @Test void withdrawalAndOriginalRecoveryDoNotDependOnCurrentTradingReadiness(){
    prepare();var key=UUID.randomUUID();long v=poolVersion();var d=eligibility.create(key,location,variant,v,eligibilityInput());as(reviewer,branch);var approvalKey=UUID.randomUUID();var reason=new Reason("Independent review");var approved=eligibility.transition(approvalKey,d.id(),0,reason,true);policies.suspend(UUID.randomUUID(),policy,1,new com.pos.tax.application.TaxPolicyModels.Reason("Suspend policy"));eligibility.transition(UUID.randomUUID(),d.id(),1,new Reason("Safety withdrawal"),false);assertEquals(approved,eligibility.transition(approvalKey,d.id(),0,reason,true));as(user,branch);assertEquals(d,eligibility.create(key,location,variant,v,eligibilityInput()));assertEquals("TAX_POLICY_NOT_APPROVED",assertThrows(SetupException.class,()->eligibility.read(location,variant)).code());assertEquals(List.of("DRAFTED","APPROVED","WITHDRAWN"),eligibility.history(d.id()).stream().map(Event::action).toList());
  }
  @Test void branchAndPermissionLossProtectReadsCommandsAndRecovery(){
    prepare();var d=draftEligibility();as(user,otherBranch);assertEquals("NOT_FOUND",assertThrows(SetupException.class,()->eligibility.get(d.id())).code());assertEquals("LOCATION_NOT_FOUND",assertThrows(SetupException.class,()->eligibility.read(location,variant)).code());as(user,branch);jdbc.sql("delete from access_role_permission where role_id=? and permission_code='inventory.availability.read'").param(role).update();assertThrows(AccessDeniedException.class,()->eligibility.read(location,variant));
  }
  @Test void staleReviewOuterRollbackAndExpiredSourceDoNotCreateAuthority(){
    prepare();var d=draftEligibility();postOpening(location,"1");as(reviewer,branch);eligibility.transition(UUID.randomUUID(),d.id(),0,new Reason("Review captured receipts only"),true);assertEquals("10",eligibility.read(location,variant).availableToSell());as(user,branch);int sources=count("inventory_eligibility_review"),events=count("inventory_eligibility_event"),audit=count("audit_event"),receipts=count("command_receipt");new TransactionTemplate(transactions).executeWithoutResult(tx->{draftEligibility();tx.setRollbackOnly();});assertEquals(sources,count("inventory_eligibility_review"));assertEquals(events,count("inventory_eligibility_event"));assertEquals(audit,count("audit_event"));assertEquals(receipts,count("command_receipt"));assertEquals("ELIGIBILITY_REVIEW_EXPIRED",assertThrows(SetupException.class,()->eligibility.create(UUID.randomUUID(),location,variant,poolVersion(),new Input(FROM,FROM,"authority","evidence","Expired"))).code());
  }
}
