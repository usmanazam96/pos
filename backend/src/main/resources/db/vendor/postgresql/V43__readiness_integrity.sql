alter table catalog_readiness_coverage add constraint ex_readiness_coverage_overlap exclude using gist
 (tenant_id with =,product_id with =,tstzrange(valid_from,valid_until,'[)') with &&) where(status='APPROVED');
alter table catalog_readiness_decision add constraint ck_readiness_decision_digest check(configuration_digest ~ '^[0-9a-f]{64}$');
alter table catalog_readiness_bundle add constraint ck_readiness_bundle_digest check(configuration_digest ~ '^[0-9a-f]{64}$');
create trigger readiness_coverage_event_immutable before update or delete or truncate on catalog_readiness_coverage_event for each statement execute function reject_catalog_change_mutation();
create trigger readiness_coverage_branch_immutable before update or delete or truncate on catalog_readiness_coverage_branch for each statement execute function reject_catalog_change_mutation();
create trigger readiness_coverage_no_delete before delete or truncate on catalog_readiness_coverage for each statement execute function reject_catalog_change_mutation();
create trigger readiness_decision_immutable before update or delete or truncate on catalog_readiness_decision for each statement execute function reject_catalog_change_mutation();
create trigger readiness_pin_immutable before update or delete or truncate on catalog_readiness_pin for each statement execute function reject_catalog_change_mutation();
create trigger readiness_bundle_immutable before update or delete or truncate on catalog_readiness_bundle for each statement execute function reject_catalog_change_mutation();
create function guard_readiness_coverage() returns trigger language plpgsql as $$ begin
 if tg_op='INSERT' then
  if new.status<>'DRAFT' or new.version<>0 or new.valid_until<=new.created_at or new.next_review_at<=new.created_at then raise exception 'Coverage starts as fresh draft' using errcode='23514';end if;
 else
  if (to_jsonb(new)-'status'-'version') is distinct from(to_jsonb(old)-'status'-'version') or not((old.status='DRAFT' and new.status='APPROVED' and old.version=0 and new.version=1)or(old.status='APPROVED' and new.status='WITHDRAWN' and old.version=1 and new.version=2)) then raise exception 'Coverage terms immutable and ordered' using errcode='23514';end if;
 end if;
 if new.status<>'WITHDRAWN' and not exists(select 1 from catalog_product p where p.tenant_id=new.tenant_id and p.id=new.product_id and p.version=new.product_version and p.status<>'DISCONTINUED')then raise exception 'Coverage catalog changed' using errcode='23514';end if;return new;
end;$$;
create trigger readiness_coverage_guard before insert or update on catalog_readiness_coverage for each row execute function guard_readiness_coverage();
create function check_readiness_coverage_complete() returns trigger language plpgsql as $$ declare c catalog_readiness_coverage; begin
 if tg_table_name='catalog_readiness_coverage' then c:=new;else select * into c from catalog_readiness_coverage where tenant_id=new.tenant_id and id=new.coverage_id;end if;
 if (select count(*) from catalog_readiness_coverage_branch b where b.tenant_id=c.tenant_id and b.coverage_id=c.id)<>c.branch_count
 or not exists(select 1 from catalog_readiness_coverage_event e where e.tenant_id=c.tenant_id and e.coverage_id=c.id and e.to_version=c.version and e.action=case c.status when 'DRAFT' then 'DRAFTED' else c.status end)then raise exception 'Coverage missing exact branches/event' using errcode='23514';end if;return null;
end;$$;
create constraint trigger readiness_coverage_complete after insert or update on catalog_readiness_coverage deferrable initially deferred for each row execute function check_readiness_coverage_complete();
create constraint trigger readiness_branches_complete after insert on catalog_readiness_coverage_branch deferrable initially deferred for each row execute function check_readiness_coverage_complete();
create function guard_readiness_coverage_event() returns trigger language plpgsql as $$ declare c catalog_readiness_coverage;begin
 select * into c from catalog_readiness_coverage where tenant_id=new.tenant_id and id=new.coverage_id;
 if c.id is null or c.version<>new.to_version or new.occurred_at<c.created_at
 or exists(select 1 from catalog_readiness_coverage_branch b where b.tenant_id=c.tenant_id and b.coverage_id=c.id and not exists(select 1 from app_user_branch m where m.user_id=new.actor_id and m.branch_id=b.branch_id))
 or(new.action='DRAFTED' and(c.status<>'DRAFT' or new.actor_id<>c.created_by or new.occurred_at<>c.created_at or new.reason<>c.reason))
 or(new.action='APPROVED' and(c.status<>'APPROVED' or new.actor_id=c.created_by or new.occurred_at>=c.valid_until or new.occurred_at>=c.next_review_at))
 or(new.action='WITHDRAWN' and c.status<>'WITHDRAWN')
 or(new.to_version>0 and not exists(select 1 from catalog_readiness_coverage_event e where e.tenant_id=new.tenant_id and e.coverage_id=new.coverage_id and e.to_version=new.from_version and e.occurred_at<=new.occurred_at))then raise exception 'Invalid independent coverage decision' using errcode='23514';end if;return new;
