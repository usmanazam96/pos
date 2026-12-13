create table branch_region (
  id uuid primary key,
  tenant_id uuid not null,
  branch_id uuid not null,
  timezone varchar(80) not null check (char_length(trim(timezone)) between 1 and 80),
  reason varchar(500) not null check (char_length(trim(reason)) between 1 and 500),
  actor_id uuid not null references app_user(id),
  version bigint not null check (version = 0),
  created_at timestamp(6) with time zone not null,
  unique (tenant_id, id),
  unique (tenant_id, branch_id),
  foreign key (tenant_id, branch_id) references branch(business_id, id)
);

create table inventory_location (
  id uuid primary key,
  tenant_id uuid not null,
  branch_id uuid not null,
  code varchar(40) not null check (char_length(code) between 1 and 40),
  name varchar(200) not null check (char_length(trim(name)) between 1 and 200),
  location_type varchar(20) not null check (location_type in ('SELLABLE','QUARANTINE','TRANSIT')),
  reason varchar(500) not null check (char_length(trim(reason)) between 1 and 500),
  actor_id uuid not null references app_user(id),
  version bigint not null check (version = 0),
  created_at timestamp(6) with time zone not null,
  unique (tenant_id, id),
  unique (tenant_id, branch_id, id),
  unique (tenant_id, branch_id, code),
  foreign key (tenant_id, branch_id) references branch_region(tenant_id, branch_id)
);

alter table audit_event drop constraint ck_audit_event_action_target;
alter table audit_event add constraint ck_audit_event_action_target check (
  (action = 'BROWSER_CONTEXT_SELECTED' and target_type = 'BUSINESS' and target_id = tenant_id)
  or (action = 'CATALOG_CHANGED' and target_type = 'CATALOG_CHANGE')
  or (action = 'BRANCH_REGION_CONFIGURED' and target_type = 'BRANCH_REGION' and scope_kind = 'BRANCH')
  or (action = 'INVENTORY_LOCATION_CREATED' and target_type = 'INVENTORY_LOCATION' and scope_kind = 'BRANCH'));
alter table outbox_event drop constraint ck_outbox_event_type;
alter table outbox_event add constraint ck_outbox_event_type check (event_type in (
  'BROWSER_CONTEXT_SELECTED','CATALOG_CHANGED','BRANCH_REGION_CONFIGURED','INVENTORY_LOCATION_CREATED'));

insert into access_permission (code,resource,action,risk_level,sensitivity,delegation_class)
select 'settings.read','settings','READ','LOW','INTERNAL','STANDARD'
where not exists (select 1 from access_permission where code = 'settings.read');
insert into access_permission (code,resource,action,risk_level,sensitivity,delegation_class)
select 'settings.regional.manage','settings','REGIONAL_MANAGE','LOW','INTERNAL','STANDARD'
where not exists (select 1 from access_permission where code = 'settings.regional.manage');
insert into access_permission (code,resource,action,risk_level,sensitivity,delegation_class)
select 'inventory.read','inventory','READ','LOW','INTERNAL','STANDARD'
where not exists (select 1 from access_permission where code = 'inventory.read');
insert into access_permission (code,resource,action,risk_level,sensitivity,delegation_class)
select 'inventory.locations.manage','inventory','LOCATIONS_MANAGE','LOW','INTERNAL','STANDARD'
where not exists (select 1 from access_permission where code = 'inventory.locations.manage');
