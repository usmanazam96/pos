create table catalog_lifecycle_event (
  id uuid primary key,
  tenant_id uuid not null,
  product_id uuid not null,
  actor_id uuid not null references app_user(id),
  action varchar(24) not null check (action in ('ACTIVATE','DEACTIVATE','REACTIVATE','DISCONTINUE','PUBLISH_IDENTIFIER','RETIRE_IDENTIFIER')),
  from_status varchar(20) not null,
  to_status varchar(20) not null,
  from_version bigint not null check (from_version >= 0),
  to_version bigint not null check (to_version = from_version + 1),
  reason varchar(500) not null check (length(trim(reason)) > 0),
  occurred_at timestamp(6) with time zone not null,
  configuration_digest varchar(64),
  tax_decision_id uuid,
  tax_decision_version bigint,
  compliance_decision_id uuid,
  compliance_decision_version bigint,
  unique (tenant_id,id),
  unique (tenant_id,product_id,to_version),
  foreign key (tenant_id,id) references catalog_change(tenant_id,id),
  foreign key (tenant_id,product_id) references catalog_product(tenant_id,id),
  check ((action = 'ACTIVATE' and from_status = 'DRAFT' and to_status = 'ACTIVE')
    or (action = 'REACTIVATE' and from_status = 'INACTIVE' and to_status = 'ACTIVE')
    or (action = 'DEACTIVATE' and from_status = 'ACTIVE' and to_status = 'INACTIVE')
    or (action = 'DISCONTINUE' and from_status in ('ACTIVE','INACTIVE') and to_status = 'DISCONTINUED')
    or (action = 'PUBLISH_IDENTIFIER' and from_status = 'ACTIVE' and to_status = 'ACTIVE')
    or (action = 'RETIRE_IDENTIFIER' and from_status in ('ACTIVE','INACTIVE') and to_status = from_status)),
  check ((action in ('ACTIVATE','REACTIVATE','PUBLISH_IDENTIFIER') and configuration_digest is not null and length(configuration_digest) = 64 and tax_decision_id is not null
      and tax_decision_version is not null and tax_decision_version >= 0 and compliance_decision_id is not null
      and compliance_decision_version is not null and compliance_decision_version >= 0)
    or (action in ('DEACTIVATE','DISCONTINUE','RETIRE_IDENTIFIER') and configuration_digest is null and tax_decision_id is null
      and tax_decision_version is null and compliance_decision_id is null and compliance_decision_version is null))
);
alter table catalog_variant add constraint uq_catalog_variant_product_owner unique (tenant_id,product_id,id);
create table catalog_identifier_period (
  id uuid primary key,
  tenant_id uuid not null,
  product_id uuid not null,
  variant_id uuid not null,
  assignment_id uuid not null,
  unit_id uuid not null,
  canonical_gtin14 varchar(14) not null,
  base_factor numeric(24,8) not null check (base_factor > 0),
  valid_from timestamp(6) with time zone not null,
  valid_until timestamp(6) with time zone,
  opened_by uuid not null,
  closed_by uuid,
  unique (tenant_id,id),
  foreign key (tenant_id,product_id,variant_id) references catalog_variant(tenant_id,product_id,id),
  foreign key (tenant_id,assignment_id) references catalog_draft_barcode(tenant_id,id),
  foreign key (tenant_id,unit_id) references catalog_unit(tenant_id,id),
  foreign key (tenant_id,opened_by) references catalog_lifecycle_event(tenant_id,id),
  foreign key (tenant_id,closed_by) references catalog_lifecycle_event(tenant_id,id),
  check ((valid_until is null and closed_by is null) or (valid_until > valid_from and closed_by is not null))
);
create index idx_identifier_period_identity on catalog_identifier_period(tenant_id,canonical_gtin14,valid_from,id);
create index idx_identifier_period_product on catalog_identifier_period(tenant_id,product_id,valid_until,id);
create index idx_identifier_assignment_history on catalog_identifier_period(tenant_id,assignment_id,valid_from);
