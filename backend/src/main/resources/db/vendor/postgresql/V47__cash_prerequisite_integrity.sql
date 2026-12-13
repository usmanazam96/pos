create or replace function guard_eligibility_review() returns trigger language plpgsql as $$ begin
 if tg_op='INSERT' then if new.status<>'DRAFT' or new.version<>0 then raise exception 'Eligibility starts as draft' using errcode='23514';end if;
 else if (to_jsonb(new)-'status'-'version') is distinct from(to_jsonb(old)-'status'-'version') or not((old.status='DRAFT' and new.status='APPROVED' and old.version=0 and new.version=1)or(old.status='APPROVED' and new.status='WITHDRAWN' and old.version=1 and new.version=2))then raise exception 'Eligibility source immutable and ordered' using errcode='23514';end if;end if;
 if new.status<>'WITHDRAWN' and not exists(select 1 from stock_pools p join inventory_location l on l.tenant_id=p.tenant_id and l.branch_id=p.branch_id and l.id=p.location_id join inventory_balances b on b.tenant_id=p.tenant_id and b.branch_id=p.branch_id and b.pool_id=p.id and b.segment_key='UNTRACKED' join catalog_variant v on v.tenant_id=p.tenant_id and v.id=p.variant_id join catalog_product c on c.tenant_id=v.tenant_id and c.id=v.product_id where p.tenant_id=new.tenant_id and p.branch_id=new.branch_id and p.id=new.pool_id and p.version>=new.pool_version and b.version>=new.balance_version and b.on_hand>=new.physical_quantity and p.base_unit_id=new.base_unit_id and l.location_type='SELLABLE' and c.status='ACTIVE' and v.status='ACTIVE' and c.version=new.product_version and(tg_op='INSERT' or((select count(*) from inventory_eligibility_receipt x where x.tenant_id=new.tenant_id and x.branch_id=new.branch_id and x.review_id=new.id)=new.movement_count and(select sum(x.base_quantity) from inventory_eligibility_receipt x where x.tenant_id=new.tenant_id and x.branch_id=new.branch_id and x.review_id=new.id)=new.physical_quantity)))then raise exception 'Eligibility stock/catalog source changed' using errcode='23514';end if;
 if new.status<>'WITHDRAWN' and not exists(
 select 1 from stock_pools p join catalog_variant v on v.tenant_id=p.tenant_id and v.id=p.variant_id
 join catalog_readiness_bundle b on b.tenant_id=v.tenant_id and b.product_id=v.product_id
 join catalog_readiness_coverage c on c.tenant_id=b.tenant_id and c.id=b.coverage_id and c.status='APPROVED'
 join catalog_readiness_coverage_branch cb on cb.tenant_id=c.tenant_id and cb.coverage_id=c.id and cb.branch_id=new.branch_id
 where p.tenant_id=new.tenant_id and p.branch_id=new.branch_id and p.id=new.pool_id and b.target_version=new.product_version and b.configuration_digest=new.catalog_digest and b.issued_at<=current_timestamp and b.valid_until>current_timestamp
 and c.valid_from<=current_timestamp and least(c.valid_until,c.next_review_at)>current_timestamp
 and not exists(select 1 from catalog_readiness_pin pin join branch_context ctx on ctx.tenant_id=pin.tenant_id and ctx.branch_id=pin.branch_id and ctx.id=pin.context_id
 left join tax_assignment a on a.tenant_id=pin.tenant_id and a.id=pin.tax_assignment_id left join tax_policy t on t.tenant_id=pin.tenant_id and t.id=pin.tax_policy_id
 left join compliance_classification x on x.tenant_id=pin.tenant_id and x.id=pin.classification_id
 where pin.tenant_id=b.tenant_id and pin.decision_id in(b.tax_decision_id,b.compliance_decision_id)
 and(ctx.status<>'APPROVED' or ctx.version<>pin.context_version or ctx.valid_from>current_timestamp or least(ctx.valid_until,ctx.next_review_at)<=current_timestamp or pin.valid_from>current_timestamp or pin.valid_until<=current_timestamp
 or(pin.kind='TAX' and(a.status<>'APPROVED' or a.version<>pin.source_version or t.status<>'APPROVED' or t.version<>pin.tax_policy_version))
 or(pin.kind='COMPLIANCE' and(x.status<>'APPROVED' or x.version<>pin.source_version or x.applicability<>'NOT_APPLICABLE' or x.next_review_at<=current_timestamp)))))then raise exception 'Eligibility requires live scoped tax/compliance decisions' using errcode='23514';end if;return new;
