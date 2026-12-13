create extension if not exists btree_gist;
alter table catalog_identifier_period add constraint ex_catalog_identifier_period_overlap
  exclude using gist (tenant_id with =, canonical_gtin14 with =, tstzrange(valid_from,valid_until,'[)') with &&);
create unique index uq_catalog_identifier_open_assignment on catalog_identifier_period(tenant_id,assignment_id) where valid_until is null;
create trigger catalog_lifecycle_event_immutable before update or delete or truncate on catalog_lifecycle_event
for each statement execute function reject_catalog_change_mutation();
create trigger catalog_reserved_barcode_immutable before update or delete or truncate on catalog_draft_barcode
for each statement execute function reject_catalog_change_mutation();
create trigger catalog_barcode_retirement_immutable before update or delete or truncate on catalog_draft_barcode_retirement
for each statement execute function reject_catalog_change_mutation();
create trigger catalog_identifier_period_no_delete before delete or truncate on catalog_identifier_period
for each statement execute function reject_catalog_change_mutation();

create function require_catalog_lifecycle_history() returns trigger language plpgsql as $$
begin
  if not exists (select 1 from catalog_change c where c.tenant_id = new.tenant_id and c.id = new.id
      and c.resource_kind = 'PRODUCT' and c.resource_id = new.product_id and c.actor_id = new.actor_id
      and c.from_version = new.from_version and c.to_version = new.to_version and c.reason = new.reason
      and c.occurred_at = new.occurred_at)
    or not exists (select 1 from app_user_business m where m.business_id = new.tenant_id and m.user_id = new.actor_id)
    or not exists (select 1 from catalog_product p where p.tenant_id = new.tenant_id and p.id = new.product_id
      and p.status = new.from_status and p.version = new.from_version) then
    raise exception 'Catalog lifecycle evidence mismatch' using errcode = '23514';
  end if;
  return new;
end;
$$;
create trigger catalog_lifecycle_history before insert on catalog_lifecycle_event
for each row execute function require_catalog_lifecycle_history();

create function require_complete_catalog_lifecycle() returns trigger language plpgsql as $$
begin
  if not exists (select 1 from catalog_product p where p.tenant_id = new.tenant_id and p.id = new.product_id
      and p.status = new.to_status and p.version = new.to_version)
    or not exists (select 1 from audit_event a join outbox_event o on o.tenant_id = a.tenant_id and o.aggregate_id = a.id
      where a.tenant_id = new.tenant_id and a.target_id = new.id and a.action = 'CATALOG_CHANGED' and a.actor_id = new.actor_id
        and o.event_type = 'CATALOG_CHANGED')
    or not exists (select 1 from command_receipt c where c.tenant_id = new.tenant_id and c.actor_id = new.actor_id
      and c.operation = 'CATALOG_LIFECYCLE_' || new.action and c.source_id = new.product_id and c.source_version = new.from_version
      and c.result_id = new.product_id and c.result_version = new.to_version) then
    raise exception 'Catalog lifecycle is missing atomic owner/evidence/recovery facts' using errcode = '23514';
  end if;
  return null;
end;
$$;
create constraint trigger complete_catalog_lifecycle after insert on catalog_lifecycle_event
deferrable initially deferred for each row execute function require_complete_catalog_lifecycle();

