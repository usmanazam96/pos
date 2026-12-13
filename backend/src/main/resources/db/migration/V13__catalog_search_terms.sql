alter table catalog_variant add constraint uq_catalog_variant_tenant_product_id
  unique (tenant_id, product_id, id);

create table catalog_search_term (
  tenant_id uuid not null,
  product_id uuid not null,
  variant_id uuid,
  subject_kind varchar(16) not null check (subject_kind in ('PRODUCT', 'VARIANT')),
  subject_id uuid not null,
  locale varchar(2) not null check (locale in ('en', 'ur')),
  kind varchar(16) not null check (kind = 'NAME'),
  display_text varchar(200) not null,
  normalized_text varchar(1024) not null,
  normalization_version smallint not null check (normalization_version = 1),
  source_revision bigint not null check (source_revision >= 0),
  foreign key (tenant_id, product_id) references catalog_product(tenant_id, id),
  foreign key (tenant_id, product_id, variant_id)
    references catalog_variant(tenant_id, product_id, id),
  check ((subject_kind = 'PRODUCT' and variant_id is null and subject_id = product_id)
      or (subject_kind = 'VARIANT' and variant_id is not null and subject_id = variant_id)),
  unique (tenant_id, normalization_version, subject_kind, subject_id, locale, kind, normalized_text)
);

create index idx_catalog_search_term_product on catalog_search_term(tenant_id, product_id, subject_kind);
create index idx_catalog_search_term_subject on catalog_search_term(tenant_id, subject_kind, subject_id);
create index idx_catalog_product_manufacturer on catalog_product(tenant_id, manufacturer_id);
create index idx_catalog_product_brand on catalog_product(tenant_id, brand_id);
