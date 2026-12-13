create table command_receipt (
  id uuid primary key,
  tenant_id uuid not null references business(id),
  branch_id uuid,
  actor_id uuid not null references app_user(id),
  operation varchar(80) not null,
  command_key uuid not null,
  source_type varchar(80) not null,
  source_id uuid not null,
  source_version bigint not null check (source_version >= 0),
  payload_hash varchar(64) not null check (length(payload_hash) = 64),
  state varchar(20) not null check (state = 'SUCCEEDED'),
  result_type varchar(80) not null,
  result_id uuid not null,
  result_version bigint not null check (result_version >= 0),
  completed_at timestamp with time zone not null,
  unique (tenant_id, operation, command_key),
  foreign key (tenant_id, branch_id) references branch(business_id, id)
);

create index idx_command_receipt_source on command_receipt(tenant_id, source_type, source_id, source_version);