end;$$;
create trigger readiness_coverage_event_guard before insert on catalog_readiness_coverage_event for each row execute function guard_readiness_coverage_event();
create function complete_readiness_coverage_event() returns trigger language plpgsql as $$ declare op text;begin
 op:=case new.action when 'DRAFTED' then 'READINESS_COVERAGE_DRAFT' when 'APPROVED' then 'READINESS_COVERAGE_APPROVE' else 'READINESS_COVERAGE_WITHDRAW' end;
 if not exists(select 1 from catalog_readiness_coverage c where c.tenant_id=new.tenant_id and c.id=new.coverage_id and c.version=new.to_version)
 or not exists(select 1 from audit_event a join outbox_event o on o.tenant_id=a.tenant_id and o.aggregate_id=a.id where a.tenant_id=new.tenant_id and a.target_id=new.id and a.actor_id=new.actor_id and a.action='READINESS_COVERAGE_'||new.action and a.target_type='CATALOG_READINESS_EVENT' and a.branch_id is null and a.correlation_id=new.id and o.event_type=a.action and o.correlation_id=new.id)
 or not exists(select 1 from command_receipt r join catalog_readiness_coverage c on c.tenant_id=r.tenant_id and c.id=new.coverage_id where r.tenant_id=new.tenant_id and r.actor_id=new.actor_id and r.operation=op and r.branch_id is null and r.result_id=new.coverage_id and r.result_version=new.to_version and r.result_type='READINESS_COVERAGE_'||case new.action when 'DRAFTED' then 'DRAFT' else new.action end and((new.action='DRAFTED' and r.source_type='CATALOG_PRODUCT' and r.source_id=c.product_id and r.source_version=c.product_version)or(new.action<>'DRAFTED' and r.source_type='READINESS_COVERAGE' and r.source_id=c.id and r.source_version=new.from_version))) then raise exception 'Coverage missing atomic evidence/receipt' using errcode='23514';end if;return null;
end;$$;
create constraint trigger readiness_coverage_evidence after insert on catalog_readiness_coverage_event deferrable initially deferred for each row execute function complete_readiness_coverage_event();
create function guard_readiness_pin() returns trigger language plpgsql as $$ declare d catalog_readiness_decision;c branch_context;begin
 select * into d from catalog_readiness_decision where tenant_id=new.tenant_id and id=new.decision_id;
 select * into c from branch_context where tenant_id=new.tenant_id and branch_id=new.branch_id and id=new.context_id;
 if c.id is null or c.status<>'APPROVED' or c.version<>new.context_version or c.jurisdiction<>new.jurisdiction or c.currency_code<>new.currency_code or c.currency_scale<>new.currency_scale or d.issued_at<c.valid_from or d.issued_at>=least(c.valid_until,c.next_review_at)
 or new.valid_from<c.valid_from or new.valid_until>least(c.valid_until,c.next_review_at)
 or not exists(select 1 from app_user_branch m where m.user_id=d.issued_by and m.branch_id=new.branch_id)then raise exception 'Readiness context/member invalid' using errcode='23514';end if;
 if new.kind='TAX' then
  if not exists(select 1 from tax_assignment a join tax_policy p on p.tenant_id=a.tenant_id and p.id=a.policy_id where a.tenant_id=new.tenant_id and a.branch_id=new.branch_id and a.id=new.tax_assignment_id and a.status='APPROVED' and a.version=new.source_version and a.product_id=d.product_id and a.policy_id=new.tax_policy_id and a.policy_version=new.tax_policy_version and p.version=new.tax_policy_version and p.status='APPROVED' and p.jurisdiction=c.jurisdiction and p.currency_code=c.currency_code and p.currency_scale=c.currency_scale and a.configuration_digest=new.source_digest and d.issued_at>=greatest(a.valid_from,p.valid_from) and d.issued_at<least(a.valid_until,p.valid_until) and new.valid_from>=greatest(a.valid_from,p.valid_from) and new.valid_until<=least(a.valid_until,p.valid_until))then raise exception 'Tax readiness source invalid' using errcode='23514';end if;
 else
  if not exists(select 1 from compliance_classification a where a.tenant_id=new.tenant_id and a.branch_id=new.branch_id and a.id=new.classification_id and a.product_id=d.product_id and a.status='APPROVED' and a.version=new.source_version and a.applicability='NOT_APPLICABLE' and a.jurisdiction=c.jurisdiction and a.configuration_digest=new.source_digest and d.issued_at>=a.valid_from and d.issued_at<least(a.valid_until,a.next_review_at) and new.valid_from>=a.valid_from and new.valid_until<=least(a.valid_until,a.next_review_at))then raise exception 'Compliance profile controls unavailable or source invalid' using errcode='23514';end if;
 end if;return new;
