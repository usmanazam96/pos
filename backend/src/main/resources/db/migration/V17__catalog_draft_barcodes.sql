create table catalog_draft_barcode (
  id uuid primary key,
  tenant_id uuid not null references business(id),
  variant_id uuid not null,
  unit_id uuid not null,
  symbology varchar(10) not null check (symbology in ('EAN_13','UPC_A')),
  raw_value varchar(13) not null,
  canonical_gtin14 varchar(14) not null check (length(canonical_gtin14) = 14),
  base_factor numeric(24,8) not null check (base_factor > 0),
  reason varchar(500) not null,
  created_at timestamp(6) with time zone not null,
  unique (tenant_id, id),
  unique (tenant_id, canonical_gtin14),
  foreign key (tenant_id, variant_id) references catalog_variant(tenant_id, id),
  foreign key (tenant_id, unit_id) references catalog_unit(tenant_id, id),
  check ((symbology = 'EAN_13' and length(raw_value) = 13 and canonical_gtin14 = '0' || raw_value)
      or (symbology = 'UPC_A' and length(raw_value) = 12 and canonical_gtin14 = '00' || raw_value))
);
create index idx_catalog_draft_barcode_variant on catalog_draft_barcode(tenant_id, variant_id, id);

insert into access_permission (code, resource, action, risk_level, sensitivity, delegation_class)
select 'barcode.read', 'catalog', 'BARCODE_READ', 'LOW', 'INTERNAL', 'STANDARD'
where not exists (select 1 from access_permission where code = 'barcode.read');
insert into access_permission (code, resource, action, risk_level, sensitivity, delegation_class)
select 'barcode.manage', 'catalog', 'BARCODE_MANAGE', 'LOW', 'INTERNAL', 'STANDARD'
where not exists (select 1 from access_permission where code = 'barcode.manage');
