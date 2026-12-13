-- Typed immutable sale facts extend the existing inventory/cash owners; their balances remain authoritative.
alter table inventory_eligibility_review add column coverage_count bigint check(coverage_count between 1 and 1000);
alter table inventory_eligibility_receipt add column consumed_at_capture numeric(20,6) not null default 0 check(consumed_at_capture>=0 and consumed_at_capture<=base_quantity);
create table pos_cash_invoice_counter (
 tenant_id uuid not null,branch_id uuid not null,last_number bigint not null check(last_number>=0),primary key(tenant_id,branch_id),foreign key(tenant_id,branch_id) references branch(business_id,id)
);
create table pos_cash_invoice (
 id uuid primary key,tenant_id uuid not null,branch_id uuid not null,invoice_number bigint not null check(invoice_number>0),display_number varchar(40) not null,preparation_id uuid not null,preparation_digest varchar(64) not null,session_id uuid not null,owner_id uuid not null,posted_at timestamp with time zone not null,business_date date not null,timezone varchar(80) not null,currency_code varchar(3) not null check(currency_code='PKR'),location_id uuid not null,variant_id uuid not null,base_quantity numeric(20,6) not null check(base_quantity>0),net numeric(19,2) not null check(net>=0),tax numeric(19,2) not null check(tax>=0),gross numeric(19,2) not null check(gross=net+tax),received_cash numeric(19,2) not null check(received_cash>=gross),change_due numeric(19,2) not null check(change_due=received_cash-gross),facts varchar(250000) not null,labels varchar(4000) not null,issuer varchar(2000) not null,reason varchar(500) not null check(length(trim(reason))>0),version bigint not null check(version=0),
 unique(tenant_id,branch_id,id),unique(tenant_id,branch_id,invoice_number),unique(tenant_id,branch_id,display_number),unique(tenant_id,branch_id,preparation_id),foreign key(tenant_id,branch_id,preparation_id) references pos_cash_preparation(tenant_id,branch_id,id),foreign key(tenant_id,branch_id,session_id) references pos_cash_session(tenant_id,branch_id,id),foreign key(tenant_id,branch_id,location_id) references inventory_location(tenant_id,branch_id,id),foreign key(tenant_id,variant_id) references catalog_variant(tenant_id,id),foreign key(owner_id,tenant_id) references app_user_business(user_id,business_id)
);
create table inventory_sale_issue (
 id uuid primary key,tenant_id uuid not null,branch_id uuid not null,invoice_id uuid not null check(invoice_id=id),pool_id uuid not null,location_id uuid not null,variant_id uuid not null,base_unit_id uuid not null,base_quantity numeric(20,6) not null check(base_quantity>0),review_id uuid not null,stock_version bigint not null check(stock_version>0),balance_version bigint not null check(balance_version=stock_version),quantity_after numeric(20,6) not null check(quantity_after>=0),unit_version bigint not null check(unit_version>=0),tracking_version bigint not null check(tracking_version>=0),business_date date not null,timezone varchar(80) not null,actor_id uuid not null,occurred_at timestamp with time zone not null,
 unique(tenant_id,branch_id,id),unique(tenant_id,branch_id,id,review_id),foreign key(tenant_id,branch_id,invoice_id) references pos_cash_invoice(tenant_id,branch_id,id),foreign key(tenant_id,branch_id,pool_id,location_id,variant_id) references stock_pools(tenant_id,branch_id,id,location_id,variant_id),foreign key(tenant_id,base_unit_id) references catalog_unit(tenant_id,id),foreign key(tenant_id,branch_id,review_id) references inventory_eligibility_review(tenant_id,branch_id,id),foreign key(actor_id,tenant_id) references app_user_business(user_id,business_id)
);
create table inventory_sale_allocation (
 tenant_id uuid not null,branch_id uuid not null,issue_id uuid not null,review_id uuid not null,receipt_movement_id uuid not null,available_before numeric(20,6) not null check(available_before>0),base_quantity numeric(20,6) not null check(base_quantity>0 and base_quantity<=available_before),
 primary key(tenant_id,branch_id,issue_id,receipt_movement_id),foreign key(tenant_id,branch_id,issue_id,review_id) references inventory_sale_issue(tenant_id,branch_id,id,review_id),foreign key(tenant_id,branch_id,review_id,receipt_movement_id) references inventory_eligibility_receipt(tenant_id,branch_id,review_id,movement_id)
);
create index idx_sale_consumed_receipt on inventory_sale_allocation(tenant_id,branch_id,receipt_movement_id);
create table inventory_sale_cost_event (
 id uuid primary key,tenant_id uuid not null,branch_id uuid not null,variant_id uuid not null,base_quantity numeric(20,6) not null check(base_quantity>0),issued_value_pkr numeric(24,8) not null check(issued_value_pkr>=0),quantity_before numeric(20,6) not null check(quantity_before>=base_quantity),value_before_pkr numeric(24,8) not null check(value_before_pkr>=issued_value_pkr),quantity_after numeric(20,6) not null check(quantity_after=quantity_before-base_quantity),carrying_value_after_pkr numeric(24,8) not null check(carrying_value_after_pkr=value_before_pkr-issued_value_pkr),average_base_cost_pkr numeric(24,8) not null check(average_base_cost_pkr>=0),average_residual_pkr numeric(44,14) not null check(average_residual_pkr>=0),pool_version bigint not null check(pool_version>0),
 unique(tenant_id,branch_id,id),unique(tenant_id,branch_id,variant_id,pool_version),foreign key(tenant_id,branch_id,id) references inventory_sale_issue(tenant_id,branch_id,id),foreign key(tenant_id,branch_id,variant_id) references inventory_cost_pools(tenant_id,branch_id,variant_id),check(carrying_value_after_pkr=average_base_cost_pkr*quantity_after+average_residual_pkr),check(quantity_after>0 or(carrying_value_after_pkr=0 and average_base_cost_pkr=0 and average_residual_pkr=0))
);
create table pos_cash_sale_movement (
 id uuid primary key,tenant_id uuid not null,branch_id uuid not null,invoice_id uuid not null check(invoice_id=id),session_id uuid not null,actor_id uuid not null,amount numeric(19,2) not null check(amount>=0),received_cash numeric(19,2) not null check(received_cash>=amount),change_due numeric(19,2) not null check(change_due=received_cash-amount),currency_code varchar(3) not null check(currency_code='PKR'),occurred_at timestamp with time zone not null,
 unique(tenant_id,branch_id,id),foreign key(tenant_id,branch_id,invoice_id) references pos_cash_invoice(tenant_id,branch_id,id),foreign key(tenant_id,branch_id,session_id) references pos_cash_session(tenant_id,branch_id,id),foreign key(actor_id,tenant_id) references app_user_business(user_id,business_id)
);
create table pos_cash_receipt (
 invoice_id uuid primary key,tenant_id uuid not null,branch_id uuid not null,receipt varchar(20000) not null,digest varchar(64) not null check(length(digest)=64),foreign key(tenant_id,branch_id,invoice_id) references pos_cash_invoice(tenant_id,branch_id,id)
);
create view inventory_movement_ledger as select id,tenant_id,branch_id,pool_id,location_id,variant_id,base_unit_id,base_quantity,operation from stock_movements
 union all select id,tenant_id,branch_id,pool_id,location_id,variant_id,base_unit_id,-base_quantity,cast('CASH_SALE' as varchar(20)) from inventory_sale_issue;
