create unique index idx_audit_event_tenant_id on audit_event(tenant_id, id);

create table outbox_event (
  id uuid primary key,
  tenant_id uuid not null references business(id),
  branch_id uuid,
  event_type varchar(80) not null check (event_type = 'BROWSER_CONTEXT_SELECTED'),
  schema_version integer not null check (schema_version = 1),
  aggregate_type varchar(80) not null check (aggregate_type = 'AUDIT_EVENT'),
  aggregate_id uuid not null,
  aggregate_version bigint not null check (aggregate_version = 1),
  occurred_at timestamp with time zone not null,
  correlation_id uuid not null,
  state varchar(20) not null check (state in ('PENDING', 'LEASED', 'DELIVERED', 'DEAD_LETTER')),
  attempt_count integer not null check (attempt_count between 0 and 5),
  next_attempt_at timestamp with time zone not null,
  lease_token uuid,
  lease_until timestamp with time zone,
  delivered_at timestamp with time zone,
  failure_code varchar(40) check (failure_code in ('DELIVERY_UNAVAILABLE', 'UNKNOWN_SCHEMA', 'OWNER_REJECTED', 'LEASE_EXPIRED')),
  foreign key (tenant_id, aggregate_id) references audit_event(tenant_id, id),
  foreign key (tenant_id, branch_id) references branch(business_id, id),
  check (aggregate_id = id),
  check ((state = 'LEASED' and lease_token is not null and lease_until is not null)
      or (state <> 'LEASED' and lease_token is null and lease_until is null)),
  check ((state = 'DELIVERED' and delivered_at is not null)
      or (state <> 'DELIVERED' and delivered_at is null))
);

create index idx_outbox_ready on outbox_event(tenant_id, state, next_attempt_at, id);
create index idx_outbox_expired on outbox_event(tenant_id, state, lease_until, id);