create table hw_owned_device (
 id uuid primary key, tenant_id uuid not null, branch_id uuid not null, register_id uuid not null,
 kind varchar(24) not null check(kind in ('SCANNER','RECEIPT_PRINTER')), transport varchar(24) not null,
 code varchar(32) not null, name varchar(200) not null, model varchar(200) not null, reason varchar(500) not null,
 status varchar(16) not null check(status in ('REGISTERED','WITHDRAWN')), version bigint not null check(version in (0,1)),
 active_register_id uuid, created_by uuid not null, created_at timestamp with time zone not null,
 unique(tenant_id,branch_id,id), unique(tenant_id,branch_id,code), unique(tenant_id,branch_id,active_register_id,kind),
 foreign key(tenant_id,branch_id,register_id) references pos_cash_register(tenant_id,branch_id,id),
 foreign key(created_by,tenant_id) references app_user_business(user_id,business_id),
 check((kind='SCANNER' and transport='HID_KEYBOARD') or(kind='RECEIPT_PRINTER' and transport='BROWSER_DIALOG')),
 check((status='REGISTERED' and version=0 and active_register_id is not null and active_register_id=register_id)or(status='WITHDRAWN' and version=1 and active_register_id is null))
);
create table hw_receipt_job (
 id uuid primary key, tenant_id uuid not null, branch_id uuid not null, invoice_id uuid not null, register_id uuid not null, device_id uuid not null,
 receipt_version bigint not null check(receipt_version=0), receipt_digest varchar(64) not null check(length(receipt_digest)=64),
 copy_number integer not null check(copy_number between 0 and 99), original_job_id uuid,
 uncertain_acknowledged boolean not null, observed_original_version bigint,
 state varchar(24) not null check(state in ('QUEUED','DELIVERY_UNCERTAIN')), attempt_count integer not null check(attempt_count in(0,1)),
 handoff_id uuid unique, version bigint not null check(version in(0,1)), created_by uuid not null, created_at timestamp with time zone not null, reason varchar(500) not null,
 channel varchar(24) not null check(channel='BROWSER_DIALOG'), template_version integer not null check(template_version=1),
 unique(tenant_id,branch_id,id), unique(tenant_id,invoice_id,receipt_version,copy_number),
 foreign key(tenant_id,branch_id,invoice_id) references pos_cash_invoice(tenant_id,branch_id,id),
 foreign key(tenant_id,branch_id,register_id) references pos_cash_register(tenant_id,branch_id,id),
 foreign key(tenant_id,branch_id,device_id) references hw_owned_device(tenant_id,branch_id,id),
 foreign key(tenant_id,branch_id,original_job_id) references hw_receipt_job(tenant_id,branch_id,id),
 foreign key(created_by,tenant_id) references app_user_business(user_id,business_id),
 check((copy_number=0 and original_job_id is null and not uncertain_acknowledged and observed_original_version is null)or(copy_number>0 and original_job_id is not null and observed_original_version is not null and observed_original_version in(0,1))),
 check((state='QUEUED' and version=0 and attempt_count=0 and handoff_id is null)or(state='DELIVERY_UNCERTAIN' and version=1 and attempt_count=1 and handoff_id is not null))
);
create table hw_event (
 id uuid primary key,tenant_id uuid not null,branch_id uuid not null,device_id uuid not null,job_id uuid,
 action varchar(32) not null check(action in('DEVICE_REGISTERED','DEVICE_WITHDRAWN','PRINT_REQUESTED','PRINT_HANDOFF','PRINT_COPY_REQUESTED')),
 from_version bigint not null,to_version bigint not null,actor_id uuid not null,occurred_at timestamp with time zone not null,reason varchar(500) not null,
 unique(tenant_id,branch_id,id),foreign key(tenant_id,branch_id,device_id) references hw_owned_device(tenant_id,branch_id,id),
 foreign key(tenant_id,branch_id,job_id) references hw_receipt_job(tenant_id,branch_id,id),
 foreign key(actor_id,tenant_id) references app_user_business(user_id,business_id)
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
 or(action in('CASH_REGISTER_CREATED','CASH_SESSION_OPENED','CASH_SESSION_STOPPED','CASH_SALE_PREPARED') and target_type='POS_CASH_EVENT' and scope_kind='BRANCH')
 or(action='CASH_SALE_POSTED' and target_type='POS_CASH_INVOICE' and scope_kind='BRANCH') or (action='HARDWARE_CHANGED' and target_type='HARDWARE_EVENT' and scope_kind='BRANCH'));
alter table outbox_event drop constraint ck_outbox_event_type;
alter table outbox_event add constraint ck_outbox_event_type check (event_type in (
  'BROWSER_CONTEXT_SELECTED','CATALOG_CHANGED','BRANCH_REGION_CONFIGURED','INVENTORY_LOCATION_CREATED',
  'OPENING_STOCK_PROPOSED','OPENING_STOCK_APPROVED','OPENING_POLICY_CONFIGURED','OPENING_STOCK_POSTED','TAX_POLICY_CHANGED','TAX_ASSIGNMENT_DRAFTED','TAX_ASSIGNMENT_APPROVED','TAX_ASSIGNMENT_WITHDRAWN','COMPLIANCE_CLASSIFICATION_DRAFTED','COMPLIANCE_CLASSIFICATION_APPROVED','COMPLIANCE_CLASSIFICATION_WITHDRAWN','BRANCH_CONTEXT_DRAFTED','BRANCH_CONTEXT_APPROVED','BRANCH_CONTEXT_WITHDRAWN','READINESS_COVERAGE_DRAFTED','READINESS_COVERAGE_APPROVED','READINESS_COVERAGE_WITHDRAWN','READINESS_DECISIONS_ISSUED','ELIGIBILITY_DRAFTED','ELIGIBILITY_APPROVED','ELIGIBILITY_WITHDRAWN','CASH_REGISTER_CREATED','CASH_SESSION_OPENED','CASH_SESSION_STOPPED','CASH_SALE_PREPARED','CASH_SALE_POSTED','HARDWARE_CHANGED'));
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'hardware.devices.read','hardware','DEVICES_READ','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='hardware.devices.read');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'hardware.devices.manage','hardware','DEVICES_MANAGE','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='hardware.devices.manage');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'hardware.scanner.use','hardware','SCANNER_USE','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='hardware.scanner.use');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'hardware.print.read','hardware','PRINT_READ','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='hardware.print.read');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'hardware.print.request','hardware','PRINT_REQUEST','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='hardware.print.request');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'hardware.print.handoff','hardware','PRINT_HANDOFF','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='hardware.print.handoff');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'hardware.print.copy','hardware','PRINT_COPY','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='hardware.print.copy');
