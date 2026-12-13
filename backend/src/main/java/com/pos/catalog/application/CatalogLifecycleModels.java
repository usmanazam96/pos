package com.pos.catalog.application;

import com.pos.catalog.application.CatalogModels.DraftBarcode;
import com.pos.catalog.application.CatalogModels.Variant;
import com.pos.catalog.application.CatalogModels.VariantUnit;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class CatalogLifecycleModels {
  private CatalogLifecycleModels() {}
  public record ReasonInput(String reason) {}
  public record PublishInput(UUID variantId, UUID unitId,
      @JsonDeserialize(using = BarcodeStringDeserializer.class) String rawValue,
      @JsonDeserialize(using = BarcodeStringDeserializer.class) String symbology, String reason) {}
  public record ResolveInput(
      @JsonDeserialize(using = BarcodeStringDeserializer.class) String sku,
      @JsonDeserialize(using = BarcodeStringDeserializer.class) String rawValue,
      @JsonDeserialize(using = BarcodeStringDeserializer.class) String symbology) {}
  public record ConfiguredVariant(Variant variant, CatalogModels.Master baseUnit, CatalogModels.TrackingSettings tracking,
      List<CatalogModels.Master> units, List<VariantUnit> saleUnits, List<DraftBarcode> barcodes) {
    public ConfiguredVariant { units = List.copyOf(units); saleUnits = List.copyOf(saleUnits); barcodes = List.copyOf(barcodes); }
  }
  public record PriceFact(UUID id, UUID variantId, UUID unitId, long version, String unitPrice, boolean taxInclusive,
      Instant validFrom, Instant validUntil) {}
  /** Review input only: neither the digest nor the target revision is an approval. */
  public record ActivationCandidate(CatalogModels.Product product, long targetVersion, String configurationDigest,
      Instant asOf, Instant priceValidUntil, List<ConfiguredVariant> variants, List<PriceFact> prices, String scope) {
    public ActivationCandidate { variants = List.copyOf(variants); prices = List.copyOf(prices); }
  }
  public record State(UUID productId, String status, long version, List<Variant> variants) {
    public State { variants = List.copyOf(variants); }
  }
  public record IdentifierPeriod(UUID id, UUID productId, UUID variantId, UUID assignmentId, UUID unitId,
      String canonicalGtin14, String baseFactor, Instant validFrom, Instant validUntil) {}
  public record Resolution(UUID productId, UUID variantId, UUID unitId, String baseFactor,
      String identifierKind, String canonicalIdentity, UUID periodId, long productVersion, long variantVersion,
      Instant asOf, Instant validUntil, String scope) {}
}
