package com.pos.catalog.application;

import com.pos.access.application.AccessPolicy;
import com.pos.access.application.BrowserActor;
import com.pos.access.application.ResourceContext;
import com.pos.catalog.application.CatalogModels.*;
import com.pos.catalog.domain.CatalogText;
import com.pos.catalog.domain.CatalogSearchTextV1;
import com.pos.catalog.domain.CatalogValidationException;
import com.pos.catalog.domain.RetailBarcode;
import com.pos.catalog.domain.ConversionPolicy;
import com.pos.catalog.domain.PackHierarchy;
import com.pos.catalog.domain.TrackingPolicy;
import com.pos.catalog.domain.UnitPrecision;
import com.pos.catalog.domain.VariantAttributes;
import com.pos.catalog.domain.VariantUnitPolicy;
import com.pos.catalog.infrastructure.CatalogRepository;
import com.pos.catalog.infrastructure.CatalogRepository.Row;
import com.pos.catalog.infrastructure.CatalogRepository.StoredChange;
import com.pos.catalog.infrastructure.CatalogSearchRepository;
import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.idempotency.LocalCommandExecutor;
import com.pos.platform.idempotency.LocalCommandExecutor.Command;
import com.pos.platform.idempotency.LocalCommandExecutor.ResultReference;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.annotation.JsonDeserialize;

/** Tenant-wide draft/master workspace. No method here grants sale, stock or activation eligibility. */
@Service
public class CatalogService {

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public ProductSearchAliases productSearchAliases(UUID productId) {
    var actor = actor();
    require(actor, "catalog.read", "READ");
    var product = repository.product(actor.businessId(), productId);
    return new ProductSearchAliases(productId, product.version(), repository.productSearchAliases(actor.businessId(), productId));
  }

  @Transactional
  public MutationResult setProductSearchAliases(UUID productId, long expectedVersion, UUID key, SearchAliasesInput input) {
    var actor = actor();
    require(actor, "catalog.manage", "MANAGE");
    if (input == null || input.items() == null || input.items().size() > 20) throw new CatalogException("INVALID_SEARCH_ALIASES", 422);
    var aliases = new ArrayList<SearchAlias>();
    var identities = new TreeSet<String>();
    for (var alias : input.items()) {
      if (alias == null || alias.locale() == null || !List.of("en", "ur", "ur-Latn").contains(alias.locale())) {
        throw new CatalogException("INVALID_SEARCH_ALIASES", 422);
      }
      var text = CatalogText.text(alias.text(), 200, true);
      if (!identities.add(CatalogSearchTextV1.normalize(text))) throw new CatalogException("DUPLICATE_SEARCH_ALIAS", 422);
      aliases.add(new SearchAlias(alias.locale(), text));
    }
    var reason = CatalogText.text(input.reason(), 500, true);
    var normalized = new SearchAliasesInput(List.copyOf(aliases), reason);
    return execute(actor, key, Kind.PRODUCT, productId, expectedVersion, "SET_SEARCH_ALIASES", normalized, () -> {
      var product = repository.product(actor.businessId(), productId);
      requireVersion(product.version(), expectedVersion);
      if (!product.status().equals("DRAFT")) throw new CatalogException("INVALID_PRODUCT_STATE", 409);
      var before = repository.productSearchAliases(actor.businessId(), productId);
      var now = now();
      repository.replaceProductSearchAliases(actor.businessId(), productId, normalized.items());
      repository.advanceProductVersion(actor.businessId(), productId, expectedVersion, now);
      record(actor, Kind.PRODUCT, productId, expectedVersion, expectedVersion + 1, reason,
          Map.of("version", expectedVersion, "searchAliases", before),
          Map.of("version", expectedVersion + 1, "searchAliases", normalized.items()), now);
      return new ResultReference("CATALOG_PRODUCT", productId, expectedVersion + 1);
    });
  }

  @Transactional
  public MutationResult setMasterStatus(Kind kind, UUID id, long expectedVersion, UUID key, MasterStatusInput input) {
    var actor = actor();
    require(actor, "catalog.manage", "MANAGE");
    if (kind == Kind.UNIT) require(actor, "catalog.units.manage", "UNITS_MANAGE");
    if (kind == null || kind == Kind.PRODUCT || id == null || input == null || input.active() == null) {
      throw new CatalogException("INVALID_CATALOG_INPUT", 422);
    }
    var reason = CatalogText.text(input.reason(), 500, true);
    var normalized = new MasterStatusInput(input.active(), reason);
    return execute(actor, key, kind, id, expectedVersion, "SET_STATUS", normalized, () -> {
      var before = repository.master(actor.businessId(), kind, id);
      requireVersion(before.version(), expectedVersion);
      if (before.active() == input.active()) throw new CatalogException("MASTER_STATUS_UNCHANGED", 409);
      var after = new Master(id, kind, before.code(), before.names(), input.active(), expectedVersion + 1,
          before.parentId(), before.pathIds(), before.manufacturerId(), before.dimension(), before.precision(), before.fractionalAllowed());
      var now = now();
      repository.updateMasterStatus(actor.businessId(), kind, id, input.active(), expectedVersion, now);
      record(actor, kind, id, expectedVersion, expectedVersion + 1, reason, before, after, now);
      return new ResultReference("CATALOG_" + kind, id, expectedVersion + 1);
    });
  }

  @Transactional
  public MutationResult updateManufacturerNames(UUID id, long expectedVersion, UUID key, ManufacturerNamesInput input) {
    var actor = actor();
    require(actor, "catalog.manage", "MANAGE");
    if (input == null) throw new CatalogException("INVALID_CATALOG_INPUT", 422);
    var normalized = new ManufacturerNamesInput(CatalogText.text(input.legalName(), 200, true),
        CatalogText.text(input.displayName(), 200, true), CatalogText.text(input.reason(), 500, true));
    return updateMasterNames(actor, Kind.MANUFACTURER, id, expectedVersion, key, normalized,
        Map.of("legal", normalized.legalName(), "display", normalized.displayName()), normalized.reason());
  }

  @Transactional
  public MutationResult updateBrandName(UUID id, long expectedVersion, UUID key, BrandNameInput input) {
    var actor = actor();
    require(actor, "catalog.manage", "MANAGE");
    if (input == null) throw new CatalogException("INVALID_CATALOG_INPUT", 422);
    var normalized = new BrandNameInput(CatalogText.text(input.name(), 200, true), CatalogText.text(input.reason(), 500, true));
    return updateMasterNames(actor, Kind.BRAND, id, expectedVersion, key, normalized, Map.of("en", normalized.name()), normalized.reason());
  }

  @Transactional
  public MutationResult updateUnitName(UUID id, long expectedVersion, UUID key, UnitNameInput input) {
    var actor = actor();
    require(actor, "catalog.manage", "MANAGE");
    require(actor, "catalog.units.manage", "UNITS_MANAGE");
    if (input == null) throw new CatalogException("INVALID_CATALOG_INPUT", 422);
    var normalized = new UnitNameInput(CatalogText.text(input.name(), 200, true), CatalogText.text(input.reason(), 500, true));
    return updateMasterNames(actor, Kind.UNIT, id, expectedVersion, key, normalized, Map.of("en", normalized.name()), normalized.reason());
  }

