create table catalog_readiness_coverage (
 id uuid primary key,tenant_id uuid not null,product_id uuid not null,product_version bigint not null check(product_version>=0),branch_count integer not null check(branch_count between 1 and 20),
 valid_from timestamp with time zone not null,valid_until timestamp with time zone not null check(valid_until>valid_from),
 next_review_at timestamp with time zone not null check(next_review_at>valid_from and next_review_at<=valid_until),
 authority_ref varchar(200) not null,evidence_ref varchar(200) not null,reason varchar(500) not null,
 created_by uuid not null,created_at timestamp with time zone not null,status varchar(16) not null,version bigint not null,
 unique(tenant_id,id),foreign key(tenant_id,product_id) references catalog_product(tenant_id,id),
 foreign key(created_by,tenant_id) references app_user_business(user_id,business_id),
 check(length(trim(authority_ref))>0 and length(trim(evidence_ref))>0 and length(trim(reason))>0),
 check((status='DRAFT' and version=0) or(status='APPROVED' and version=1) or(status='WITHDRAWN' and version=2))
);
create index idx_readiness_coverage_current on catalog_readiness_coverage(tenant_id,product_id,status,valid_from);
create index idx_readiness_coverage_list on catalog_readiness_coverage(tenant_id,product_id,id);
create table catalog_readiness_coverage_branch (
 tenant_id uuid not null,coverage_id uuid not null,branch_id uuid not null,primary key(tenant_id,coverage_id,branch_id),
 foreign key(tenant_id,coverage_id) references catalog_readiness_coverage(tenant_id,id),foreign key(tenant_id,branch_id) references branch(business_id,id)
);
create table catalog_readiness_coverage_event (
 id uuid primary key,tenant_id uuid not null,coverage_id uuid not null,action varchar(16) not null,from_version bigint not null,to_version bigint not null,
 actor_id uuid not null,reason varchar(500) not null,occurred_at timestamp with time zone not null,unique(tenant_id,id),unique(tenant_id,coverage_id,to_version),
 foreign key(tenant_id,coverage_id) references catalog_readiness_coverage(tenant_id,id),foreign key(actor_id,tenant_id) references app_user_business(user_id,business_id),
 check((action='DRAFTED' and from_version=-1 and to_version=0) or(action='APPROVED' and from_version=0 and to_version=1) or(action='WITHDRAWN' and from_version=1 and to_version=2))
);
create table catalog_readiness_decision (
 id uuid primary key,tenant_id uuid not null,kind varchar(16) not null check(kind in('TAX','COMPLIANCE')),bundle_id uuid not null,
 coverage_id uuid not null,coverage_version bigint not null check(coverage_version=1),product_id uuid not null,target_version bigint not null check(target_version>=0),
 configuration_digest varchar(64) not null check(length(configuration_digest)=64),issued_by uuid not null,issued_at timestamp with time zone not null,
 valid_from timestamp with time zone not null,valid_until timestamp with time zone not null check(valid_until>valid_from),version bigint not null check(version=0),
 unique(tenant_id,id),unique(tenant_id,id,kind,coverage_id),unique(tenant_id,bundle_id,kind),
 foreign key(tenant_id,coverage_id) references catalog_readiness_coverage(tenant_id,id),foreign key(tenant_id,product_id) references catalog_product(tenant_id,id),
 foreign key(issued_by,tenant_id) references app_user_business(user_id,business_id)
);
create table catalog_readiness_pin (
 tenant_id uuid not null,decision_id uuid not null,kind varchar(16) not null,coverage_id uuid not null,branch_id uuid not null,
 context_id uuid not null,context_version bigint not null check(context_version=1),
 tax_assignment_id uuid,tax_policy_id uuid,tax_policy_version bigint,classification_id uuid,source_version bigint not null check(source_version=1),
 source_digest varchar(64) not null check(length(source_digest)=64),jurisdiction varchar(120) not null,currency_code varchar(3) not null check(currency_code='PKR'),currency_scale integer not null check(currency_scale=2),
 valid_from timestamp with time zone not null,valid_until timestamp with time zone not null check(valid_until>valid_from),primary key(tenant_id,decision_id,branch_id),
 foreign key(tenant_id,decision_id,kind,coverage_id) references catalog_readiness_decision(tenant_id,id,kind,coverage_id),
 foreign key(tenant_id,coverage_id,branch_id) references catalog_readiness_coverage_branch(tenant_id,coverage_id,branch_id),
 foreign key(tenant_id,branch_id,context_id) references branch_context(tenant_id,branch_id,id),
 foreign key(tenant_id,branch_id,tax_assignment_id) references tax_assignment(tenant_id,branch_id,id),
 foreign key(tenant_id,tax_policy_id) references tax_policy(tenant_id,id),
 foreign key(tenant_id,branch_id,classification_id) references compliance_classification(tenant_id,branch_id,id),
 check((kind='TAX' and tax_assignment_id is not null and tax_policy_id is not null and tax_policy_version is not null and tax_policy_version=1 and classification_id is null)
   or(kind='COMPLIANCE' and classification_id is not null and tax_assignment_id is null and tax_policy_id is null and tax_policy_version is null))
);
create table catalog_readiness_bundle (
 id uuid primary key,tenant_id uuid not null,coverage_id uuid not null,coverage_version bigint not null check(coverage_version=1),product_id uuid not null,
 target_version bigint not null,configuration_digest varchar(64) not null,intent varchar(16) not null check(intent in('ACTIVATE','REACTIVATE','CURRENT')),
 tax_decision_id uuid not null,compliance_decision_id uuid not null,issued_by uuid not null,issued_at timestamp with time zone not null,valid_until timestamp with time zone not null check(valid_until>issued_at),
 unique(tenant_id,id),foreign key(tenant_id,coverage_id) references catalog_readiness_coverage(tenant_id,id),
 foreign key(tenant_id,tax_decision_id) references catalog_readiness_decision(tenant_id,id),foreign key(tenant_id,compliance_decision_id) references catalog_readiness_decision(tenant_id,id),
 foreign key(issued_by,tenant_id) references app_user_business(user_id,business_id)
);
create index idx_readiness_bundle_lookup on catalog_readiness_bundle(tenant_id,product_id,coverage_id,target_version,configuration_digest,issued_at,id);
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
 or(action in('READINESS_COVERAGE_DRAFTED','READINESS_COVERAGE_APPROVED','READINESS_COVERAGE_WITHDRAWN','READINESS_DECISIONS_ISSUED') and target_type='CATALOG_READINESS_EVENT' and scope_kind='ORGANIZATION'));
