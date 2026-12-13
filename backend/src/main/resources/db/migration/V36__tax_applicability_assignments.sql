create table tax_assignment (
  id uuid primary key,
  tenant_id uuid not null,
  branch_id uuid not null,
  product_id uuid not null,
  policy_id uuid not null,
  policy_version bigint not null check (policy_version=1),
  product_version bigint not null check (product_version>=0),
  configuration_digest varchar(64) not null check (length(configuration_digest)=64),
  valid_from timestamp with time zone not null,
  valid_until timestamp with time zone not null check (valid_until>valid_from),
  evidence_ref varchar(200) not null check (length(trim(evidence_ref))>0),
  reason varchar(500) not null check (length(trim(reason))>0),
  created_by uuid not null,
  created_at timestamp with time zone not null,
  status varchar(16) not null check (status in ('DRAFT','APPROVED','WITHDRAWN')),
  version bigint not null,
  unique (tenant_id,branch_id,id),
  foreign key (tenant_id,branch_id) references branch(business_id,id),
  foreign key (tenant_id,product_id) references catalog_product(tenant_id,id),
  foreign key (tenant_id,policy_id) references tax_policy(tenant_id,id),
  foreign key (created_by,tenant_id) references app_user_business(user_id,business_id),
  check ((status='DRAFT' and version=0) or (status='APPROVED' and version=1) or (status='WITHDRAWN' and version=2))
);
create index idx_tax_assignment_lookup on tax_assignment(tenant_id,branch_id,product_id,status,valid_from);
create index idx_tax_assignment_list on tax_assignment(tenant_id,branch_id,id);
create table tax_assignment_event (
  id uuid primary key,
  tenant_id uuid not null,
  branch_id uuid not null,
  assignment_id uuid not null,
  action varchar(16) not null check (action in ('DRAFTED','APPROVED','WITHDRAWN')),
  from_version bigint not null,
  to_version bigint not null,
  actor_id uuid not null,
  reason varchar(500) not null check (length(trim(reason))>0),
  occurred_at timestamp with time zone not null,
  unique (tenant_id,branch_id,id),
  unique (tenant_id,branch_id,assignment_id,to_version),
  foreign key (tenant_id,branch_id,assignment_id) references tax_assignment(tenant_id,branch_id,id),
  foreign key (actor_id,tenant_id) references app_user_business(user_id,business_id),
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
  or (action in ('TAX_ASSIGNMENT_DRAFTED','TAX_ASSIGNMENT_APPROVED','TAX_ASSIGNMENT_WITHDRAWN') and target_type='TAX_ASSIGNMENT_EVENT' and scope_kind='BRANCH'));
alter table outbox_event drop constraint ck_outbox_event_type;
alter table outbox_event add constraint ck_outbox_event_type check (event_type in (
  'BROWSER_CONTEXT_SELECTED','CATALOG_CHANGED','BRANCH_REGION_CONFIGURED','INVENTORY_LOCATION_CREATED',
  'OPENING_STOCK_PROPOSED','OPENING_STOCK_APPROVED','OPENING_POLICY_CONFIGURED','OPENING_STOCK_POSTED','TAX_POLICY_CHANGED','TAX_ASSIGNMENT_DRAFTED','TAX_ASSIGNMENT_APPROVED','TAX_ASSIGNMENT_WITHDRAWN'));
insert into access_permission (code,resource,action,risk_level,sensitivity,delegation_class)
select 'tax.assignments.read','tax','READ','LOW','INTERNAL','STANDARD'
where not exists (select 1 from access_permission where code='tax.assignments.read');
insert into access_permission (code,resource,action,risk_level,sensitivity,delegation_class)
select 'tax.assignments.manage','tax','MANAGE','LOW','INTERNAL','STANDARD'
where not exists (select 1 from access_permission where code='tax.assignments.manage');
insert into access_permission (code,resource,action,risk_level,sensitivity,delegation_class)
select 'tax.assignments.approve','tax','APPROVE','LOW','INTERNAL','STANDARD'
where not exists (select 1 from access_permission where code='tax.assignments.approve');
insert into access_permission (code,resource,action,risk_level,sensitivity,delegation_class)
select 'tax.assignments.withdraw','tax','WITHDRAW','LOW','INTERNAL','STANDARD'
where not exists (select 1 from access_permission where code='tax.assignments.withdraw');
