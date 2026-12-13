package com.pos.catalog.application;

import com.pos.catalog.domain.TrackingPolicy.BaseKind;
import com.pos.catalog.domain.TrackingPolicy.ProductType;
import com.pos.catalog.domain.TrackingPolicy.TrackingMode;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.annotation.JsonDeserialize;

/** Administrative projections deliberately contain no cost, stock, tax or trading authority. */
public final class CatalogModels {

  private CatalogModels() {}

  public enum Kind { MANUFACTURER, BRAND, CATEGORY, UNIT, PRODUCT }

  public enum Dimension { COUNT, MASS, VOLUME, LENGTH }

  public enum SetupStatus { CONFIGURED, NOT_CONFIGURED, NEEDS_REVIEW, NOT_ASSESSED }

  public record SetupCheck(String code, SetupStatus status, String issueCode) {}

  public record VariantSetupReview(UUID variantId, UUID productId, long version, Instant asOf,
      String scope, boolean activationAvailable, List<SetupCheck> checks) {
    public VariantSetupReview { checks = List.copyOf(checks); }
  }

  public record DraftBarcodeInput(UUID unitId,
      @JsonDeserialize(using = BarcodeStringDeserializer.class) String rawValue,
      @JsonDeserialize(using = BarcodeStringDeserializer.class) String symbology, String reason) {}

  public record RetireDraftBarcodeInput(String reason) {}

  public record DraftBarcode(UUID id, UUID variantId, UUID unitId, String symbology,
      String rawValue, String canonicalGtin14, String baseFactor, String status) {}

  /** Administrative identity lookup; no price, stock, scanner handoff or trading authority. */
  public record DraftBarcodeLookup(DraftBarcode assignment, UUID productId, String productSku,
      Map<String, String> productNames, String productStatus, long productVersion,
      String variantSku, String variantStatus) {
    public DraftBarcodeLookup { productNames = Map.copyOf(productNames); }
  }

  public record DraftBarcodes(UUID variantId, UUID productId, long version, List<DraftBarcode> items) {
    public DraftBarcodes { items = List.copyOf(items); }
  }

  public record ManufacturerInput(String code, String legalName, String displayName, boolean active) {}

  public record BrandInput(String name, UUID manufacturerId) {}

  public record ManufacturerNamesInput(
      @JsonDeserialize(using = MasterNameStringDeserializer.class) String legalName,
      @JsonDeserialize(using = MasterNameStringDeserializer.class) String displayName,
      @JsonDeserialize(using = MasterNameStringDeserializer.class) String reason) {}

  public record BrandNameInput(
      @JsonDeserialize(using = MasterNameStringDeserializer.class) String name,
      @JsonDeserialize(using = MasterNameStringDeserializer.class) String reason) {}

  public record UnitNameInput(
      @JsonDeserialize(using = MasterNameStringDeserializer.class) String name,
      @JsonDeserialize(using = MasterNameStringDeserializer.class) String reason) {}

  public record CategoryInput(String name, UUID parentId, String reason) {}

  public record UnitInput(String code, Dimension dimension, int precision, boolean fractionalAllowed) {}

  public record MasterStatusInput(
      @JsonDeserialize(using = BooleanFlagDeserializer.class) Boolean active, String reason) {}

  public record SearchAlias(
      @JsonDeserialize(using = SearchAliasStringDeserializer.class) String locale,
      @JsonDeserialize(using = SearchAliasStringDeserializer.class) String text) {}

  public record SearchAliasesInput(List<SearchAlias> items,
      @JsonDeserialize(using = SearchAliasStringDeserializer.class) String reason) {}

  public record ProductSearchAliases(UUID productId, long version, List<SearchAlias> items) {
    public ProductSearchAliases { items = List.copyOf(items); }
  }

  public record ProductInput(
      String sku, Map<String, String> names, String description, UUID categoryId,
      UUID manufacturerId, UUID brandId, ProductType type) {}

  /** Draft identity only; no tracking, conversion, price or activation policy is implied. */
  public record VariantInput(String sku, Map<String, String> attributes, UUID baseUnitId) {}

  public record Variant(
      UUID id, UUID productId, String sku, Map<String, String> attributes,
      UUID baseUnitId, String status, long version) {
    public Variant { attributes = Map.copyOf(attributes); }
  }

  /** Complete draft mapping replacement; explicit flags distinguish omission from false. */
  public record VariantUnitInput(
      @JsonDeserialize(using = DecimalStringDeserializer.class) String baseFactor,
      @JsonDeserialize(using = BooleanFlagDeserializer.class) Boolean saleAllowed,
      @JsonDeserialize(using = BooleanFlagDeserializer.class) Boolean purchaseAllowed,
      @JsonDeserialize(using = BooleanFlagDeserializer.class) Boolean wholePackOnly, String reason) {}

  public record VariantUnit(
      UUID id, UUID variantId, UUID unitId, String baseFactor, boolean saleAllowed,
      boolean purchaseAllowed, boolean wholePackOnly, boolean historicalUsed, long version) {}

