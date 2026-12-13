create table catalog_variant_pack_edge (
  tenant_id uuid not null,
  variant_id uuid not null,
  position integer not null check (position between 0 and 49),
  parent_unit_id uuid not null,
  child_unit_id uuid not null,
  child_count numeric(14,0) not null check (child_count > 0),
  primary key (tenant_id, variant_id, position),
  unique (tenant_id, variant_id, parent_unit_id, child_unit_id),
  check (parent_unit_id <> child_unit_id),
  foreign key (tenant_id, variant_id) references catalog_variant(tenant_id, id),
  foreign key (tenant_id, parent_unit_id) references catalog_unit(tenant_id, id),
  foreign key (tenant_id, child_unit_id) references catalog_unit(tenant_id, id)
);
