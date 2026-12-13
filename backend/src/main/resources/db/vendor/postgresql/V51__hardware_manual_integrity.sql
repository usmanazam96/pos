create trigger hw_device_no_delete before delete or truncate on hw_owned_device for each statement execute function reject_catalog_change_mutation();
create trigger hw_job_no_delete before delete or truncate on hw_receipt_job for each statement execute function reject_catalog_change_mutation();
create trigger hw_event_immutable before update or delete or truncate on hw_event for each statement execute function reject_catalog_change_mutation();
create function guard_hw_device() returns trigger language plpgsql as $$ begin
 if tg_op='INSERT' then
  if new.status<>'REGISTERED' or new.version<>0 then raise exception 'Initial device registration required' using errcode='23514';end if;
 else
  if (to_jsonb(new)-'status'-'version'-'active_register_id') is distinct from (to_jsonb(old)-'status'-'version'-'active_register_id') or old.status<>'REGISTERED' or old.version<>0 or new.status<>'WITHDRAWN' or new.version<>1 then raise exception 'Device registration immutable and withdrawal terminal' using errcode='23514';end if;
 end if;return new;
end;$$;
create trigger hw_device_guard before insert or update on hw_owned_device for each row execute function guard_hw_device();
create function guard_hw_job() returns trigger language plpgsql as $$ declare root hw_receipt_job;begin
 if tg_op='UPDATE' then
  if (to_jsonb(new)-'state'-'version'-'attempt_count'-'handoff_id') is distinct from(to_jsonb(old)-'state'-'version'-'attempt_count'-'handoff_id') or old.state<>'QUEUED' or old.version<>0 or new.state<>'DELIVERY_UNCERTAIN' or new.version<>1 then raise exception 'Print job immutable and handoff cannot be reset' using errcode='23514';end if;
 else
  if new.state<>'QUEUED' or new.version<>0 or new.receipt_digest !~ '^[0-9a-f]{64}$' then raise exception 'Initial queued source required' using errcode='23514';end if;
  if not exists(select 1 from pos_cash_receipt r join pos_cash_invoice i on i.tenant_id=r.tenant_id and i.branch_id=r.branch_id and i.id=r.invoice_id join pos_cash_session s on s.tenant_id=i.tenant_id and s.branch_id=i.branch_id and s.id=i.session_id where r.tenant_id=new.tenant_id and r.branch_id=new.branch_id and r.invoice_id=new.invoice_id and r.digest=new.receipt_digest and s.register_id=new.register_id)then raise exception 'Immutable committed receipt source required' using errcode='23514';end if;
  if new.copy_number>0 then
   select * into root from hw_receipt_job where tenant_id=new.tenant_id and branch_id=new.branch_id and id=new.original_job_id for update;
   if not found or root.copy_number<>0 or root.invoice_id<>new.invoice_id or root.receipt_digest<>new.receipt_digest or root.version<>new.observed_original_version or(root.state='DELIVERY_UNCERTAIN' and not new.uncertain_acknowledged)then raise exception 'Reviewed original version and uncertain delivery acknowledgement required' using errcode='23514';end if;
   if new.copy_number<>(select coalesce(max(copy_number),-1)+1 from hw_receipt_job where tenant_id=new.tenant_id and invoice_id=new.invoice_id and receipt_version=new.receipt_version)then raise exception 'Sequential source copy required' using errcode='23514';end if;
  end if;
 end if;
 if not exists(select 1 from hw_owned_device d where d.tenant_id=new.tenant_id and d.branch_id=new.branch_id and d.id=new.device_id and d.register_id=new.register_id and d.kind='RECEIPT_PRINTER' and d.transport='BROWSER_DIALOG' and d.status='REGISTERED')then raise exception 'Active exact register receipt target required' using errcode='23514';end if;
 return new;
end;$$;
create trigger hw_job_guard before insert or update on hw_receipt_job for each row execute function guard_hw_job();
create function hardware_evidence(p_t uuid,p_b uuid,p_e uuid,p_op text,p_result_kind text,p_result_id uuid,p_result_revision bigint,p_source_kind text,p_source_id uuid,p_source_revision bigint) returns boolean language sql stable as $$
 select exists(select 1 from hw_event h join audit_event a on a.tenant_id=h.tenant_id and a.branch_id=h.branch_id and a.target_id=h.id and a.correlation_id=h.id and a.actor_id=h.actor_id and a.action='HARDWARE_CHANGED' and a.target_type='HARDWARE_EVENT' and a.scope_kind='BRANCH' and a.outcome='SUCCESS'
 join outbox_event o on o.tenant_id=a.tenant_id and o.branch_id=a.branch_id and o.id=a.id and o.aggregate_id=a.id and o.event_type='HARDWARE_CHANGED' and o.correlation_id=h.id
 join command_receipt c on c.tenant_id=h.tenant_id and c.branch_id=h.branch_id and c.actor_id=h.actor_id and c.operation=p_op and c.result_type=p_result_kind and c.result_id=p_result_id and c.result_version=p_result_revision and c.source_type=p_source_kind and c.source_id=p_source_id and c.source_version=p_source_revision
 where h.tenant_id=p_t and h.branch_id=p_b and h.id=p_e);
