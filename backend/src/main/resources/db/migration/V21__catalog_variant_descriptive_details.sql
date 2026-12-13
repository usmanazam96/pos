create table catalog_variant_descriptive_details (
  tenant_id uuid not null,
  variant_id uuid not null,
  manufacturer_part_number varchar(200) not null,
  country_of_origin varchar(200) not null,
  storage_notes varchar(2000) not null,
  created_at timestamp(6) with time zone not null,
  updated_at timestamp(6) with time zone not null,
  primary key (tenant_id, variant_id),
  foreign key (tenant_id, variant_id) references catalog_variant(tenant_id, id)
);
