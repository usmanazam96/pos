package com.pos.catalog.application;

import com.pos.access.application.AccessPolicy;
import com.pos.access.application.BrowserActor;
import com.pos.access.application.ResourceContext;
import com.pos.catalog.application.CatalogLifecycleModels.*;
import com.pos.catalog.application.CatalogModels.*;
import com.pos.catalog.application.CatalogTradingReadiness.*;
import com.pos.catalog.domain.CatalogText;
import com.pos.catalog.domain.RetailBarcode;
import com.pos.catalog.infrastructure.CatalogLifecycleRepository;
import com.pos.catalog.infrastructure.CatalogRepository;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.idempotency.LocalCommandExecutor;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** Catalog identity readiness only. Stock, tax calculation, fiscal/tender authority remain with their owners. */
@Service
public class CatalogLifecycleService implements OperationalCatalog {
  private final CatalogRepository catalog;
  private final CatalogLifecycleRepository repository;
  private final CatalogService configuration;
  private final TaxOwner tax;
  private final ComplianceOwner compliance;
  private final AccessPolicy access;
  private final LocalCommandExecutor commands;
  private final AuditRecorder audit;
  private final JsonMapper json;
  private final CatalogReadinessCandidateReader candidates;
  public CatalogLifecycleService(CatalogRepository catalog, CatalogLifecycleRepository repository, CatalogService configuration,
      TaxOwner tax, ComplianceOwner compliance, AccessPolicy access, LocalCommandExecutor commands, AuditRecorder audit, JsonMapper json, CatalogReadinessCandidateReader candidates) {
    this.catalog = catalog; this.repository = repository; this.configuration = configuration; this.tax = tax; this.compliance = compliance;
    this.access = access; this.commands = commands; this.audit = audit; this.json = json; this.candidates=candidates;
  }
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public State state(UUID id) {
    require("catalog.read","READ"); var product = catalog.product(actor().businessId(),id);
    return new State(id,product.status(),product.version(),product.variants());
  }
  @Transactional(readOnly = true)
  public IdentifierPeriod identifier(UUID id) {
    require("catalog.read","READ"); require("barcode.read","BARCODE_READ"); return repository.period(actor().businessId(),id);
  }
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public IdentifierPeriod inspect(CatalogService.BarcodeValidationInput input) {
    require("catalog.read","READ"); require("barcode.read","BARCODE_READ");
    if (input == null) throw new CatalogException("INVALID_IDENTIFIER",422);
    var identity = RetailBarcode.validate(input.rawValue(),input.symbology());
    // Historical linkage is available during owner outages so withdrawal never requires trading resolution.
    return repository.inspectBarcode(actor().businessId(),identity.canonicalGtin14());
  }
  @Transactional(timeout = 20)
  public MutationResult transition(UUID key, UUID productId, long expected, String action, ReasonInput input) {
    if (input == null) throw new CatalogException("INVALID_CATALOG_INPUT",422);
    var reason = CatalogText.text(input.reason(),500,true);
    return execute(key,productId,expected,action,new ReasonInput(reason), () -> {
      var before = product(productId,expected); var at = repository.nextInstant(actor().businessId(),productId);
      var target = switch (action) {
        case "ACTIVATE" -> { status(before,"DRAFT"); yield "ACTIVE"; }
        case "REACTIVATE" -> { status(before,"INACTIVE"); yield "ACTIVE"; }
        case "DEACTIVATE" -> { status(before,"ACTIVE"); yield "INACTIVE"; }
        case "DISCONTINUE" -> {
          if (!List.of("ACTIVE","INACTIVE").contains(before.status())) throw new CatalogException("INVALID_PRODUCT_STATE",409);
          yield "DISCONTINUED";
        }
        default -> throw new CatalogException("INVALID_LIFECYCLE_ACTION",422);
      };
      Ready ready = target.equals("ACTIVE") ? ready(before,expected + 1,at) : null;
      var event = record(before,action,target,reason,at,ready);
      repository.updateProduct(actor().businessId(),before,target,true,at);
      if (ready != null) for (var variant : ready.variants()) for (var barcode : variant.barcodes())
        repository.publish(actor().businessId(),productId,barcode,event,at);
      else repository.closeProduct(actor().businessId(),productId,event,at);
      evidence(event);
      return new LocalCommandExecutor.ResultReference("CATALOG_PRODUCT_" + target,productId,expected + 1);
    });
  }
  @Transactional(timeout = 20)
  public MutationResult publish(UUID key, UUID productId, long expected, PublishInput input) {
    if (input == null || input.variantId() == null || input.unitId() == null) throw new CatalogException("INVALID_CATALOG_INPUT",422);
    var identity = RetailBarcode.validate(input.rawValue(),input.symbology()); var reason = CatalogText.text(input.reason(),500,true);
    var normalized = new PublishInput(input.variantId(),input.unitId(),identity.value(),identity.symbology(),reason);
    return execute(key,productId,expected,"PUBLISH_IDENTIFIER",normalized, () -> {
      var before = product(productId,expected); status(before,"ACTIVE"); var tenant = actor().businessId();
      var at = repository.nextInstant(tenant,productId);
      var variant = configuration.activationConfiguration(before).stream().filter(value -> value.variant().id().equals(input.variantId())).findFirst()
          .orElseThrow(() -> new CatalogException("NOT_FOUND",404));
      var mapping = variant.saleUnits().stream().filter(value -> value.unitId().equals(input.unitId())).findFirst()
          .orElseThrow(() -> new CatalogException("BARCODE_UNIT_NOT_SALE_ALLOWED",409));
      if (catalog.barcodeReserved(tenant,identity.canonicalGtin14())) throw new CatalogException("BARCODE_ALREADY_RESERVED",409);
      if (catalog.draftBarcodes(tenant,input.variantId()).size() >= 50) throw new CatalogException("BARCODE_LIMIT_REACHED",409);
      var barcode = new DraftBarcode(UUID.randomUUID(),input.variantId(),input.unitId(),identity.symbology(),identity.value(),
          identity.canonicalGtin14(),mapping.baseFactor(),"DRAFT");
      catalog.insertDraftBarcode(tenant,barcode,reason,at);
      // Stage the candidate inside this transaction so owner decisions cover the new identifier too.
      // A denial rolls the reservation back; no code or partial publication escapes this transaction.
      var ready = ready(before,expected + 1,at);
      var event = record(before,"PUBLISH_IDENTIFIER","ACTIVE",reason,at,ready);
      repository.updateProduct(tenant,before,"ACTIVE",false,at); repository.publish(tenant,productId,barcode,event,at); evidence(event);
      return new LocalCommandExecutor.ResultReference("CATALOG_PRODUCT_ACTIVE",productId,expected + 1);
    });
  }
  @Transactional(timeout = 20)
  public MutationResult retire(UUID key, UUID productId, UUID periodId, long expected, ReasonInput input) {
    if (input == null || periodId == null) throw new CatalogException("INVALID_CATALOG_INPUT",422);
    var reason = CatalogText.text(input.reason(),500,true);
    return execute(key,productId,expected,"RETIRE_IDENTIFIER",Map.of("periodId",periodId,"reason",reason), () -> {
      var before = product(productId,expected); var tenant = actor().businessId();
      if (!List.of("ACTIVE","INACTIVE").contains(before.status())) throw new CatalogException("INVALID_PRODUCT_STATE",409);
      var period = repository.period(tenant,periodId);
      if (!period.productId().equals(productId)) throw new CatalogException("NOT_FOUND",404);
      var reserved = catalog.draftBarcodes(tenant,period.variantId()).stream().filter(value -> value.id().equals(period.assignmentId())).findFirst().orElseThrow();
      if (reserved.status().equals("RETIRED")) throw new CatalogException("BARCODE_ALREADY_RETIRED",409);
      var at = repository.nextInstant(tenant,productId); var event = record(before,"RETIRE_IDENTIFIER",before.status(),reason,at,null);
      // Safety withdrawal cannot depend on a currently reachable tax/compliance owner.
      catalog.retireDraftBarcode(tenant,period.assignmentId(),actor().userId(),reason,at);
      repository.closeAssignment(tenant,period.assignmentId(),event,at); repository.updateProduct(tenant,before,before.status(),false,at); evidence(event);
      return new LocalCommandExecutor.ResultReference("CATALOG_PRODUCT_" + before.status(),productId,expected + 1);
    });
  }
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Resolution resolve(ResolveInput input) {
    require("catalog.read","READ");
    if (input == null || (input.sku() != null) == (input.rawValue() != null)
        || (input.sku() != null && input.symbology() != null)) throw new CatalogException("INVALID_IDENTIFIER",422);
    var tenant = actor().businessId(); var at = Instant.now(); IdentifierPeriod period = null;
    String canonical; UUID variantId;
    if (input.sku() != null) {
      canonical = CatalogText.identity(CatalogText.text(input.sku(),64,true)); variantId = repository.resolveSku(tenant,canonical);
    } else {
      require("barcode.read","BARCODE_READ"); var barcode = RetailBarcode.validate(input.rawValue(),input.symbology());
      canonical = barcode.canonicalGtin14(); period = repository.resolveBarcode(tenant,canonical,at); variantId = period.variantId();
    }
    var variant = catalog.variant(tenant,variantId); var product = catalog.product(tenant,variant.productId());
    if (!product.status().equals("ACTIVE") || !variant.status().equals("ACTIVE")) throw new CatalogException("INACTIVE_IDENTIFIER",409);
    var ready = ready(product,product.version(),at);
    var configured = ready.variants().stream().filter(value -> value.variant().id().equals(variantId)).findFirst().orElseThrow();
    if (period != null) {
      var assignmentId = period.assignmentId();
      if (configured.barcodes().stream().noneMatch(value -> value.id().equals(assignmentId))) throw new CatalogException("INACTIVE_IDENTIFIER",409);
    }
    var unit = period == null ? variant.baseUnitId() : period.unitId();
    var mapping = configured.saleUnits().stream().filter(value -> value.unitId().equals(unit)).findFirst()
        .orElseThrow(() -> new CatalogException("BARCODE_UNIT_NOT_SALE_ALLOWED",409));
    if (period != null && new BigDecimal(period.baseFactor()).compareTo(new BigDecimal(mapping.baseFactor())) != 0)
      throw new CatalogException("BARCODE_CONVERSION_CHANGED",409);
    return new Resolution(product.id(),variantId,unit,mapping.baseFactor(),period == null ? "SKU" : "BARCODE",canonical,
        period == null ? null : period.id(),product.version(),variant.version(),at,
        earliest(ready.tax().validUntil(),ready.compliance().validUntil(),ready.priceUntil(),period == null ? null : period.validUntil()),"CATALOG_IDENTITY_ONLY");
  }
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public ActivationCandidate activationCandidate(UUID id) {
    // Preparing a complete candidate is restricted to the existing activation administrators.
    require("catalog.manage","MANAGE"); require("barcode.manage","BARCODE_MANAGE");
    var product = catalog.product(actor().businessId(),id);
    if (!List.of("DRAFT","INACTIVE").contains(product.status())) throw new CatalogException("INVALID_PRODUCT_STATE",409);
    if (product.version() == Long.MAX_VALUE) throw new CatalogException("INVALID_CATALOG_INPUT",422);
    return candidates.read(actor().businessId(),product,product.version()+1,repository.nextInstant(actor().businessId(),id));
  }
  @Override @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
  public void requireQuantity(UUID variantId,BigDecimal quantity){
    com.pos.access.application.ActiveBranchAccess.actor();require("catalog.read","READ");var v=catalog.variant(actor().businessId(),variantId);var u=catalog.master(actor().businessId(),Kind.UNIT,v.baseUnitId());
    new com.pos.catalog.domain.UnitPrecision(u.precision(),u.fractionalAllowed()).requireQuantity(quantity);
  }
  @Override @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
  public OperationalCatalog.Snapshot requireOperational(UUID variantId,Instant at) {
    com.pos.access.application.ActiveBranchAccess.actor();require("catalog.read","READ");
    var variant=catalog.variant(actor().businessId(),variantId);var p=catalog.product(actor().businessId(),variant.productId());
    if(!p.status().equals("ACTIVE")||!variant.status().equals("ACTIVE"))throw new CatalogException("INACTIVE_IDENTIFIER",409);
    var ready=ready(p,p.version(),at);
    var price=ready.prices().stream().filter(x->x.variantId().equals(variantId)&&x.unitId().equals(variant.baseUnitId())).findFirst().orElseThrow(()->new CatalogException("ACTIVE_DEFAULT_PRICE_REQUIRED",409));
    return new OperationalCatalog.Snapshot(p.id(),variantId,variant.baseUnitId(),p.version(),ready.tax().configurationDigest(),ready.tax().decisionId(),ready.compliance().decisionId(),earliest(ready.tax().validUntil(),ready.compliance().validUntil(),ready.priceUntil()),price.id(),price.version(),price.unitPrice(),price.taxInclusive());
  }
  private Ready ready(Product product, long activationVersion, Instant at) {
    var candidate = candidates.read(actor().businessId(),product,activationVersion,at);
    var subject = new Subject(actor().businessId(),product.id(),activationVersion,candidate.configurationDigest(),at);
    Proof taxProof; Proof complianceProof;
    try { taxProof = tax.requireReady(subject); complianceProof = compliance.requireReady(subject); }
    catch (CatalogException failure) { throw failure; }
    catch (AccessDeniedException failure) { throw failure; }
    catch (RuntimeException failure) { throw new CatalogException("ACTIVATION_READINESS_UNAVAILABLE",503); }
    if (taxProof == null) throw new CatalogException("TAX_ACTIVATION_NOT_READY",409);
    if (complianceProof == null) throw new CatalogException("COMPLIANCE_ACTIVATION_NOT_READY",409);
    taxProof.requireBound(subject,"TAX_ACTIVATION_NOT_READY"); complianceProof.requireBound(subject,"COMPLIANCE_ACTIVATION_NOT_READY");
    return new Ready(candidate.variants(),taxProof,complianceProof,candidate.priceValidUntil(),candidate.prices());
  }
  private UUID record(Product before, String action, String status, String reason, Instant at, Ready ready) {
    var actor = actor(); var id = UUID.randomUUID();
    catalog.insertChange(actor.businessId(),id,Kind.PRODUCT,before.id(),actor.userId(),before.version(),before.version()+1,reason,
        json.writeValueAsString(Map.of("status",before.status(),"version",before.version())),
        json.writeValueAsString(Map.of("status",status,"version",before.version()+1,"lifecycleEventId",id,"action",action)),at,id);
    repository.event(actor.businessId(),id,before,actor.userId(),action,status,reason,at,ready == null ? null : ready.tax(),ready == null ? null : ready.compliance());
    return id;
  }
  private void evidence(UUID event) {
    var actor = actor(); audit.appendCatalogChange(new AuditRecorder.CatalogChange(actor.businessId(),actor.userId(),actor.authorizationEpoch(),event,event));
  }
  private Product product(UUID id, long expected) {
    var product = catalog.product(actor().businessId(),id);
    if (product.version() != expected) throw new CatalogException("VERSION_MISMATCH",412); return product;
  }
  private MutationResult execute(UUID key, UUID id, long expected, String action, Object input, Supplier<LocalCommandExecutor.ResultReference> mutation) {
    if (key == null || id == null || expected < 0 || expected == Long.MAX_VALUE) throw new CatalogException("INVALID_CATALOG_INPUT",422);
    Runnable authorize = () -> {
      require("catalog.manage","MANAGE");
      if (List.of("ACTIVATE","REACTIVATE","PUBLISH_IDENTIFIER","RETIRE_IDENTIFIER").contains(action)) require("barcode.manage","BARCODE_MANAGE");
    };
    authorize.run(); var actor = actor();
    var result = commands.execute(new LocalCommandExecutor.Command(actor.businessId(),null,actor.userId(),"CATALOG_LIFECYCLE_" + action,key,
        "CATALOG_PRODUCT",id,expected,LocalCommandExecutor.hashCanonicalPayload("catalog-lifecycle-v1:" + json.writeValueAsString(input))),authorize, () -> {
      authorize.run(); return mutation.get();
    });
    authorize.run();
    return new MutationResult(result.resourceId(),result.resourceVersion(),result.resourceType().substring("CATALOG_PRODUCT_".length()));
  }
  private static void status(Product product, String expected) { if (!product.status().equals(expected)) throw new CatalogException("INVALID_PRODUCT_STATE",409); }
  private void require(String permission, String action) {
    var actor = actor(); access.require(actor,permission,new ResourceContext(actor.businessId(),ResourceContext.ScopeKind.ORGANIZATION,null,
        "catalog",null,null,action,ResourceContext.OwnershipPolicy.NONE,null,ResourceContext.Sensitivity.INTERNAL));
  }
  private static BrowserActor actor() {
    var auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || !auth.isAuthenticated() || !(auth.getPrincipal() instanceof BrowserActor actor) || actor.businessId() == null)
      throw new AccessDeniedException("Verified business required"); return actor;
  }
  private static Instant earliest(Instant... values) {
    Instant result = null; for (var value : values) if (value != null && (result == null || value.isBefore(result))) result = value; return result;
  }
  private record Ready(List<ConfiguredVariant> variants, Proof tax, Proof compliance, Instant priceUntil,List<PriceFact> prices) {}
}