end;$$;

create trigger eligibility_receipt_immutable before update or delete or truncate on inventory_eligibility_receipt for each statement execute function reject_catalog_change_mutation();
create function guard_eligibility_receipt() returns trigger language plpgsql as $$ begin
 if not exists(select 1 from inventory_eligibility_review r join stock_movements m on m.tenant_id=r.tenant_id and m.branch_id=r.branch_id and m.pool_id=r.pool_id where r.tenant_id=new.tenant_id and r.branch_id=new.branch_id and r.id=new.review_id and r.status='DRAFT' and m.id=new.movement_id and m.operation='OPENING' and m.base_quantity=new.base_quantity and m.base_unit_id=r.base_unit_id and m.occurred_at<=r.created_at)then raise exception 'Receipt coverage source invalid' using errcode='23514';end if;return new;
end;$$;
create trigger eligibility_receipt_guard before insert on inventory_eligibility_receipt for each row execute function guard_eligibility_receipt();
create function complete_eligibility_receipts() returns trigger language plpgsql as $$ declare r inventory_eligibility_review;begin
 if tg_table_name='inventory_eligibility_review' then r:=new;else select * into r from inventory_eligibility_review where tenant_id=new.tenant_id and branch_id=new.branch_id and id=new.review_id;end if;
 if r.status='WITHDRAWN' then return null;end if;
 if r.movement_count>1000 or(select count(*) from inventory_eligibility_receipt x where x.tenant_id=r.tenant_id and x.branch_id=r.branch_id and x.review_id=r.id)<>r.movement_count or(select coalesce(sum(x.base_quantity),0) from inventory_eligibility_receipt x where x.tenant_id=r.tenant_id and x.branch_id=r.branch_id and x.review_id=r.id)<>r.physical_quantity then raise exception 'Incomplete reviewed receipt coverage' using errcode='23514';end if;return null;
end;$$;
create constraint trigger eligibility_receipt_complete after insert on inventory_eligibility_receipt deferrable initially deferred for each row execute function complete_eligibility_receipts();
create constraint trigger eligibility_source_receipts after insert or update on inventory_eligibility_review deferrable initially deferred for each row execute function complete_eligibility_receipts();
create trigger cash_register_immutable before update or delete or truncate on pos_cash_register for each statement execute function reject_catalog_change_mutation();
create trigger cash_event_immutable before update or delete or truncate on pos_cash_event for each statement execute function reject_catalog_change_mutation();
create trigger cash_movement_immutable before update or delete or truncate on pos_cash_movement for each statement execute function reject_catalog_change_mutation();
create trigger cash_preparation_immutable before update or delete or truncate on pos_cash_preparation for each statement execute function reject_catalog_change_mutation();
create trigger cash_session_no_delete before delete or truncate on pos_cash_session for each statement execute function reject_catalog_change_mutation();
create unique index uq_cash_register_event on pos_cash_event(tenant_id,branch_id,register_id) where action='CASH_REGISTER_CREATED';
create unique index uq_cash_session_event on pos_cash_event(tenant_id,branch_id,session_id,action) where action in('CASH_SESSION_OPENED','CASH_SESSION_STOPPED');
create unique index uq_cash_preparation_event on pos_cash_event(tenant_id,branch_id,preparation_id) where preparation_id is not null;
create function guard_cash_session() returns trigger language plpgsql as $$ begin
 if tg_op='UPDATE' then
  if (to_jsonb(new)-'status'-'version') is distinct from(to_jsonb(old)-'status'-'version') or old.status<>'OPEN' or old.version<>0 or new.status<>'STOPPED' or new.version<>1 then raise exception 'Cash session immutable/ordered' using errcode='23514';end if;
 else
  if new.status<>'OPEN' or new.version<>0 or not exists(select 1 from branch_context c where c.tenant_id=new.tenant_id and c.branch_id=new.branch_id and c.id=new.context_id and c.status='APPROVED' and c.version=new.context_version and c.currency_code=new.currency_code and c.currency_scale=new.currency_scale and c.timezone=new.timezone and c.valid_from<=new.opened_at and least(c.valid_until,c.next_review_at)>new.opened_at and(new.opened_at at time zone c.timezone)::date=new.business_date)then raise exception 'Cash session requires live context' using errcode='23514';end if;
 end if;return new;
