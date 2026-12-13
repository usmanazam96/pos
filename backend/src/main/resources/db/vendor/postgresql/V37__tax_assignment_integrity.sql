alter table tax_assignment add constraint ck_tax_assignment_digest check (configuration_digest ~ '^[0-9a-f]{64}$');
alter table tax_assignment add constraint ex_tax_assignment_overlap exclude using gist
  (tenant_id with =, branch_id with =, product_id with =, tstzrange(valid_from,valid_until,'[)') with &&) where (status='APPROVED');
create trigger tax_assignment_event_immutable before update or delete or truncate on tax_assignment_event
 for each statement execute function reject_catalog_change_mutation();
create trigger tax_assignment_no_delete before delete or truncate on tax_assignment
 for each statement execute function reject_catalog_change_mutation();

create function guard_tax_assignment() returns trigger language plpgsql as $$
begin
  if tg_op='UPDATE' then
    if (to_jsonb(new)-'status'-'version') is distinct from (to_jsonb(old)-'status'-'version')
      or not ((old.status='DRAFT' and new.status='APPROVED' and old.version=0 and new.version=1)
        or (old.status='APPROVED' and new.status='WITHDRAWN' and old.version=1 and new.version=2)) then
      raise exception 'Tax assignment source is immutable and transitions are ordered' using errcode='23514';
    end if;
  elsif new.status<>'DRAFT' or new.version<>0 then
    raise exception 'Assignment starts as draft' using errcode='23514';
  end if;
  if new.status<>'WITHDRAWN' and (not exists (select 1 from tax_policy p where p.tenant_id=new.tenant_id and p.id=new.policy_id
      and p.status='APPROVED' and p.version=new.policy_version and new.valid_from>=p.valid_from and new.valid_until<=p.valid_until)
    or not exists (select 1 from catalog_product c where c.tenant_id=new.tenant_id and c.id=new.product_id
      and c.version=new.product_version and c.status<>'DISCONTINUED')) then
    raise exception 'Assignment owner prerequisites changed' using errcode='23514';
  end if;
  return new;
end; $$;
create trigger tax_assignment_guard before insert or update on tax_assignment for each row execute function guard_tax_assignment();

create function guard_tax_assignment_event() returns trigger language plpgsql as $$
declare a tax_assignment;
begin
  select * into a from tax_assignment where tenant_id=new.tenant_id and branch_id=new.branch_id and id=new.assignment_id;
  if a.id is null or a.version<>new.to_version or new.occurred_at<a.created_at
    or not exists (select 1 from app_user_branch m where m.user_id=new.actor_id and m.branch_id=new.branch_id)
    or (new.action='DRAFTED' and (a.status<>'DRAFT' or new.actor_id<>a.created_by or new.reason<>a.reason or new.occurred_at<>a.created_at))
    or (new.action='APPROVED' and (a.status<>'APPROVED' or new.actor_id=a.created_by or new.occurred_at>=a.valid_until))
    or (new.action='WITHDRAWN' and a.status<>'WITHDRAWN')
    or (new.to_version>0 and not exists (select 1 from tax_assignment_event e where e.tenant_id=new.tenant_id and e.branch_id=new.branch_id
      and e.assignment_id=new.assignment_id and e.to_version=new.from_version and e.occurred_at<=new.occurred_at)) then
    raise exception 'Invalid scoped tax assignment decision' using errcode='23514';
  end if;
  return new;
end; $$;
create trigger tax_assignment_event_guard before insert on tax_assignment_event for each row execute function guard_tax_assignment_event();

create function complete_tax_assignment_state() returns trigger language plpgsql as $$
begin
  if not exists (select 1 from tax_assignment_event e where e.tenant_id=new.tenant_id and e.branch_id=new.branch_id and e.assignment_id=new.id
      and e.to_version=new.version and e.action=case new.status when 'DRAFT' then 'DRAFTED' else new.status end) then
    raise exception 'Tax assignment transition missing owner event' using errcode='23514';
  end if;
  return null;
end; $$;
create constraint trigger tax_assignment_complete after insert or update on tax_assignment
 deferrable initially deferred for each row execute function complete_tax_assignment_state();

create function complete_tax_assignment_event() returns trigger language plpgsql as $$
declare op text;
begin
  op:=case new.action when 'DRAFTED' then 'TAX_ASSIGNMENT_DRAFT' when 'APPROVED' then 'TAX_ASSIGNMENT_APPROVE' else 'TAX_ASSIGNMENT_WITHDRAW' end;
  if not exists (select 1 from tax_assignment a where a.tenant_id=new.tenant_id and a.branch_id=new.branch_id and a.id=new.assignment_id and a.version=new.to_version)
    or not exists (select 1 from audit_event a join outbox_event o on o.tenant_id=a.tenant_id and o.aggregate_id=a.id
      where a.tenant_id=new.tenant_id and a.branch_id=new.branch_id and a.actor_id=new.actor_id and a.target_id=new.id
        and a.target_type='TAX_ASSIGNMENT_EVENT' and a.action='TAX_ASSIGNMENT_'||new.action and a.correlation_id=new.id
        and o.branch_id=new.branch_id and o.event_type=a.action and o.correlation_id=new.id)
    or not exists (select 1 from command_receipt c where c.tenant_id=new.tenant_id and c.branch_id=new.branch_id and c.actor_id=new.actor_id
      and c.operation=op and c.result_id=new.assignment_id and c.result_version=new.to_version
      and c.result_type='TAX_ASSIGNMENT_'||case new.action when 'DRAFTED' then 'DRAFT' else new.action end
      and ((new.action='DRAFTED' and c.source_type='BRANCH' and c.source_id=new.branch_id and c.source_version=0)
        or (new.action<>'DRAFTED' and c.source_type='TAX_ASSIGNMENT' and c.source_id=new.assignment_id and c.source_version=new.from_version))) then
    raise exception 'Tax assignment missing atomic evidence/recovery' using errcode='23514';
  end if;
  return null;
end; $$;
create constraint trigger tax_assignment_event_complete after insert on tax_assignment_event
 deferrable initially deferred for each row execute function complete_tax_assignment_event();

create function guard_tax_assignment_audit() returns trigger language plpgsql as $$
begin
  if new.action in ('TAX_ASSIGNMENT_DRAFTED','TAX_ASSIGNMENT_APPROVED','TAX_ASSIGNMENT_WITHDRAWN') and not exists (
      select 1 from tax_assignment_event e where e.tenant_id=new.tenant_id and e.branch_id=new.branch_id and e.id=new.target_id
        and e.actor_id=new.actor_id and e.id=new.correlation_id and new.action='TAX_ASSIGNMENT_'||e.action) then
    raise exception 'Missing tax assignment audit source' using errcode='23503';
  end if;
  return new;
end; $$;
create trigger tax_assignment_audit_source before insert on audit_event for each row execute function guard_tax_assignment_audit();
