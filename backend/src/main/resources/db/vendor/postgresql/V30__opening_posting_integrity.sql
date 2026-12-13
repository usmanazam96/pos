create trigger opening_policy_immutable before update or delete or truncate on inventory_opening_policy
for each statement execute function reject_operational_setup_mutation();
create trigger opening_posting_immutable before update or delete or truncate on inventory_opening_posting
for each statement execute function reject_operational_setup_mutation();
create trigger stock_movement_immutable before update or delete or truncate on stock_movements
for each statement execute function reject_operational_setup_mutation();
create trigger cost_event_immutable before update or delete or truncate on inventory_cost_events
for each statement execute function reject_operational_setup_mutation();
create trigger catalog_stock_usage_immutable before update or delete or truncate on catalog_stock_usage
for each statement execute function reject_operational_setup_mutation();
create trigger opening_policy_actor before insert on inventory_opening_policy
for each row execute function require_operational_setup_actor();
create trigger opening_posting_actor before insert on inventory_opening_posting
for each row execute function require_operational_setup_actor();

create function require_opening_posting_owner() returns trigger language plpgsql as $$
begin
  if not exists (select 1 from inventory_opening_source s
      join inventory_opening_approval a on a.tenant_id = s.tenant_id and a.branch_id = s.branch_id and a.source_id = s.id
      where s.tenant_id = new.tenant_id and s.branch_id = new.branch_id and s.id = new.source_id
        and a.id = new.approval_id and a.actor_id = new.actor_id and s.actor_id <> new.actor_id
        and a.approved_at <= new.posted_at) then
    raise exception 'Opening posting approval mismatch' using errcode = '23514';
  end if;
  return new;
end;
$$;
create trigger opening_posting_owner before insert on inventory_opening_posting
for each row execute function require_opening_posting_owner();

create function require_opening_movement_capture() returns trigger language plpgsql as $$
begin
  if not exists (select 1 from inventory_opening_source s
      join inventory_opening_posting p on p.tenant_id = s.tenant_id and p.branch_id = s.branch_id and p.source_id = s.id
      join stock_pools pool on pool.tenant_id = s.tenant_id and pool.branch_id = s.branch_id and pool.id = new.pool_id
      join catalog_stock_usage u on u.tenant_id = s.tenant_id and u.variant_id = s.variant_id
      join catalog_tracking_policy t on t.tenant_id = u.tenant_id and t.id = u.tracking_policy_id
      where s.tenant_id = new.tenant_id and s.branch_id = new.branch_id and s.id = new.source_id
        and p.id = new.posting_id and p.actor_id = new.actor_id and p.reason = new.reason and p.posted_at = new.occurred_at
        and s.location_id = new.location_id and s.variant_id = new.variant_id and s.base_unit_id = new.base_unit_id
        and pool.base_unit_id = s.base_unit_id and s.base_quantity = new.base_quantity
        and s.unit_version = new.unit_version and s.tracking_version = new.tracking_version
        and u.base_unit_id = s.base_unit_id and u.tracking_policy_id = s.tracking_policy_id and t.historical_used
        and s.timezone = new.timezone and (new.occurred_at at time zone s.timezone)::date = new.business_date) then
    raise exception 'Opening movement source mismatch' using errcode = '23514';
  end if;
  return new;
end;
$$;
create trigger opening_movement_capture before insert on stock_movements
for each row execute function require_opening_movement_capture();

create function require_opening_cost_capture() returns trigger language plpgsql as $$
begin
  if not exists (select 1 from stock_movements m
      join inventory_opening_source s on s.tenant_id = m.tenant_id and s.branch_id = m.branch_id and s.id = m.source_id
      join inventory_cost_pools p on p.tenant_id = m.tenant_id and p.branch_id = m.branch_id and p.variant_id = m.variant_id
      where m.tenant_id = new.tenant_id and m.branch_id = new.branch_id and m.id = new.movement_id
        and m.variant_id = new.variant_id and m.base_quantity = new.base_quantity and s.total_cost_pkr = new.accepted_value_pkr
        and new.quantity_after = p.owned_quantity + new.base_quantity
        and new.carrying_value_after_pkr = p.carrying_value_pkr + new.accepted_value_pkr and new.pool_version = p.version + 1)
      or new.average_base_cost_pkr <> trunc(new.carrying_value_after_pkr / new.quantity_after,8) then
    raise exception 'Opening cost source mismatch' using errcode = '23514';
  end if;
  return new;
end;
$$;
create trigger opening_cost_capture before insert on inventory_cost_events
for each row execute function require_opening_cost_capture();

