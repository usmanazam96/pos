alter table branch_region add constraint uq_branch_region_scope_id unique(tenant_id,branch_id,id);
create table branch_context (
  id uuid primary key,
  tenant_id uuid not null,
  branch_id uuid not null,
  jurisdiction varchar(120) not null check (jurisdiction=upper(trim(jurisdiction)) and length(jurisdiction)>0 and jurisdiction not like '%  %'),
  currency_code varchar(3) not null check (currency_code='PKR'),
  currency_scale integer not null check (currency_scale=2),
  region_id uuid not null,
  region_version bigint not null check (region_version=0),
  timezone varchar(80) not null check (length(trim(timezone))>0),
  valid_from timestamp with time zone not null,
  valid_until timestamp with time zone not null check (valid_until>valid_from),
  next_review_at timestamp with time zone not null check (next_review_at>valid_from and next_review_at<=valid_until),
  authority_ref varchar(200) not null check (length(trim(authority_ref))>0),
  evidence_ref varchar(200) not null check (length(trim(evidence_ref))>0),
  reason varchar(500) not null check (length(trim(reason))>0),
  created_by uuid not null,
  created_at timestamp with time zone not null,
  status varchar(16) not null check (status in ('DRAFT','APPROVED','WITHDRAWN')),
  version bigint not null,
  unique(tenant_id,branch_id,id),
  foreign key(tenant_id,branch_id) references branch(business_id,id),
  foreign key(tenant_id,branch_id,region_id) references branch_region(tenant_id,branch_id,id),
  foreign key(created_by,tenant_id) references app_user_business(user_id,business_id),
  check ((status='DRAFT' and version=0) or (status='APPROVED' and version=1) or (status='WITHDRAWN' and version=2))
);
create index idx_branch_context_current on branch_context(tenant_id,branch_id,status,valid_from);
create index idx_branch_context_list on branch_context(tenant_id,branch_id,id);
create table branch_context_event (
  id uuid primary key,
  tenant_id uuid not null,
  branch_id uuid not null,
  context_id uuid not null,
  action varchar(16) not null check (action in ('DRAFTED','APPROVED','WITHDRAWN')),
  from_version bigint not null,
  to_version bigint not null,
  actor_id uuid not null,
  reason varchar(500) not null check (length(trim(reason))>0),
  occurred_at timestamp with time zone not null,
  unique(tenant_id,branch_id,id),
  unique(tenant_id,branch_id,context_id,to_version),
  foreign key(tenant_id,branch_id,context_id) references branch_context(tenant_id,branch_id,id),
  foreign key(actor_id,tenant_id) references app_user_business(user_id,business_id),
  check ((action='DRAFTED' and from_version=-1 and to_version=0) or (action='APPROVED' and from_version=0 and to_version=1)
    or (action='WITHDRAWN' and from_version=1 and to_version=2))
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
  or (action = 'TAX_POLICY_CHANGED' and target_type = 'TAX_POLICY_EVENT' and scope_kind = 'ORGANIZATION')
  or (action in ('TAX_ASSIGNMENT_DRAFTED','TAX_ASSIGNMENT_APPROVED','TAX_ASSIGNMENT_WITHDRAWN') and target_type='TAX_ASSIGNMENT_EVENT' and scope_kind='BRANCH')
  or (action in ('COMPLIANCE_CLASSIFICATION_DRAFTED','COMPLIANCE_CLASSIFICATION_APPROVED','COMPLIANCE_CLASSIFICATION_WITHDRAWN') and target_type='COMPLIANCE_CLASSIFICATION_EVENT' and scope_kind='BRANCH')
  or (action in ('BRANCH_CONTEXT_DRAFTED','BRANCH_CONTEXT_APPROVED','BRANCH_CONTEXT_WITHDRAWN') and target_type='BRANCH_CONTEXT_EVENT' and scope_kind='BRANCH'));
alter table outbox_event drop constraint ck_outbox_event_type;
alter table outbox_event add constraint ck_outbox_event_type check (event_type in (
  'BROWSER_CONTEXT_SELECTED','CATALOG_CHANGED','BRANCH_REGION_CONFIGURED','INVENTORY_LOCATION_CREATED',
  'OPENING_STOCK_PROPOSED','OPENING_STOCK_APPROVED','OPENING_POLICY_CONFIGURED','OPENING_STOCK_POSTED','TAX_POLICY_CHANGED','TAX_ASSIGNMENT_DRAFTED','TAX_ASSIGNMENT_APPROVED','TAX_ASSIGNMENT_WITHDRAWN','COMPLIANCE_CLASSIFICATION_DRAFTED','COMPLIANCE_CLASSIFICATION_APPROVED','COMPLIANCE_CLASSIFICATION_WITHDRAWN','BRANCH_CONTEXT_DRAFTED','BRANCH_CONTEXT_APPROVED','BRANCH_CONTEXT_WITHDRAWN'));
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class)
select 'settings.context.read','settings','CONTEXT_READ','LOW','INTERNAL','STANDARD'
where not exists(select 1 from access_permission where code='settings.context.read');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class)
select 'settings.context.manage','settings','CONTEXT_MANAGE','LOW','INTERNAL','STANDARD'
where not exists(select 1 from access_permission where code='settings.context.manage');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class)
select 'settings.context.approve','settings','CONTEXT_APPROVE','LOW','INTERNAL','STANDARD'
where not exists(select 1 from access_permission where code='settings.context.approve');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class)
select 'settings.context.withdraw','settings','CONTEXT_WITHDRAW','LOW','INTERNAL','STANDARD'
where not exists(select 1 from access_permission where code='settings.context.withdraw');
