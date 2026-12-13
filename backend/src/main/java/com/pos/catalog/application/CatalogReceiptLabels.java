package com.pos.catalog.application;
import java.util.UUID;
/** Immutable sale display facts captured by the catalog owner, not later live receipt lookups. */
public interface CatalogReceiptLabels {
  Labels capture(UUID variantId);
  record Labels(String productSku,String variantSku,String productName,String unitCode,String unitName) {}
}
