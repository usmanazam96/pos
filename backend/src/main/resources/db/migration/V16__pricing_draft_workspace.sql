create table catalog_price_period (
  id uuid primary key,
  tenant_id uuid not null references business(id),
  variant_id uuid not null,
  unit_id uuid not null,
  tier_id uuid not null check (tier_id = '00000000-0000-0000-0000-000000000001'),
  branch_id uuid,
  version bigint not null check (version >= 0),
  unit_price numeric(24,8) not null check (unit_price >= 0),
  tax_inclusive boolean not null,
  valid_from timestamp(6) with time zone not null,
  valid_until timestamp(6) with time zone,
  created_at timestamp(6) with time zone not null,
  unique (tenant_id, id),
  foreign key (tenant_id, variant_id) references catalog_variant(tenant_id, id),
  foreign key (tenant_id, unit_id) references catalog_unit(tenant_id, id),
  foreign key (tenant_id, branch_id) references branch(business_id, id),
  check (valid_until is null or valid_until > valid_from)
);

create index idx_catalog_price_lookup
  on catalog_price_period(tenant_id, variant_id, unit_id, branch_id, valid_from, valid_until);

create table pricing_rule (
  id uuid primary key,
  tenant_id uuid not null references business(id),
  current_revision bigint not null check (current_revision >= 0),
  created_at timestamp(6) with time zone not null,
  updated_at timestamp(6) with time zone not null,
  unique (tenant_id, id)
);

create table pricing_rule_revision (
  tenant_id uuid not null,
  rule_id uuid not null,
  revision bigint not null check (revision >= 0),
  actor_id uuid not null references app_user(id),
  rule_state text not null,
  created_at timestamp(6) with time zone not null,
  primary key (tenant_id, rule_id, revision),
  foreign key (tenant_id, rule_id) references pricing_rule(tenant_id, id)
);

create table pricing_evaluation (
  id uuid primary key,
  tenant_id uuid not null references business(id),
  branch_id uuid not null,
  source_type varchar(32) not null check (source_type = 'RETAIL_SIMULATION'),
  source_id uuid not null,
  source_version bigint not null check (source_version >= 0),
  digest varchar(64) not null check (length(digest) = 64),
  snapshot text not null,
  created_at timestamp(6) with time zone not null,
  expires_at timestamp(6) with time zone not null,
  unique (tenant_id, id),
  foreign key (tenant_id, branch_id) references branch(business_id, id)
);

create index idx_pricing_evaluation_source
  on pricing_evaluation(tenant_id, source_type, source_id, created_at desc, id desc);

insert into access_permission (code, resource, action, risk_level, sensitivity, delegation_class)
select 'pricing.read', 'pricing', 'READ', 'LOW', 'INTERNAL', 'STANDARD'
where not exists (select 1 from access_permission where code = 'pricing.read');
insert into access_permission (code, resource, action, risk_level, sensitivity, delegation_class)
select 'pricing.manage', 'pricing', 'MANAGE', 'LOW', 'INTERNAL', 'STANDARD'
where not exists (select 1 from access_permission where code = 'pricing.manage');
insert into access_permission (code, resource, action, risk_level, sensitivity, delegation_class)
select 'pricing.simulate', 'pricing', 'SIMULATE', 'LOW', 'INTERNAL', 'STANDARD'
where not exists (select 1 from access_permission where code = 'pricing.simulate');