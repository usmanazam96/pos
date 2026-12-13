create table catalog_product_search_alias (
  tenant_id uuid not null,
  product_id uuid not null,
  position integer not null check (position between 0 and 19),
  locale varchar(7) not null check (locale in ('en','ur','ur-Latn')),
  display_text varchar(200) not null check (length(display_text) > 0),
  normalized_text varchar(1024) not null check (length(normalized_text) > 0),
  normalization_version smallint not null check (normalization_version = 1),
  primary key (tenant_id, product_id, position),
  unique (tenant_id, product_id, normalized_text),
  foreign key (tenant_id, product_id) references catalog_product(tenant_id, id)
);
