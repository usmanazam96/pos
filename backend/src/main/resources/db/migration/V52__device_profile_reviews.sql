create table hw_device_profile (
 id uuid primary key, tenant_id uuid not null, branch_id uuid not null, device_id uuid not null,
 preset varchar(32) not null check(preset in('BROWSER_A4_RECEIPT_V1','HID_BASE_UNIT_V1')),
 environment varchar(500) not null, evidence_reference varchar(200) not null, evidence_digest varchar(64) not null check(length(evidence_digest)=64),
 tested_at timestamp with time zone not null, valid_until timestamp with time zone not null,
 passed_checks varchar(150) not null,
 status varchar(16) not null check(status in('DRAFT','APPROVED','WITHDRAWN')), version bigint not null,
 created_by uuid not null, created_at timestamp with time zone not null, reason varchar(500) not null,
 unique(tenant_id,branch_id,id),
 foreign key(tenant_id,branch_id,device_id) references hw_owned_device(tenant_id,branch_id,id),
 foreign key(created_by,tenant_id) references app_user_business(user_id,business_id),
 check(valid_until>tested_at and tested_at<=created_at and valid_until>created_at),
 check((status='DRAFT' and version=0)or(status='APPROVED' and version=1)or(status='WITHDRAWN' and version in(1,2))),
 check((preset='BROWSER_A4_RECEIPT_V1' and passed_checks='FULL_RECEIPT_READABLE,PAPER_ALIGNMENT,TOTALS_AND_COPY_LABEL')or(preset='HID_BASE_UNIT_V1' and passed_checks='ALTERNATE_UNIT_REFUSED,BASE_BARCODE_EXACT,UNKNOWN_CODE_REFUSED'))
);
create index hw_profile_device_history on hw_device_profile(tenant_id,branch_id,device_id,created_at,id);
create table hw_profile_event (
 id uuid primary key,tenant_id uuid not null,branch_id uuid not null,profile_id uuid not null,actor_id uuid not null,
 action varchar(32) not null check(action in('PROFILE_DRAFTED','PROFILE_APPROVED','PROFILE_WITHDRAWN')),
 from_version bigint not null,to_version bigint not null,occurred_at timestamp with time zone not null,reason varchar(500) not null,
 unique(tenant_id,branch_id,id),unique(tenant_id,branch_id,profile_id,to_version),
 foreign key(tenant_id,branch_id,profile_id) references hw_device_profile(tenant_id,branch_id,id),
 foreign key(actor_id,tenant_id) references app_user_business(user_id,business_id),
 check((action='PROFILE_DRAFTED' and from_version=-1 and to_version=0)or(action='PROFILE_APPROVED' and from_version=0 and to_version=1)or(action='PROFILE_WITHDRAWN' and from_version in(0,1) and to_version=from_version+1))
);
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'hardware.profiles.read','hardware','PROFILES_READ','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='hardware.profiles.read');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'hardware.profiles.manage','hardware','PROFILES_MANAGE','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='hardware.profiles.manage');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'hardware.profiles.approve','hardware','PROFILES_APPROVE','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='hardware.profiles.approve');
insert into access_permission(code,resource,action,risk_level,sensitivity,delegation_class) select 'hardware.profiles.withdraw','hardware','PROFILES_WITHDRAW','LOW','INTERNAL','STANDARD' where not exists(select 1 from access_permission where code='hardware.profiles.withdraw');
