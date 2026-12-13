-- Source capture and review only: these rows are not stock or accounting postings.
create table inventory_opening_source (
  id uuid primary key,
  tenant_id uuid not null,
  branch_id uuid not null,
  location_id uuid not null,
  variant_id uuid not null,
  product_id uuid not null,
  base_unit_id uuid not null,
  product_version bigint not null check (product_version >= 0),
  unit_version bigint not null check (unit_version >= 0),
  tracking_policy_id uuid not null,
  tracking_version bigint not null check (tracking_version >= 0),
  base_kind varchar(10) not null check (base_kind in ('PIECE','PACK','MASS','VOLUME','LENGTH')),
  base_quantity numeric(20,6) not null check (base_quantity > 0),
  total_cost_pkr numeric(22,8) not null check (total_cost_pkr >= 0),
  evidence_reference varchar(200) not null check (char_length(trim(evidence_reference)) between 1 and 200),
  reason varchar(500) not null check (char_length(trim(reason)) between 1 and 500),
  actor_id uuid not null references app_user(id),
  region_id uuid not null,
  region_version bigint not null check (region_version = 0),
  timezone varchar(80) not null,
  business_date date not null,
  captured_at timestamp(6) with time zone not null,
  unique (tenant_id,branch_id,id),
  foreign key (tenant_id,branch_id,location_id) references inventory_location(tenant_id,branch_id,id),
  foreign key (tenant_id,variant_id) references catalog_variant(tenant_id,id),
  foreign key (tenant_id,product_id) references catalog_product(tenant_id,id),
  foreign key (tenant_id,base_unit_id) references catalog_unit(tenant_id,id),
  foreign key (tenant_id,tracking_policy_id) references catalog_tracking_policy(tenant_id,id),
  foreign key (tenant_id,region_id) references branch_region(tenant_id,id)
);
create index idx_opening_source_branch on inventory_opening_source(tenant_id,branch_id,captured_at,id);

create table inventory_opening_approval (
  id uuid primary key,
  tenant_id uuid not null,
  branch_id uuid not null,
  source_id uuid not null,
  actor_id uuid not null references app_user(id),
  reason varchar(500) not null check (char_length(trim(reason)) between 1 and 500),
  approved_at timestamp(6) with time zone not null,
  unique (tenant_id,branch_id,source_id),
  unique (tenant_id,branch_id,id),
  foreign key (tenant_id,branch_id,source_id) references inventory_opening_source(tenant_id,branch_id,id)
);

alter table audit_event drop constraint ck_audit_event_action_target;
alter table audit_event add constraint ck_audit_event_action_target check (
  (action = 'BROWSER_CONTEXT_SELECTED' and target_type = 'BUSINESS' and target_id = tenant_id)
  or (action = 'CATALOG_CHANGED' and target_type = 'CATALOG_CHANGE')
  or (action = 'BRANCH_REGION_CONFIGURED' and target_type = 'BRANCH_REGION' and scope_kind = 'BRANCH')
  or (action = 'INVENTORY_LOCATION_CREATED' and target_type = 'INVENTORY_LOCATION' and scope_kind = 'BRANCH')
  or (action = 'OPENING_STOCK_PROPOSED' and target_type = 'OPENING_SOURCE' and scope_kind = 'BRANCH')
  or (action = 'OPENING_STOCK_APPROVED' and target_type = 'OPENING_APPROVAL' and scope_kind = 'BRANCH'));
alter table outbox_event drop constraint ck_outbox_event_type;
alter table outbox_event add constraint ck_outbox_event_type check (event_type in (
  'BROWSER_CONTEXT_SELECTED','CATALOG_CHANGED','BRANCH_REGION_CONFIGURED','INVENTORY_LOCATION_CREATED',
  'OPENING_STOCK_PROPOSED','OPENING_STOCK_APPROVED'));

-- Explicit grants remain an administrator responsibility; no demo/automatic grants.
insert into access_permission (code,resource,action,risk_level,sensitivity,delegation_class)
select 'inventory.adjust.post','inventory','ADJUST_POST','LOW','INTERNAL','STANDARD'
where not exists (select 1 from access_permission where code = 'inventory.adjust.post');
insert into access_permission (code,resource,action,risk_level,sensitivity,delegation_class)
select 'inventory.adjust.approve','inventory','ADJUST_APPROVE','LOW','INTERNAL','STANDARD'
where not exists (select 1 from access_permission where code = 'inventory.adjust.approve');
insert into access_permission (code,resource,action,risk_level,sensitivity,delegation_class)
select 'inventory.cost.read','inventory','COST_READ','LOW','INTERNAL','STANDARD'
where not exists (select 1 from access_permission where code = 'inventory.cost.read');