end;$$;
create trigger cash_session_guard before insert or update on pos_cash_session for each row execute function guard_cash_session();
create function guard_cash_movement() returns trigger language plpgsql as $$ begin
 if not exists(select 1 from pos_cash_session s where s.tenant_id=new.tenant_id and s.branch_id=new.branch_id and s.id=new.session_id and s.id=new.id and s.opening_float=new.amount and s.owner_id=new.actor_id and s.opened_at=new.occurred_at)then raise exception 'Cash opening movement source invalid' using errcode='23514';end if;return new;
end;$$;
create trigger cash_movement_guard before insert on pos_cash_movement for each row execute function guard_cash_movement();
create function guard_cash_preparation() returns trigger language plpgsql as $$ declare f jsonb;begin
 f:=new.snapshot::jsonb;
 if not(f ?& array['sessionId','sessionVersion','contextId','contextVersion','locationId','variantId','baseQuantity','receivedCash','catalog','tax','stock','exactExtendedAmount','change'])or not((f->'tax') ?& array['net','tax','gross','policyId','assignmentId','validUntil'])or not((f->'stock') ?& array['poolId','poolVersion','balanceVersion','eligibilityReviewId','eligibilityVersion','allocations','validUntil'])then raise exception 'Complete cash preparation snapshot required' using errcode='23514';end if;
 if not exists(select 1 from pos_cash_session s where s.tenant_id=new.tenant_id and s.branch_id=new.branch_id and s.id=new.session_id and s.status='OPEN' and s.version=new.session_version and s.owner_id=new.owner_id)
 or f->>'sessionId'<>new.session_id::text or(f->>'sessionVersion')::bigint<>new.session_version or f->>'locationId'<>new.location_id::text or f->>'variantId'<>new.variant_id::text or(f->>'baseQuantity')::numeric<>new.base_quantity or(f->>'receivedCash')::numeric<>new.received_cash or(f->'tax'->>'net')::numeric<>new.net or(f->'tax'->>'tax')::numeric<>new.tax or(f->'tax'->>'gross')::numeric<>new.gross or(f->>'change')::numeric<>new.change_due
 or new.expires_at>(f->'catalog'->>'validUntil')::timestamptz or new.expires_at>(f->'tax'->>'validUntil')::timestamptz or new.expires_at>(f->'stock'->>'validUntil')::timestamptz
 or new.digest !~ '^[0-9a-f]{64}$' or new.expires_at>new.created_at+interval '5 minutes' then raise exception 'Cash preparation source or exact totals invalid' using errcode='23514';end if;return new;
end;$$;
create trigger cash_preparation_guard before insert on pos_cash_preparation for each row execute function guard_cash_preparation();
create function guard_cash_event() returns trigger language plpgsql as $$ begin
 if not exists(select 1 from app_user_branch b where b.user_id=new.actor_id and b.branch_id=new.branch_id) then raise exception 'Cash actor branch membership required' using errcode='23514';end if;
 if new.action='CASH_REGISTER_CREATED' and not exists(select 1 from pos_cash_register r where r.tenant_id=new.tenant_id and r.branch_id=new.branch_id and r.id=new.register_id and r.created_by=new.actor_id and r.created_at=new.occurred_at and r.reason=new.reason)then raise exception 'Cash register event source invalid' using errcode='23514';end if;
 if new.action in('CASH_SESSION_OPENED','CASH_SESSION_STOPPED') and not exists(select 1 from pos_cash_session s where s.tenant_id=new.tenant_id and s.branch_id=new.branch_id and s.id=new.session_id and s.register_id=new.register_id and s.version=new.to_version and((new.action='CASH_SESSION_OPENED' and s.owner_id=new.actor_id and s.opened_at=new.occurred_at and s.reason=new.reason and s.status='OPEN')or(new.action='CASH_SESSION_STOPPED' and s.status='STOPPED' and new.occurred_at>=s.opened_at)))then raise exception 'Cash session event source invalid' using errcode='23514';end if;
 if new.action='CASH_SALE_PREPARED' and not exists(select 1 from pos_cash_preparation p join pos_cash_session s on s.tenant_id=p.tenant_id and s.branch_id=p.branch_id and s.id=p.session_id where p.tenant_id=new.tenant_id and p.branch_id=new.branch_id and p.id=new.preparation_id and p.session_id=new.session_id and s.register_id=new.register_id and p.owner_id=new.actor_id and p.created_at=new.occurred_at and p.reason=new.reason)then raise exception 'Cash preparation event source invalid' using errcode='23514';end if;return new;
