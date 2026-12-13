create extension if not exists btree_gist;
alter table tax_policy add constraint ck_tax_policy_scope_syntax check (
  jurisdiction ~ '^[A-Z0-9][A-Z0-9_.:/ -]{0,119}$' and scope_key ~ '^[A-Z0-9][A-Z0-9_.:-]{0,63}$'
  and currency_code ~ '^[A-Z]{3}$');
alter table tax_policy add constraint ex_tax_policy_approved_overlap exclude using gist
  (tenant_id with =, jurisdiction with =, currency_code with =, scope_key with =, tstzrange(valid_from,valid_until,'[)') with &&)
  where (status='APPROVED');
create trigger tax_event_immutable before update or delete or truncate on tax_policy_event
for each statement execute function reject_catalog_change_mutation();
create trigger tax_policy_no_delete before delete or truncate on tax_policy
for each statement execute function reject_catalog_change_mutation();

create function guard_tax_policy() returns trigger language plpgsql as $$
begin
  if tg_op='INSERT' then
    if new.status<>'DRAFT' or new.version<>0 then raise exception 'Tax policy must start as draft' using errcode='23514'; end if;
  else
    if (to_jsonb(new)-'status'-'version') is distinct from (to_jsonb(old)-'status'-'version')
      or not ((old.status='DRAFT' and new.status='APPROVED' and old.version=0 and new.version=1)
        or (old.status='APPROVED' and new.status='SUSPENDED' and old.version=1 and new.version=2)) then
      raise exception 'Tax configuration is immutable and transitions are ordered' using errcode='23514';
    end if;
  end if;
  return new;
end; $$;
create trigger tax_policy_guard before insert or update on tax_policy for each row execute function guard_tax_policy();

create function guard_tax_event() returns trigger language plpgsql as $$
declare p tax_policy;
begin
  select * into p from tax_policy where tenant_id=new.tenant_id and id=new.policy_id;
  if p.id is null or p.version<>new.to_version or new.occurred_at<p.created_at
    or (new.action='DRAFTED' and (p.status<>'DRAFT' or new.actor_id<>p.created_by or new.reason<>p.reason or new.occurred_at<>p.created_at))
    or (new.action='APPROVED' and (p.status<>'APPROVED' or new.actor_id=p.created_by or new.occurred_at>=p.valid_until))
    or (new.action='SUSPENDED' and p.status<>'SUSPENDED')
    or (new.to_version>0 and not exists (select 1 from tax_policy_event e where e.tenant_id=new.tenant_id
      and e.policy_id=new.policy_id and e.to_version=new.from_version and e.occurred_at<=new.occurred_at)) then
    raise exception 'Tax decision source or independent review is invalid' using errcode='23514';
  end if;
  return new;
end; $$;
create trigger tax_event_guard before insert on tax_policy_event for each row execute function guard_tax_event();

create function complete_tax_policy_state() returns trigger language plpgsql as $$
begin
  if not exists (select 1 from tax_policy_event e where e.tenant_id=new.tenant_id and e.policy_id=new.id
      and e.to_version=new.version and e.action=case new.status when 'DRAFT' then 'DRAFTED' else new.status end) then
    raise exception 'Tax policy transition is missing owner event' using errcode='23514';
  end if;
  return null;
end; $$;
create constraint trigger tax_policy_complete after insert or update on tax_policy
 deferrable initially deferred for each row execute function complete_tax_policy_state();

create function complete_tax_event() returns trigger language plpgsql as $$
declare op text;
begin
  op:=case new.action when 'DRAFTED' then 'TAX_POLICY_DRAFT' when 'APPROVED' then 'TAX_POLICY_APPROVE' else 'TAX_POLICY_SUSPEND' end;
  if not exists (select 1 from tax_policy p where p.tenant_id=new.tenant_id and p.id=new.policy_id and p.version=new.to_version)
    or not exists (select 1 from audit_event a join outbox_event o on o.tenant_id=a.tenant_id and o.aggregate_id=a.id
      where a.tenant_id=new.tenant_id and a.target_id=new.id and a.actor_id=new.actor_id and a.action='TAX_POLICY_CHANGED'
        and a.target_type='TAX_POLICY_EVENT' and a.scope_kind='ORGANIZATION' and a.branch_id is null and a.correlation_id=new.id
        and o.event_type='TAX_POLICY_CHANGED' and o.correlation_id=new.id and o.branch_id is null)
    or not exists (select 1 from command_receipt c where c.tenant_id=new.tenant_id and c.actor_id=new.actor_id
      and c.branch_id is null and c.operation=op and c.result_id=new.policy_id and c.result_version=new.to_version
      and c.result_type='TAX_POLICY_'||case new.action when 'DRAFTED' then 'DRAFT' else new.action end
      and ((new.action='DRAFTED' and c.source_type='BUSINESS' and c.source_id=new.tenant_id and c.source_version=0)
        or (new.action<>'DRAFTED' and c.source_type='TAX_POLICY' and c.source_id=new.policy_id and c.source_version=new.from_version))) then
    raise exception 'Tax decision is missing atomic evidence or recovery' using errcode='23514';
  end if;
  return null;
end; $$;
create constraint trigger tax_event_complete after insert on tax_policy_event
 deferrable initially deferred for each row execute function complete_tax_event();

create function guard_tax_audit_source() returns trigger language plpgsql as $$
begin
  if new.action='TAX_POLICY_CHANGED' and not exists (select 1 from tax_policy_event e
      where e.tenant_id=new.tenant_id and e.id=new.target_id and e.actor_id=new.actor_id and e.id=new.correlation_id) then
    raise exception 'Missing tax audit source' using errcode='23503';
  end if;
  return new;
end; $$;
create trigger tax_audit_source before insert on audit_event for each row execute function guard_tax_audit_source();
