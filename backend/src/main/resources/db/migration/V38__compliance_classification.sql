create table compliance_classification (
  id uuid primary key,
  tenant_id uuid not null,
  branch_id uuid not null,
  product_id uuid not null,
  product_version bigint not null check (product_version>=0),
  configuration_digest varchar(64) not null check (length(configuration_digest)=64),
  jurisdiction varchar(120) not null check (jurisdiction=upper(trim(jurisdiction)) and length(jurisdiction)>0 and jurisdiction not like '%  %'),
  applicability varchar(20) not null check (applicability in ('NOT_APPLICABLE','APPLICABLE')),
  classification_code varchar(64),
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
  unique (tenant_id,branch_id,id),
  foreign key (tenant_id,branch_id) references branch(business_id,id),
  foreign key (tenant_id,product_id) references catalog_product(tenant_id,id),
  foreign key (created_by,tenant_id) references app_user_business(user_id,business_id),
  check ((applicability='NOT_APPLICABLE' and classification_code is null)
    or (applicability='APPLICABLE' and classification_code is not null and length(trim(classification_code))>0 and classification_code=upper(trim(classification_code)))),
  check ((status='DRAFT' and version=0) or (status='APPROVED' and version=1) or (status='WITHDRAWN' and version=2))
);
create index idx_compliance_classification_lookup on compliance_classification(tenant_id,branch_id,product_id,status,valid_from);
create index idx_compliance_classification_list on compliance_classification(tenant_id,branch_id,id);
create table compliance_classification_event (
  id uuid primary key,
  tenant_id uuid not null,
  branch_id uuid not null,
  classification_id uuid not null,
  action varchar(16) not null check (action in ('DRAFTED','APPROVED','WITHDRAWN')),
  from_version bigint not null,
  to_version bigint not null,
  actor_id uuid not null,
  reason varchar(500) not null check (length(trim(reason))>0),
  occurred_at timestamp with time zone not null,
  unique (tenant_id,branch_id,id),
  unique (tenant_id,branch_id,classification_id,to_version),
  foreign key (tenant_id,branch_id,classification_id) references compliance_classification(tenant_id,branch_id,id),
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
  or (action in ('TAX_ASSIGNMENT_DRAFTED','TAX_ASSIGNMENT_APPROVED','TAX_ASSIGNMENT_WITHDRAWN') and target_type='TAX_ASSIGNMENT_EVENT' and scope_kind='BRANCH')
  or (action in ('COMPLIANCE_CLASSIFICATION_DRAFTED','COMPLIANCE_CLASSIFICATION_APPROVED','COMPLIANCE_CLASSIFICATION_WITHDRAWN') and target_type='COMPLIANCE_CLASSIFICATION_EVENT' and scope_kind='BRANCH'));
alter table outbox_event drop constraint ck_outbox_event_type;
alter table outbox_event add constraint ck_outbox_event_type check (event_type in (
  'BROWSER_CONTEXT_SELECTED','CATALOG_CHANGED','BRANCH_REGION_CONFIGURED','INVENTORY_LOCATION_CREATED',
  'OPENING_STOCK_PROPOSED','OPENING_STOCK_APPROVED','OPENING_POLICY_CONFIGURED','OPENING_STOCK_POSTED','TAX_POLICY_CHANGED','TAX_ASSIGNMENT_DRAFTED','TAX_ASSIGNMENT_APPROVED','TAX_ASSIGNMENT_WITHDRAWN','COMPLIANCE_CLASSIFICATION_DRAFTED','COMPLIANCE_CLASSIFICATION_APPROVED','COMPLIANCE_CLASSIFICATION_WITHDRAWN'));
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class)
select 'compliance.classifications.read','compliance','READ','LOW','INTERNAL','STANDARD'
where not exists(select 1 from access_permission where code='compliance.classifications.read');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class)
select 'compliance.classifications.manage','compliance','MANAGE','LOW','INTERNAL','STANDARD'
where not exists(select 1 from access_permission where code='compliance.classifications.manage');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class)
select 'compliance.classifications.approve','compliance','APPROVE','LOW','INTERNAL','STANDARD'
where not exists(select 1 from access_permission where code='compliance.classifications.approve');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class)
select 'compliance.classifications.withdraw','compliance','WITHDRAW','LOW','INTERNAL','STANDARD'
where not exists(select 1 from access_permission where code='compliance.classifications.withdraw');
