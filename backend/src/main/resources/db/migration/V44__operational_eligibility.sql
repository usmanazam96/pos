create table inventory_eligibility_review (
 id uuid primary key,tenant_id uuid not null,branch_id uuid not null,pool_id uuid not null,
 pool_version bigint not null check(pool_version>0),balance_version bigint not null check(balance_version=pool_version),physical_quantity numeric(20,6) not null check(physical_quantity>0),movement_count bigint not null check(movement_count=pool_version),base_unit_id uuid not null,
 product_version bigint not null check(product_version>=0),catalog_digest varchar(64) not null check(length(catalog_digest)=64),
 valid_until timestamp with time zone not null,next_review_at timestamp with time zone not null,authority_ref varchar(200) not null,evidence_ref varchar(200) not null,reason varchar(500) not null,
 created_by uuid not null,created_at timestamp with time zone not null,status varchar(16) not null,version bigint not null,
 unique(tenant_id,branch_id,id),foreign key(tenant_id,branch_id,pool_id) references stock_pools(tenant_id,branch_id,id),foreign key(tenant_id,base_unit_id) references catalog_unit(tenant_id,id),foreign key(created_by,tenant_id) references app_user_business(user_id,business_id),
 check(valid_until>created_at and next_review_at>created_at and next_review_at<=valid_until),check(length(trim(authority_ref))>0 and length(trim(evidence_ref))>0 and length(trim(reason))>0),
 check((status='DRAFT' and version=0)or(status='APPROVED' and version=1)or(status='WITHDRAWN' and version=2))
);
create index idx_eligibility_current on inventory_eligibility_review(tenant_id,branch_id,pool_id,status);
create table inventory_eligibility_event (
 id uuid primary key,tenant_id uuid not null,branch_id uuid not null,review_id uuid not null,action varchar(16) not null,from_version bigint not null,to_version bigint not null,actor_id uuid not null,reason varchar(500) not null,occurred_at timestamp with time zone not null,
 unique(tenant_id,branch_id,id),unique(tenant_id,branch_id,review_id,to_version),foreign key(tenant_id,branch_id,review_id) references inventory_eligibility_review(tenant_id,branch_id,id),foreign key(actor_id,tenant_id) references app_user_business(user_id,business_id),
 check(length(trim(reason))>0),check((action='DRAFTED' and from_version=-1 and to_version=0)or(action='APPROVED' and from_version=0 and to_version=1)or(action='WITHDRAWN' and from_version=1 and to_version=2))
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
  or (action in ('BRANCH_CONTEXT_DRAFTED','BRANCH_CONTEXT_APPROVED','BRANCH_CONTEXT_WITHDRAWN') and target_type='BRANCH_CONTEXT_EVENT' and scope_kind='BRANCH')
 or(action in('READINESS_COVERAGE_DRAFTED','READINESS_COVERAGE_APPROVED','READINESS_COVERAGE_WITHDRAWN','READINESS_DECISIONS_ISSUED') and target_type='CATALOG_READINESS_EVENT' and scope_kind='ORGANIZATION')
 or(action in('ELIGIBILITY_DRAFTED','ELIGIBILITY_APPROVED','ELIGIBILITY_WITHDRAWN') and target_type='INVENTORY_ELIGIBILITY_EVENT' and scope_kind='BRANCH'));
alter table outbox_event drop constraint ck_outbox_event_type;
alter table outbox_event add constraint ck_outbox_event_type check (event_type in (
  'BROWSER_CONTEXT_SELECTED','CATALOG_CHANGED','BRANCH_REGION_CONFIGURED','INVENTORY_LOCATION_CREATED',
  'OPENING_STOCK_PROPOSED','OPENING_STOCK_APPROVED','OPENING_POLICY_CONFIGURED','OPENING_STOCK_POSTED','TAX_POLICY_CHANGED','TAX_ASSIGNMENT_DRAFTED','TAX_ASSIGNMENT_APPROVED','TAX_ASSIGNMENT_WITHDRAWN','COMPLIANCE_CLASSIFICATION_DRAFTED','COMPLIANCE_CLASSIFICATION_APPROVED','COMPLIANCE_CLASSIFICATION_WITHDRAWN','BRANCH_CONTEXT_DRAFTED','BRANCH_CONTEXT_APPROVED','BRANCH_CONTEXT_WITHDRAWN','READINESS_COVERAGE_DRAFTED','READINESS_COVERAGE_APPROVED','READINESS_COVERAGE_WITHDRAWN','READINESS_DECISIONS_ISSUED','ELIGIBILITY_DRAFTED','ELIGIBILITY_APPROVED','ELIGIBILITY_WITHDRAWN'));
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'inventory.eligibility.read','inventory','ELIGIBILITY_READ','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='inventory.eligibility.read');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'inventory.eligibility.manage','inventory','ELIGIBILITY_MANAGE','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='inventory.eligibility.manage');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'inventory.eligibility.approve','inventory','ELIGIBILITY_APPROVE','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='inventory.eligibility.approve');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'inventory.eligibility.withdraw','inventory','ELIGIBILITY_WITHDRAW','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='inventory.eligibility.withdraw');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'inventory.availability.read','inventory','AVAILABILITY_READ','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='inventory.availability.read');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'inventory.availability.use','inventory','AVAILABILITY_USE','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='inventory.availability.use');
