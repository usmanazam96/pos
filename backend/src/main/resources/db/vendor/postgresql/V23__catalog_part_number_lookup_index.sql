create index idx_catalog_variant_part_lookup on catalog_variant_descriptive_details
  (tenant_id, (manufacturer_part_number collate "C") text_pattern_ops);
