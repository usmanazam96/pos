-- Catalog owns the historical-use pin; inventory only calls its application port.
create table catalog_stock_usage (
  tenant_id uuid not null,
  variant_id uuid not null,
  base_unit_id uuid not null,
  tracking_policy_id uuid not null,
  primary key (tenant_id,variant_id),
  foreign key (tenant_id,variant_id) references catalog_variant(tenant_id,id),
  foreign key (tenant_id,base_unit_id) references catalog_unit(tenant_id,id),
  foreign key (tenant_id,tracking_policy_id) references catalog_tracking_policy(tenant_id,id)
);
create table inventory_opening_policy (
  id uuid primary key,
  tenant_id uuid not null,
  branch_id uuid not null,
  maximum_branch_value_pkr numeric(24,8) not null check (maximum_branch_value_pkr >= 0),
  reason varchar(500) not null check (char_length(trim(reason)) between 1 and 500),
  actor_id uuid not null references app_user(id),
  created_at timestamp(6) with time zone not null,
  unique (tenant_id,branch_id),
  unique (tenant_id,branch_id,id),
  foreign key (tenant_id,branch_id) references branch_region(tenant_id,branch_id)
);
alter table inventory_opening_approval add constraint uq_opening_approval_source unique (tenant_id,branch_id,source_id,id);
create table inventory_opening_posting (
  id uuid primary key,
  tenant_id uuid not null,
  branch_id uuid not null,
  source_id uuid not null,
  approval_id uuid not null,
  policy_id uuid not null,
  actor_id uuid not null references app_user(id),
  reason varchar(500) not null check (char_length(trim(reason)) between 1 and 500),
  posted_at timestamp(6) with time zone not null,
  unique (tenant_id,branch_id,id),
  unique (tenant_id,branch_id,source_id),
  unique (tenant_id,branch_id,id,source_id),
  foreign key (tenant_id,branch_id,source_id,approval_id) references inventory_opening_approval(tenant_id,branch_id,source_id,id),
  foreign key (tenant_id,branch_id,policy_id) references inventory_opening_policy(tenant_id,branch_id,id)
);
create table inventory_cost_pools (
  tenant_id uuid not null,
  branch_id uuid not null,
  variant_id uuid not null,
  owned_quantity numeric(20,6) not null check (owned_quantity >= 0),
  carrying_value_pkr numeric(24,8) not null check (carrying_value_pkr >= 0),
  version bigint not null check (version >= 0),
  primary key (tenant_id,branch_id,variant_id),
  foreign key (tenant_id,branch_id) references branch(business_id,id),
  foreign key (tenant_id,variant_id) references catalog_variant(tenant_id,id)
);
create table stock_pools (
  id uuid primary key,
  tenant_id uuid not null,
  branch_id uuid not null,
  location_id uuid not null,
  variant_id uuid not null,
  base_unit_id uuid not null,
  version bigint not null check (version >= 0),
  unique (tenant_id,branch_id,id),
  unique (tenant_id,branch_id,location_id,variant_id),
  unique (tenant_id,branch_id,id,location_id,variant_id),
  foreign key (tenant_id,branch_id,location_id) references inventory_location(tenant_id,branch_id,id),
  foreign key (tenant_id,variant_id) references catalog_variant(tenant_id,id),
  foreign key (tenant_id,base_unit_id) references catalog_unit(tenant_id,id)
);
create table inventory_balances (
  tenant_id uuid not null,
  branch_id uuid not null,
  pool_id uuid not null,
  segment_key varchar(20) not null check (segment_key = 'UNTRACKED'),
  on_hand numeric(20,6) not null check (on_hand >= 0),
  version bigint not null check (version >= 0),
  primary key (tenant_id,branch_id,pool_id,segment_key),
  foreign key (tenant_id,branch_id,pool_id) references stock_pools(tenant_id,branch_id,id)
);
create table stock_movements (
  id uuid primary key,
  tenant_id uuid not null,
  branch_id uuid not null,
  posting_id uuid not null check (posting_id = id),
  source_type varchar(30) not null check (source_type = 'OPENING_SOURCE'),
  source_id uuid not null,
  source_version bigint not null check (source_version = 1),
  line_id uuid not null check (line_id = source_id),
  operation varchar(20) not null check (operation = 'OPENING'),
  allocation_ordinal integer not null check (allocation_ordinal = 0),
  pool_id uuid not null,
  location_id uuid not null,
  variant_id uuid not null,
  base_unit_id uuid not null,
  base_quantity numeric(20,6) not null check (base_quantity > 0),
  base_factor numeric(24,8) not null check (base_factor = 1),
  unit_version bigint not null check (unit_version >= 0),
  tracking_version bigint not null check (tracking_version >= 0),
  business_date date not null,
  timezone varchar(80) not null,
  occurred_at timestamp(6) with time zone not null,
  actor_id uuid not null references app_user(id),
  reason varchar(500) not null,
  unique (tenant_id,branch_id,id),
  unique (tenant_id,source_type,source_id,line_id,operation,allocation_ordinal),
  foreign key (tenant_id,branch_id,posting_id,source_id) references inventory_opening_posting(tenant_id,branch_id,id,source_id),
  foreign key (tenant_id,branch_id,pool_id,location_id,variant_id) references stock_pools(tenant_id,branch_id,id,location_id,variant_id),
  foreign key (tenant_id,base_unit_id) references catalog_unit(tenant_id,id)
);
create index idx_stock_movement_scope on stock_movements(tenant_id,branch_id,location_id,variant_id,business_date,id);
create table inventory_cost_events (
  id uuid primary key,
  tenant_id uuid not null,
  branch_id uuid not null,
  variant_id uuid not null,
  movement_id uuid not null check (movement_id = id),
  base_quantity numeric(20,6) not null check (base_quantity > 0),
  accepted_value_pkr numeric(24,8) not null check (accepted_value_pkr >= 0),
  quantity_after numeric(20,6) not null check (quantity_after > 0),
  carrying_value_after_pkr numeric(24,8) not null check (carrying_value_after_pkr >= 0),
  average_base_cost_pkr numeric(24,8) not null check (average_base_cost_pkr >= 0),
  average_residual_pkr numeric(44,14) not null check (average_residual_pkr >= 0),
  pool_version bigint not null check (pool_version > 0),
  unique (tenant_id,branch_id,id),
  unique (tenant_id,branch_id,variant_id,pool_version),
  foreign key (tenant_id,branch_id,movement_id) references stock_movements(tenant_id,branch_id,id),
  foreign key (tenant_id,branch_id,variant_id) references inventory_cost_pools(tenant_id,branch_id,variant_id),
  check (carrying_value_after_pkr = average_base_cost_pkr * quantity_after + average_residual_pkr)
);
alter table audit_event drop constraint ck_audit_event_action_target;
alter table audit_event add constraint ck_audit_event_action_target check (
  (action = 'BROWSER_CONTEXT_SELECTED' and target_type = 'BUSINESS' and target_id = tenant_id)
  or (action = 'CATALOG_CHANGED' and target_type = 'CATALOG_CHANGE')
  or (action = 'BRANCH_REGION_CONFIGURED' and target_type = 'BRANCH_REGION' and scope_kind = 'BRANCH')
  or (action = 'INVENTORY_LOCATION_CREATED' and target_type = 'INVENTORY_LOCATION' and scope_kind = 'BRANCH')
  or (action = 'OPENING_STOCK_PROPOSED' and target_type = 'OPENING_SOURCE' and scope_kind = 'BRANCH')
  or (action = 'OPENING_STOCK_APPROVED' and target_type = 'OPENING_APPROVAL' and scope_kind = 'BRANCH')
  or (action = 'OPENING_POLICY_CONFIGURED' and target_type = 'OPENING_POLICY' and scope_kind = 'BRANCH')
  or (action = 'OPENING_STOCK_POSTED' and target_type = 'OPENING_POSTING' and scope_kind = 'BRANCH'));
alter table outbox_event drop constraint ck_outbox_event_type;
alter table outbox_event add constraint ck_outbox_event_type check (event_type in (
  'BROWSER_CONTEXT_SELECTED','CATALOG_CHANGED','BRANCH_REGION_CONFIGURED','INVENTORY_LOCATION_CREATED',
  'OPENING_STOCK_PROPOSED','OPENING_STOCK_APPROVED','OPENING_POLICY_CONFIGURED','OPENING_STOCK_POSTED'));
insert into access_permission (code,resource,action,risk_level,sensitivity,delegation_class)
select 'inventory.adjust.policy.manage','inventory','ADJUST_POLICY_MANAGE','LOW','INTERNAL','STANDARD'
where not exists (select 1 from access_permission where code = 'inventory.adjust.policy.manage');
insert into access_permission (code,resource,action,risk_level,sensitivity,delegation_class)
select 'inventory.history.read','inventory','HISTORY_READ','LOW','INTERNAL','STANDARD'
where not exists (select 1 from access_permission where code = 'inventory.history.read');
