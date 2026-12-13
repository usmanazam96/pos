create table catalog_manufacturer (
  id uuid primary key,
  tenant_id uuid not null references business(id),
  code varchar(64) not null,
  legal_name varchar(200) not null,
  display_name varchar(200) not null,
  active boolean not null,
  version bigint not null check (version >= 0),
  created_at timestamp(6) with time zone not null,
  updated_at timestamp(6) with time zone not null,
  unique (tenant_id, id),
  unique (tenant_id, code)
);

create table catalog_brand (
  id uuid primary key,
  tenant_id uuid not null references business(id),
  name varchar(200) not null,
  manufacturer_id uuid,
  active boolean not null,
  version bigint not null check (version >= 0),
  created_at timestamp(6) with time zone not null,
  updated_at timestamp(6) with time zone not null,
  unique (tenant_id, id),
  foreign key (tenant_id, manufacturer_id) references catalog_manufacturer(tenant_id, id)
);

create table catalog_category (
  id uuid primary key,
  tenant_id uuid not null references business(id),
  name varchar(200) not null,
  parent_id uuid,
  active boolean not null,
  version bigint not null check (version >= 0),
  created_at timestamp(6) with time zone not null,
  updated_at timestamp(6) with time zone not null,
  unique (tenant_id, id),
  foreign key (tenant_id, parent_id) references catalog_category(tenant_id, id),
  check (parent_id is null or parent_id <> id)
);

create table catalog_unit (
  id uuid primary key,
  tenant_id uuid not null references business(id),
  code varchar(64) not null,
  dimension varchar(20) not null check (dimension in ('COUNT', 'MASS', 'VOLUME', 'LENGTH')),
  quantity_precision integer not null check (quantity_precision between 0 and 6),
  fractional_allowed boolean not null,
  active boolean not null,
  version bigint not null check (version >= 0),
  created_at timestamp(6) with time zone not null,
  updated_at timestamp(6) with time zone not null,
  unique (tenant_id, id),
  unique (tenant_id, code)
);

create table catalog_product (
  id uuid primary key,
  tenant_id uuid not null references business(id),
  sku varchar(64) not null,
  normalized_sku varchar(64) not null,
  name_en varchar(200),
  name_ur varchar(200),
  description varchar(4000) not null,
  category_id uuid not null,
  manufacturer_id uuid,
  brand_id uuid,
  status varchar(20) not null check (status = 'DRAFT'),
  product_type varchar(30) not null check (product_type in ('STOCKED_GOOD', 'NON_STOCK_SERVICE')),
  version bigint not null check (version >= 0),
  created_at timestamp(6) with time zone not null,
  updated_at timestamp(6) with time zone not null,
  unique (tenant_id, id),
  unique (tenant_id, normalized_sku),
  unique (tenant_id, normalized_sku, id),
  foreign key (tenant_id, category_id) references catalog_category(tenant_id, id),
  foreign key (tenant_id, manufacturer_id) references catalog_manufacturer(tenant_id, id),
  foreign key (tenant_id, brand_id) references catalog_brand(tenant_id, id),
  check (name_en is not null or name_ur is not null)
);

-- Reserve identities permanently; future variant owners must use this same namespace.
create table catalog_sku_identity (
  tenant_id uuid not null,
  normalized_sku varchar(64) not null,
  product_id uuid not null,
  primary key (tenant_id, normalized_sku),
  unique (tenant_id, product_id),
  foreign key (tenant_id, normalized_sku, product_id) references catalog_product(tenant_id, normalized_sku, id)
);

create table catalog_change (
  id uuid primary key,
  tenant_id uuid not null references business(id),
  resource_kind varchar(20) not null check (resource_kind in ('MANUFACTURER', 'BRAND', 'CATEGORY', 'UNIT', 'PRODUCT')),
  resource_id uuid not null,
  actor_id uuid not null,
  action varchar(20) not null check (action in ('CREATED', 'UPDATED')),
  reason varchar(500),
  from_version bigint,
  to_version bigint not null check (to_version >= 0),
  before_state varchar(12000),
  after_state varchar(12000) not null,
  occurred_at timestamp(6) with time zone not null,
  correlation_id uuid not null,
  unique (tenant_id, id),
  unique (tenant_id, resource_kind, resource_id, to_version),
  foreign key (actor_id) references app_user(id),
  check ((action = 'CREATED' and from_version is null and to_version = 0 and before_state is null)
      or (action = 'UPDATED' and from_version >= 0 and to_version = from_version + 1 and before_state is not null))
);

create index idx_catalog_manufacturer_page on catalog_manufacturer(tenant_id, created_at desc, id desc);
create index idx_catalog_brand_page on catalog_brand(tenant_id, created_at desc, id desc);
create index idx_catalog_category_children on catalog_category(tenant_id, parent_id, created_at desc, id desc);
create index idx_catalog_unit_page on catalog_unit(tenant_id, created_at desc, id desc);
create index idx_catalog_product_category on catalog_product(tenant_id, category_id);
create index idx_catalog_change_page on catalog_change(tenant_id, resource_kind, resource_id, occurred_at desc, id desc);

-- Install capabilities, never grants. Existing installations retain their reviewed mappings.
insert into access_permission (code, resource, action, risk_level, sensitivity, delegation_class)
select 'catalog.read', 'catalog', 'READ', 'LOW', 'INTERNAL', 'STANDARD'
where not exists (select 1 from access_permission where code = 'catalog.read');
insert into access_permission (code, resource, action, risk_level, sensitivity, delegation_class)
select 'catalog.manage', 'catalog', 'MANAGE', 'LOW', 'INTERNAL', 'STANDARD'
where not exists (select 1 from access_permission where code = 'catalog.manage');
insert into access_permission (code, resource, action, risk_level, sensitivity, delegation_class)
select 'catalog.units.manage', 'catalog', 'UNITS_MANAGE', 'LOW', 'INTERNAL', 'STANDARD'
where not exists (select 1 from access_permission where code = 'catalog.units.manage');
insert into access_permission (code, resource, action, risk_level, sensitivity, delegation_class)
select 'catalog.history.read', 'catalog', 'HISTORY_READ', 'LOW', 'INTERNAL', 'STANDARD'
where not exists (select 1 from access_permission where code = 'catalog.history.read');