create view inventory_cost_ledger as select id,tenant_id,branch_id,variant_id,base_quantity,accepted_value_pkr from inventory_cost_events
 union all select id,tenant_id,branch_id,variant_id,-base_quantity,-issued_value_pkr from inventory_sale_cost_event;
create view pos_cash_ledger as select id,tenant_id,branch_id,session_id,kind,amount,actor_id,occurred_at from pos_cash_movement
 union all select id,tenant_id,branch_id,session_id,cast('CASH_SALE' as varchar(20)),amount,actor_id,occurred_at from pos_cash_sale_movement;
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
 or(action in('CASH_REGISTER_CREATED','CASH_SESSION_OPENED','CASH_SESSION_STOPPED','CASH_SALE_PREPARED') and target_type='POS_CASH_EVENT' and scope_kind='BRANCH')
 or(action='CASH_SALE_POSTED' and target_type='POS_CASH_INVOICE' and scope_kind='BRANCH'));
alter table outbox_event drop constraint ck_outbox_event_type;
alter table outbox_event add constraint ck_outbox_event_type check (event_type in (
  'BROWSER_CONTEXT_SELECTED','CATALOG_CHANGED','BRANCH_REGION_CONFIGURED','INVENTORY_LOCATION_CREATED',
  'OPENING_STOCK_PROPOSED','OPENING_STOCK_APPROVED','OPENING_POLICY_CONFIGURED','OPENING_STOCK_POSTED','TAX_POLICY_CHANGED','TAX_ASSIGNMENT_DRAFTED','TAX_ASSIGNMENT_APPROVED','TAX_ASSIGNMENT_WITHDRAWN','COMPLIANCE_CLASSIFICATION_DRAFTED','COMPLIANCE_CLASSIFICATION_APPROVED','COMPLIANCE_CLASSIFICATION_WITHDRAWN','BRANCH_CONTEXT_DRAFTED','BRANCH_CONTEXT_APPROVED','BRANCH_CONTEXT_WITHDRAWN','READINESS_COVERAGE_DRAFTED','READINESS_COVERAGE_APPROVED','READINESS_COVERAGE_WITHDRAWN','READINESS_DECISIONS_ISSUED','ELIGIBILITY_DRAFTED','ELIGIBILITY_APPROVED','ELIGIBILITY_WITHDRAWN','CASH_REGISTER_CREATED','CASH_SESSION_OPENED','CASH_SESSION_STOPPED','CASH_SALE_PREPARED','CASH_SALE_POSTED'));
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'pos.cash.sales.post','pos','CASH_SALES_POST','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='pos.cash.sales.post');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'inventory.sale.issue','inventory','SALE_ISSUE','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='inventory.sale.issue');
