create table catalog_variant (
  id uuid primary key,
  tenant_id uuid not null references business(id),
  product_id uuid not null,
  sku varchar(64) not null,
  normalized_sku varchar(64) not null,
  attributes varchar(4000) not null,
  attribute_signature varchar(64) not null check (length(attribute_signature) = 64),
  base_unit_id uuid not null,
  status varchar(20) not null check (status = 'DRAFT'),
  version bigint not null check (version = 0),
  created_at timestamp(6) with time zone not null,
  unique (tenant_id, id),
  unique (tenant_id, normalized_sku),
  unique (tenant_id, normalized_sku, id),
  unique (tenant_id, product_id, attribute_signature),
  foreign key (tenant_id, product_id) references catalog_product(tenant_id, id),
  foreign key (tenant_id, base_unit_id) references catalog_unit(tenant_id, id)
);

-- Extend the existing permanent namespace; retain all product reservations and their FKs.
alter table catalog_sku_identity add column variant_id uuid;
alter table catalog_sku_identity alter column product_id drop not null;
alter table catalog_sku_identity add constraint catalog_sku_variant_owner
  foreign key (tenant_id, normalized_sku, variant_id) references catalog_variant(tenant_id, normalized_sku, id);
alter table catalog_sku_identity add constraint catalog_sku_variant_unique unique (tenant_id, variant_id);
alter table catalog_sku_identity add constraint catalog_sku_exactly_one_owner
  check ((product_id is not null and variant_id is null) or (product_id is null and variant_id is not null));

create index idx_catalog_variant_product on catalog_variant(tenant_id, product_id, created_at, id);
create index idx_catalog_variant_unit on catalog_variant(tenant_id, base_unit_id);