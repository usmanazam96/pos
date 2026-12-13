create function reject_operational_setup_mutation() returns trigger language plpgsql as $$
begin
  raise exception 'Operational setup records are immutable in this version' using errcode = '55000';
end;
$$;
create trigger branch_region_immutable before update or delete or truncate on branch_region
for each statement execute function reject_operational_setup_mutation();
create trigger inventory_location_immutable before update or delete or truncate on inventory_location
for each statement execute function reject_operational_setup_mutation();

alter table inventory_location add constraint ck_inventory_location_code
  check (code ~ '^[A-Z0-9][A-Z0-9_-]{0,39}$');
create function require_operational_setup_actor() returns trigger language plpgsql as $$
begin
  if not exists (select 1 from app_user_business m where m.business_id = new.tenant_id and m.user_id = new.actor_id)
    or not exists (select 1 from app_user_branch m where m.branch_id = new.branch_id and m.user_id = new.actor_id) then
    raise exception 'Setup actor membership mismatch' using errcode = '23503';
  end if;
  return new;
end;
$$;
create trigger branch_region_actor_scope before insert on branch_region
for each row execute function require_operational_setup_actor();
create trigger inventory_location_actor_scope before insert on inventory_location
for each row execute function require_operational_setup_actor();

create function require_operational_setup_audit_target() returns trigger language plpgsql as $$
begin
  if new.action = 'BRANCH_REGION_CONFIGURED' and not exists (
    select 1 from branch_region r where r.tenant_id = new.tenant_id and r.branch_id = new.branch_id
      and r.id = new.target_id and r.actor_id = new.actor_id) then
    raise exception 'Branch region audit target mismatch' using errcode = '23503';
  end if;
  if new.action = 'INVENTORY_LOCATION_CREATED' and not exists (
    select 1 from inventory_location l where l.tenant_id = new.tenant_id and l.branch_id = new.branch_id
      and l.id = new.target_id and l.actor_id = new.actor_id) then
    raise exception 'Inventory location audit target mismatch' using errcode = '23503';
  end if;
  return new;
end;
$$;
create trigger operational_setup_audit_target before insert on audit_event
for each row execute function require_operational_setup_audit_target();