  private MutationResult updateMasterNames(BrowserActor actor, Kind kind, UUID id, long expectedVersion, UUID key,
      Object input, Map<String, String> names, String reason) {
    return execute(actor, key, kind, id, expectedVersion, "UPDATE_NAMES", input, () -> {
      var before = repository.master(actor.businessId(), kind, id);
      requireVersion(before.version(), expectedVersion);
      var after = new Master(id, kind, before.code(), names, before.active(), expectedVersion + 1,
          before.parentId(), before.pathIds(), before.manufacturerId(), before.dimension(), before.precision(), before.fractionalAllowed());
      var now = now();
      repository.updateMasterNames(actor.businessId(), after, expectedVersion, now);
      record(actor, kind, id, expectedVersion, expectedVersion + 1, reason, before, after, now);
      return new ResultReference("CATALOG_" + kind, id, expectedVersion + 1);
    });
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public VariantSetupReview reviewVariantSetup(UUID variantId) {
    var actor = actor();
    require(actor, "catalog.read", "READ");
    var tenant = actor.businessId();
    var variant = repository.variant(tenant, variantId);
    var product = repository.product(tenant, variant.productId());
    var base = repository.master(tenant, Kind.UNIT, variant.baseUnitId());
    var mappings = repository.variantUnits(tenant, variantId);
    var units = repository.variantUnitMasters(tenant, variantId);
    var settings = repository.variantTracking(tenant, variantId);
    var referencesActive = repository.master(tenant, Kind.CATEGORY, product.categoryId()).active();
    if (product.manufacturerId() != null) referencesActive &= repository.master(tenant, Kind.MANUFACTURER, product.manufacturerId()).active();
    if (product.brandId() != null) referencesActive &= repository.master(tenant, Kind.BRAND, product.brandId()).active();
    var checks = new ArrayList<SetupCheck>();
    checks.add(new SetupCheck("CATALOG_REFERENCES", referencesActive ? SetupStatus.CONFIGURED : SetupStatus.NEEDS_REVIEW,
        referencesActive ? null : "INACTIVE_CATALOG_REFERENCE"));
    checks.add(new SetupCheck("BASE_UNIT", base.active() ? SetupStatus.CONFIGURED : SetupStatus.NEEDS_REVIEW,
        base.active() ? null : "INACTIVE_UNIT"));
    var mappingCheck = mappings.isEmpty() ? new SetupCheck("UNIT_MAPPINGS", SetupStatus.NOT_CONFIGURED, null)
        : setupValidation("UNIT_MAPPINGS", () -> {
          for (var value : mappings) {
            var unit = units.get(value.unitId());
            requireActiveUnits(unit, base);
            var mapping = conversionMapping(tenant, variant, value, unit, base);
            var precision = unit.fractionalAllowed() && !value.wholePackOnly() ? unit.precision() : 0;
            ConversionPolicy.toBase(tenant, variantId, mapping, BigDecimal.ONE.scaleByPowerOfTen(-precision));
          }
        });
    checks.add(mappingCheck);
    var hasSaleUnits = mappings.stream().anyMatch(VariantUnit::saleAllowed);
    var hasPurchaseUnits = mappings.stream().anyMatch(VariantUnit::purchaseAllowed);
    checks.add(new SetupCheck("SALE_UNITS", hasSaleUnits ? mappingCheck.status() : SetupStatus.NOT_CONFIGURED,
        hasSaleUnits ? mappingCheck.issueCode() : null));
    checks.add(new SetupCheck("PURCHASE_UNITS", hasPurchaseUnits ? mappingCheck.status() : SetupStatus.NOT_CONFIGURED,
        hasPurchaseUnits ? mappingCheck.issueCode() : null));
    var trackingCheck = settings == null ? new SetupCheck("TRACKING_POLICY", SetupStatus.NOT_CONFIGURED, null)
        : setupValidation("TRACKING_POLICY", () -> trackingSnapshot(tenant, product, variant, settings, base));
    checks.add(trackingCheck);
    checks.add(settings == null || mappings.isEmpty() || trackingCheck.status() != SetupStatus.CONFIGURED
        || mappingCheck.status() != SetupStatus.CONFIGURED
        ? new SetupCheck("TRACKING_MAPPING_COMPATIBILITY", SetupStatus.NOT_ASSESSED, null)
        : setupValidation("TRACKING_MAPPING_COMPATIBILITY", () -> {
          var policy = trackingSnapshot(tenant, product, variant, settings, base);
          for (var value : mappings) requireTrackingMapping(policy, value, units.get(value.unitId()));
        }));
    checks.add(new SetupCheck("TRADING_READINESS", SetupStatus.NOT_ASSESSED, null));
    return new VariantSetupReview(variantId, product.id(), product.version(), now(),
        "DRAFT_CONFIGURATION_ONLY", false, checks);
  }

  private static SetupCheck setupValidation(String code, Runnable validate) {
    try {
      validate.run();
      return new SetupCheck(code, SetupStatus.CONFIGURED, null);
    } catch (CatalogValidationException exception) {
      return new SetupCheck(code, SetupStatus.NEEDS_REVIEW, exception.code());
    } catch (CatalogException exception) {
      if (exception.status() != 422) throw exception;
      return new SetupCheck(code, SetupStatus.NEEDS_REVIEW, exception.code());
    }
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public DraftBarcodeLookup lookupDraftBarcode(BarcodeValidationInput input) {
    var actor = actor();
    require(actor, "catalog.read", "READ");
    require(actor, "barcode.read", "BARCODE_READ");
    if (input == null) { throw new CatalogException("INVALID_CATALOG_INPUT", 422); }
    var identity = RetailBarcode.validate(input.rawValue(), input.symbology());
    var assignment = repository.findDraftBarcode(actor.businessId(), identity.canonicalGtin14());
    var variant = repository.variant(actor.businessId(), assignment.variantId());
    var product = repository.product(actor.businessId(), variant.productId());
    return new DraftBarcodeLookup(assignment, product.id(), product.sku(), product.names(),
        product.status(), product.version(), variant.sku(), variant.status());
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public DraftBarcodes draftBarcodes(UUID variantId) {
    var actor = actor();
    require(actor, "catalog.read", "READ");
    require(actor, "barcode.read", "BARCODE_READ");
    var variant = repository.variant(actor.businessId(), variantId);
    var product = repository.product(actor.businessId(), variant.productId());
    var items = repository.draftBarcodes(actor.businessId(), variantId);
    if (items.size() > 50) { throw new CatalogException("BARCODE_LIMIT_REACHED", 409); }
    return new DraftBarcodes(variantId, product.id(), product.version(), items);
  }

  @Transactional
  public MutationResult retireDraftBarcode(UUID variantId, UUID barcodeId, long expectedVersion,
      UUID key, RetireDraftBarcodeInput input) {
    var actor = actor();
    require(actor, "catalog.manage", "MANAGE");
    require(actor, "barcode.manage", "BARCODE_MANAGE");
    if (input == null || barcodeId == null) { throw new CatalogException("INVALID_CATALOG_INPUT", 422); }
    var reason = CatalogText.text(input.reason(), 500, true);
    var variant = repository.variant(actor.businessId(), variantId);
    return execute(actor, key, Kind.PRODUCT, variant.productId(), expectedVersion, "RETIRE_DRAFT_BARCODE",
        Map.of("variantId", variantId, "barcodeId", barcodeId, "reason", reason), () -> {
          var product = repository.product(actor.businessId(), variant.productId());
          requireVersion(product.version(), expectedVersion);
          if (!product.status().equals("DRAFT") || !variant.status().equals("DRAFT")) {
            throw new CatalogException("INVALID_PRODUCT_STATE", 409);
          }
          var barcode = repository.draftBarcodes(actor.businessId(), variantId).stream()
              .filter(value -> value.id().equals(barcodeId)).findFirst()
              .orElseThrow(() -> new CatalogException("NOT_FOUND", 404));
          if (barcode.status().equals("RETIRED")) { throw new CatalogException("BARCODE_ALREADY_RETIRED", 409); }
          var now = now();
          repository.retireDraftBarcode(actor.businessId(), barcodeId, actor.userId(), reason, now);
          repository.advanceProductVersion(actor.businessId(), product.id(), expectedVersion, now);
          record(actor, Kind.PRODUCT, product.id(), expectedVersion, expectedVersion + 1, reason,
              Map.of("version", expectedVersion),
              Map.of("version", expectedVersion + 1, "retiredDraftBarcodeId", barcodeId), now);
          return new ResultReference("CATALOG_PRODUCT", product.id(), expectedVersion + 1);
        });
  }

  @Transactional
  public MutationResult assignDraftBarcode(UUID variantId, long expectedVersion, UUID key, DraftBarcodeInput input) {
    var actor = actor();
    require(actor, "catalog.manage", "MANAGE");
    require(actor, "barcode.manage", "BARCODE_MANAGE");
    if (input == null || input.unitId() == null) { throw new CatalogException("INVALID_CATALOG_INPUT", 422); }
    var identity = RetailBarcode.validate(input.rawValue(), input.symbology());
    var reason = CatalogText.text(input.reason(), 500, true);
    var normalized = new DraftBarcodeInput(input.unitId(), identity.value(), identity.symbology(), reason);
    var variant = repository.variant(actor.businessId(), variantId);
    return execute(actor, key, Kind.PRODUCT, variant.productId(), expectedVersion, "ASSIGN_DRAFT_BARCODE",
        Map.of("variantId", variantId, "input", normalized), () -> {
          var product = repository.product(actor.businessId(), variant.productId());
          requireVersion(product.version(), expectedVersion);
          if (!product.status().equals("DRAFT") || !variant.status().equals("DRAFT")) {
            throw new CatalogException("INVALID_PRODUCT_STATE", 409);
          }
          var base = repository.master(actor.businessId(), Kind.UNIT, variant.baseUnitId());
          var unit = repository.master(actor.businessId(), Kind.UNIT, input.unitId());
          requireActiveUnits(unit, base);
          var policy = repository.variantTracking(actor.businessId(), variantId);
          if (policy != null && policy.variableWeight()) { throw new CatalogException("UNSUPPORTED_BARCODE_MAPPING", 422); }
          var factor = "1";
          if (!input.unitId().equals(variant.baseUnitId())) {
            var mapping = repository.variantUnits(actor.businessId(), variantId).stream()
                .filter(value -> value.unitId().equals(input.unitId())).findFirst()
                .orElseThrow(() -> new CatalogException("BARCODE_MAPPING_REQUIRED", 422));
            conversionMapping(actor.businessId(), variant, mapping, unit, base);
            factor = mapping.baseFactor();
          }
          if (repository.barcodeReserved(actor.businessId(), identity.canonicalGtin14())) {
            throw new CatalogException("BARCODE_CONFLICT", 409);
          }
          if (repository.draftBarcodes(actor.businessId(), variantId).size() >= 50) {
            throw new CatalogException("BARCODE_LIMIT_REACHED", 409);
          }
          var after = new DraftBarcode(UUID.randomUUID(), variantId, input.unitId(), identity.symbology(),
              identity.value(), identity.canonicalGtin14(), factor, "DRAFT");
          var now = now();
          repository.insertDraftBarcode(actor.businessId(), after, reason, now);
          repository.advanceProductVersion(actor.businessId(), product.id(), expectedVersion, now);
          record(actor, Kind.PRODUCT, product.id(), expectedVersion, expectedVersion + 1, reason,
              Map.of("version", expectedVersion), Map.of("version", expectedVersion + 1, "draftBarcodeId", after.id()), now);
          return new ResultReference("CATALOG_PRODUCT", product.id(), expectedVersion + 1);
        });
  }

  public record BarcodeValidationInput(
      @JsonDeserialize(using = BarcodeStringDeserializer.class) String rawValue,
      @JsonDeserialize(using = BarcodeStringDeserializer.class) String symbology) {}

  public record BarcodeCompletionInput(
      @JsonDeserialize(using = BarcodeStringDeserializer.class) String digits,
      @JsonDeserialize(using = BarcodeStringDeserializer.class) String symbology) {}

  @Transactional(readOnly = true)
  public RetailBarcode.Identity completeBarcode(BarcodeCompletionInput input) {
    var actor = actor();
    require(actor, "catalog.read", "READ");
    if (input == null) throw new CatalogException("INVALID_CATALOG_INPUT", 422);
    return RetailBarcode.complete(input.digits(), input.symbology());
  }

  @Transactional(readOnly = true)
  public RetailBarcode.Identity validateBarcode(BarcodeValidationInput input) {
    var actor = actor();
    require(actor, "catalog.read", "READ");
    if (input == null) { throw new CatalogException("INVALID_CATALOG_INPUT", 422); }
    return RetailBarcode.validate(input.rawValue(), input.symbology());
  }

  private final CatalogRepository repository;
  private final CatalogSearchRepository search;
  private final AccessPolicy access;
  private final LocalCommandExecutor commands;
  private final AuditRecorder audit;
  private final CatalogCursor cursors;
  private final JsonMapper json;

  public CatalogService(CatalogRepository repository, CatalogSearchRepository search, AccessPolicy access,
      LocalCommandExecutor commands, AuditRecorder audit, CatalogCursor cursors, JsonMapper json) {
    this.repository = repository;
    this.search = search;
    this.access = access;
    this.commands = commands;
    this.audit = audit;
    this.cursors = cursors;
    this.json = json;
  }

  @Transactional
  public MutationResult createManufacturer(UUID key, ManufacturerInput input) {
    var actor = actor();
    require(actor, "catalog.manage", "MANAGE");
    var code = CatalogText.identity(input.code());
    var names = Map.of("legal", CatalogText.text(input.legalName(), 200, true),
        "display", CatalogText.text(input.displayName(), 200, true));
    var value = new Master(UUID.randomUUID(), Kind.MANUFACTURER, code, names, input.active(), 0,
        null, List.of(), null, null, null, null);
    return createMaster(actor, key, value);
  }

  @Transactional
  public MutationResult createBrand(UUID key, BrandInput input) {
    var actor = actor();
    require(actor, "catalog.manage", "MANAGE");
    var value = new Master(UUID.randomUUID(), Kind.BRAND, null,
        Map.of("en", CatalogText.text(input.name(), 200, true)), true, 0,
        null, List.of(), input.manufacturerId(), null, null, null);
    return createMaster(actor, key, value);
  }

  @Transactional
  public MutationResult createCategory(UUID key, CategoryInput input) {
    var actor = actor();
    require(actor, "catalog.manage", "MANAGE");
    if (input.reason() != null) { throw new CatalogException("INVALID_CATALOG_INPUT", 422); }
    var value = new Master(UUID.randomUUID(), Kind.CATEGORY, null,
        Map.of("en", CatalogText.text(input.name(), 200, true)), true, 0,
        input.parentId(), List.of(), null, null, null, null);
    return createMaster(actor, key, value);
  }

  @Transactional
  public MutationResult createUnit(UUID key, UnitInput input) {
    var actor = actor();
    require(actor, "catalog.manage", "MANAGE");
    require(actor, "catalog.units.manage", "UNITS_MANAGE");
    if (input.dimension() == null) { throw new CatalogException("INVALID_CATALOG_INPUT", 422); }
    new UnitPrecision(input.precision(), input.fractionalAllowed());
    var code = CatalogText.identity(input.code());
    return createMaster(actor, key, new Master(UUID.randomUUID(), Kind.UNIT, code, Map.of("en", code), true, 0,
        null, List.of(), null, input.dimension(), input.precision(), input.fractionalAllowed()));
  }

  @Transactional
  public MutationResult createProduct(UUID key, ProductInput input) {
    var actor = actor();
    require(actor, "catalog.manage", "MANAGE");
    if (input.type() == null || input.categoryId() == null) { throw new CatalogException("INVALID_CATALOG_INPUT", 422); }
    var sku = CatalogText.text(input.sku(), 64, true);
    var normalized = CatalogText.identity(sku);
    var value = new Product(UUID.randomUUID(), sku, CatalogText.names(input.names()),
        CatalogText.text(input.description(), 4000, false), input.categoryId(), input.manufacturerId(),
        input.brandId(), "DRAFT", input.type(), 0, Map.of("trackInventory",
        input.type() == com.pos.catalog.domain.TrackingPolicy.ProductType.STOCKED_GOOD), List.of());
    var payload = state(value);
    payload.remove("id");
    return execute(actor, key, Kind.PRODUCT, null, 0, "CREATE", payload, () -> {
      requireReferences(actor.businessId(), value.categoryId(), value.manufacturerId(), value.brandId());
      if (repository.skuExists(actor.businessId(), normalized)) { throw new CatalogException("SKU_CONFLICT", 409); }
      var now = now();
      repository.insertProduct(actor.businessId(), value, normalized, now);
      search.replaceProductTerms(actor.businessId(), value.id(), value.version(), value.names(), List.of());
      record(actor, Kind.PRODUCT, value.id(), null, 0, null, null, productMetadataState(value), now);
      return new ResultReference("CATALOG_PRODUCT", value.id(), 0);
    });
  }

  @Transactional
  public MutationResult createVariant(UUID productId, long expectedVersion, UUID key, VariantInput input) {
    var actor = actor();
    require(actor, "catalog.manage", "MANAGE");
    if (input.baseUnitId() == null) { throw new CatalogException("INVALID_CATALOG_INPUT", 422); }
    var sku = CatalogText.text(input.sku(), 64, true);
    var normalized = CatalogText.identity(sku);
    var attributes = VariantAttributes.from(input.attributes());
    var payload = new VariantInput(sku, attributes.values(), input.baseUnitId());
    return execute(actor, key, Kind.PRODUCT, productId, expectedVersion, "ADD_VARIANT", payload, () -> {
      var product = repository.product(actor.businessId(), productId);
      requireVersion(product.version(), expectedVersion);
      if (!product.status().equals("DRAFT")) { throw new CatalogException("INVALID_PRODUCT_STATE", 409); }
      var unit = repository.master(actor.businessId(), Kind.UNIT, input.baseUnitId());
      if (!unit.active()) { throw new CatalogException("INACTIVE_BASE_UNIT", 422); }
      if (product.variants().size() >= 200) { throw new CatalogException("VARIANT_LIMIT_REACHED", 409); }
      if (repository.skuExists(actor.businessId(), normalized)) { throw new CatalogException("SKU_CONFLICT", 409); }
      if (repository.combinationExists(actor.businessId(), productId, attributes.signature())) {
        throw new CatalogException("VARIANT_COMBINATION_CONFLICT", 409);
      }
      var value = new Variant(UUID.randomUUID(), productId, sku, attributes.values(), input.baseUnitId(), "DRAFT", 0);
      var now = now();
      repository.insertVariant(actor.businessId(), value, normalized, attributes.signature(), now);
      repository.advanceProductVersion(actor.businessId(), productId, expectedVersion, now);
      var variantIds = new ArrayList<>(product.variants().stream().map(Variant::id).toList());
      variantIds.add(value.id());
      search.replaceProductTerms(actor.businessId(), productId, expectedVersion + 1, product.names(), variantIds);
      record(actor, Kind.PRODUCT, productId, expectedVersion, expectedVersion + 1, "Draft variant created",
          Map.of("version", expectedVersion), Map.of("version", expectedVersion + 1, "variantAdded", value), now);
      return new ResultReference("CATALOG_VARIANT", value.id(), 0);
    });
  }

  @Transactional
  public MutationResult updateCategory(UUID id, long expectedVersion, UUID key, CategoryInput input) {
    var actor = actor();
    require(actor, "catalog.manage", "MANAGE");
    var name = CatalogText.text(input.name(), 200, true);
    var reason = CatalogText.text(input.reason(), 500, true);
    return execute(actor, key, Kind.CATEGORY, id, expectedVersion, "UPDATE",
        new CategoryInput(name, input.parentId(), reason), () -> {
          var before = repository.master(actor.businessId(), Kind.CATEGORY, id);
          requireVersion(before.version(), expectedVersion);
          var path = categoryParent(actor.businessId(), id, input.parentId(), repository.subtreeDepth(actor.businessId(), id));
          var after = new Master(id, Kind.CATEGORY, null, Map.of("en", name), before.active(), expectedVersion + 1,
              input.parentId(), append(path, id), null, null, null, null);
          var now = now();
          repository.updateCategory(actor.businessId(), after, expectedVersion, now);
          record(actor, Kind.CATEGORY, id, expectedVersion, expectedVersion + 1, reason, before, after, now);
          return new ResultReference("CATALOG_CATEGORY", id, expectedVersion + 1);
        });
  }

  @Transactional
  public MutationResult updateProduct(UUID id, long expectedVersion, UUID key, ProductMetadata input) {
    var actor = actor();
    require(actor, "catalog.manage", "MANAGE");
    var normalized = new ProductMetadata(CatalogText.names(input.names()),
        CatalogText.text(input.description(), 4000, false), input.categoryId(), input.manufacturerId(),
        input.brandId(), CatalogText.text(input.reason(), 500, true));
    if (normalized.categoryId() == null) { throw new CatalogException("INVALID_CATALOG_INPUT", 422); }
    return execute(actor, key, Kind.PRODUCT, id, expectedVersion, "UPDATE", normalized, () -> {
      var before = repository.product(actor.businessId(), id);
      requireVersion(before.version(), expectedVersion);
      if (!before.status().equals("DRAFT")) throw new CatalogException("INVALID_PRODUCT_STATE", 409);
      requireReferences(actor.businessId(), normalized.categoryId(), normalized.manufacturerId(), normalized.brandId());
      var after = new Product(id, before.sku(), normalized.names(), normalized.description(), normalized.categoryId(),
          normalized.manufacturerId(), normalized.brandId(), "DRAFT", before.type(), expectedVersion + 1,
          before.inventoryPolicy(), before.variants());
      var now = now();
      repository.updateProduct(actor.businessId(), after, expectedVersion, now);
      search.replaceProductTerms(actor.businessId(), id, after.version(), after.names(),
          after.variants().stream().map(Variant::id).toList());
      record(actor, Kind.PRODUCT, id, expectedVersion, expectedVersion + 1, normalized.reason(),
          productMetadataState(before), productMetadataState(after), now);
      return new ResultReference("CATALOG_PRODUCT", id, expectedVersion + 1);
    });
  }

  @Transactional(readOnly = true)
  public Master master(Kind kind, UUID id) {
    var actor = actor();
    require(actor, "catalog.read", "READ");
    return repository.master(actor.businessId(), kind, id);
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Product product(UUID id) {
    var actor = actor();
    require(actor, "catalog.read", "READ");
    return repository.product(actor.businessId(), id);
  }

  @Transactional(readOnly = true)
  public Variant variant(UUID id) {
    var actor = actor();
    require(actor, "catalog.read", "READ");
    return repository.variant(actor.businessId(), id);
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public VariantTracking variantTracking(UUID variantId) {
    var actor = actor();
    require(actor, "catalog.read", "READ");
    var variant = repository.variant(actor.businessId(), variantId);
    var product = repository.product(actor.businessId(), variant.productId());
    return new VariantTracking(variantId, product.id(), product.version(), repository.variantTracking(actor.businessId(), variantId));
  }

  @Transactional
  public MutationResult setVariantTracking(UUID variantId, long expectedVersion, UUID key, VariantTrackingInput input) {
    var actor = actor();
    require(actor, "catalog.manage", "MANAGE");
    if (input == null || input.baseKind() == null || input.trackingMode() == null || input.expiryRequired() == null
        || input.minimumRemainingDays() == null || input.nearExpiryDays() == null || input.variableWeight() == null) {
      throw new CatalogValidationException("INVALID_TRACKING_POLICY");
    }
    var reason = CatalogText.text(input.reason(), 500, true);
    var normalized = new VariantTrackingInput(input.baseKind(), input.trackingMode(), input.expiryRequired(),
        input.shelfLifeDays(), input.minimumRemainingDays(), input.nearExpiryDays(), input.variableWeight(), reason);
    var variant = repository.variant(actor.businessId(), variantId);
    return execute(actor, key, Kind.PRODUCT, variant.productId(), expectedVersion, "SET_TRACKING_POLICY",
        Map.of("variantId", variantId, "input", normalized), () -> {
          var product = repository.product(actor.businessId(), variant.productId());
          requireVersion(product.version(), expectedVersion);
          if (!product.status().equals("DRAFT") || !variant.status().equals("DRAFT")) {
            throw new CatalogException("INVALID_PRODUCT_STATE", 409);
          }
          var before = repository.variantTracking(actor.businessId(), variantId);
          var mappings = repository.variantUnits(actor.businessId(), variantId);
          if ((before != null && before.historicalUsed()) || mappings.stream().anyMatch(VariantUnit::historicalUsed)) {
            throw new CatalogException("TRACKING_MIGRATION_REQUIRED", 409);
          }
          if (before != null && before.version() == Long.MAX_VALUE) {
            throw new CatalogValidationException("INVALID_TRACKING_POLICY");
          }
          var base = repository.master(actor.businessId(), Kind.UNIT, variant.baseUnitId());
          if (!base.active()) { throw new CatalogException("INACTIVE_UNIT", 422); }
          var after = new TrackingSettings(before == null ? UUID.randomUUID() : before.id(), variantId,
              normalized.baseKind(), normalized.trackingMode(), normalized.expiryRequired(), normalized.shelfLifeDays(),
              normalized.minimumRemainingDays(), normalized.nearExpiryDays(), normalized.variableWeight(),
              false, before == null ? 0 : before.version() + 1);
          var policy = trackingSnapshot(actor.businessId(), product, variant, after, base);
          var units = repository.variantUnitMasters(actor.businessId(), variantId);
          for (var mapping : mappings) {
            var unit = units.get(mapping.unitId());
            requireActiveUnits(unit, base);
            conversionMapping(actor.businessId(), variant, mapping, unit, base);
            requireTrackingMapping(policy, mapping, unit);
          }
          var now = now();
          if (after.variableWeight() && !repository.packEdges(actor.businessId(), variantId).isEmpty()) {
            throw new CatalogValidationException("INVALID_TRACKING_POLICY");
          }
          repository.saveVariantTracking(actor.businessId(), after, before == null ? null : before.version(), now);
          repository.advanceProductVersion(actor.businessId(), product.id(), expectedVersion, now);
          record(actor, Kind.PRODUCT, product.id(), expectedVersion, expectedVersion + 1, reason,
              before == null ? Map.of("version", expectedVersion) : Map.of("version", expectedVersion, "trackingPolicy", before),
              Map.of("version", expectedVersion + 1, "trackingPolicy", after), now);
          return new ResultReference("CATALOG_PRODUCT", product.id(), expectedVersion + 1);
        });
  }

  @Transactional
  public MutationResult setVariantUnit(UUID variantId, UUID unitId, long expectedVersion, UUID key, VariantUnitInput input) {
    var actor = actor();
    require(actor, "catalog.manage", "MANAGE");
    require(actor, "catalog.units.manage", "UNITS_MANAGE");
    if (input == null || unitId == null || input.saleAllowed() == null
        || input.purchaseAllowed() == null || input.wholePackOnly() == null) {
      throw new CatalogException("INVALID_CATALOG_INPUT", 422);
    }
    var factor = VariantUnitPolicy.factor(input.baseFactor());
    var reason = CatalogText.text(input.reason(), 500, true);
    var normalized = new VariantUnitInput(VariantUnitPolicy.decimal(factor), input.saleAllowed(),
        input.purchaseAllowed(), input.wholePackOnly(), reason);
    var variant = repository.variant(actor.businessId(), variantId);
    return execute(actor, key, Kind.PRODUCT, variant.productId(), expectedVersion, "SET_UNIT_MAPPING",
        Map.of("variantId", variantId, "unitId", unitId, "input", normalized), () -> {
          var product = repository.product(actor.businessId(), variant.productId());
          requireVersion(product.version(), expectedVersion);
          if (!product.status().equals("DRAFT") || !variant.status().equals("DRAFT")) {
            throw new CatalogException("INVALID_PRODUCT_STATE", 409);
          }
          var unit = repository.master(actor.businessId(), Kind.UNIT, unitId);
          var base = repository.master(actor.businessId(), Kind.UNIT, variant.baseUnitId());
          requireActiveUnits(unit, base);
          var mappings = repository.variantUnits(actor.businessId(), variantId);
          var before = mappings.stream().filter(value -> value.unitId().equals(unitId)).findFirst().orElse(null);
          if (before != null && before.historicalUsed()) { throw new CatalogException("HISTORICAL_UNIT_IN_USE", 409); }
          if (before == null && mappings.size() >= 50) { throw new CatalogException("UNIT_MAPPING_LIMIT_REACHED", 409); }
          if (before != null && before.version() == Long.MAX_VALUE) { throw new CatalogException("INVALID_CATALOG_INPUT", 422); }
          var after = new VariantUnit(before == null ? UUID.randomUUID() : before.id(), variantId, unitId,
              normalized.baseFactor(), normalized.saleAllowed(), normalized.purchaseAllowed(), normalized.wholePackOnly(),
              false, before == null ? 0 : before.version() + 1);
          var mapping = conversionMapping(actor.businessId(), variant, after, unit, base);
          var settings = repository.variantTracking(actor.businessId(), variantId);
          if (settings != null) {
            requireTrackingMapping(trackingSnapshot(actor.businessId(), product, variant, settings, base), after, unit);
          }
          // Validate the smallest permitted entry; unusable mappings must not be saved and later rounded.
          var precision = unit.fractionalAllowed() && !after.wholePackOnly() ? unit.precision() : 0;
          ConversionPolicy.toBase(actor.businessId(), variantId, mapping, BigDecimal.ONE.scaleByPowerOfTen(-precision));
          var now = now();
          repository.saveVariantUnit(actor.businessId(), after, before == null ? null : before.version(), now);
          validatePackHierarchy(actor.businessId(), variant, repository.packEdges(actor.businessId(), variantId));
          repository.advanceProductVersion(actor.businessId(), product.id(), expectedVersion, now);
          record(actor, Kind.PRODUCT, product.id(), expectedVersion, expectedVersion + 1, reason,
              before == null ? Map.of("version", expectedVersion) : Map.of("version", expectedVersion, "unitMapping", before),
              Map.of("version", expectedVersion + 1, "unitMapping", after), now);
          return new ResultReference("CATALOG_PRODUCT", product.id(), expectedVersion + 1);
        });
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public VariantUnits variantUnits(UUID variantId) {
    var actor = actor();
    require(actor, "catalog.read", "READ");
    var variant = repository.variant(actor.businessId(), variantId);
    var product = repository.product(actor.businessId(), variant.productId());
    return new VariantUnits(variantId, product.id(), product.version(), repository.variantUnits(actor.businessId(), variantId));
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public ConversionPreview previewConversion(UUID variantId, UUID unitId, String quantity) {
    var actor = actor();
    require(actor, "catalog.read", "READ");
    if (quantity == null || quantity.length() > 21 || !quantity.matches("[0-9]{1,14}(\\.[0-9]{1,6})?")) {
      throw new CatalogException("INVALID_QUERY", 400);
    }
    var variant = repository.variant(actor.businessId(), variantId);
    var product = repository.product(actor.businessId(), variant.productId());
    var value = repository.variantUnits(actor.businessId(), variantId).stream()
        .filter(mapping -> mapping.unitId().equals(unitId)).findFirst().orElseThrow(() -> new CatalogException("NOT_FOUND", 404));
    var unit = repository.master(actor.businessId(), Kind.UNIT, unitId);
    var base = repository.master(actor.businessId(), Kind.UNIT, variant.baseUnitId());
    requireActiveUnits(unit, base);
    var settings = repository.variantTracking(actor.businessId(), variantId);
    if (settings != null) {
      requireTrackingMapping(trackingSnapshot(actor.businessId(), product, variant, settings, base), value, unit);
    }
    var snapshot = ConversionPolicy.toBase(actor.businessId(), variantId,
        conversionMapping(actor.businessId(), variant, value, unit, base), new BigDecimal(quantity));
    return new ConversionPreview(variantId, product.id(), product.version(), value.id(), value.version(), unitId,
        variant.baseUnitId(), VariantUnitPolicy.decimal(snapshot.quantity()), value.baseFactor(),
        VariantUnitPolicy.decimal(snapshot.baseQuantity()));
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public UnitConversionPreview previewUnitConversion(UUID variantId, UUID fromUnitId, UUID toUnitId, String quantity) {
    var actor = actor(); require(actor, "catalog.read", "READ");
    if (quantity == null || quantity.length() > 21 || !quantity.matches("[0-9]{1,14}(\\.[0-9]{1,6})?")) {
      throw new CatalogException("INVALID_QUERY", 400);
    }
    var tenant = actor.businessId();
    var variant = repository.variant(tenant, variantId);
    var product = repository.product(tenant, variant.productId());
    var mappings = repository.variantUnits(tenant, variantId);
    var source = mappings.stream().filter(value -> value.unitId().equals(fromUnitId)).findFirst()
        .orElseThrow(() -> new CatalogException("NOT_FOUND", 404));
    var target = mappings.stream().filter(value -> value.unitId().equals(toUnitId)).findFirst()
        .orElseThrow(() -> new CatalogException("NOT_FOUND", 404));
    var units = repository.variantUnitMasters(tenant, variantId);
    var base = repository.master(tenant, Kind.UNIT, variant.baseUnitId());
    var from = units.get(fromUnitId); var to = units.get(toUnitId);
    requireActiveUnits(from, base); requireActiveUnits(to, base);
    var settings = repository.variantTracking(tenant, variantId);
    if (settings != null) {
      var policy = trackingSnapshot(tenant, product, variant, settings, base);
      requireTrackingMapping(policy, source, from); requireTrackingMapping(policy, target, to);
    }
    var result = ConversionPolicy.betweenUnits(tenant, variantId,
        conversionMapping(tenant, variant, source, from, base), conversionMapping(tenant, variant, target, to, base), new BigDecimal(quantity));
    return new UnitConversionPreview(variantId, product.id(), product.version(), fromUnitId, toUnitId, base.id(),
        VariantUnitPolicy.decimal(new BigDecimal(quantity)), VariantUnitPolicy.decimal(result.quantity()),
        VariantUnitPolicy.decimal(result.baseQuantity()), source.id(), source.version(), target.id(), target.version());
  }

  private static TrackingPolicy trackingSnapshot(UUID tenant, Product product, Variant variant, TrackingSettings value, Master base) {
    VariantUnitPolicy.requireCanonicalDimension(base.code(), base.dimension().name());
    var dimension = switch (value.baseKind()) {
      case PIECE, PACK -> Dimension.COUNT;
      case MASS -> Dimension.MASS;
      case VOLUME -> Dimension.VOLUME;
      case LENGTH -> Dimension.LENGTH;
    };
    if (base.dimension() != dimension) { throw new CatalogValidationException("INVALID_TRACKING_POLICY"); }
    return new TrackingPolicy(tenant, variant.id(), value.id(), value.version(), product.type(), value.trackingMode(),
        value.baseKind(), new UnitPrecision(base.precision(), base.fractionalAllowed()), value.expiryRequired(),
        value.shelfLifeDays(), value.minimumRemainingDays(), value.nearExpiryDays(), value.variableWeight());
  }

  private static void requireTrackingMapping(TrackingPolicy policy, VariantUnit mapping, Master unit) {
    if ((policy.tracksSerials() && ((unit.fractionalAllowed() && !mapping.wholePackOnly())
        || new BigDecimal(mapping.baseFactor()).stripTrailingZeros().scale() > 0))
        || (policy.variableWeight() && unit.dimension() == Dimension.COUNT)) {
      throw new CatalogValidationException("INVALID_TRACKING_POLICY");
    }
  }

  private static ConversionPolicy.UnitMapping conversionMapping(
      UUID tenant, Variant variant, VariantUnit value, Master unit, Master base) {
    VariantUnitPolicy.requireCanonicalDimension(unit.code(), unit.dimension().name());
    VariantUnitPolicy.requireCanonicalDimension(base.code(), base.dimension().name());
    VariantUnitPolicy.requireDimensions(unit.dimension().name(), base.dimension().name(), value.wholePackOnly());
    VariantUnitPolicy.requireMeasuredFactor(unit.code(), base.code(), new BigDecimal(value.baseFactor()));
    return new ConversionPolicy.UnitMapping(tenant, variant.id(), value.id(), value.version(), unit.id(), base.id(),
        new UnitPrecision(unit.precision(), unit.fractionalAllowed()),
        new UnitPrecision(base.precision(), base.fractionalAllowed()), new BigDecimal(value.baseFactor()), value.wholePackOnly());
  }

  private static void requireActiveUnits(Master unit, Master base) {
    if (!unit.active() || !base.active()) { throw new CatalogException("INACTIVE_UNIT", 422); }
  }

  /** Internal activation/resolve validation, not a public read or authority to trade. */
  List<CatalogLifecycleModels.ConfiguredVariant> activationConfiguration(Product product) {
    var tenant = actor().businessId();
    if (product.type() != TrackingPolicy.ProductType.STOCKED_GOOD || product.variants().isEmpty())
      throw new CatalogException("UNSUPPORTED_ACTIVATION_CONFIGURATION", 409);
    var category = repository.master(tenant, Kind.CATEGORY, product.categoryId());
    if (!category.active()) throw new CatalogException("INACTIVE_CATALOG_REFERENCE", 409);
    for (var id : category.pathIds()) if (!repository.master(tenant, Kind.CATEGORY, id).active())
      throw new CatalogException("INACTIVE_CATALOG_REFERENCE", 409);
    requireReferences(tenant, product.categoryId(), product.manufacturerId(), product.brandId());
    if ((product.manufacturerId() != null && !repository.master(tenant, Kind.MANUFACTURER, product.manufacturerId()).active())
        || (product.brandId() != null && !repository.master(tenant, Kind.BRAND, product.brandId()).active()))
      throw new CatalogException("INACTIVE_CATALOG_REFERENCE", 409);
    var configured = new ArrayList<CatalogLifecycleModels.ConfiguredVariant>();
    for (var variant : product.variants()) {
      var base = repository.master(tenant, Kind.UNIT, variant.baseUnitId());
      if (!base.active()) throw new CatalogException("INACTIVE_UNIT", 409);
      var tracking = repository.variantTracking(tenant, variant.id());
      if (tracking == null) throw new CatalogException("TRACKING_REQUIRED", 409);
      var policy = trackingSnapshot(tenant, product, variant, tracking, base);
      if (tracking.trackingMode() != TrackingPolicy.TrackingMode.NONE || tracking.expiryRequired() || tracking.variableWeight())
        throw new CatalogException("UNSUPPORTED_ACTIVATION_TRACKING", 409);
      var units = repository.variantUnitMasters(tenant, variant.id());
      var saleUnits = new ArrayList<VariantUnit>();
      for (var mapping : repository.variantUnits(tenant, variant.id())) {
        var unit = units.get(mapping.unitId()); requireActiveUnits(unit, base);
        conversionMapping(tenant, variant, mapping, unit, base); requireTrackingMapping(policy, mapping, unit);
        if (mapping.saleAllowed()) saleUnits.add(mapping);
      }
      if (saleUnits.stream().noneMatch(value -> value.unitId().equals(base.id()) && new BigDecimal(value.baseFactor()).compareTo(BigDecimal.ONE) == 0))
        throw new CatalogException("BASE_SALE_UNIT_REQUIRED", 409);
      var barcodes = repository.draftBarcodes(tenant, variant.id()).stream().filter(value -> !value.status().equals("RETIRED")).toList();
      for (var barcode : barcodes) {
        var mapping = saleUnits.stream().filter(value -> value.unitId().equals(barcode.unitId())).findFirst()
            .orElseThrow(() -> new CatalogException("BARCODE_UNIT_NOT_SALE_ALLOWED", 409));
        if (new BigDecimal(mapping.baseFactor()).compareTo(new BigDecimal(barcode.baseFactor())) != 0)
          throw new CatalogException("BARCODE_CONVERSION_CHANGED", 409);
      }
      configured.add(new CatalogLifecycleModels.ConfiguredVariant(variant,base,tracking,
          units.values().stream().sorted(java.util.Comparator.comparing(value -> value.id().toString())).toList(),saleUnits,barcodes));
    }
    return List.copyOf(configured);
  }

  @Transactional(readOnly = true)
  public Page<Master> masters(Kind kind, String q, Boolean active, UUID parentId, int limit, String cursor) {
    var actor = actor();
    require(actor, "catalog.read", "READ");
    requireLimit(limit);
    if (kind == Kind.PRODUCT || (parentId != null && kind != Kind.CATEGORY)) {
      throw new CatalogException("INVALID_QUERY", 400);
    }
    var query = CatalogText.text(q, 128, false).toLowerCase(Locale.ROOT);
    if (parentId != null) { repository.master(actor.businessId(), Kind.CATEGORY, parentId); }
    var binding = hash(List.of("masters-v1", kind.name(), query, String.valueOf(active), String.valueOf(parentId), limit));
    var position = cursors.read(cursor, actor, binding);
    return page(repository.masters(actor.businessId(), kind, query, active, parentId, limit + 1, position),
        limit, position, actor, binding);
  }

  @Transactional(readOnly = true)
  public Page<HistoryEntry> history(Kind kind, UUID id, int limit, String cursor) {
    var actor = actor();
    require(actor, "catalog.read", "READ");
    require(actor, "catalog.history.read", "HISTORY_READ");
    requireLimit(limit);
    if (kind == Kind.PRODUCT) { repository.product(actor.businessId(), id); }
    else { repository.master(actor.businessId(), kind, id); }
    var binding = hash(List.of("history-v1", kind.name(), id, limit));
    var position = cursors.read(cursor, actor, binding);
    var rows = repository.history(actor.businessId(), kind, id, limit + 1, position).stream()
        .map(row -> new Row<>(historyEntry(row.value()), row.at(), row.id())).toList();
    return page(rows, limit, position, actor, binding);
  }

  @Transactional(readOnly = true)
  public Page<Master> compatibleBrands(String q, Boolean active, UUID manufacturerId, int limit, String cursor) {
    var actor = actor();
    require(actor, "catalog.read", "READ");
    requireLimit(limit);
    var query = CatalogText.text(q, 128, false).toLowerCase(Locale.ROOT);
    if (manufacturerId != null) repository.master(actor.businessId(), Kind.MANUFACTURER, manufacturerId);
    var binding = hash(List.of("compatible-brands-v1", query, String.valueOf(active), String.valueOf(manufacturerId), limit));
    var position = cursors.read(cursor, actor, binding);
    return page(repository.compatibleBrands(actor.businessId(), query, active, manufacturerId, limit + 1, position),
        limit, position, actor, binding);
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public VariantDetailSnapshot variantDetails(UUID id) {
    var actor = actor();
    require(actor, "catalog.read", "READ");
    var variant = repository.variant(actor.businessId(), id);
    var product = repository.product(actor.businessId(), variant.productId());
    return new VariantDetailSnapshot(id, product.id(), product.version(), repository.variantDetails(actor.businessId(), id));
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public VariantPackHierarchy packHierarchy(UUID id) {
    var actor = actor(); require(actor, "catalog.read", "READ");
    var variant = repository.variant(actor.businessId(), id);
    var product = repository.product(actor.businessId(), variant.productId());
    var base = repository.master(actor.businessId(), Kind.UNIT, variant.baseUnitId());
    var units = new TreeMap<UUID, PackUnit>();
    units.put(base.id(), new PackUnit(base.id(), base.code(), "1", base.active(), false));
    var masters = repository.variantUnitMasters(actor.businessId(), id);
    for (var mapping : repository.variantUnits(actor.businessId(), id)) {
      var unit = masters.get(mapping.unitId());
      units.put(unit.id(), new PackUnit(unit.id(), unit.code(), mapping.baseFactor(), unit.active(), mapping.historicalUsed()));
    }
    return new VariantPackHierarchy(id, product.id(), product.version(), List.copyOf(units.values()), repository.packEdges(actor.businessId(), id));
  }

  @Transactional
  public MutationResult setPackHierarchy(UUID id, long expectedVersion, UUID key, PackHierarchyInput input) {
    var actor = actor(); require(actor, "catalog.manage", "MANAGE"); require(actor, "catalog.units.manage", "UNITS_MANAGE");
    if (input == null || input.edges() == null || input.edges().size() > 50) throw new CatalogValidationException("INVALID_PACK_HIERARCHY");
    var edges = new ArrayList<PackEdge>();
    for (var edge : input.edges()) {
      if (edge == null || edge.parentUnitId() == null || edge.childUnitId() == null || edge.childCount() == null
          || !edge.childCount().matches("[0-9]{1,14}")) throw new CatalogValidationException("INVALID_PACK_HIERARCHY");
      edges.add(new PackEdge(edge.parentUnitId(), edge.childUnitId(), new BigDecimal(edge.childCount()).toPlainString().replaceFirst("^0+(?!$)", "")));
    }
    edges.sort(java.util.Comparator.comparing((PackEdge edge) -> edge.parentUnitId().toString()).thenComparing(edge -> edge.childUnitId().toString()));
    var normalized = new PackHierarchyInput(List.copyOf(edges), CatalogText.text(input.reason(), 500, true));
    var parent = repository.variant(actor.businessId(), id).productId();
    return execute(actor, key, Kind.PRODUCT, parent, expectedVersion, "SET_PACK_HIERARCHY", Map.of("variantId", id, "input", normalized), () -> {
      var variant = repository.variant(actor.businessId(), id); var product = repository.product(actor.businessId(), parent);
      requireVersion(product.version(), expectedVersion);
      if (!product.status().equals("DRAFT") || !variant.status().equals("DRAFT")) throw new CatalogException("INVALID_PRODUCT_STATE", 409);
      var before = repository.packEdges(actor.businessId(), id);
      var historical = repository.variantUnits(actor.businessId(), id).stream().filter(VariantUnit::historicalUsed).map(VariantUnit::unitId).collect(java.util.stream.Collectors.toSet());
      var changed = new java.util.HashSet<>(before); changed.addAll(normalized.edges());
      var same = new java.util.HashSet<>(before); same.retainAll(normalized.edges()); changed.removeAll(same);
      if (changed.stream().anyMatch(edge -> historical.contains(edge.parentUnitId()) || historical.contains(edge.childUnitId()))) throw new CatalogException("HISTORICAL_UNIT_IN_USE", 409);
      validatePackHierarchy(actor.businessId(), variant, normalized.edges());
      repository.replacePackEdges(actor.businessId(), id, normalized.edges());
      var now = now(); repository.advanceProductVersion(actor.businessId(), parent, expectedVersion, now);
      record(actor, Kind.PRODUCT, parent, expectedVersion, expectedVersion + 1, normalized.reason(),
          Map.of("variantId", id, "version", expectedVersion, "packHierarchy", before),
          Map.of("variantId", id, "version", expectedVersion + 1, "packHierarchy", normalized.edges()), now);
      return new ResultReference("CATALOG_PRODUCT", parent, expectedVersion + 1);
    });
  }

  private void validatePackHierarchy(UUID tenant, Variant variant, List<PackEdge> edges) {
    if (edges.isEmpty()) return;
    var tracking = repository.variantTracking(tenant, variant.id());
    if (tracking != null && tracking.variableWeight()) throw new CatalogValidationException("INVALID_PACK_HIERARCHY");
    var base = repository.master(tenant, Kind.UNIT, variant.baseUnitId());
    var masters = new java.util.HashMap<>(repository.variantUnitMasters(tenant, variant.id())); masters.put(base.id(), base);
    var precision = new UnitPrecision(base.precision(), base.fractionalAllowed());
    var nodes = new java.util.HashMap<UUID, ConversionPolicy.UnitMapping>();
    nodes.put(base.id(), new ConversionPolicy.UnitMapping(tenant, variant.id(), variant.id(), 0, base.id(), base.id(), precision, precision, BigDecimal.ONE, false));
    for (var mapping : repository.variantUnits(tenant, variant.id())) {
      nodes.put(mapping.unitId(), conversionMapping(tenant, variant, mapping, masters.get(mapping.unitId()), base));
    }
    for (var edge : edges) {
      var parent = masters.get(edge.parentUnitId()); var child = masters.get(edge.childUnitId());
      if (parent == null || child == null) throw new CatalogValidationException("INVALID_PACK_HIERARCHY");
      requireActiveUnits(parent, base); requireActiveUnits(child, base);
    }
    PackHierarchy.validate(edges.stream().map(edge -> new PackHierarchy.Edge(edge.parentUnitId(), edge.childUnitId(), new BigDecimal(edge.childCount()))).toList(), nodes);
  }

  @Transactional
  public MutationResult setVariantDetails(UUID id, long expectedVersion, UUID key, VariantDetailsInput input) {
    var actor = actor();
    require(actor, "catalog.manage", "MANAGE");
    if (input == null || input.manufacturerPartNumber() == null || input.countryOfOrigin() == null || input.storageNotes() == null) {
      throw new CatalogException("INVALID_CATALOG_INPUT", 422);
    }
    var normalized = new VariantDetailsInput(CatalogText.text(input.manufacturerPartNumber(), 200, false),
        CatalogText.text(input.countryOfOrigin(), 200, false), CatalogText.multilineText(input.storageNotes(), 2000),
        CatalogText.text(input.reason(), 500, true));
    var parent = repository.variant(actor.businessId(), id).productId();
    return execute(actor, key, Kind.PRODUCT, parent, expectedVersion, "SET_VARIANT_DETAILS",
        Map.of("variantId", id, "input", normalized), () -> {
          var variant = repository.variant(actor.businessId(), id);
          var product = repository.product(actor.businessId(), parent);
          requireVersion(product.version(), expectedVersion);
          if (!product.status().equals("DRAFT") || !variant.status().equals("DRAFT")) throw new CatalogException("INVALID_PRODUCT_STATE", 409);
          var before = repository.variantDetails(actor.businessId(), id);
          var after = new VariantDetails(normalized.manufacturerPartNumber(), normalized.countryOfOrigin(), normalized.storageNotes());
          var now = now();
          repository.replaceVariantDetails(actor.businessId(), id, after, before != null, now);
          repository.advanceProductVersion(actor.businessId(), parent, expectedVersion, now);
          record(actor, Kind.PRODUCT, parent, expectedVersion, expectedVersion + 1, normalized.reason(),
              new VariantDetailSnapshot(id, parent, expectedVersion, before),
              new VariantDetailSnapshot(id, parent, expectedVersion + 1, after), now);
          return new ResultReference("CATALOG_PRODUCT", parent, expectedVersion + 1);
        });
  }

  private MutationResult createMaster(BrowserActor actor, UUID key, Master value) {
    var payload = state(value);
    payload.remove("id");
    return execute(actor, key, value.kind(), null, 0, "CREATE", payload, () -> {
      if (value.manufacturerId() != null) { repository.master(actor.businessId(), Kind.MANUFACTURER, value.manufacturerId()); }
      Master saved = value;
      if (value.kind() == Kind.CATEGORY) {
        var path = categoryParent(actor.businessId(), value.id(), value.parentId(), 1);
        saved = new Master(value.id(), value.kind(), null, value.names(), true, 0, value.parentId(),
            append(path, value.id()), null, null, null, null);
      }
      if (value.code() != null && repository.codeExists(actor.businessId(), value.kind(), value.code())) {
        throw new CatalogException("CODE_CONFLICT", 409);
      }
      var now = now();
      repository.insertMaster(actor.businessId(), saved, now);
      record(actor, value.kind(), value.id(), null, 0, null, null, saved, now);
      return new ResultReference("CATALOG_" + value.kind().name(), value.id(), 0);
    });
  }

  private MutationResult execute(BrowserActor actor, UUID key, Kind kind, UUID source, long version,
      String action, Object payload, Supplier<ResultReference> mutation) {
    if (key == null || version < 0 || version == Long.MAX_VALUE) { throw new CatalogException("INVALID_CATALOG_INPUT", 422); }
    Runnable authorize = () -> {
      require(actor, "catalog.manage", "MANAGE");
      if (kind == Kind.UNIT || action.equals("SET_UNIT_MAPPING") || action.equals("SET_PACK_HIERARCHY")) { require(actor, "catalog.units.manage", "UNITS_MANAGE"); }
      if (action.equals("ASSIGN_DRAFT_BARCODE") || action.equals("RETIRE_DRAFT_BARCODE")) {
        require(actor, "barcode.manage", "BARCODE_MANAGE");
      }
    };
    var command = new Command(actor.businessId(), null, actor.userId(), "CATALOG_" + kind + "_" + action,
        key, source == null ? "BUSINESS" : "CATALOG_" + kind,
        source == null ? actor.businessId() : source, version, hash(payload));
    var result = commands.execute(command, authorize, () -> {
      // Recheck after the tenant mutex as well: waiting for a lock cannot preserve a revoked grant.
      authorize.run();
      return mutation.get();
    });
    authorize.run();
    return new MutationResult(result.resourceId(), result.resourceVersion(), kind == Kind.PRODUCT ? "DRAFT" : "READY");
  }

  private List<UUID> categoryParent(UUID tenant, UUID id, UUID parent, int subtreeDepth) {
    if (id.equals(parent)) { throw new CatalogException("CATEGORY_CYCLE", 422); }
    var path = parent == null ? List.<UUID>of() : repository.master(tenant, Kind.CATEGORY, parent).pathIds();
    if (path.contains(id)) { throw new CatalogException("CATEGORY_CYCLE", 422); }
    if (path.size() + subtreeDepth > 32) { throw new CatalogException("CATEGORY_DEPTH_EXCEEDED", 422); }
    return path;
  }

  private void requireReferences(UUID tenant, UUID category, UUID manufacturer, UUID brand) {
    repository.master(tenant, Kind.CATEGORY, category);
    if (manufacturer != null) { repository.master(tenant, Kind.MANUFACTURER, manufacturer); }
    if (brand != null) {
      var master = repository.master(tenant, Kind.BRAND, brand);
      if (master.manufacturerId() != null && !master.manufacturerId().equals(manufacturer)) {
        throw new CatalogException("BRAND_MANUFACTURER_MISMATCH", 422);
      }
    }
  }

  private void record(BrowserActor actor, Kind kind, UUID id, Long from, long to, String reason,
      Object before, Object after, Instant now) {
    var change = UUID.randomUUID();
    var correlation = UUID.randomUUID();
    repository.insertChange(actor.businessId(), change, kind, id, actor.userId(), from, to, reason,
        before == null ? null : json.writeValueAsString(canonical(before)),
        json.writeValueAsString(canonical(after)), now, correlation);
    audit.appendCatalogChange(new AuditRecorder.CatalogChange(actor.businessId(), actor.userId(),
        actor.authorizationEpoch(), correlation, change));
  }

  @SuppressWarnings("unchecked")
  private Map<String, Object> state(Object value) {
    return new TreeMap<>(json.convertValue(value, Map.class));
  }

  private Map<String, Object> productMetadataState(Product value) {
    var metadata = state(value);
    metadata.remove("variants");
    return metadata;
  }

  private Object canonical(Object value) {
    if (value == null) { return null; }
    if (value instanceof Map<?, ?> map) {
      var sorted = new TreeMap<String, Object>();
      map.forEach((key, item) -> sorted.put((String) key, canonical(item)));
      return sorted;
    }
    if (value instanceof List<?> list) { return list.stream().map(this::canonical).toList(); }
    if (value.getClass().isRecord()) { return canonical(state(value)); }
    return value;
  }

  private String hash(Object value) {
    return LocalCommandExecutor.hashCanonicalPayload("catalog-v1:" + json.writeValueAsString(canonical(value)));
  }

  @SuppressWarnings("unchecked")
  private HistoryEntry historyEntry(StoredChange value) {
    Map<String, Object> before = value.before() == null ? Map.of() : json.readValue(value.before(), Map.class);
    Map<String, Object> after = json.readValue(value.after(), Map.class);
    var fields = new TreeSet<>(after.keySet());
    fields.addAll(before.keySet());
    var changes = fields.stream().filter(field -> !Objects.equals(before.get(field), after.get(field)))
        .map(field -> new Change(field, before.get(field), after.get(field))).toList();
    // The pseudonymous actor is evidence, not a directory-profile disclosure or user-detail grant.
    return new HistoryEntry(value.id(), value.at(), new ActorRef("USER", value.actorId(), false),
        value.action(), value.reason(), value.fromVersion(), value.toVersion(), changes);
  }

  private <T> Page<T> page(List<Row<T>> rows, int limit, CatalogCursor.Position position,
      BrowserActor actor, String binding) {
    var visible = rows.subList(0, Math.min(limit, rows.size()));
    var last = visible.isEmpty() ? null : visible.getLast();
    var next = rows.size() <= limit ? null : cursors.write(position, last.at(), last.id(), actor, binding);
    return new Page<>(visible.stream().map(Row::value).toList(), next, position.cutoff(), "COMPLETE");
  }

  private void require(BrowserActor actor, String permission, String action) {
    access.require(actor, permission, new ResourceContext(actor.businessId(), ResourceContext.ScopeKind.ORGANIZATION,
        null, "catalog", null, null, action, ResourceContext.OwnershipPolicy.NONE, null, ResourceContext.Sensitivity.INTERNAL));
  }

  private static BrowserActor actor() {
    var authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || !authentication.isAuthenticated()
        || !(authentication.getPrincipal() instanceof BrowserActor actor) || actor.businessId() == null) {
      throw new AccessDeniedException("The action is not authorized");
    }
    return actor;
  }

  private static List<UUID> append(List<UUID> path, UUID id) {
    var result = new ArrayList<>(path); result.add(id); return List.copyOf(result);
  }

  private static void requireVersion(long actual, long expected) {
    if (actual != expected) { throw new CatalogException("VERSION_CONFLICT", 412); }
  }

  private static void requireLimit(int limit) {
    if (limit < 1 || limit > 200) { throw new CatalogException("INVALID_QUERY", 400); }
  }

  private static Instant now() { return Instant.now().truncatedTo(ChronoUnit.MICROS); }
}