$$;
create function complete_hw_device() returns trigger language plpgsql as $$ declare d hw_owned_device;e hw_event;begin
 select * into d from hw_owned_device where id=new.id;
 select * into e from hw_event where tenant_id=d.tenant_id and branch_id=d.branch_id and device_id=d.id and job_id is null and action='DEVICE_REGISTERED' and from_version=-1 and to_version=0 and actor_id=d.created_by and reason=d.reason;
 if not found or not hardware_evidence(d.tenant_id,d.branch_id,e.id,'HARDWARE_DEVICE_REGISTER','HARDWARE_DEVICE',d.id,0,'CASH_REGISTER',d.register_id,0)then raise exception 'Device registration evidence required' using errcode='23514';end if;
 if d.version=1 then
  select * into e from hw_event where tenant_id=d.tenant_id and branch_id=d.branch_id and device_id=d.id and job_id is null and action='DEVICE_WITHDRAWN' and from_version=0 and to_version=1;
  if not found or not hardware_evidence(d.tenant_id,d.branch_id,e.id,'HARDWARE_DEVICE_WITHDRAW','HARDWARE_DEVICE',d.id,1,'HARDWARE_DEVICE',d.id,0)then raise exception 'Device withdrawal evidence required' using errcode='23514';end if;
 end if;return null;
end;$$;
create constraint trigger hw_device_complete after insert or update on hw_owned_device deferrable initially deferred for each row execute function complete_hw_device();
create function complete_hw_job() returns trigger language plpgsql as $$ declare j hw_receipt_job;e hw_event;op text;src uuid;kind text;revision bigint;begin
 select * into j from hw_receipt_job where id=new.id;
 if j.copy_number=0 then op:='RECEIPT_PRINT_REQUEST';src:=j.invoice_id;kind:='CASH_INVOICE';revision:=0;else op:='RECEIPT_PRINT_COPY';src:=j.original_job_id;kind:='RECEIPT_PRINT_JOB';revision:=j.observed_original_version;end if;
 select * into e from hw_event where tenant_id=j.tenant_id and branch_id=j.branch_id and job_id=j.id and device_id=j.device_id and action=case when j.copy_number=0 then 'PRINT_REQUESTED' else 'PRINT_COPY_REQUESTED' end and from_version=-1 and to_version=0 and actor_id=j.created_by and reason=j.reason;
 if not found or not hardware_evidence(j.tenant_id,j.branch_id,e.id,op,'RECEIPT_PRINT_JOB',j.id,0,kind,src,revision)then raise exception 'Print request evidence required' using errcode='23514';end if;
 if j.version=1 then
  select * into e from hw_event where tenant_id=j.tenant_id and branch_id=j.branch_id and id=j.handoff_id and job_id=j.id and device_id=j.device_id and action='PRINT_HANDOFF' and from_version=0 and to_version=1;
  if not found or not hardware_evidence(j.tenant_id,j.branch_id,e.id,'RECEIPT_PRINT_HANDOFF','RECEIPT_PRINT_JOB',j.id,1,'RECEIPT_PRINT_JOB',j.id,0)then raise exception 'Durable possibly delivered handoff evidence required' using errcode='23514';end if;
 end if;return null;
end;$$;
create constraint trigger hw_job_complete after insert or update on hw_receipt_job deferrable initially deferred for each row execute function complete_hw_job();
create function guard_hw_event() returns trigger language plpgsql as $$ begin
 if(new.action in('DEVICE_REGISTERED','PRINT_REQUESTED','PRINT_COPY_REQUESTED') and(new.from_version<>-1 or new.to_version<>0))or(new.action in('DEVICE_WITHDRAWN','PRINT_HANDOFF') and(new.from_version<>0 or new.to_version<>1))then raise exception 'Hardware event revision mismatch' using errcode='23514';end if;
 if new.job_id is null and not exists(select 1 from hw_owned_device d where d.tenant_id=new.tenant_id and d.branch_id=new.branch_id and d.id=new.device_id and d.version>=new.to_version)then raise exception 'Device state evidence mismatch' using errcode='23514';end if;
 if new.job_id is not null and not exists(select 1 from hw_receipt_job j where j.tenant_id=new.tenant_id and j.branch_id=new.branch_id and j.id=new.job_id and j.version>=new.to_version)then raise exception 'Job state evidence mismatch' using errcode='23514';end if;
 if(new.action in('DEVICE_REGISTERED','DEVICE_WITHDRAWN') and new.job_id is not null)or(new.action in('PRINT_REQUESTED','PRINT_COPY_REQUESTED','PRINT_HANDOFF') and new.job_id is null)then raise exception 'Hardware event target mismatch' using errcode='23514';end if;
 if new.job_id is not null and not exists(select 1 from hw_receipt_job j where j.tenant_id=new.tenant_id and j.branch_id=new.branch_id and j.id=new.job_id and j.device_id=new.device_id)then raise exception 'Print event device mismatch' using errcode='23514';end if;return new;
end;$$;
create trigger hw_event_guard before insert on hw_event for each row execute function guard_hw_event();
create unique index hw_device_event_revision on hw_event(tenant_id,branch_id,device_id,to_version) where job_id is null;
create unique index hw_job_event_revision on hw_event(tenant_id,branch_id,job_id,to_version) where job_id is not null;

create function guard_hardware_audit() returns trigger language plpgsql as $$ begin
 if new.action='HARDWARE_CHANGED' and not exists(select 1 from hw_event e where e.tenant_id=new.tenant_id and e.branch_id=new.branch_id and e.id=new.target_id and e.id=new.correlation_id and e.actor_id=new.actor_id)then raise exception 'Hardware audit requires exact event source' using errcode='23514';end if;return new;
end;$$;
create trigger hardware_audit_guard before insert on audit_event for each row execute function guard_hardware_audit();