  /** The version belongs to the parent product and is the precondition for mapping writes. */
  public record VariantUnits(UUID variantId, UUID productId, long version, List<VariantUnit> items) {
    public VariantUnits { items = List.copyOf(items); }
  }

  /** Advisory exact conversion, not a stock reservation or permission to trade. */
  public record ConversionPreview(
      UUID variantId, UUID productId, long version, UUID mappingId, long mappingVersion,
      UUID unitId, UUID baseUnitId, String quantity, String baseFactor, String baseQuantity) {}

  public record UnitConversionPreview(UUID variantId, UUID productId, long version, UUID fromUnitId, UUID toUnitId,
      UUID baseUnitId, String quantity, String convertedQuantity, String baseQuantity,
      UUID sourceMappingId, long sourceMappingVersion, UUID targetMappingId, long targetMappingVersion) {}

  /** Full draft policy replacement; actual lot dates and serial allocations are not catalog data. */
  public record VariantTrackingInput(
      @JsonDeserialize(using = TrackingEnumDeserializer.BaseKindValue.class) BaseKind baseKind,
      @JsonDeserialize(using = TrackingEnumDeserializer.TrackingModeValue.class) TrackingMode trackingMode,
      @JsonDeserialize(using = BooleanFlagDeserializer.class) Boolean expiryRequired,
      @JsonDeserialize(using = IntegerValueDeserializer.class) Integer shelfLifeDays,
      @JsonDeserialize(using = IntegerValueDeserializer.class) Integer minimumRemainingDays,
      @JsonDeserialize(using = IntegerValueDeserializer.class) Integer nearExpiryDays,
      @JsonDeserialize(using = BooleanFlagDeserializer.class) Boolean variableWeight, String reason) {}

  public record TrackingSettings(
      UUID id, UUID variantId, BaseKind baseKind, TrackingMode trackingMode,
      boolean expiryRequired, Integer shelfLifeDays, int minimumRemainingDays, int nearExpiryDays,
      boolean variableWeight, boolean historicalUsed, long version) {}

  /** Parent product revision governs writes; a null policy means it has never been configured. */
  public record VariantTracking(UUID variantId, UUID productId, long version, TrackingSettings policy) {}

  public record VariantDetailsInput(
      @JsonDeserialize(using = VariantDetailStringDeserializer.class) String manufacturerPartNumber,
      @JsonDeserialize(using = VariantDetailStringDeserializer.class) String countryOfOrigin,
      @JsonDeserialize(using = VariantDetailStringDeserializer.class) String storageNotes,
      @JsonDeserialize(using = VariantDetailStringDeserializer.class) String reason) {}

  public record VariantDetails(String manufacturerPartNumber, String countryOfOrigin, String storageNotes) {}

  /** Parent product revision governs writes; null details means no saved descriptive details. */
  public record VariantDetailSnapshot(UUID variantId, UUID productId, long version, VariantDetails details) {}

  public record PackEdge(UUID parentUnitId, UUID childUnitId,
      @JsonDeserialize(using = VariantDetailStringDeserializer.class) String childCount) {}
  public record PackHierarchyInput(List<PackEdge> edges,
      @JsonDeserialize(using = VariantDetailStringDeserializer.class) String reason) {}
  public record PackUnit(UUID unitId, String code, String baseFactor, boolean active, boolean historicalUsed) {}
  public record VariantPackHierarchy(UUID variantId, UUID productId, long version, List<PackUnit> units, List<PackEdge> edges) {
    public VariantPackHierarchy { units = List.copyOf(units); edges = List.copyOf(edges); }
  }

  /** Full replacement of the listed descriptive fields only; SKU and product type are immutable. */
  public record ProductMetadata(
      Map<String, String> names, String description, UUID categoryId,
      UUID manufacturerId, UUID brandId, String reason) {}

  public record Master(
      UUID id, Kind kind, String code, Map<String, String> names, boolean active, long version,
      UUID parentId, List<UUID> pathIds, UUID manufacturerId,
      Dimension dimension, Integer precision, Boolean fractionalAllowed) {
    public Master {
      names = Map.copyOf(names);
      pathIds = List.copyOf(pathIds);
    }
  }

  public record Product(
      UUID id, String sku, Map<String, String> names, String description, UUID categoryId,
      UUID manufacturerId, UUID brandId, String status, ProductType type, long version,
      Map<String, Boolean> inventoryPolicy, List<Variant> variants) {
    public Product {
      names = Map.copyOf(names);
      inventoryPolicy = Map.copyOf(inventoryPolicy);
      variants = List.copyOf(variants);
    }
  }

  /** Original immutable command result; reload detail to obtain the current editable revision. */
  public record MutationResult(UUID id, long version, String status) {}

  public record Page<T>(List<T> items, String nextCursor, Instant asOf, String completeness) {
    public Page { items = List.copyOf(items); }
  }

  public record Change(String field, Object before, Object after) {}

  public record ActorRef(String sourceType, UUID sourceId, boolean readable) {}

  public record HistoryEntry(
      UUID id, Instant at, ActorRef actorRef, String action, String safeReason,
      Long fromVersion, long toVersion, List<Change> changes) {
    public HistoryEntry { changes = List.copyOf(changes); }
  }
}