end;$$;
create trigger readiness_pin_guard before insert on catalog_readiness_pin for each row execute function guard_readiness_pin();
create function complete_readiness_decision() returns trigger language plpgsql as $$ declare b catalog_readiness_bundle;c catalog_readiness_coverage;begin
 select * into b from catalog_readiness_bundle where tenant_id=new.tenant_id and id=new.bundle_id;select * into c from catalog_readiness_coverage where tenant_id=new.tenant_id and id=new.coverage_id;
 if b.id is null or c.id is null or c.status<>'APPROVED' or c.version<>new.coverage_version or new.product_id<>c.product_id or b.product_id<>new.product_id or b.coverage_id<>new.coverage_id or b.coverage_version<>new.coverage_version or b.target_version<>new.target_version or b.configuration_digest<>new.configuration_digest or b.issued_by<>new.issued_by or b.issued_at<>new.issued_at
 or(new.kind='TAX' and b.tax_decision_id<>new.id)or(new.kind='COMPLIANCE' and b.compliance_decision_id<>new.id)
 or new.issued_at<c.valid_from or new.issued_at>=least(c.valid_until,c.next_review_at) or new.valid_from<greatest(new.issued_at,c.valid_from) or new.valid_until>least(c.valid_until,c.next_review_at) or b.valid_until>new.valid_until
 or(select count(*) from catalog_readiness_pin p where p.tenant_id=new.tenant_id and p.decision_id=new.id)<>c.branch_count
 or exists(select 1 from catalog_readiness_pin p where p.tenant_id=new.tenant_id and p.decision_id=new.id and(new.valid_from<p.valid_from or new.valid_until>p.valid_until))then raise exception 'Decision missing exact scope/evidence/bundle' using errcode='23514';end if;return null;
end;$$;
create constraint trigger readiness_decision_complete after insert on catalog_readiness_decision deferrable initially deferred for each row execute function complete_readiness_decision();
create function guard_readiness_bundle() returns trigger language plpgsql as $$ begin
 if not exists(select 1 from catalog_product p where p.tenant_id=new.tenant_id and p.id=new.product_id and((new.intent='ACTIVATE' and p.status='DRAFT' and new.target_version=p.version+1)or(new.intent='REACTIVATE' and p.status='INACTIVE' and new.target_version=p.version+1)or(new.intent='CURRENT' and p.status='ACTIVE' and new.target_version=p.version)))then raise exception 'Readiness target revision/state invalid' using errcode='23514';end if;return new;
end;$$;
create trigger readiness_bundle_guard before insert on catalog_readiness_bundle for each row execute function guard_readiness_bundle();
create function complete_readiness_bundle() returns trigger language plpgsql as $$ begin
 if not exists(select 1 from catalog_readiness_decision t join catalog_readiness_decision c on c.tenant_id=t.tenant_id where t.tenant_id=new.tenant_id and t.id=new.tax_decision_id and t.kind='TAX' and c.id=new.compliance_decision_id and c.kind='COMPLIANCE' and t.bundle_id=new.id and c.bundle_id=new.id)
 or not exists(select 1 from audit_event a join outbox_event o on o.tenant_id=a.tenant_id and o.aggregate_id=a.id where a.tenant_id=new.tenant_id and a.target_id=new.id and a.action='READINESS_DECISIONS_ISSUED' and a.target_type='CATALOG_READINESS_EVENT' and a.actor_id=new.issued_by and a.correlation_id=new.id and a.branch_id is null and o.event_type=a.action and o.correlation_id=new.id)
 or not exists(select 1 from command_receipt r where r.tenant_id=new.tenant_id and r.actor_id=new.issued_by and r.operation='CATALOG_READINESS_ISSUE' and r.branch_id is null and r.source_type='CATALOG_PRODUCT' and r.source_id=new.product_id and r.source_version=case new.intent when 'CURRENT' then new.target_version else new.target_version-1 end and r.result_id=new.id and r.result_type='CATALOG_READINESS_BUNDLE' and r.result_version=0)then raise exception 'Paired decisions missing atomic evidence/recovery' using errcode='23514';end if;return null;
end;$$;
create constraint trigger readiness_bundle_complete after insert on catalog_readiness_bundle deferrable initially deferred for each row execute function complete_readiness_bundle();
create function guard_readiness_audit() returns trigger language plpgsql as $$ begin
 if new.action like 'READINESS_COVERAGE_%' and not exists(select 1 from catalog_readiness_coverage_event e where e.tenant_id=new.tenant_id and e.id=new.target_id and e.actor_id=new.actor_id and new.action='READINESS_COVERAGE_'||e.action and new.correlation_id=e.id)then raise exception 'Readiness audit coverage source invalid' using errcode='23503';end if;
 if new.action='READINESS_DECISIONS_ISSUED' and not exists(select 1 from catalog_readiness_bundle b where b.tenant_id=new.tenant_id and b.id=new.target_id and b.issued_by=new.actor_id and new.correlation_id=b.id)then raise exception 'Readiness audit bundle source invalid' using errcode='23503';end if;return new;
end;$$;
create trigger readiness_audit_source before insert on audit_event for each row execute function guard_readiness_audit();
