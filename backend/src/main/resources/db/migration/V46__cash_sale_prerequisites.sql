-- Preserve previously approved, unambiguous opening-receipt coverage without granting new suitability.
create table inventory_eligibility_receipt (
 tenant_id uuid not null,branch_id uuid not null,review_id uuid not null,movement_id uuid not null,base_quantity numeric(20,6) not null check(base_quantity>0),
 primary key(tenant_id,branch_id,review_id,movement_id),foreign key(tenant_id,branch_id,review_id) references inventory_eligibility_review(tenant_id,branch_id,id),foreign key(tenant_id,branch_id,movement_id) references stock_movements(tenant_id,branch_id,id)
);
insert into inventory_eligibility_receipt(tenant_id,branch_id,review_id,movement_id,base_quantity)
select r.tenant_id,r.branch_id,r.id,m.id,m.base_quantity from inventory_eligibility_review r join stock_movements m on m.tenant_id=r.tenant_id and m.branch_id=r.branch_id and m.pool_id=r.pool_id and m.operation='OPENING' and m.occurred_at<=r.created_at
where r.movement_count<=1000 and r.movement_count=(select count(*) from stock_movements x where x.tenant_id=r.tenant_id and x.branch_id=r.branch_id and x.pool_id=r.pool_id and x.operation='OPENING' and x.occurred_at<=r.created_at)
and r.physical_quantity=(select sum(x.base_quantity) from stock_movements x where x.tenant_id=r.tenant_id and x.branch_id=r.branch_id and x.pool_id=r.pool_id and x.operation='OPENING' and x.occurred_at<=r.created_at);
create table pos_cash_register (
 id uuid primary key,tenant_id uuid not null,branch_id uuid not null,code varchar(32) not null,name varchar(200) not null,reason varchar(500) not null,created_by uuid not null,created_at timestamp with time zone not null,version bigint not null check(version=0),
 unique(tenant_id,branch_id,id),unique(tenant_id,branch_id,code),foreign key(tenant_id,branch_id) references branch(business_id,id),foreign key(created_by,tenant_id) references app_user_business(user_id,business_id),check(length(trim(name))>0 and length(trim(reason))>0)
);
create table pos_cash_session (
 id uuid primary key,tenant_id uuid not null,branch_id uuid not null,register_id uuid not null,owner_id uuid not null,opening_float numeric(19,2) not null check(opening_float>=0),context_id uuid not null,context_version bigint not null check(context_version=1),currency_code varchar(3) not null check(currency_code='PKR'),currency_scale integer not null check(currency_scale=2),timezone varchar(80) not null,business_date date not null,opened_at timestamp with time zone not null,reason varchar(500) not null,status varchar(16) not null,version bigint not null,
 unique(tenant_id,branch_id,id),unique(tenant_id,branch_id,register_id),foreign key(tenant_id,branch_id,register_id) references pos_cash_register(tenant_id,branch_id,id),foreign key(tenant_id,branch_id,context_id) references branch_context(tenant_id,branch_id,id),foreign key(owner_id,tenant_id) references app_user_business(user_id,business_id),check(length(trim(reason))>0),check((status='OPEN' and version=0)or(status='STOPPED' and version=1))
);
create table pos_cash_movement (
 id uuid primary key,tenant_id uuid not null,branch_id uuid not null,session_id uuid not null,kind varchar(20) not null check(kind='OPENING_FLOAT'),amount numeric(19,2) not null check(amount>=0),currency_code varchar(3) not null check(currency_code='PKR'),actor_id uuid not null,occurred_at timestamp with time zone not null,
 unique(tenant_id,branch_id,session_id,kind),foreign key(tenant_id,branch_id,session_id) references pos_cash_session(tenant_id,branch_id,id),foreign key(actor_id,tenant_id) references app_user_business(user_id,business_id)
);
create table pos_cash_preparation (
 id uuid primary key,tenant_id uuid not null,branch_id uuid not null,session_id uuid not null,session_version bigint not null check(session_version=0),owner_id uuid not null,location_id uuid not null,variant_id uuid not null,base_quantity numeric(20,6) not null check(base_quantity>0),received_cash numeric(19,2) not null check(received_cash>=0),net numeric(19,2) not null check(net>=0),tax numeric(19,2) not null check(tax>=0),gross numeric(19,2) not null check(gross=net+tax),change_due numeric(19,2) not null check(change_due=received_cash-gross and change_due>=0),snapshot varchar(250000) not null,digest varchar(64) not null check(length(digest)=64),created_at timestamp with time zone not null,expires_at timestamp with time zone not null check(expires_at>created_at),reason varchar(500) not null,version bigint not null check(version=0),
 unique(tenant_id,branch_id,id),foreign key(tenant_id,branch_id,session_id) references pos_cash_session(tenant_id,branch_id,id),foreign key(tenant_id,branch_id,location_id) references inventory_location(tenant_id,branch_id,id),foreign key(tenant_id,variant_id) references catalog_variant(tenant_id,id),foreign key(owner_id,tenant_id) references app_user_business(user_id,business_id),check(length(trim(reason))>0)
);
create index idx_cash_preparation_session on pos_cash_preparation(tenant_id,branch_id,session_id,created_at,id);
create table pos_cash_event (
 id uuid primary key,tenant_id uuid not null,branch_id uuid not null,action varchar(32) not null,register_id uuid not null,session_id uuid,preparation_id uuid,actor_id uuid not null,from_version bigint not null,to_version bigint not null,reason varchar(500) not null,occurred_at timestamp with time zone not null,
 unique(tenant_id,branch_id,id),foreign key(tenant_id,branch_id,register_id) references pos_cash_register(tenant_id,branch_id,id),foreign key(tenant_id,branch_id,session_id) references pos_cash_session(tenant_id,branch_id,id),foreign key(tenant_id,branch_id,preparation_id) references pos_cash_preparation(tenant_id,branch_id,id),foreign key(actor_id,tenant_id) references app_user_business(user_id,business_id),check(length(trim(reason))>0),
 check((action='CASH_REGISTER_CREATED' and session_id is null and preparation_id is null and from_version=-1 and to_version=0)or(action='CASH_SESSION_OPENED' and session_id is not null and preparation_id is null and from_version=-1 and to_version=0)or(action='CASH_SESSION_STOPPED' and session_id is not null and preparation_id is null and from_version=0 and to_version=1)or(action='CASH_SALE_PREPARED' and session_id is not null and preparation_id is not null and from_version=-1 and to_version=0))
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
 or(action in('ELIGIBILITY_DRAFTED','ELIGIBILITY_APPROVED','ELIGIBILITY_WITHDRAWN') and target_type='INVENTORY_ELIGIBILITY_EVENT' and scope_kind='BRANCH')
 or(action in('CASH_REGISTER_CREATED','CASH_SESSION_OPENED','CASH_SESSION_STOPPED','CASH_SALE_PREPARED') and target_type='POS_CASH_EVENT' and scope_kind='BRANCH'));