end;$$;
create trigger cash_event_guard before insert on pos_cash_event for each row execute function guard_cash_event();
create function complete_cash_source() returns trigger language plpgsql as $$ begin
 if tg_table_name='pos_cash_register' and not exists(select 1 from pos_cash_event e where e.tenant_id=new.tenant_id and e.branch_id=new.branch_id and e.register_id=new.id and e.action='CASH_REGISTER_CREATED')then raise exception 'Cash register evidence incomplete' using errcode='23514';end if;
 if tg_table_name='pos_cash_session' then
  if not exists(select 1 from pos_cash_movement m where m.tenant_id=new.tenant_id and m.branch_id=new.branch_id and m.session_id=new.id)or not exists(select 1 from pos_cash_event e where e.tenant_id=new.tenant_id and e.branch_id=new.branch_id and e.session_id=new.id and e.to_version=new.version and e.action=case new.status when 'OPEN' then 'CASH_SESSION_OPENED' else 'CASH_SESSION_STOPPED' end)then raise exception 'Cash session evidence incomplete' using errcode='23514';end if;
 end if;
 if tg_table_name='pos_cash_preparation' and not exists(select 1 from pos_cash_event e where e.tenant_id=new.tenant_id and e.branch_id=new.branch_id and e.preparation_id=new.id and e.action='CASH_SALE_PREPARED')then raise exception 'Cash preparation evidence incomplete' using errcode='23514';end if;return null;
end;$$;
create constraint trigger cash_register_complete after insert on pos_cash_register deferrable initially deferred for each row execute function complete_cash_source();
create constraint trigger cash_session_complete after insert or update on pos_cash_session deferrable initially deferred for each row execute function complete_cash_source();
create constraint trigger cash_preparation_complete after insert on pos_cash_preparation deferrable initially deferred for each row execute function complete_cash_source();
create function complete_cash_event() returns trigger language plpgsql as $$ declare op text;rid uuid;typ text;src uuid;st text;sv bigint;begin
 if new.action='CASH_REGISTER_CREATED' then op:='CASH_REGISTER_CREATE';rid:=new.register_id;typ:='CASH_REGISTER';src:=new.branch_id;st:='BRANCH';sv:=0;
 elsif new.action='CASH_SESSION_OPENED' then op:='CASH_SESSION_OPEN';rid:=new.session_id;typ:='CASH_SESSION_OPEN';src:=new.register_id;st:='CASH_REGISTER';sv:=0;
 elsif new.action='CASH_SESSION_STOPPED' then op:='CASH_SESSION_STOP';rid:=new.session_id;typ:='CASH_SESSION_STOPPED';src:=new.session_id;st:='CASH_SESSION';sv:=0;
 else op:='CASH_SALE_PREPARE';rid:=new.preparation_id;typ:='CASH_SALE_PREPARATION';src:=new.session_id;st:='CASH_SESSION';sv:=0;end if;
 if not exists(select 1 from command_receipt c where c.tenant_id=new.tenant_id and c.branch_id=new.branch_id and c.actor_id=new.actor_id and c.operation=op and c.result_id=rid and c.result_type=typ and c.result_version=new.to_version and c.source_id=src and c.source_type=st and c.source_version=sv)
 or not exists(select 1 from audit_event a join outbox_event o on o.tenant_id=a.tenant_id and o.branch_id=a.branch_id and o.aggregate_id=a.id where a.tenant_id=new.tenant_id and a.branch_id=new.branch_id and a.target_id=new.id and a.target_type='POS_CASH_EVENT' and a.actor_id=new.actor_id and a.action=new.action and a.correlation_id=new.id and o.event_type=a.action and o.correlation_id=new.id)then raise exception 'Cash evidence/recovery incomplete' using errcode='23514';end if;return null;
end;$$;
create constraint trigger cash_event_complete after insert on pos_cash_event deferrable initially deferred for each row execute function complete_cash_event();
create function guard_cash_audit() returns trigger language plpgsql as $$ begin
 if new.target_type='POS_CASH_EVENT' and not exists(select 1 from pos_cash_event e where e.tenant_id=new.tenant_id and e.branch_id=new.branch_id and e.id=new.target_id and e.action=new.action and e.actor_id=new.actor_id and e.id=new.correlation_id)then raise exception 'Cash audit source invalid' using errcode='23503';end if;return new;
end;$$;
create trigger cash_audit_guard before insert on audit_event for each row execute function guard_cash_audit();
