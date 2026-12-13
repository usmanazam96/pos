-- Append a retirement fact; retain the original identity reservation and captured conversion.
create table catalog_draft_barcode_retirement (
  tenant_id uuid not null,
  barcode_id uuid not null,
  actor_id uuid not null references app_user(id),
  retired_at timestamp(6) with time zone not null,
  reason varchar(500) not null check (length(reason) > 0),
  primary key (tenant_id, barcode_id),
  foreign key (tenant_id, barcode_id) references catalog_draft_barcode(tenant_id, id)
);