create function guard_identifier_period() returns trigger language plpgsql as $$
begin
  if tg_op = 'UPDATE' then
    if old.valid_until is not null or new.valid_until is null or new.closed_by is null
      or (new.id,new.tenant_id,new.product_id,new.variant_id,new.assignment_id,new.unit_id,new.canonical_gtin14,new.base_factor,new.valid_from,new.opened_by)
        is distinct from (old.id,old.tenant_id,old.product_id,old.variant_id,old.assignment_id,old.unit_id,old.canonical_gtin14,old.base_factor,old.valid_from,old.opened_by)
      or not exists (select 1 from catalog_lifecycle_event e where e.tenant_id = new.tenant_id and e.id = new.closed_by
        and e.product_id = new.product_id and e.occurred_at = new.valid_until and e.action in ('DEACTIVATE','DISCONTINUE','RETIRE_IDENTIFIER')) then
      raise exception 'Identifier period can only close once through its owner' using errcode = '23514';
    end if;
  else
    if new.valid_until is not null or new.closed_by is not null or not exists (
      select 1 from catalog_draft_barcode b
      join catalog_variant v on v.tenant_id = b.tenant_id and v.id = b.variant_id
      join catalog_product p on p.tenant_id = v.tenant_id and p.id = v.product_id
      join catalog_variant_unit m on m.tenant_id = b.tenant_id and m.variant_id = b.variant_id and m.unit_id = b.unit_id
      join catalog_unit u on u.tenant_id = b.tenant_id and u.id = b.unit_id
      join catalog_lifecycle_event e on e.tenant_id = p.tenant_id and e.id = new.opened_by and e.product_id = p.id
      where b.tenant_id = new.tenant_id and b.id = new.assignment_id and b.variant_id = new.variant_id and b.unit_id = new.unit_id
        and b.canonical_gtin14 = new.canonical_gtin14 and b.base_factor = new.base_factor and m.base_factor = new.base_factor
        and m.sale_allowed and u.active and v.product_id = new.product_id and p.status = 'ACTIVE' and v.status = 'ACTIVE'
        and e.action in ('ACTIVATE','REACTIVATE','PUBLISH_IDENTIFIER') and e.to_status = 'ACTIVE' and e.to_version = p.version
        and e.occurred_at = new.valid_from
        and not exists (select 1 from catalog_draft_barcode_retirement r where r.tenant_id = b.tenant_id and r.barcode_id = b.id)) then
      raise exception 'Identifier publication capture mismatch' using errcode = '23514';
    end if;
  end if;
  return new;
end;
$$;
create trigger catalog_identifier_period_guard before insert or update on catalog_identifier_period
for each row execute function guard_identifier_period();

create function require_catalog_lifecycle_state() returns trigger language plpgsql as $$
begin
  if tg_table_name = 'catalog_product' then
    if old.status <> 'DRAFT' or new.status <> 'DRAFT' then
      if not exists (select 1 from catalog_lifecycle_event e where e.tenant_id = new.tenant_id and e.product_id = new.id
          and e.from_version = old.version and e.to_version = new.version and e.from_status = old.status and e.to_status = new.status)
        or exists (select 1 from catalog_variant v where v.tenant_id = new.tenant_id and v.product_id = new.id and v.status <> new.status)
        or (new.status <> 'ACTIVE' and exists (select 1 from catalog_identifier_period p where p.tenant_id = new.tenant_id and p.product_id = new.id and p.valid_until is null))
        or (new.status = 'ACTIVE' and exists (select 1 from catalog_draft_barcode b join catalog_variant v
          on v.tenant_id = b.tenant_id and v.id = b.variant_id where v.tenant_id = new.tenant_id and v.product_id = new.id
          and not exists (select 1 from catalog_draft_barcode_retirement r where r.tenant_id = b.tenant_id and r.barcode_id = b.id)
          and not exists (select 1 from catalog_identifier_period i where i.tenant_id = b.tenant_id and i.assignment_id = b.id and i.valid_until is null))) then
        raise exception 'Catalog lifecycle must commit complete owner state' using errcode = '23514';
      end if;
    end if;
  else
    if (new.status <> old.status or new.version <> old.version) and not exists (
      select 1 from catalog_product p join catalog_lifecycle_event e
        on e.tenant_id = p.tenant_id and e.product_id = p.id and e.to_version = p.version
      where p.tenant_id = new.tenant_id and p.id = new.product_id and p.status = new.status
        and e.action in ('ACTIVATE','REACTIVATE','DEACTIVATE','DISCONTINUE')
        and e.from_status = old.status and e.to_status = new.status and new.version = old.version + 1) then
      raise exception 'Variant lifecycle must follow its product owner' using errcode = '23514';
    end if;
  end if;
  return null;
