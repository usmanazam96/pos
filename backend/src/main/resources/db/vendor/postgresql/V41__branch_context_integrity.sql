alter table branch_context add constraint ck_branch_context_syntax check (jurisdiction ~ '^[A-Z0-9][A-Z0-9_.:/ -]{0,119}$');
alter table branch_context add constraint ex_branch_context_overlap exclude using gist
  (tenant_id with =,branch_id with =,tstzrange(valid_from,valid_until,'[)') with &&) where (status='APPROVED');
create trigger branch_context_event_immutable before update or delete or truncate on branch_context_event
 for each statement execute function reject_catalog_change_mutation();
create trigger branch_context_no_delete before delete or truncate on branch_context
 for each statement execute function reject_catalog_change_mutation();

create function guard_branch_context() returns trigger language plpgsql as $$
begin
  if tg_op='UPDATE' then
    if (to_jsonb(new)-'status'-'version') is distinct from (to_jsonb(old)-'status'-'version')
      or not ((old.status='DRAFT' and new.status='APPROVED' and old.version=0 and new.version=1)
        or (old.status='APPROVED' and new.status='WITHDRAWN' and old.version=1 and new.version=2)) then
      raise exception 'Context source is immutable and transitions ordered' using errcode='23514';
    end if;
  elsif new.status<>'DRAFT' or new.version<>0 or new.valid_until<=new.created_at or new.next_review_at<=new.created_at then
    raise exception 'Context starts as a non-expired draft' using errcode='23514';
  end if;
  if new.status<>'WITHDRAWN' and not exists(select 1 from branch_region r where r.tenant_id=new.tenant_id and r.branch_id=new.branch_id
      and r.id=new.region_id and r.version=new.region_version and r.timezone=new.timezone) then
    raise exception 'Branch context region snapshot changed' using errcode='23514';
  end if;
  return new;
end; $$;
create trigger branch_context_guard before insert or update on branch_context for each row execute function guard_branch_context();

create function guard_branch_context_event() returns trigger language plpgsql as $$
declare c branch_context;
begin
  select * into c from branch_context where tenant_id=new.tenant_id and branch_id=new.branch_id and id=new.context_id;
  if c.id is null or c.version<>new.to_version or new.occurred_at<c.created_at
    or not exists(select 1 from app_user_branch m where m.user_id=new.actor_id and m.branch_id=new.branch_id)
    or (new.action='DRAFTED' and (c.status<>'DRAFT' or new.actor_id<>c.created_by or new.reason<>c.reason or new.occurred_at<>c.created_at))
    or (new.action='APPROVED' and (c.status<>'APPROVED' or new.actor_id=c.created_by or new.occurred_at>=c.valid_until or new.occurred_at>=c.next_review_at))
    or (new.action='WITHDRAWN' and c.status<>'WITHDRAWN')
    or (new.to_version>0 and not exists(select 1 from branch_context_event e where e.tenant_id=new.tenant_id and e.branch_id=new.branch_id
      and e.context_id=new.context_id and e.to_version=new.from_version and e.occurred_at<=new.occurred_at)) then
    raise exception 'Invalid independent scoped context review' using errcode='23514';
  end if;
  return new;
end; $$;
create trigger branch_context_event_guard before insert on branch_context_event for each row execute function guard_branch_context_event();

create function complete_branch_context_state() returns trigger language plpgsql as $$
begin
  if not exists(select 1 from branch_context_event e where e.tenant_id=new.tenant_id and e.branch_id=new.branch_id and e.context_id=new.id
      and e.to_version=new.version and e.action=case new.status when 'DRAFT' then 'DRAFTED' else new.status end) then
    raise exception 'Context missing owner event' using errcode='23514';
  end if;
  return null;
end; $$;
create constraint trigger branch_context_complete after insert or update on branch_context
 deferrable initially deferred for each row execute function complete_branch_context_state();

create function complete_branch_context_event() returns trigger language plpgsql as $$
declare op text;
begin
  op:=case new.action when 'DRAFTED' then 'BRANCH_CONTEXT_DRAFT' when 'APPROVED' then 'BRANCH_CONTEXT_APPROVE' else 'BRANCH_CONTEXT_WITHDRAW' end;
  if not exists(select 1 from branch_context c where c.tenant_id=new.tenant_id and c.branch_id=new.branch_id and c.id=new.context_id and c.version=new.to_version)
    or not exists(select 1 from audit_event a join outbox_event o on o.tenant_id=a.tenant_id and o.aggregate_id=a.id
      where a.tenant_id=new.tenant_id and a.branch_id=new.branch_id and a.actor_id=new.actor_id and a.target_id=new.id
        and a.target_type='BRANCH_CONTEXT_EVENT' and a.action='BRANCH_CONTEXT_'||new.action and a.correlation_id=new.id
        and o.branch_id=new.branch_id and o.event_type=a.action and o.correlation_id=new.id)
    or not exists(select 1 from command_receipt r where r.tenant_id=new.tenant_id and r.branch_id=new.branch_id and r.actor_id=new.actor_id
      and r.operation=op and r.result_id=new.context_id and r.result_version=new.to_version
      and r.result_type='BRANCH_CONTEXT_'||case new.action when 'DRAFTED' then 'DRAFT' else new.action end
      and ((new.action='DRAFTED' and r.source_type='BRANCH' and r.source_id=new.branch_id and r.source_version=0)
        or (new.action<>'DRAFTED' and r.source_type='BRANCH_CONTEXT' and r.source_id=new.context_id and r.source_version=new.from_version))) then
    raise exception 'Context missing atomic evidence/recovery' using errcode='23514';
  end if;
  return null;
end; $$;
create constraint trigger branch_context_event_complete after insert on branch_context_event
 deferrable initially deferred for each row execute function complete_branch_context_event();

create function guard_branch_context_audit() returns trigger language plpgsql as $$
begin
  if new.action in ('BRANCH_CONTEXT_DRAFTED','BRANCH_CONTEXT_APPROVED','BRANCH_CONTEXT_WITHDRAWN') and not exists(
      select 1 from branch_context_event e where e.tenant_id=new.tenant_id and e.branch_id=new.branch_id and e.id=new.target_id
        and e.actor_id=new.actor_id and e.id=new.correlation_id and new.action='BRANCH_CONTEXT_'||e.action) then
    raise exception 'Missing context audit source' using errcode='23503';
  end if;
  return new;
end; $$;
create trigger branch_context_audit_source before insert on audit_event for each row execute function guard_branch_context_audit();
