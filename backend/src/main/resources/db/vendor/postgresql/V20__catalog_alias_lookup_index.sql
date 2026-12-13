create index idx_catalog_alias_lookup on catalog_product_search_alias
  (tenant_id, normalization_version, (normalized_text collate "C") text_pattern_ops);
