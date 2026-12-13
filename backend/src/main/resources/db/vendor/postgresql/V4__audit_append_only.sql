create function reject_audit_event_mutation() returns trigger
language plpgsql as $$
begin
  raise exception 'Audit events are append-only' using errcode = '55000';
end;
$$;

create trigger audit_event_no_update_delete
before update or delete on audit_event
for each statement execute function reject_audit_event_mutation();

create trigger audit_event_no_truncate
before truncate on audit_event
for each statement execute function reject_audit_event_mutation();