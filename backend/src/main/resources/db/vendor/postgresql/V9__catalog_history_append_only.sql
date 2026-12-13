create function reject_catalog_change_mutation() returns trigger
language plpgsql as $$
begin
  raise exception 'Catalog changes are append-only' using errcode = '55000';
end;
$$;

create trigger catalog_change_no_update_delete
before update or delete on catalog_change
for each statement execute function reject_catalog_change_mutation();

create trigger catalog_change_no_truncate
before truncate on catalog_change
for each statement execute function reject_catalog_change_mutation();

-- Validate live membership only at insertion: revocation must not erase or pin historical evidence.
create function require_catalog_change_actor() returns trigger
language plpgsql as $$
begin
  if not exists (select 1 from app_user_business m
      where m.user_id = new.actor_id and m.business_id = new.tenant_id) then
    raise exception 'Catalog actor scope is unavailable' using errcode = '23503';
  end if;
  return new;
end;
$$;

create trigger catalog_change_actor_scope
before insert on catalog_change
for each row execute function require_catalog_change_actor();

-- Polymorphic audit targets cannot use an ordinary FK without weakening the business target.
create function require_catalog_audit_target() returns trigger
language plpgsql as $$
begin
  if new.action = 'CATALOG_CHANGED' and new.target_type = 'CATALOG_CHANGE' and not exists (
      select 1 from catalog_change c where c.tenant_id = new.tenant_id and c.id = new.target_id
        and c.actor_id = new.actor_id and c.correlation_id = new.correlation_id) then
    raise exception 'Catalog audit source is unavailable' using errcode = '23503';
  end if;
  return new;
end;
$$;

create trigger audit_event_catalog_target
before insert on audit_event
for each row execute function require_catalog_audit_target();