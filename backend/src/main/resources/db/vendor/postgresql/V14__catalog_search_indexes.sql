create extension if not exists pg_trgm;

create index idx_catalog_search_term_exact on catalog_search_term
  (tenant_id, normalization_version, kind, normalized_text collate "C", locale);
create index idx_catalog_search_term_prefix on catalog_search_term
  (tenant_id, normalization_version, kind, (normalized_text collate "C") text_pattern_ops, locale);
create index idx_catalog_search_term_trigram on catalog_search_term
  using gin ((normalized_text collate "C") gin_trgm_ops);
