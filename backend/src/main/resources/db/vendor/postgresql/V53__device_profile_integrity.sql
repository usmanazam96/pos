create trigger hw_profile_no_delete before delete or truncate on hw_device_profile for each statement execute function reject_catalog_change_mutation();
create trigger hw_profile_event_immutable before update or delete or truncate on hw_profile_event for each statement execute function reject_catalog_change_mutation();
create function guard_device_profile() returns trigger language plpgsql as $$ begin
 if tg_op='INSERT' then
  if new.status<>'DRAFT' or new.version<>0 or new.evidence_digest !~ '^[0-9a-f]{64}$' then raise exception 'Initial immutable profile evidence required' using errcode='23514';end if;
 else
  if (to_jsonb(new)-'status'-'version') is distinct from(to_jsonb(old)-'status'-'version') or new.version<>old.version+1
    or not ((old.status='DRAFT' and new.status in('APPROVED','WITHDRAWN'))or(old.status='APPROVED' and new.status='WITHDRAWN')) then
    raise exception 'Profile evidence immutable and withdrawal terminal' using errcode='23514';end if;
 end if;
 if new.status<>'WITHDRAWN' and not exists(select 1 from hw_owned_device d where d.tenant_id=new.tenant_id and d.branch_id=new.branch_id and d.id=new.device_id and d.status='REGISTERED'
  and ((d.kind='SCANNER' and new.preset='HID_BASE_UNIT_V1')or(d.kind='RECEIPT_PRINTER' and new.preset='BROWSER_A4_RECEIPT_V1')))then raise exception 'Active compatible profile device required' using errcode='23514';end if;
 if new.status='APPROVED' and new.valid_until<=current_timestamp then raise exception 'Expired profile evidence' using errcode='23514';end if;
 return new;
end;$$;
create trigger hw_profile_guard before insert or update on hw_device_profile for each row execute function guard_device_profile();
create function guard_profile_event() returns trigger language plpgsql as $$ declare p hw_device_profile;begin
 select * into p from hw_device_profile where tenant_id=new.tenant_id and branch_id=new.branch_id and id=new.profile_id;
 if not found or p.version<>new.to_version or(new.action='PROFILE_DRAFTED' and (new.actor_id<>p.created_by or new.reason<>p.reason or new.occurred_at<>p.created_at))
  or(new.action='PROFILE_APPROVED' and (new.actor_id=p.created_by or p.status<>'APPROVED'))or(new.action='PROFILE_WITHDRAWN' and p.status<>'WITHDRAWN')then
  raise exception 'Exact independent profile event required' using errcode='23514';end if;return new;
end;$$;
create trigger hw_profile_event_guard before insert on hw_profile_event for each row execute function guard_profile_event();
create or replace function guard_hardware_audit() returns trigger language plpgsql as $$ begin
 if new.action='HARDWARE_CHANGED' and not exists(select 1 from hw_event e where e.tenant_id=new.tenant_id and e.branch_id=new.branch_id and e.id=new.target_id and e.id=new.correlation_id and e.actor_id=new.actor_id)
 and not exists(select 1 from hw_profile_event e where e.tenant_id=new.tenant_id and e.branch_id=new.branch_id and e.id=new.target_id and e.id=new.correlation_id and e.actor_id=new.actor_id)then raise exception 'Hardware audit requires exact event source' using errcode='23514';end if;return new;
end;$$;
create function complete_device_profile() returns trigger language plpgsql as $$ declare p hw_device_profile;e hw_profile_event;v bigint;op text;kind text;src uuid;revision bigint;begin
 if tg_table_name='hw_profile_event' then select * into p from hw_device_profile where id=new.profile_id;else select * into p from hw_device_profile where id=new.id;end if;
 for v in 0..p.version loop
  select * into e from hw_profile_event where tenant_id=p.tenant_id and branch_id=p.branch_id and profile_id=p.id and to_version=v;
  if not found then raise exception 'Profile event chain required' using errcode='23514';end if;
  if v=0 then op:='DEVICE_PROFILE_DRAFT';kind:='HARDWARE_DEVICE';src:=p.device_id;revision:=0;
  else op:=case when e.action='PROFILE_APPROVED' then 'DEVICE_PROFILE_APPROVE' else 'DEVICE_PROFILE_WITHDRAW' end;kind:='DEVICE_PROFILE';src:=p.id;revision:=v-1;end if;
  if not exists(select 1 from audit_event a join outbox_event o on o.tenant_id=a.tenant_id and o.branch_id=a.branch_id and o.id=a.id and o.aggregate_id=a.id and o.event_type='HARDWARE_CHANGED' and o.correlation_id=e.id
   join command_receipt c on c.tenant_id=a.tenant_id and c.branch_id=a.branch_id and c.actor_id=e.actor_id and c.operation=op and c.result_type='DEVICE_PROFILE' and c.result_id=p.id and c.result_version=v and c.source_type=kind and c.source_id=src and c.source_version=revision
   where a.tenant_id=p.tenant_id and a.branch_id=p.branch_id and a.target_id=e.id and a.correlation_id=e.id and a.actor_id=e.actor_id and a.action='HARDWARE_CHANGED' and a.target_type='HARDWARE_EVENT' and a.scope_kind='BRANCH' and a.outcome='SUCCESS')then raise exception 'Atomic profile audit outbox command evidence required' using errcode='23514';end if;
 end loop;return null;
end;$$;
create constraint trigger hw_profile_complete after insert or update on hw_device_profile deferrable initially deferred for each row execute function complete_device_profile();
create constraint trigger hw_profile_event_complete after insert on hw_profile_event deferrable initially deferred for each row execute function complete_device_profile();
