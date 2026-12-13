create table tax_policy (
  id uuid primary key,
  tenant_id uuid not null references business(id),
  jurisdiction varchar(120) not null,
  scope_key varchar(64) not null,
  currency_code varchar(3) not null,
  mode varchar(16) not null check (mode in ('DISABLED','CONFIGURED')),
  basis varchar(16) not null check (basis in ('INCLUSIVE','EXCLUSIVE')),
  currency_scale integer not null check (currency_scale between 0 and 4),
  rounding varchar(16) not null check (rounding in ('HALF_UP','HALF_EVEN','DOWN')),
  cash_rate numeric(9,6), card_rate numeric(9,6), online_rate numeric(9,6),
  valid_from timestamp with time zone not null,
  valid_until timestamp with time zone not null check (valid_until > valid_from),
  evidence_ref varchar(200) not null,
  reason varchar(500) not null,
  created_by uuid not null,
  created_at timestamp with time zone not null,
  status varchar(16) not null check (status in ('DRAFT','APPROVED','SUSPENDED')),
  version bigint not null,
  unique (tenant_id,id),
  foreign key (created_by,tenant_id) references app_user_business(user_id,business_id),
  check ((mode='DISABLED' and cash_rate is null and card_rate is null and online_rate is null)
      or (mode='CONFIGURED' and cash_rate is not null and card_rate is not null and online_rate is not null
        and cash_rate between 0 and 100 and card_rate between 0 and 100 and online_rate between 0 and 100)),
  check ((status='DRAFT' and version=0) or (status='APPROVED' and version=1) or (status='SUSPENDED' and version=2)),
  check (jurisdiction=upper(trim(jurisdiction)) and jurisdiction not like '%  %'
    and scope_key=upper(trim(scope_key)) and currency_code=upper(trim(currency_code)) and length(currency_code)=3),
  check (length(trim(jurisdiction)) > 0 and length(trim(scope_key)) > 0 and length(trim(reason)) > 0 and length(trim(evidence_ref)) > 0)
);
create index idx_tax_policy_scope on tax_policy(tenant_id,jurisdiction,currency_code,scope_key,status,valid_from);
create index idx_tax_policy_list on tax_policy(tenant_id,id);
create table tax_policy_event (
  id uuid primary key,
  tenant_id uuid not null,
  policy_id uuid not null,
  action varchar(16) not null check (action in ('DRAFTED','APPROVED','SUSPENDED')),
  from_version bigint not null,
  to_version bigint not null,
  actor_id uuid not null,
  reason varchar(500) not null check (length(trim(reason)) > 0),
  occurred_at timestamp with time zone not null,
  unique (tenant_id,id),
  unique (tenant_id,policy_id,to_version),
  foreign key (tenant_id,policy_id) references tax_policy(tenant_id,id),
  foreign key (actor_id,tenant_id) references app_user_business(user_id,business_id),
  check ((action='DRAFTED' and from_version=-1 and to_version=0)
    or (action='APPROVED' and from_version=0 and to_version=1)
    or (action='SUSPENDED' and from_version=1 and to_version=2))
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
  or (action = 'OPENING_STOCK_POSTED' and target_type = 'OPENING_POSTING' and scope_kind = 'BRANCH')
  or (action = 'TAX_POLICY_CHANGED' and target_type = 'TAX_POLICY_EVENT' and scope_kind = 'ORGANIZATION'));
alter table outbox_event drop constraint ck_outbox_event_type;
alter table outbox_event add constraint ck_outbox_event_type check (event_type in (
  'BROWSER_CONTEXT_SELECTED','CATALOG_CHANGED','BRANCH_REGION_CONFIGURED','INVENTORY_LOCATION_CREATED',
  'OPENING_STOCK_PROPOSED','OPENING_STOCK_APPROVED','OPENING_POLICY_CONFIGURED','OPENING_STOCK_POSTED','TAX_POLICY_CHANGED'));
insert into access_permission (code,resource,action,risk_level,sensitivity,delegation_class)
select 'tax.policies.read','tax','READ','LOW','INTERNAL','STANDARD'
where not exists (select 1 from access_permission where code='tax.policies.read');
insert into access_permission (code,resource,action,risk_level,sensitivity,delegation_class)
select 'tax.policies.manage','tax','MANAGE','LOW','INTERNAL','STANDARD'
where not exists (select 1 from access_permission where code='tax.policies.manage');
insert into access_permission (code,resource,action,risk_level,sensitivity,delegation_class)
select 'tax.policies.approve','tax','APPROVE','LOW','INTERNAL','STANDARD'
where not exists (select 1 from access_permission where code='tax.policies.approve');
insert into access_permission (code,resource,action,risk_level,sensitivity,delegation_class)
select 'tax.policies.suspend','tax','SUSPEND','LOW','INTERNAL','STANDARD'
where not exists (select 1 from access_permission where code='tax.policies.suspend');
