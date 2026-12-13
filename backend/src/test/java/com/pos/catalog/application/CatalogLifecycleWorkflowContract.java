package com.pos.catalog.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.pos.access.application.BrowserActor;
import com.pos.catalog.application.CatalogLifecycleModels.*;
import com.pos.catalog.application.CatalogTradingReadiness.*;
import com.pos.platform.idempotency.LocalCommandExecutor.IdempotencyConflictException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

/** Successful decisions are test-only substitutes for real owners; production bindings always deny. */
abstract class CatalogLifecycleWorkflowContract extends CatalogLifecycleFixture {
  @MockitoBean protected TaxOwner tax;
  @MockitoBean protected ComplianceOwner compliance;
  @BeforeEach void owners() {
    stubTax(call -> proof(call.getArgument(0)));
    stubCompliance(call -> proof(call.getArgument(0)));
  }
  protected void stubTax(org.mockito.stubbing.Answer<Proof> answer) { doAnswer(answer).when(tax).requireReady(any()); }
  protected void stubCompliance(org.mockito.stubbing.Answer<Proof> answer) { doAnswer(answer).when(compliance).requireReady(any()); }
  protected Proof proof(Subject s) { return new Proof(s.tenantId(),s.productId(),s.activationVersion(),s.configurationDigest(),UUID.randomUUID(),0,s.at().minusSeconds(1),s.at().plusSeconds(3600)); }
  @Test void reviewSnapshotIsTheActualActivationPreimageAndNeverCallsApprovalOwners() {
    clearInvocations(tax,compliance);
    var candidate = lifecycle.activationCandidate(product);
    assertEquals(version()+1,candidate.targetVersion()); assertEquals("CATALOG_ACTIVATION_REVIEW_ONLY",candidate.scope());
    assertEquals("0",candidate.prices().getFirst().unitPrice());
    assertEquals("1",candidate.variants().getFirst().saleUnits().getFirst().baseFactor());
    assertEquals(0,count("catalog_lifecycle_event")); assertEquals(0,count("catalog_identifier_period"));
    verifyNoInteractions(tax,compliance);
    stubTax(call -> { Subject subject = call.getArgument(0);
      assertEquals(candidate.configurationDigest(),subject.configurationDigest());
      assertEquals(candidate.targetVersion(),subject.activationVersion()); return proof(subject); });
    transition("ACTIVATE");
    assertEquals("INVALID_PRODUCT_STATE",assertThrows(CatalogException.class, () -> lifecycle.activationCandidate(product)).code());
    transition("DEACTIVATE");
    assertEquals(version()+1,lifecycle.activationCandidate(product).targetVersion());
  }
  @Test void reviewSnapshotRequiresBothLiveManageGrantsAndHidesForeignProducts() {
    assertEquals("NOT_FOUND",assertThrows(CatalogException.class, () -> lifecycle.activationCandidate(UUID.randomUUID())).code());
    jdbc.sql("delete from access_role_permission where role_id=? and permission_code='barcode.manage'").param(role).update();
    assertThrows(AccessDeniedException.class, () -> lifecycle.activationCandidate(product));
  }
  @Test void activatesAndResolvesSkuAndBarcodeWithOriginalReceiptRecoveryAndAtomicEvidence() {
    var key = UUID.randomUUID(); var before = version(); var audit = count("audit_event"); var commands = count("command_receipt");
    var input = new ReasonInput("Reviewed activation"); var result = lifecycle.transition(key,product,before,"ACTIVATE",input);
    assertEquals("ACTIVE",result.status()); assertEquals(before + 1,result.version());
    assertEquals(result,lifecycle.transition(key,product,before,"ACTIVATE",input));
    assertEquals("ACTIVE",catalog.variant(variant).status()); assertEquals(1,catalog.variant(variant).version());
    assertEquals("ACTIVE",catalog.draftBarcodes(variant).items().getFirst().status());
    var resolved = barcode(); assertEquals(variant,resolved.variantId()); assertEquals(unit,resolved.unitId()); assertEquals("1",resolved.baseFactor());
    assertEquals("CATALOG_IDENTITY_ONLY",resolved.scope()); assertNotNull(resolved.validUntil());
    assertEquals(variant,lifecycle.resolve(new ResolveInput(sku(),null,null)).variantId());
    assertEquals(audit + 1,count("audit_event")); assertEquals(audit + 1,count("outbox_event")); assertEquals(commands + 1,count("command_receipt"));
    assertEquals(1,count("catalog_lifecycle_event")); assertEquals(1,count("catalog_identifier_period"));
    assertThrows(IdempotencyConflictException.class, () -> lifecycle.transition(key,product,before,"ACTIVATE",new ReasonInput("Changed")));
  }
  @Test void deactivationClosesPeriodsReactivationRechecksAndDiscontinuationIsTerminal() {
    transition("ACTIVATE"); var first = barcode().periodId();
    transition("DEACTIVATE"); assertEquals("INACTIVE",lifecycle.state(product).status()); assertNotNull(lifecycle.identifier(first).validUntil());
    assertThrows(CatalogException.class,this::barcode);
    transition("REACTIVATE"); var second = barcode().periodId(); assertNotEquals(first,second);
    assertFalse(lifecycle.identifier(second).validFrom().isBefore(lifecycle.identifier(first).validUntil()));
    transition("DISCONTINUE"); assertEquals("DISCONTINUED",catalog.variant(variant).status());
    assertEquals("INVALID_PRODUCT_STATE",assertThrows(CatalogException.class, () -> transition("REACTIVATE")).code());
  }
  @Test void retirementWithdrawsPermanentlyReservedIdentityAndCannotRecycleEquivalentScannerForm() {
    transition("ACTIVATE"); var published = lifecycle.publish(UUID.randomUUID(),product,version(),
        new PublishInput(variant,unit,"036000291452","UPC_A","New reviewed label")); assertEquals("ACTIVE",published.status());
    var resolved = lifecycle.resolve(new ResolveInput(null,"0036000291452","EAN_13"));
    var key = UUID.randomUUID(); var version = version(); var reason = new ReasonInput("Withdraw old label");
    var retired = lifecycle.retire(key,product,resolved.periodId(),version,reason);
    assertEquals(retired,lifecycle.retire(key,product,resolved.periodId(),version,reason));
    assertNotNull(lifecycle.identifier(resolved.periodId()).validUntil());
    assertEquals("RETIRED",catalog.lookupDraftBarcode(new CatalogService.BarcodeValidationInput("036000291452","UPC_A")).assignment().status());
    assertThrows(CatalogException.class, () -> lifecycle.resolve(new ResolveInput(null,"036000291452","UPC_A")));
    assertEquals("BARCODE_ALREADY_RESERVED",assertThrows(CatalogException.class, () -> lifecycle.publish(UUID.randomUUID(),product,version(),
        new PublishInput(variant,unit,"0036000291452","EAN_13","Cannot recycle"))).code());
  }
  @Test void missingWrongRevisionExpiredOrWrongTenantOwnerDecisionsNeverActivate() {
    var audit = count("audit_event");
    doReturn(null).when(tax).requireReady(any());
    assertEquals("TAX_ACTIVATION_NOT_READY",assertThrows(CatalogException.class, () -> transition("ACTIVATE")).code());
    stubTax(call -> { var s = (Subject)call.getArgument(0); return new Proof(UUID.randomUUID(),s.productId(),s.activationVersion(),s.configurationDigest(),UUID.randomUUID(),0,s.at(),null); });
    assertEquals("TAX_ACTIVATION_NOT_READY",assertThrows(CatalogException.class, () -> transition("ACTIVATE")).code());
    stubTax(call -> { var s = (Subject)call.getArgument(0); return new Proof(s.tenantId(),s.productId(),s.activationVersion()+1,s.configurationDigest(),UUID.randomUUID(),0,s.at(),null); });
    assertEquals("TAX_ACTIVATION_NOT_READY",assertThrows(CatalogException.class, () -> transition("ACTIVATE")).code());
    stubTax(call -> proof(call.getArgument(0)));
    stubCompliance(call -> { var s = (Subject)call.getArgument(0); return new Proof(s.tenantId(),s.productId(),s.activationVersion(),s.configurationDigest(),UUID.randomUUID(),0,s.at().minusSeconds(1),s.at()); });
    assertEquals("COMPLIANCE_ACTIVATION_NOT_READY",assertThrows(CatalogException.class, () -> transition("ACTIVATE")).code());
    assertEquals("DRAFT",lifecycle.state(product).status()); assertEquals(0,count("catalog_identifier_period")); assertEquals(audit,count("audit_event"));
  }
  @Test void liveReadinessIsRecheckedForResolutionAndReactivationButNeverBlocksSafetyWithdrawalOrReceiptRecovery() {
    var key = UUID.randomUUID(); var originalVersion = version(); var input = new ReasonInput("First activation");
    var original = lifecycle.transition(key,product,originalVersion,"ACTIVATE",input); var period = barcode().periodId();
    doThrow(new CatalogException("TAX_ACTIVATION_OWNER_REQUIRED",409)).when(tax).requireReady(any());
    assertThrows(CatalogException.class,this::barcode);
    assertEquals(original,lifecycle.transition(key,product,originalVersion,"ACTIVATE",input));
    clearInvocations(tax,compliance);
    assertEquals(period,lifecycle.inspect(new CatalogService.BarcodeValidationInput(EAN,"EAN_13")).id());
    lifecycle.retire(UUID.randomUUID(),product,period,version(),new ReasonInput("Safety retirement")); transition("DEACTIVATE");
    verifyNoInteractions(tax,compliance);
    assertEquals("TAX_ACTIVATION_OWNER_REQUIRED",assertThrows(CatalogException.class, () -> transition("REACTIVATE")).code());
    assertEquals("INACTIVE",lifecycle.state(product).status());
  }
  @Test void missingPriceUnsupportedTrackingAndStaleVersionFailClosed() {
    var other = configured(false,false); var otherVersion = catalog.product(other.getFirst()).version();
    assertEquals("ACTIVE_DEFAULT_PRICE_REQUIRED",assertThrows(CatalogException.class, () -> lifecycle.transition(UUID.randomUUID(),other.getFirst(),otherVersion,"ACTIVATE",new ReasonInput("No price"))).code());
    assertEquals("VERSION_MISMATCH",assertThrows(CatalogException.class, () -> lifecycle.transition(UUID.randomUUID(),product,version()-1,"ACTIVATE",new ReasonInput("Stale"))).code());
    catalog.setVariantTracking(variant,version(),UUID.randomUUID(),new CatalogModels.VariantTrackingInput(
        com.pos.catalog.domain.TrackingPolicy.BaseKind.PIECE,com.pos.catalog.domain.TrackingPolicy.TrackingMode.SERIAL,false,null,0,30,false,"Unsupported tracked activation"));
    assertEquals("UNSUPPORTED_ACTIVATION_TRACKING",assertThrows(CatalogException.class, () -> transition("ACTIVATE")).code());
  }
  @Test void alreadyInactiveAssignmentCanBePermanentlyWithdrawnWithoutReopeningOrReapprovingTax() {
    transition("ACTIVATE"); var first = barcode().periodId(); transition("DEACTIVATE"); var closed = lifecycle.identifier(first).validUntil();
    doThrow(new CatalogException("TAX_ACTIVATION_OWNER_REQUIRED",409)).when(tax).requireReady(any());
    var retired = lifecycle.retire(UUID.randomUUID(),product,first,version(),new ReasonInput("Permanent safety withdrawal"));
    assertEquals("INACTIVE",retired.status()); assertEquals(closed,lifecycle.identifier(first).validUntil());
    assertEquals("RETIRED",catalog.lookupDraftBarcode(new CatalogService.BarcodeValidationInput(EAN,"EAN_13")).assignment().status());
  }
  @Test void masterDeactivationAndCurrentGrantRevocationBlockResolutionAndReplay() {
    var key = UUID.randomUUID(); var v = version(); var input = new ReasonInput("Activate"); lifecycle.transition(key,product,v,"ACTIVATE",input);
    catalog.setMasterStatus(CatalogModels.Kind.UNIT,unit,0,UUID.randomUUID(),new CatalogModels.MasterStatusInput(false,"Withdraw unit"));
    assertThrows(CatalogException.class,this::barcode);
    jdbc.sql("delete from access_role_permission where role_id = ? and permission_code = 'barcode.manage'").param(role).update();
    assertThrows(AccessDeniedException.class, () -> lifecycle.transition(key,product,v,"ACTIVATE",input));
  }
  @Test void resolutionExpiresNoLaterThanItsCurrentDefaultPrice() {
    var other = configured(false,false); var v = catalog.product(other.getFirst()).version();
    var end = java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS).plusSeconds(600);
    prices.create(UUID.randomUUID(),new CatalogPriceModels.PriceScheduleInput(other.getLast(),unit,null,"0",false,
        java.time.Instant.parse("2020-01-01T00:00:00Z"),end));
    lifecycle.transition(UUID.randomUUID(),other.getFirst(),v,"ACTIVATE",new ReasonInput("Reviewed temporary price"));
    assertEquals(end,lifecycle.resolve(new ResolveInput(catalog.variant(other.getLast()).sku(),null,null)).validUntil());
  }
  @Test void ownerProofBindsTheCompleteCandidateAndDeniedPublicationCannotReserveANewCode() {
    var subject = new java.util.concurrent.atomic.AtomicReference<Subject>();
    stubTax(call -> { Subject candidate = call.getArgument(0); subject.set(candidate); return proof(candidate); });
    transition("ACTIVATE"); var bound = proof(subject.get());
    doReturn(bound).when(tax).requireReady(any());
    // Lifecycle-only status/version changes must not change the approved semantic fingerprint.
    assertEquals(variant,lifecycle.resolve(new ResolveInput(sku(),null,null)).variantId());
    var wrongCandidate = new Proof(tenant,product,version()+1,bound.configurationDigest(),UUID.randomUUID(),0,bound.validFrom(),bound.validUntil());
    doReturn(wrongCandidate).when(tax).requireReady(any());
    assertEquals("TAX_ACTIVATION_NOT_READY",assertThrows(CatalogException.class, () -> lifecycle.publish(UUID.randomUUID(),product,version(),
        new PublishInput(variant,unit,"036000291452","UPC_A","Candidate not approved"))).code());
    assertEquals(1,count("catalog_draft_barcode")); assertEquals(1,count("catalog_identifier_period"));
    doThrow(new IllegalStateException("Private owner error")).when(tax).requireReady(any());
    var unavailable = assertThrows(CatalogException.class, () -> lifecycle.resolve(new ResolveInput(sku(),null,null)));
    assertEquals("ACTIVATION_READINESS_UNAVAILABLE",unavailable.code()); assertEquals(503,unavailable.status());
  }
  @Test void originalDraftMetadataCannotDowngradeAnActiveProductAndHistoricalLookupCannotAuthorizeTrade() {
    transition("ACTIVATE"); var p = catalog.product(product);
    assertEquals("INVALID_PRODUCT_STATE",assertThrows(CatalogException.class, () -> catalog.updateProduct(product,p.version(),UUID.randomUUID(),
        new CatalogModels.ProductMetadata(Map.of("en","Changed"),"",category,null,null,"Cannot downgrade"))).code());
    transition("DEACTIVATE"); assertThrows(CatalogException.class, () -> lifecycle.resolve(new ResolveInput(sku(),null,null)));
    assertEquals("INACTIVE",catalog.lookupDraftBarcode(new CatalogService.BarcodeValidationInput(EAN,"EAN_13")).productStatus());
    assertEquals("INACTIVE",catalog.lookupDraftBarcode(new CatalogService.BarcodeValidationInput(EAN,"EAN_13")).assignment().status());
    assertEquals("UNKNOWN_IDENTIFIER",assertThrows(CatalogException.class, () -> lifecycle.resolve(new ResolveInput(p.sku(),null,null))).code());
  }
  @Test void outboxFailureRollsBackLifecyclePeriodsStatusesHistoryAndReceiptBeforeOriginalKeyRetry() {
    var key = UUID.randomUUID(); var v = version(); var before = count("catalog_change"); var receipts = count("command_receipt");
    var constraint = "fault_" + UUID.randomUUID().toString().replace("-","");
    var existing = jdbc.sql("select id from outbox_event where tenant_id = ?").param(tenant).query(UUID.class).list();
    var allowed = existing.stream().map(id -> "'" + id + "'").collect(java.util.stream.Collectors.joining(","));
    jdbc.sql("alter table outbox_event add constraint " + constraint + " check (tenant_id <> '" + tenant + "' or id in (" + allowed + "))").update();
    try {
      assertThrows(RuntimeException.class, () -> lifecycle.transition(key,product,v,"ACTIVATE",new ReasonInput("Activate")));
      assertEquals("DRAFT",lifecycle.state(product).status()); assertEquals("DRAFT",catalog.variant(variant).status());
      assertEquals(0,count("catalog_lifecycle_event")); assertEquals(0,count("catalog_identifier_period"));
      assertEquals(before,count("catalog_change")); assertEquals(receipts,count("command_receipt"));
    } finally { jdbc.sql("alter table outbox_event drop constraint " + constraint).update(); }
    lifecycle.transition(key,product,v,"ACTIVATE",new ReasonInput("Activate")); assertEquals(1,count("catalog_identifier_period"));
  }
  @Test void ownerTransactionFailureAfterActivationRollsBackAllFacts() {
    var key = UUID.randomUUID(); var v = version(); var transaction = new TransactionTemplate(transactions);
    assertThrows(IllegalStateException.class, () -> transaction.execute(status -> {
      lifecycle.transition(key,product,v,"ACTIVATE",new ReasonInput("Activate")); throw new IllegalStateException("Injected rollback");
    }));
    assertEquals("DRAFT",lifecycle.state(product).status()); assertEquals(0,count("catalog_lifecycle_event"));
    lifecycle.transition(key,product,v,"ACTIVATE",new ReasonInput("Activate")); assertEquals("ACTIVE",lifecycle.state(product).status());
  }
  @Test void foreignTenantAndLostAuthorizationEpochCannotResolveOrMutateOwnedIdentifiers() {
    transition("ACTIVATE"); var period = barcode().periodId();
    var foreignTenant = UUID.randomUUID(); jdbc.sql("insert into business(id,name) values (?,'Other')").param(foreignTenant).update();
    jdbc.sql("insert into app_user_business(user_id,business_id,authorization_epoch) values (?,?,1)").params(user,foreignTenant).update();
    var foreignRole = UUID.randomUUID(); jdbc.sql("insert into access_role(id,business_id,name,active,version) values (?,?,'Foreign',true,0)").params(foreignRole,foreignTenant).update();
    for (var permission : PERMISSIONS) jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(foreignRole,permission).update();
    jdbc.sql("insert into user_role_grant(id,user_id,role_id,scope_kind,branch_id,effective_from,reason,version) values (?,?,?,'ORGANIZATION',null,?,'Foreign',0)").params(UUID.randomUUID(),user,foreignRole,java.time.OffsetDateTime.parse("2020-01-01T00:00:00Z")).update();
    authenticate(new BrowserActor(user,foreignTenant,null,"Other",1,List.of(),List.of()));
    assertEquals("NOT_FOUND",assertThrows(CatalogException.class, () -> lifecycle.state(product)).code());
    assertEquals("NOT_FOUND",assertThrows(CatalogException.class, () -> lifecycle.identifier(period)).code()); assertThrows(CatalogException.class,this::barcode);
    assertThrows(CatalogException.class, () -> lifecycle.transition(UUID.randomUUID(),product,5,"DEACTIVATE",new ReasonInput("Foreign")));
    authenticate(actor); jdbc.sql("update app_user_business set authorization_epoch = 2 where user_id = ? and business_id = ?").params(user,tenant).update();
    assertThrows(AccessDeniedException.class,this::barcode); assertThrows(AccessDeniedException.class, () -> transition("DEACTIVATE"));
  }
}
