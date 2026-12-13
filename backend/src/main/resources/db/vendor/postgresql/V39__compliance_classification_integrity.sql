alter table compliance_classification add constraint ck_compliance_classification_syntax check (
  configuration_digest ~ '^[0-9a-f]{64}$' and jurisdiction ~ '^[A-Z0-9][A-Z0-9_.:/ -]{0,119}$'
  and (classification_code is null or classification_code ~ '^[A-Z0-9][A-Z0-9_.:-]{0,63}$'));
alter table compliance_classification add constraint ex_compliance_classification_overlap exclude using gist
  (tenant_id with =,branch_id with =,product_id with =,tstzrange(valid_from,valid_until,'[)') with &&) where (status='APPROVED');
create trigger compliance_classification_event_immutable before update or delete or truncate on compliance_classification_event
 for each statement execute function reject_catalog_change_mutation();
create trigger compliance_classification_no_delete before delete or truncate on compliance_classification
 for each statement execute function reject_catalog_change_mutation();

create function guard_compliance_classification() returns trigger language plpgsql as $$
begin
  if tg_op='UPDATE' then
    if (to_jsonb(new)-'status'-'version') is distinct from (to_jsonb(old)-'status'-'version')
      or not ((old.status='DRAFT' and new.status='APPROVED' and old.version=0 and new.version=1)
        or (old.status='APPROVED' and new.status='WITHDRAWN' and old.version=1 and new.version=2)) then
      raise exception 'Classification source is immutable and transitions ordered' using errcode='23514';
    end if;
  elsif new.status<>'DRAFT' or new.version<>0 or new.valid_until<=new.created_at or new.next_review_at<=new.created_at then
    raise exception 'Classification starts as a non-expired draft' using errcode='23514';
  end if;
  if new.status<>'WITHDRAWN' and not exists (select 1 from catalog_product p where p.tenant_id=new.tenant_id and p.id=new.product_id and p.version=new.product_version and p.status<>'DISCONTINUED') then
    raise exception 'Classification catalog revision changed' using errcode='23514';
  end if;
  return new;
end; $$;
create trigger compliance_classification_guard before insert or update on compliance_classification for each row execute function guard_compliance_classification();

create function guard_compliance_classification_event() returns trigger language plpgsql as $$
declare c compliance_classification;
begin
  select * into c from compliance_classification where tenant_id=new.tenant_id and branch_id=new.branch_id and id=new.classification_id;
  if c.id is null or c.version<>new.to_version or new.occurred_at<c.created_at
    or not exists(select 1 from app_user_branch m where m.user_id=new.actor_id and m.branch_id=new.branch_id)
    or (new.action='DRAFTED' and (c.status<>'DRAFT' or new.actor_id<>c.created_by or new.reason<>c.reason or new.occurred_at<>c.created_at))
    or (new.action='APPROVED' and (c.status<>'APPROVED' or new.actor_id=c.created_by or new.occurred_at>=c.valid_until or new.occurred_at>=c.next_review_at))
    or (new.action='WITHDRAWN' and c.status<>'WITHDRAWN')
    or (new.to_version>0 and not exists(select 1 from compliance_classification_event e where e.tenant_id=new.tenant_id and e.branch_id=new.branch_id
      and e.classification_id=new.classification_id and e.to_version=new.from_version and e.occurred_at<=new.occurred_at)) then
    raise exception 'Invalid independent scoped classification review' using errcode='23514';
  end if;
  return new;
end; $$;
create trigger compliance_classification_event_guard before insert on compliance_classification_event for each row execute function guard_compliance_classification_event();

create function complete_compliance_classification_state() returns trigger language plpgsql as $$
begin
  if not exists(select 1 from compliance_classification_event e where e.tenant_id=new.tenant_id and e.branch_id=new.branch_id and e.classification_id=new.id
      and e.to_version=new.version and e.action=case new.status when 'DRAFT' then 'DRAFTED' else new.status end) then
    raise exception 'Classification missing owner event' using errcode='23514';
  end if;
  return null;
end; $$;
create constraint trigger compliance_classification_complete after insert or update on compliance_classification
 deferrable initially deferred for each row execute function complete_compliance_classification_state();

create function complete_compliance_classification_event() returns trigger language plpgsql as $$
declare op text;
begin
  op:=case new.action when 'DRAFTED' then 'COMPLIANCE_CLASSIFICATION_DRAFT' when 'APPROVED' then 'COMPLIANCE_CLASSIFICATION_APPROVE' else 'COMPLIANCE_CLASSIFICATION_WITHDRAW' end;
  if not exists(select 1 from compliance_classification c where c.tenant_id=new.tenant_id and c.branch_id=new.branch_id and c.id=new.classification_id and c.version=new.to_version)
    or not exists(select 1 from audit_event a join outbox_event o on o.tenant_id=a.tenant_id and o.aggregate_id=a.id
      where a.tenant_id=new.tenant_id and a.branch_id=new.branch_id and a.actor_id=new.actor_id and a.target_id=new.id
        and a.target_type='COMPLIANCE_CLASSIFICATION_EVENT' and a.action='COMPLIANCE_CLASSIFICATION_'||new.action and a.correlation_id=new.id
        and o.branch_id=new.branch_id and o.event_type=a.action and o.correlation_id=new.id)
    or not exists(select 1 from command_receipt r where r.tenant_id=new.tenant_id and r.branch_id=new.branch_id and r.actor_id=new.actor_id
      and r.operation=op and r.result_id=new.classification_id and r.result_version=new.to_version
      and r.result_type='COMPLIANCE_CLASSIFICATION_'||case new.action when 'DRAFTED' then 'DRAFT' else new.action end
      and ((new.action='DRAFTED' and r.source_type='BRANCH' and r.source_id=new.branch_id and r.source_version=0)
        or (new.action<>'DRAFTED' and r.source_type='COMPLIANCE_CLASSIFICATION' and r.source_id=new.classification_id and r.source_version=new.from_version))) then
    raise exception 'Classification missing atomic evidence/recovery' using errcode='23514';
  end if;
  return null;
end; $$;
create constraint trigger compliance_classification_event_complete after insert on compliance_classification_event
 deferrable initially deferred for each row execute function complete_compliance_classification_event();

create function guard_compliance_classification_audit() returns trigger language plpgsql as $$
begin
  if new.action in ('COMPLIANCE_CLASSIFICATION_DRAFTED','COMPLIANCE_CLASSIFICATION_APPROVED','COMPLIANCE_CLASSIFICATION_WITHDRAWN') and not exists(
      select 1 from compliance_classification_event e where e.tenant_id=new.tenant_id and e.branch_id=new.branch_id and e.id=new.target_id
        and e.actor_id=new.actor_id and e.id=new.correlation_id and new.action='COMPLIANCE_CLASSIFICATION_'||e.action) then
    raise exception 'Missing classification audit source' using errcode='23503';
  end if;
  return new;
end; $$;
create trigger compliance_classification_audit_source before insert on audit_event for each row execute function guard_compliance_classification_audit();
