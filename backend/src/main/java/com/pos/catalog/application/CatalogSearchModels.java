package com.pos.catalog.application;

import com.pos.catalog.application.CatalogModels.Variant;
import com.pos.catalog.domain.TrackingPolicy.ProductType;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class CatalogSearchModels {

  private CatalogSearchModels() {}

  public enum MatchType {
    EXACT_PRODUCT_SKU,
    EXACT_VARIANT_SKU,
    EXACT_NAME,
    EXACT_ALIAS,
    ALIAS_PREFIX,
    EXACT_PART_NUMBER,
    PART_NUMBER_PREFIX,
    NAME_PREFIX,
    NAME_SUBSTRING,
    NAME_FUZZY,
    BROWSE
  }

  public record Request(
      String q,
      String context,
      String status,
      UUID categoryId,
      UUID manufacturerId,
      UUID brandId,
      Integer limit,
      String cursor) {}

  public record ProductDiscoveryItem(
      UUID id,
      String sku,
      Map<String, String> names,
      String status,
      ProductType type,
      UUID categoryId,
      UUID manufacturerId,
      UUID brandId,
      List<Variant> variants,
      MatchType matchType) {
    public ProductDiscoveryItem {
      names = Map.copyOf(names);
      variants = List.copyOf(variants);
    }
  }

  public record ProductDiscoveryPage(
      List<ProductDiscoveryItem> items,
      String nextCursor,
      Instant asOf,
      String completeness) {
    public ProductDiscoveryPage { items = List.copyOf(items); }
  }
}