end;
$$;
create constraint trigger catalog_product_lifecycle_state after update on catalog_product
deferrable initially deferred for each row execute function require_catalog_lifecycle_state();
create constraint trigger catalog_variant_lifecycle_state after update on catalog_variant
deferrable initially deferred for each row execute function require_catalog_lifecycle_state();

create function freeze_active_catalog_configuration() returns trigger language plpgsql as $$
begin
  if tg_table_name = 'catalog_variant_unit' then
    if exists (select 1 from catalog_variant v where v.tenant_id = old.tenant_id and v.id = old.variant_id and v.status <> 'DRAFT')
      and (new.tenant_id,new.id,new.variant_id,new.unit_id,new.base_factor,new.sale_allowed,new.purchase_allowed,new.whole_pack_only,new.version)
        is distinct from (old.tenant_id,old.id,old.variant_id,old.unit_id,old.base_factor,old.sale_allowed,old.purchase_allowed,old.whole_pack_only,old.version) then
      raise exception 'Used catalog mapping requires an owner migration' using errcode = '23514';
    end if;
  elsif tg_table_name = 'catalog_tracking_policy' then
    if exists (select 1 from catalog_variant v where v.tenant_id = old.tenant_id and v.id = old.variant_id and v.status <> 'DRAFT')
      and (new.tenant_id,new.id,new.variant_id,new.base_kind,new.tracking_mode,new.expiry_required,new.shelf_life_days,new.minimum_remaining_days,new.near_expiry_days,new.variable_weight,new.version)
        is distinct from (old.tenant_id,old.id,old.variant_id,old.base_kind,old.tracking_mode,old.expiry_required,old.shelf_life_days,old.minimum_remaining_days,old.near_expiry_days,old.variable_weight,old.version) then
      raise exception 'Used catalog tracking requires an owner migration' using errcode = '23514';
    end if;
  elsif tg_table_name = 'catalog_variant' then
    if old.status <> 'DRAFT' and (new.tenant_id,new.id,new.product_id,new.sku,new.normalized_sku,new.attributes,new.attribute_signature,new.base_unit_id,new.created_at)
      is distinct from (old.tenant_id,old.id,old.product_id,old.sku,old.normalized_sku,old.attributes,old.attribute_signature,old.base_unit_id,old.created_at) then
      raise exception 'Used variant identity requires an owner migration' using errcode = '23514';
    end if;
  else
    if exists (select 1 from catalog_variant v where v.tenant_id = old.tenant_id and v.status <> 'DRAFT'
      and (v.base_unit_id = old.id or exists (select 1 from catalog_variant_unit m where m.tenant_id = v.tenant_id and m.variant_id = v.id and m.unit_id = old.id)))
      and (new.tenant_id,new.id,new.code,new.dimension,new.quantity_precision,new.fractional_allowed)
        is distinct from (old.tenant_id,old.id,old.code,old.dimension,old.quantity_precision,old.fractional_allowed) then
      raise exception 'Used catalog unit semantics are immutable' using errcode = '23514';
    end if;
  end if;
  return new;
end;
$$;
create trigger catalog_lifecycle_mapping_guard before update on catalog_variant_unit for each row execute function freeze_active_catalog_configuration();
create trigger catalog_lifecycle_tracking_guard before update on catalog_tracking_policy for each row execute function freeze_active_catalog_configuration();
create trigger catalog_lifecycle_unit_guard before update on catalog_unit for each row execute function freeze_active_catalog_configuration();
create trigger catalog_lifecycle_variant_guard before update on catalog_variant for each row execute function freeze_active_catalog_configuration();
