create trigger opening_source_immutable before update or delete or truncate on inventory_opening_source
for each statement execute function reject_operational_setup_mutation();
create trigger opening_approval_immutable before update or delete or truncate on inventory_opening_approval
for each statement execute function reject_operational_setup_mutation();
create trigger opening_source_actor_scope before insert on inventory_opening_source
for each row execute function require_operational_setup_actor();
create trigger opening_approval_actor_scope before insert on inventory_opening_approval
for each row execute function require_operational_setup_actor();

create function require_opening_source_capture() returns trigger language plpgsql as $$
begin
  if not exists (select 1 from branch_region r where r.tenant_id = new.tenant_id and r.branch_id = new.branch_id
      and r.id = new.region_id and r.version = new.region_version and r.timezone = new.timezone
      and (new.captured_at at time zone r.timezone)::date = new.business_date)
    or not exists (select 1 from inventory_location l where l.tenant_id = new.tenant_id and l.branch_id = new.branch_id
      and l.id = new.location_id and l.location_type in ('SELLABLE','QUARANTINE'))
    or not exists (select 1 from catalog_variant v
      join catalog_product p on p.tenant_id = v.tenant_id and p.id = v.product_id
      join catalog_unit u on u.tenant_id = v.tenant_id and u.id = v.base_unit_id
      join catalog_tracking_policy t on t.tenant_id = v.tenant_id and t.variant_id = v.id
      where v.tenant_id = new.tenant_id and v.id = new.variant_id and v.product_id = new.product_id
        and p.version = new.product_version and p.product_type = 'STOCKED_GOOD'
        and u.id = new.base_unit_id and u.version = new.unit_version and u.active
        and new.base_quantity = trunc(new.base_quantity, case when u.fractional_allowed then u.quantity_precision else 0 end)
        and t.id = new.tracking_policy_id and t.version = new.tracking_version and t.base_kind = new.base_kind
        and t.tracking_mode = 'NONE' and not t.expiry_required and not t.variable_weight) then
    raise exception 'Opening source capture mismatch' using errcode = '23514';
  end if;
  return new;
end;
$$;
create trigger opening_source_capture before insert on inventory_opening_source
for each row execute function require_opening_source_capture();

create function require_independent_opening_approval() returns trigger language plpgsql as $$
begin
  if not exists (select 1 from inventory_opening_source s where s.tenant_id = new.tenant_id and s.branch_id = new.branch_id
    and s.id = new.source_id and s.actor_id <> new.actor_id and s.captured_at <= new.approved_at) then
    raise exception 'Independent opening reviewer required' using errcode = '23514';
  end if;
  return new;
end;
$$;
create trigger opening_approval_independent before insert on inventory_opening_approval
for each row execute function require_independent_opening_approval();

create function require_opening_audit_target() returns trigger language plpgsql as $$
begin
  if new.action = 'OPENING_STOCK_PROPOSED' and not exists (
    select 1 from inventory_opening_source s where s.tenant_id = new.tenant_id and s.branch_id = new.branch_id
      and s.id = new.target_id and s.actor_id = new.actor_id) then
    raise exception 'Opening source audit mismatch' using errcode = '23503';
  end if;
  if new.action = 'OPENING_STOCK_APPROVED' and not exists (
    select 1 from inventory_opening_approval a where a.tenant_id = new.tenant_id and a.branch_id = new.branch_id
      and a.id = new.target_id and a.actor_id = new.actor_id) then
    raise exception 'Opening approval audit mismatch' using errcode = '23503';
  end if;
  return new;
end;
$$;
create trigger opening_audit_target before insert on audit_event
for each row execute function require_opening_audit_target();
