create unique index uq_eligibility_approved_pool on inventory_eligibility_review(tenant_id,branch_id,pool_id) where status='APPROVED';
alter table inventory_eligibility_review add constraint ck_eligibility_digest check(catalog_digest ~ '^[0-9a-f]{64}$');
create trigger eligibility_event_immutable before update or delete or truncate on inventory_eligibility_event for each statement execute function reject_catalog_change_mutation();
create trigger eligibility_review_no_delete before delete or truncate on inventory_eligibility_review for each statement execute function reject_catalog_change_mutation();
create function guard_eligibility_review() returns trigger language plpgsql as $$ begin
 if tg_op='INSERT' then if new.status<>'DRAFT' or new.version<>0 then raise exception 'Eligibility starts as draft' using errcode='23514';end if;
 else if (to_jsonb(new)-'status'-'version') is distinct from(to_jsonb(old)-'status'-'version') or not((old.status='DRAFT' and new.status='APPROVED' and old.version=0 and new.version=1)or(old.status='APPROVED' and new.status='WITHDRAWN' and old.version=1 and new.version=2))then raise exception 'Eligibility source immutable and ordered' using errcode='23514';end if;end if;
 if new.status<>'WITHDRAWN' and not exists(select 1 from stock_pools p join inventory_location l on l.tenant_id=p.tenant_id and l.branch_id=p.branch_id and l.id=p.location_id join inventory_balances b on b.tenant_id=p.tenant_id and b.branch_id=p.branch_id and b.pool_id=p.id and b.segment_key='UNTRACKED' join catalog_variant v on v.tenant_id=p.tenant_id and v.id=p.variant_id join catalog_product c on c.tenant_id=v.tenant_id and c.id=v.product_id where p.tenant_id=new.tenant_id and p.branch_id=new.branch_id and p.id=new.pool_id and p.version=new.pool_version and b.version=new.balance_version and b.on_hand=new.physical_quantity and p.base_unit_id=new.base_unit_id and l.location_type='SELLABLE' and c.status='ACTIVE' and v.status='ACTIVE' and c.version=new.product_version and(select count(*) from stock_movements m where m.tenant_id=p.tenant_id and m.branch_id=p.branch_id and m.pool_id=p.id)=new.movement_count and(select sum(m.base_quantity) from stock_movements m where m.tenant_id=p.tenant_id and m.branch_id=p.branch_id and m.pool_id=p.id)=new.physical_quantity)then raise exception 'Eligibility stock/catalog source changed' using errcode='23514';end if;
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
create trigger eligibility_review_guard before insert or update on inventory_eligibility_review for each row execute function guard_eligibility_review();
create function guard_eligibility_event() returns trigger language plpgsql as $$ declare r inventory_eligibility_review;begin
 select * into r from inventory_eligibility_review where tenant_id=new.tenant_id and branch_id=new.branch_id and id=new.review_id;
 if r.id is null or r.version<>new.to_version or new.action<>(case r.status when 'DRAFT' then 'DRAFTED' else r.status end) or new.occurred_at<r.created_at
 or not exists(select 1 from app_user_branch m where m.user_id=new.actor_id and m.branch_id=new.branch_id)
 or(new.action='DRAFTED' and(new.actor_id<>r.created_by or new.occurred_at<>r.created_at or new.reason<>r.reason))
 or(new.action='APPROVED' and(new.actor_id=r.created_by or new.occurred_at>=least(r.valid_until,r.next_review_at)))
 or(new.to_version>0 and not exists(select 1 from inventory_eligibility_event e where e.tenant_id=new.tenant_id and e.branch_id=new.branch_id and e.review_id=new.review_id and e.to_version=new.from_version and e.occurred_at<=new.occurred_at))then raise exception 'Invalid independent eligibility decision' using errcode='23514';end if;return new;
end;$$;
create trigger eligibility_event_guard before insert on inventory_eligibility_event for each row execute function guard_eligibility_event();
create function complete_eligibility_review() returns trigger language plpgsql as $$ begin
 if not exists(select 1 from inventory_eligibility_event e where e.tenant_id=new.tenant_id and e.branch_id=new.branch_id and e.review_id=new.id and e.to_version=new.version and e.action=case new.status when 'DRAFT' then 'DRAFTED' else new.status end)then raise exception 'Eligibility missing decision event' using errcode='23514';end if;return null;
end;$$;
create constraint trigger eligibility_review_complete after insert or update on inventory_eligibility_review deferrable initially deferred for each row execute function complete_eligibility_review();
create function complete_eligibility_event() returns trigger language plpgsql as $$ declare op text;begin
 op:=case new.action when 'DRAFTED' then 'ELIGIBILITY_DRAFT' when 'APPROVED' then 'ELIGIBILITY_APPROVE' else 'ELIGIBILITY_WITHDRAW' end;
 if not exists(select 1 from audit_event a join outbox_event o on o.tenant_id=a.tenant_id and o.branch_id=a.branch_id and o.aggregate_id=a.id where a.tenant_id=new.tenant_id and a.branch_id=new.branch_id and a.actor_id=new.actor_id and a.target_id=new.id and a.target_type='INVENTORY_ELIGIBILITY_EVENT' and a.action='ELIGIBILITY_'||new.action and a.correlation_id=new.id and o.event_type=a.action and o.correlation_id=new.id)
 or not exists(select 1 from command_receipt c join inventory_eligibility_review r on r.tenant_id=c.tenant_id and r.branch_id=c.branch_id and r.id=new.review_id join stock_pools p on p.tenant_id=r.tenant_id and p.branch_id=r.branch_id and p.id=r.pool_id where c.tenant_id=new.tenant_id and c.branch_id=new.branch_id and c.actor_id=new.actor_id and c.operation=op and c.result_id=new.review_id and c.result_version=new.to_version and c.result_type='ELIGIBILITY_'||case new.action when 'DRAFTED' then 'DRAFT' else new.action end and((new.action='DRAFTED' and c.source_type='INVENTORY_LOCATION' and c.source_id=p.location_id and c.source_version=r.pool_version)or(new.action<>'DRAFTED' and c.source_type='INVENTORY_ELIGIBILITY' and c.source_id=r.id and c.source_version=new.from_version)))then raise exception 'Eligibility missing atomic evidence/recovery' using errcode='23514';end if;return null;
end;$$;
create constraint trigger eligibility_event_complete after insert on inventory_eligibility_event deferrable initially deferred for each row execute function complete_eligibility_event();
create function guard_eligibility_audit() returns trigger language plpgsql as $$ begin
 if new.action in('ELIGIBILITY_DRAFTED','ELIGIBILITY_APPROVED','ELIGIBILITY_WITHDRAWN') and not exists(select 1 from inventory_eligibility_event e where e.tenant_id=new.tenant_id and e.branch_id=new.branch_id and e.id=new.target_id and e.actor_id=new.actor_id and new.action='ELIGIBILITY_'||e.action and new.correlation_id=e.id)then raise exception 'Eligibility audit source invalid' using errcode='23503';end if;return new;
end;$$;
create trigger eligibility_audit_source before insert on audit_event for each row execute function guard_eligibility_audit();
