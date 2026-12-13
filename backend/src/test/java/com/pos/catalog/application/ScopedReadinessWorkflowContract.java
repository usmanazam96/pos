package com.pos.catalog.application;

import static org.junit.jupiter.api.Assertions.*;
import com.pos.access.application.BrowserActor;
import com.pos.catalog.application.CatalogReadinessModels.*;
import com.pos.tax.application.*;
import com.pos.tax.domain.TaxPolicy.*;
import com.pos.compliance.application.*;
import com.pos.compliance.application.ComplianceClassificationModels.Applicability;
import com.pos.settings.application.*;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.support.TransactionTemplate;

abstract class ScopedReadinessWorkflowContract extends RealReadinessFixture {
  @Test void completeLiveTwoBranchApprovalsIssueCandidateBoundProofsAndEnableIdentityOnly(){
    approveCoverage();var candidate=lifecycle.activationCandidate(product);var issued=issue(Intent.ACTIVATE);var bundle=issuer.get(issued.id());
    assertEquals(candidate.configurationDigest(),bundle.configurationDigest());assertEquals(candidate.targetVersion(),bundle.targetVersion());assertEquals("CATALOG_READINESS_DECISIONS_ONLY",bundle.scope());
    assertEquals(2,count("catalog_readiness_decision"));assertEquals(4,count("catalog_readiness_pin"));
    transition("ACTIVATE");int audit=count("audit_event"),outbox=count("outbox_event");
    assertEquals(product,barcode().productId());as(user,otherBranch);assertEquals(product,barcode().productId());
    assertEquals(audit,count("audit_event"));assertEquals(outbox,count("outbox_event"));assertEquals(0,count("stock_movements"));
    assertEquals(bundle.taxDecisionId(),jdbc.sql("select tax_decision_id from catalog_lifecycle_event where tenant_id=? and product_id=?").params(tenant,product).query(UUID.class).single());
  }
  @Test void coverageAndPairedDecisionAreExplicitIndependentAndRequired(){
    denied("READINESS_COVERAGE_REQUIRED",()->transition("ACTIVATE"));var d=draftCoverage();
    denied("INDEPENDENT_READINESS_REVIEWER_REQUIRED",()->scopes.transition(UUID.randomUUID(),d,0,new Reason("Self review"),true));
    coverage=d;denied("READINESS_COVERAGE_REQUIRED",()->issue(Intent.ACTIVATE));as(reviewer,null);scopes.transition(UUID.randomUUID(),d,0,new Reason("Review"),true);as(user,null);
    denied("READINESS_DECISION_REQUIRED",()->transition("ACTIVATE"));assertEquals(0,count("catalog_readiness_decision"));assertEquals("DRAFT",lifecycle.state(product).status());
  }
  @Test void applicableOnAnyCoveredBranchBlocksEntirePairAndActivation(){
    as(reviewer,otherBranch);classifications.withdraw(UUID.randomUUID(),classificationIds.get(otherBranch),1,new ComplianceClassificationModels.Reason("Reclassify"));classification(otherBranch,Applicability.APPLICABLE);as(user,null);
    approveCoverage();int receipts=count("command_receipt"),audit=count("audit_event"),outbox=count("outbox_event");
    denied("COMPLIANCE_PROFILE_CONTROLS_REQUIRED",()->issue(Intent.ACTIVATE));assertEquals(0,count("catalog_readiness_decision"));assertEquals(0,count("catalog_readiness_bundle"));
    assertEquals(receipts,count("command_receipt"));assertEquals(audit,count("audit_event"));assertEquals(outbox,count("outbox_event"));denied("READINESS_DECISION_REQUIRED",()->transition("ACTIVATE"));
  }
  @Test void everyCoveredMembershipAndCurrentGrantAreRequiredForIssuanceAndUse(){
    activate();jdbc.sql("delete from app_user_branch where user_id=? and branch_id=?").params(user,otherBranch).update();assertThrows(AccessDeniedException.class,()->barcode());
    jdbc.sql("insert into app_user_branch(user_id,branch_id) values (?,?)").params(user,otherBranch).update();assertEquals(product,barcode().productId());
    jdbc.sql("delete from access_role_permission where role_id=? and permission_code='catalog.readiness.use'").param(role).update();assertThrows(AccessDeniedException.class,()->barcode());
  }
  @Test void selectedUncoveredBranchCannotBorrowReadiness(){
    activate();var b=UUID.randomUUID();jdbc.sql("insert into branch(id,business_id,name) values (?,?,'Uncovered')").params(b,tenant).update();jdbc.sql("insert into app_user_branch(user_id,branch_id) values (?,?)").params(user,b).update();as(user,b);denied("BRANCH_OUTSIDE_READINESS_COVERAGE",()->barcode());
  }
  @Test void livePolicySuspensionBlocksUseButWithdrawalAndOriginalRecoveryRemainAvailable(){
    approveCoverage();var key=UUID.randomUUID();long v=version();var input=new IssueInput(coverage,1L,Intent.ACTIVATE);var result=issuer.issue(key,product,v,input);var activationKey=UUID.randomUUID();var reason=new CatalogLifecycleModels.ReasonInput("Activate");var activation=lifecycle.transition(activationKey,product,v,"ACTIVATE",reason);
    as(reviewer,branch);policies.suspend(UUID.randomUUID(),policy,1,new TaxPolicyModels.Reason("Suspend source"));as(user,null);denied("TAX_POLICY_NOT_APPROVED",()->barcode());
    assertEquals(result,issuer.issue(key,product,v,input));assertEquals(activation,lifecycle.transition(activationKey,product,v,"ACTIVATE",reason));assertEquals("INACTIVE",transition("DEACTIVATE").status());
    scopes.transition(UUID.randomUUID(),coverage,1,new Reason("Withdraw declared coverage"),false);assertEquals(result,issuer.issue(key,product,v,input));
  }
  @Test void contextReplacementRequiresFreshExplicitDecisionAndNeverFallsBackToOldPins(){
    activate();as(reviewer,otherBranch);contexts.withdraw(UUID.randomUUID(),contextIds.get(otherBranch),1,new BranchContextModels.Reason("Replace context"));as(user,null);denied("BRANCH_CONTEXT_REQUIRED",()->barcode());
    as(user,otherBranch);var d=contexts.create(UUID.randomUUID(),new BranchContextModels.Input("XX-REGION","PKR",2,FROM,UNTIL,REVIEW,"authority","replacement evidence","Replace context"));as(reviewer,otherBranch);contexts.approve(UUID.randomUUID(),d.id(),0,new BranchContextModels.Reason("Review replacement"));as(user,null);
    denied("TAX_READINESS_SOURCE_CHANGED",()->barcode());issue(Intent.CURRENT);assertEquals(product,barcode().productId());
  }
  @Test void classificationWithdrawalAndCatalogFingerprintDriftInvalidateLiveReadiness(){
    activate();as(reviewer,otherBranch);classifications.withdraw(UUID.randomUUID(),classificationIds.get(otherBranch),1,new ComplianceClassificationModels.Reason("Withdraw classification"));as(user,null);denied("COMPLIANCE_CLASSIFICATION_REQUIRED",()->barcode());
    classification(otherBranch,Applicability.NOT_APPLICABLE);as(user,null);denied("COMPLIANCE_READINESS_SOURCE_CHANGED",()->barcode());issue(Intent.CURRENT);assertEquals(product,barcode().productId());
    catalog.updateCategory(category,0,UUID.randomUUID(),new CatalogModels.CategoryInput("Changed category",null,"Review needed"));denied("TAX_ASSIGNMENT_CATALOG_CHANGED",()->barcode());
  }
  @Test void candidateRevisionCannotBeReusedForReactivationOrNewIdentifierPublication(){
    activate();transition("DEACTIVATE");denied("READINESS_DECISION_REQUIRED",()->transition("REACTIVATE"));issue(Intent.REACTIVATE);transition("REACTIVATE");assertEquals(product,barcode().productId());
    int reservations=count("catalog_draft_barcode");denied("READINESS_DECISION_REQUIRED",()->lifecycle.publish(UUID.randomUUID(),product,version(),new CatalogLifecycleModels.PublishInput(variant,unit,"9780201379624","EAN_13","New label")));assertEquals(reservations,count("catalog_draft_barcode"));
  }
  @Test void outerRollbackLeavesNoHalfPairReceiptOrEvidence(){
    approveCoverage();int receipts=count("command_receipt"),audit=count("audit_event"),outbox=count("outbox_event");new TransactionTemplate(transactions).executeWithoutResult(tx->{issue(Intent.ACTIVATE);assertEquals(2,count("catalog_readiness_decision"));tx.setRollbackOnly();});
    assertEquals(0,count("catalog_readiness_decision"));assertEquals(0,count("catalog_readiness_bundle"));assertEquals(0,count("catalog_readiness_pin"));assertEquals(receipts,count("command_receipt"));assertEquals(audit,count("audit_event"));assertEquals(outbox,count("outbox_event"));
  }
  @Test void foreignTenantAndOverlappingCoverageCannotSupplyProofs(){
    approveCoverage();var d=draftCoverage();as(reviewer,null);denied("READINESS_COVERAGE_OVERLAP",()->scopes.transition(UUID.randomUUID(),d,0,new Reason("Overlapping scope"),true));
    as(user,null);var foreign=UUID.randomUUID();denied("NOT_FOUND",()->issuer.issue(UUID.randomUUID(),product,version(),new IssueInput(foreign,1L,Intent.ACTIVATE)));
    assertThrows(AccessDeniedException.class,()->new TransactionTemplate(transactions).execute(tx->scopes.require(new CatalogTradingReadiness.Subject(UUID.randomUUID(),product,version()+1,"0".repeat(64),Instant.now()),"TAX")));
  }
  @Test void explicitDisabledPolicyStillNeedsReviewedAssignmentsAndCanBindIdentity(){
    as(user,branch);var p=policies.create(UUID.randomUUID(),new TaxPolicyModels.Input("XX-REGION","DISABLED","PKR",Mode.DISABLED,Basis.EXCLUSIVE,2,RoundingMode.HALF_UP,null,null,null,FROM,UNTIL,"authority","Explicit disabled tax"));as(reviewer,branch);policies.approve(UUID.randomUUID(),p.id(),0,new TaxPolicyModels.Reason("Independent review"));
    for(var b:List.of(branch,otherBranch)){
      as(reviewer,b);assignments.withdraw(UUID.randomUUID(),assignmentIds.get(b),1,new TaxPolicyModels.Reason("Replace with explicit disabled policy"));as(user,b);var a=assignments.create(UUID.randomUUID(),new TaxAssignmentModels.Input(product,p.id(),version(),1L,FROM,UNTIL,"disabled evidence","Explicit assignment"));as(reviewer,b);assignments.approve(UUID.randomUUID(),a.id(),0,new TaxPolicyModels.Reason("Independent review"));
    }
    as(user,null);activate();assertEquals(product,barcode().productId());
  }
  @Test void missingAssignmentOnAnyBranchBlocksUseAndExpiredReviewCannotBeBorrowed(){
    activate();as(reviewer,otherBranch);assignments.withdraw(UUID.randomUUID(),assignmentIds.get(otherBranch),1,new TaxPolicyModels.Reason("Withdraw applicability"));as(user,null);denied("TAX_ASSIGNMENT_REQUIRED",()->barcode());
    var b=jdbc.sql("select id from catalog_readiness_bundle where tenant_id=?").param(tenant).query(UUID.class).single();var source=issuer.get(b);
    denied("READINESS_COVERAGE_REVIEW_EXPIRED",()->new TransactionTemplate(transactions).execute(tx->scopes.require(new CatalogTradingReadiness.Subject(tenant,product,source.targetVersion(),source.configurationDigest(),REVIEW),"TAX")));
  }

}
