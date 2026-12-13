create table catalog_variant_unit (
  id uuid primary key,
  tenant_id uuid not null references business(id),
  variant_id uuid not null,
  unit_id uuid not null,
  base_factor numeric(24,8) not null check (base_factor > 0),
  sale_allowed boolean not null,
  purchase_allowed boolean not null,
  whole_pack_only boolean not null,
  historical_used boolean not null default false,
  version bigint not null check (version >= 0),
  created_at timestamp(6) with time zone not null,
  updated_at timestamp(6) with time zone not null,
  unique (tenant_id, id),
  unique (tenant_id, variant_id, unit_id),
  foreign key (tenant_id, variant_id) references catalog_variant(tenant_id, id),
  foreign key (tenant_id, unit_id) references catalog_unit(tenant_id, id)
);

create index idx_catalog_variant_unit_unit on catalog_variant_unit(tenant_id, unit_id);