alter table outbox_event drop constraint ck_outbox_event_type;
alter table outbox_event add constraint ck_outbox_event_type check (event_type in (
  'BROWSER_CONTEXT_SELECTED','CATALOG_CHANGED','BRANCH_REGION_CONFIGURED','INVENTORY_LOCATION_CREATED',
  'OPENING_STOCK_PROPOSED','OPENING_STOCK_APPROVED','OPENING_POLICY_CONFIGURED','OPENING_STOCK_POSTED','TAX_POLICY_CHANGED','TAX_ASSIGNMENT_DRAFTED','TAX_ASSIGNMENT_APPROVED','TAX_ASSIGNMENT_WITHDRAWN','COMPLIANCE_CLASSIFICATION_DRAFTED','COMPLIANCE_CLASSIFICATION_APPROVED','COMPLIANCE_CLASSIFICATION_WITHDRAWN','BRANCH_CONTEXT_DRAFTED','BRANCH_CONTEXT_APPROVED','BRANCH_CONTEXT_WITHDRAWN','READINESS_COVERAGE_DRAFTED','READINESS_COVERAGE_APPROVED','READINESS_COVERAGE_WITHDRAWN','READINESS_DECISIONS_ISSUED','ELIGIBILITY_DRAFTED','ELIGIBILITY_APPROVED','ELIGIBILITY_WITHDRAWN','CASH_REGISTER_CREATED','CASH_SESSION_OPENED','CASH_SESSION_STOPPED','CASH_SALE_PREPARED'));
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'pos.cash.registers.read','pos','CASH_REGISTERS_READ','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='pos.cash.registers.read');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'pos.cash.registers.manage','pos','CASH_REGISTERS_MANAGE','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='pos.cash.registers.manage');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'pos.cash.sessions.open','pos','CASH_SESSIONS_OPEN','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='pos.cash.sessions.open');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'pos.cash.sessions.read','pos','CASH_SESSIONS_READ','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='pos.cash.sessions.read');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'pos.cash.sessions.read_all','pos','CASH_SESSIONS_READ_ALL','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='pos.cash.sessions.read_all');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'pos.cash.sessions.stop','pos','CASH_SESSIONS_STOP','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='pos.cash.sessions.stop');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'pos.cash.sessions.stop_any','pos','CASH_SESSIONS_STOP_ANY','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='pos.cash.sessions.stop_any');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'pos.cash.sales.prepare','pos','CASH_SALES_PREPARE','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='pos.cash.sales.prepare');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'pos.cash.sales.read','pos','CASH_SALES_READ','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='pos.cash.sales.read');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'pos.cash.sales.zero_price','pos','CASH_SALES_ZERO_PRICE','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='pos.cash.sales.zero_price');