alter table outbox_event drop constraint ck_outbox_event_type;
alter table outbox_event add constraint ck_outbox_event_type check (event_type in (
  'BROWSER_CONTEXT_SELECTED','CATALOG_CHANGED','BRANCH_REGION_CONFIGURED','INVENTORY_LOCATION_CREATED',
  'OPENING_STOCK_PROPOSED','OPENING_STOCK_APPROVED','OPENING_POLICY_CONFIGURED','OPENING_STOCK_POSTED','TAX_POLICY_CHANGED','TAX_ASSIGNMENT_DRAFTED','TAX_ASSIGNMENT_APPROVED','TAX_ASSIGNMENT_WITHDRAWN','COMPLIANCE_CLASSIFICATION_DRAFTED','COMPLIANCE_CLASSIFICATION_APPROVED','COMPLIANCE_CLASSIFICATION_WITHDRAWN','BRANCH_CONTEXT_DRAFTED','BRANCH_CONTEXT_APPROVED','BRANCH_CONTEXT_WITHDRAWN','READINESS_COVERAGE_DRAFTED','READINESS_COVERAGE_APPROVED','READINESS_COVERAGE_WITHDRAWN','READINESS_DECISIONS_ISSUED'));
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class)
select 'catalog.readiness.read','catalog','READINESS_READ','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='catalog.readiness.read');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class)
select 'catalog.readiness.manage','catalog','READINESS_MANAGE','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='catalog.readiness.manage');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class)
select 'catalog.readiness.approve','catalog','READINESS_APPROVE','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='catalog.readiness.approve');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class)
select 'catalog.readiness.withdraw','catalog','READINESS_WITHDRAW','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='catalog.readiness.withdraw');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class)
select 'catalog.readiness.issue','catalog','READINESS_ISSUE','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='catalog.readiness.issue');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class)
select 'catalog.readiness.use','catalog','READINESS_USE','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='catalog.readiness.use');