-- Verify complete atomic facts and their projections at commit, not between the ordered owner writes.
create function require_complete_opening_posting() returns trigger language plpgsql as $$
begin
  if not exists (select 1 from stock_movements m
      join inventory_cost_events e on e.tenant_id = m.tenant_id and e.branch_id = m.branch_id and e.movement_id = m.id
      join stock_pools p on p.tenant_id = m.tenant_id and p.branch_id = m.branch_id and p.id = m.pool_id
      join inventory_balances b on b.tenant_id = p.tenant_id and b.branch_id = p.branch_id and b.pool_id = p.id and b.segment_key = 'UNTRACKED'
      join inventory_cost_pools c on c.tenant_id = m.tenant_id and c.branch_id = m.branch_id and c.variant_id = m.variant_id
      where m.tenant_id = new.tenant_id and m.branch_id = new.branch_id and m.posting_id = new.id
        and b.on_hand = (select sum(x.base_quantity) from stock_movements x where x.tenant_id = m.tenant_id and x.branch_id = m.branch_id and x.pool_id = m.pool_id)
        and c.owned_quantity = (select sum(x.base_quantity) from inventory_cost_events x where x.tenant_id = m.tenant_id and x.branch_id = m.branch_id and x.variant_id = m.variant_id)
        and c.carrying_value_pkr = (select sum(x.accepted_value_pkr) from inventory_cost_events x where x.tenant_id = m.tenant_id and x.branch_id = m.branch_id and x.variant_id = m.variant_id))
    or not exists (select 1 from inventory_opening_policy p where p.tenant_id = new.tenant_id and p.branch_id = new.branch_id
      and p.id = new.policy_id and p.maximum_branch_value_pkr >=
        (select coalesce(sum(e.accepted_value_pkr),0) from inventory_cost_events e where e.tenant_id = new.tenant_id and e.branch_id = new.branch_id)) then
    raise exception 'Opening posting incomplete or projection mismatch' using errcode = '23514';
  end if;
  return null;
end;
$$;
create constraint trigger complete_opening_posting after insert on inventory_opening_posting
deferrable initially deferred for each row execute function require_complete_opening_posting();
create index idx_stock_movement_pool on stock_movements(tenant_id,branch_id,pool_id);

create function guard_stock_catalog_semantics() returns trigger language plpgsql as $$
begin
  if tg_table_name = 'catalog_unit' then
    if exists (select 1 from catalog_stock_usage u where u.tenant_id = old.tenant_id and u.base_unit_id = old.id)
      and (new.tenant_id,new.id,new.code,new.dimension,new.quantity_precision,new.fractional_allowed)
          is distinct from (old.tenant_id,old.id,old.code,old.dimension,old.quantity_precision,old.fractional_allowed) then
      raise exception 'Historically used base unit is immutable' using errcode = '23514';
    end if;
  elsif tg_table_name = 'catalog_variant' then
    if exists (select 1 from catalog_stock_usage u where u.tenant_id = old.tenant_id and u.variant_id = old.id)
      and (new.tenant_id,new.id,new.product_id,new.base_unit_id) is distinct from (old.tenant_id,old.id,old.product_id,old.base_unit_id) then
      raise exception 'Historically used variant is immutable' using errcode = '23514';
    end if;
  elsif tg_table_name = 'catalog_tracking_policy' then
    if exists (select 1 from catalog_stock_usage u where u.tenant_id = old.tenant_id and u.tracking_policy_id = old.id)
      and (not new.historical_used or
        (new.tenant_id,new.id,new.variant_id,new.base_kind,new.tracking_mode,new.expiry_required,new.shelf_life_days,
          new.minimum_remaining_days,new.near_expiry_days,new.variable_weight,new.version)
        is distinct from (old.tenant_id,old.id,old.variant_id,old.base_kind,old.tracking_mode,old.expiry_required,old.shelf_life_days,
          old.minimum_remaining_days,old.near_expiry_days,old.variable_weight,old.version)) then
      raise exception 'Historically used tracking is immutable' using errcode = '23514';
    end if;
  end if;
  return new;
end;
$$;
create trigger stock_unit_semantics before update on catalog_unit for each row execute function guard_stock_catalog_semantics();
create trigger stock_variant_semantics before update on catalog_variant for each row execute function guard_stock_catalog_semantics();
create trigger stock_tracking_semantics before update on catalog_tracking_policy for each row execute function guard_stock_catalog_semantics();

create function require_posting_audit_target() returns trigger language plpgsql as $$
begin
  if new.action = 'OPENING_POLICY_CONFIGURED' and not exists (
    select 1 from inventory_opening_policy p where p.tenant_id = new.tenant_id and p.branch_id = new.branch_id and p.id = new.target_id and p.actor_id = new.actor_id) then
    raise exception 'Opening policy audit mismatch' using errcode = '23503';
  end if;
  if new.action = 'OPENING_STOCK_POSTED' and not exists (
    select 1 from inventory_opening_posting p where p.tenant_id = new.tenant_id and p.branch_id = new.branch_id and p.id = new.target_id and p.actor_id = new.actor_id) then
    raise exception 'Opening posting audit mismatch' using errcode = '23503';
  end if;
  return new;
end;
$$;
create trigger posting_audit_target before insert on audit_event for each row execute function require_posting_audit_target();
