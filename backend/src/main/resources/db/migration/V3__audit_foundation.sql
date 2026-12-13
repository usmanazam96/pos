create table audit_stream (
  tenant_id uuid primary key references business(id),
  last_sequence bigint not null check (last_sequence >= 0)
);

create table audit_event (
  id uuid primary key,
  tenant_id uuid not null references business(id),
  branch_id uuid,
  sequence_no bigint not null check (sequence_no > 0),
  occurred_at timestamp with time zone not null,
  ingested_at timestamp with time zone not null,
  actor_type varchar(20) not null check (actor_type = 'USER'),
  actor_id uuid not null references app_user(id),
  scope_kind varchar(20) not null check (scope_kind in ('ORGANIZATION', 'BRANCH')),
  authorization_epoch bigint not null check (authorization_epoch >= 0),
  action varchar(80) not null check (action = 'BROWSER_CONTEXT_SELECTED'),
  target_type varchar(80) not null check (target_type = 'BUSINESS'),
  target_id uuid not null,
  outcome varchar(20) not null check (outcome = 'SUCCESS'),
  correlation_id uuid not null,
  channel varchar(20) not null check (channel = 'BROWSER'),
  schema_version integer not null check (schema_version = 1),
  unique (tenant_id, id),
  unique (tenant_id, sequence_no),
  foreign key (tenant_id, branch_id) references branch(business_id, id),
  check (target_id = tenant_id),
  check ((scope_kind = 'ORGANIZATION' and branch_id is null)
      or (scope_kind = 'BRANCH' and branch_id is not null))
);

create index idx_audit_branch_time on audit_event(tenant_id, branch_id, occurred_at desc, id);
create index idx_audit_actor_time on audit_event(tenant_id, actor_id, occurred_at);
create index idx_audit_target on audit_event(tenant_id, target_type, target_id, sequence_no);