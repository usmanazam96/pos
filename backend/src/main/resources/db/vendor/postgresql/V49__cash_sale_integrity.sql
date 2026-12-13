create function inventory_cost_quotient(value numeric,quantity numeric) returns numeric language plpgsql immutable strict as $$ begin
 if quantity=0 and value=0 then return 0;end if;if quantity<=0 or value<0 then raise exception 'Cost reconciliation required' using errcode='23514';end if;
 return div(value*100000000,quantity)/100000000.00000000;
end;$$;
create function cash_sale_tax(amount numeric,rate numeric,basis text,mode text) returns numeric language plpgsql immutable strict as $$ declare numerator numeric;denominator numeric;q numeric;r numeric;begin
 numerator:=amount*rate*100;denominator:=case basis when 'EXCLUSIVE' then 100 else 100+rate end;q:=div(numerator,denominator);r:=mod(numerator,denominator);
 if mode='HALF_UP' and 2*r>=denominator then q:=q+1;
 elsif mode='HALF_EVEN' and(2*r>denominator or(2*r=denominator and mod(q,2)=1))then q:=q+1;
 elsif mode not in('HALF_UP','HALF_EVEN','DOWN')then raise exception 'Unsupported tax rounding' using errcode='23514';end if;
 return q/100.00;
end;$$;
create or replace function require_complete_opening_posting() returns trigger language plpgsql as $$
begin
  if not exists (select 1 from stock_movements m
      join inventory_cost_events e on e.tenant_id = m.tenant_id and e.branch_id = m.branch_id and e.movement_id = m.id
      join stock_pools p on p.tenant_id = m.tenant_id and p.branch_id = m.branch_id and p.id = m.pool_id
      join inventory_balances b on b.tenant_id = p.tenant_id and b.branch_id = p.branch_id and b.pool_id = p.id and b.segment_key = 'UNTRACKED'
      join inventory_cost_pools c on c.tenant_id = m.tenant_id and c.branch_id = m.branch_id and c.variant_id = m.variant_id
      where m.tenant_id = new.tenant_id and m.branch_id = new.branch_id and m.posting_id = new.id
        and b.on_hand = (select sum(x.base_quantity) from inventory_movement_ledger x where x.tenant_id = m.tenant_id and x.branch_id = m.branch_id and x.pool_id = m.pool_id)
        and c.owned_quantity = (select sum(x.base_quantity) from inventory_cost_ledger x where x.tenant_id = m.tenant_id and x.branch_id = m.branch_id and x.variant_id = m.variant_id)
        and c.carrying_value_pkr = (select sum(x.accepted_value_pkr) from inventory_cost_ledger x where x.tenant_id = m.tenant_id and x.branch_id = m.branch_id and x.variant_id = m.variant_id))
    or not exists (select 1 from inventory_opening_policy p where p.tenant_id = new.tenant_id and p.branch_id = new.branch_id
      and p.id = new.policy_id and p.maximum_branch_value_pkr >=
        (select coalesce(sum(e.accepted_value_pkr),0) from inventory_cost_events e where e.tenant_id = new.tenant_id and e.branch_id = new.branch_id)) then
    raise exception 'Opening posting incomplete or projection mismatch' using errcode = '23514';
  end if;
  return null;
end;
$$;
create or replace function guard_eligibility_review() returns trigger language plpgsql as $$ begin
 if tg_op='INSERT' then if new.coverage_count is null or new.status<>'DRAFT' or new.version<>0 then raise exception 'Eligibility starts as draft' using errcode='23514';end if;
 else if (to_jsonb(new)-'status'-'version') is distinct from(to_jsonb(old)-'status'-'version') or not((old.status='DRAFT' and new.status='APPROVED' and old.version=0 and new.version=1)or(old.status='APPROVED' and new.status='WITHDRAWN' and old.version=1 and new.version=2))then raise exception 'Eligibility source immutable and ordered' using errcode='23514';end if;end if;
 if new.status<>'WITHDRAWN' and not exists(select 1 from stock_pools p join inventory_location l on l.tenant_id=p.tenant_id and l.branch_id=p.branch_id and l.id=p.location_id join inventory_balances b on b.tenant_id=p.tenant_id and b.branch_id=p.branch_id and b.pool_id=p.id and b.segment_key='UNTRACKED' join catalog_variant v on v.tenant_id=p.tenant_id and v.id=p.variant_id join catalog_product c on c.tenant_id=v.tenant_id and c.id=v.product_id where p.tenant_id=new.tenant_id and p.branch_id=new.branch_id and p.id=new.pool_id and p.version>=new.pool_version and b.version>=new.balance_version and b.on_hand>=0 and p.base_unit_id=new.base_unit_id and l.location_type='SELLABLE' and c.status='ACTIVE' and v.status='ACTIVE' and c.version=new.product_version and(tg_op='INSERT' or((select count(*) from inventory_eligibility_receipt x where x.tenant_id=new.tenant_id and x.branch_id=new.branch_id and x.review_id=new.id)=coalesce(new.coverage_count,new.movement_count) and(select sum(x.base_quantity-x.consumed_at_capture) from inventory_eligibility_receipt x where x.tenant_id=new.tenant_id and x.branch_id=new.branch_id and x.review_id=new.id)=new.physical_quantity)))then raise exception 'Eligibility stock/catalog source changed' using errcode='23514';end if;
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

create or replace function guard_eligibility_receipt() returns trigger language plpgsql as $$ begin
 if not exists(select 1 from inventory_eligibility_review r join stock_movements m on m.tenant_id=r.tenant_id and m.branch_id=r.branch_id and m.pool_id=r.pool_id where r.tenant_id=new.tenant_id and r.branch_id=new.branch_id and r.id=new.review_id and r.status='DRAFT' and m.id=new.movement_id and m.operation='OPENING' and m.base_quantity=new.base_quantity and m.base_unit_id=r.base_unit_id and m.occurred_at<=r.created_at and new.consumed_at_capture=(select coalesce(sum(a.base_quantity),0) from inventory_sale_allocation a where a.tenant_id=m.tenant_id and a.branch_id=m.branch_id and a.receipt_movement_id=m.id))then raise exception 'Receipt coverage source invalid' using errcode='23514';end if;return new;
end;$$;
create or replace function complete_eligibility_receipts() returns trigger language plpgsql as $$ declare r inventory_eligibility_review;begin
 if tg_table_name='inventory_eligibility_review' then r:=new;else select * into r from inventory_eligibility_review where tenant_id=new.tenant_id and branch_id=new.branch_id and id=new.review_id;end if;
 if r.status='WITHDRAWN' then return null;end if;
 if coalesce(r.coverage_count,r.movement_count)>1000 or(select count(*) from inventory_eligibility_receipt x where x.tenant_id=r.tenant_id and x.branch_id=r.branch_id and x.review_id=r.id)<>coalesce(r.coverage_count,r.movement_count) or(select coalesce(sum(x.base_quantity-x.consumed_at_capture),0) from inventory_eligibility_receipt x where x.tenant_id=r.tenant_id and x.branch_id=r.branch_id and x.review_id=r.id)<>r.physical_quantity then raise exception 'Incomplete reviewed receipt coverage' using errcode='23514';end if;return null;
end;$$;

create function cash_sale_round(v numeric,places integer,mode text) returns numeric language plpgsql immutable strict as $$ declare f numeric;scaled numeric;base numeric;begin
 if mode='DOWN' then return trunc(v,places);elsif mode='HALF_UP' then return round(v,places);elsif mode<>'HALF_EVEN' then raise exception 'Unsupported rounding';end if;
 f:=power(10::numeric,places);scaled:=v*f;base:=trunc(scaled);if scaled-base>0.5 or(scaled-base=0.5 and mod(base,2)=1)then base:=base+1;end if;return base/(f+0.00000000);
end;$$;
create trigger cash_invoice_immutable before update or delete or truncate on pos_cash_invoice for each statement execute function reject_catalog_change_mutation();
create trigger cash_receipt_immutable before update or delete or truncate on pos_cash_receipt for each statement execute function reject_catalog_change_mutation();
create trigger sale_issue_immutable before update or delete or truncate on inventory_sale_issue for each statement execute function reject_catalog_change_mutation();
create trigger sale_allocation_immutable before update or delete or truncate on inventory_sale_allocation for each statement execute function reject_catalog_change_mutation();
create trigger sale_cost_immutable before update or delete or truncate on inventory_sale_cost_event for each statement execute function reject_catalog_change_mutation();
create trigger sale_cash_immutable before update or delete or truncate on pos_cash_sale_movement for each statement execute function reject_catalog_change_mutation();
create trigger invoice_counter_no_delete before delete or truncate on pos_cash_invoice_counter for each statement execute function reject_catalog_change_mutation();
create function guard_cash_invoice() returns trigger language plpgsql as $$ declare p pos_cash_preparation;ss pos_cash_session;f jsonb;tp tax_policy;price catalog_price_period;amount numeric;taxamount numeric;netamount numeric;grossamount numeric;begin
 select * into p from pos_cash_preparation where tenant_id=new.tenant_id and branch_id=new.branch_id and id=new.preparation_id;
 select * into ss from pos_cash_session where tenant_id=new.tenant_id and branch_id=new.branch_id and id=new.session_id;
 f:=new.facts::jsonb;
 if p.id is null or ss.id is null or ss.status<>'OPEN' or ss.version<>p.session_version or ss.owner_id<>new.owner_id or p.owner_id<>new.owner_id or p.session_id<>new.session_id or p.digest<>new.preparation_digest or p.snapshot::jsonb is distinct from f
 or new.base_quantity<>p.base_quantity or new.variant_id<>p.variant_id or new.location_id<>p.location_id or new.net<>p.net or new.tax<>p.tax or new.gross<>p.gross or new.received_cash<>p.received_cash or new.change_due<>p.change_due
 or new.posted_at<p.created_at or new.posted_at>=p.expires_at or new.timezone<>ss.timezone or new.currency_code<>ss.currency_code or(new.posted_at at time zone ss.timezone)::date<>new.business_date
 or new.display_number<>'CS-'||lpad(new.invoice_number::text,greatest(10,length(new.invoice_number::text)),'0')
 or not exists(select 1 from pos_cash_invoice_counter c where c.tenant_id=new.tenant_id and c.branch_id=new.branch_id and c.last_number=new.invoice_number)
 or not exists(select 1 from app_user_branch b where b.user_id=new.owner_id and b.branch_id=new.branch_id)
 then raise exception 'Invoice source/session/totals/number mismatch' using errcode='23514';end if;
 if not exists(select 1 from business b join branch br on br.business_id=b.id join pos_cash_register r on r.tenant_id=b.id and r.branch_id=br.id and r.id=ss.register_id where b.id=new.tenant_id and br.id=new.branch_id and b.name=new.issuer::jsonb->>'businessName' and br.name=new.issuer::jsonb->>'branchName' and r.code=new.issuer::jsonb->>'registerCode' and r.name=new.issuer::jsonb->>'registerName')then raise exception 'Invoice issuer snapshot invalid' using errcode='23514';end if;
 if not exists(select 1 from branch_context c where c.tenant_id=new.tenant_id and c.branch_id=new.branch_id and c.id=ss.context_id and c.status='APPROVED' and c.version=ss.context_version and c.id::text=f->>'contextId' and c.valid_from<=new.posted_at and least(c.valid_until,c.next_review_at)>new.posted_at)then raise exception 'Invoice branch context invalid' using errcode='23514';end if;
 if not exists(select 1 from catalog_variant v join catalog_product c on c.tenant_id=v.tenant_id and c.id=v.product_id join catalog_unit u on u.tenant_id=v.tenant_id and u.id=v.base_unit_id join catalog_tracking_policy t on t.tenant_id=v.tenant_id and t.variant_id=v.id where v.tenant_id=new.tenant_id and v.id=new.variant_id and v.status='ACTIVE' and c.status='ACTIVE' and c.version=(f->'catalog'->>'productVersion')::bigint and c.id::text=f->'catalog'->>'productId' and v.base_unit_id::text=f->'catalog'->>'baseUnitId' and u.active and t.tracking_mode='NONE' and not t.expiry_required and not t.variable_weight and new.base_quantity=trunc(new.base_quantity,u.quantity_precision) and(u.fractional_allowed or new.base_quantity=trunc(new.base_quantity,0)))then raise exception 'Invoice catalog/tracking invalid' using errcode='23514';end if;
 if not exists(select 1 from catalog_readiness_bundle b join catalog_readiness_coverage c on c.tenant_id=b.tenant_id and c.id=b.coverage_id join catalog_readiness_coverage_branch cb on cb.tenant_id=c.tenant_id and cb.coverage_id=c.id and cb.branch_id=new.branch_id
 where b.tenant_id=new.tenant_id and b.product_id::text=f->'catalog'->>'productId' and b.tax_decision_id::text=f->'catalog'->>'taxDecisionId' and b.compliance_decision_id::text=f->'catalog'->>'complianceDecisionId' and b.target_version=(f->'catalog'->>'productVersion')::bigint and b.configuration_digest=f->'catalog'->>'configurationDigest' and b.issued_at<=new.posted_at and b.valid_until>new.posted_at and c.status='APPROVED' and c.valid_from<=new.posted_at and least(c.valid_until,c.next_review_at)>new.posted_at
 and not exists(select 1 from catalog_readiness_pin pin join branch_context ctx on ctx.tenant_id=pin.tenant_id and ctx.branch_id=pin.branch_id and ctx.id=pin.context_id left join tax_assignment a on a.tenant_id=pin.tenant_id and a.id=pin.tax_assignment_id left join tax_policy t on t.tenant_id=pin.tenant_id and t.id=pin.tax_policy_id left join compliance_classification x on x.tenant_id=pin.tenant_id and x.id=pin.classification_id
 where pin.tenant_id=b.tenant_id and pin.decision_id in(b.tax_decision_id,b.compliance_decision_id) and(ctx.status<>'APPROVED' or ctx.version<>pin.context_version or ctx.valid_from>new.posted_at or least(ctx.valid_until,ctx.next_review_at)<=new.posted_at or pin.valid_from>new.posted_at or pin.valid_until<=new.posted_at or(pin.kind='TAX' and(a.status<>'APPROVED' or a.version<>pin.source_version or t.status<>'APPROVED' or t.version<>pin.tax_policy_version))or(pin.kind='COMPLIANCE' and(x.status<>'APPROVED' or x.version<>pin.source_version or x.applicability<>'NOT_APPLICABLE' or x.next_review_at<=new.posted_at)))))then raise exception 'Live scoped tax/compliance readiness required' using errcode='23514';end if;
 select * into price from catalog_price_period where tenant_id=new.tenant_id and id::text=f->'catalog'->>'priceId' and variant_id=new.variant_id and unit_id::text=f->'catalog'->>'baseUnitId' and version=(f->'catalog'->>'priceVersion')::bigint and branch_id is null and tier_id='00000000-0000-0000-0000-000000000001' and valid_from<=new.posted_at and(valid_until is null or valid_until>new.posted_at);
 select t.* into tp from tax_policy t join tax_assignment a on a.tenant_id=t.tenant_id and a.policy_id=t.id where t.tenant_id=new.tenant_id and a.branch_id=new.branch_id and a.product_id::text=f->'catalog'->>'productId' and a.id::text=f->'tax'->>'assignmentId' and a.status='APPROVED' and a.version=(f->'tax'->>'assignmentVersion')::bigint and t.id::text=f->'tax'->>'policyId' and t.version=(f->'tax'->>'policyVersion')::bigint and t.status='APPROVED' and a.valid_from<=new.posted_at and a.valid_until>new.posted_at and t.valid_from<=new.posted_at and t.valid_until>new.posted_at;
 if price.id is null or tp.id is null or tp.currency_code<>'PKR' or tp.currency_scale<>2 or tp.basis<>f->'tax'->>'basis' or tp.mode<>f->'tax'->>'mode' or tp.rounding<>f->'tax'->>'rounding' or price.tax_inclusive<>(tp.basis='INCLUSIVE') or price.unit_price<>(f->'catalog'->>'unitPrice')::numeric or coalesce(tp.cash_rate,0)<>(f->'tax'->>'ratePercent')::numeric then raise exception 'Invoice price/CASH tax source mismatch' using errcode='23514';end if;
 amount:=cash_sale_round(price.unit_price*new.base_quantity,2,tp.rounding);taxamount:=case when tp.mode='DISABLED' then 0 else cash_sale_tax(amount,tp.cash_rate,tp.basis,tp.rounding)end;
 netamount:=case tp.basis when 'EXCLUSIVE' then amount else amount-taxamount end;grossamount:=case tp.basis when 'INCLUSIVE' then amount else amount+taxamount end;
 if new.net<>netamount or new.tax<>taxamount or new.gross<>grossamount then raise exception 'Invoice exact arithmetic mismatch' using errcode='23514';end if;return new;
end;$$;
create trigger cash_invoice_guard before insert on pos_cash_invoice for each row execute function guard_cash_invoice();
create function guard_inventory_sale_issue() returns trigger language plpgsql as $$ declare i pos_cash_invoice;f jsonb;begin
 select * into i from pos_cash_invoice where tenant_id=new.tenant_id and branch_id=new.branch_id and id=new.invoice_id;f:=i.facts::jsonb;
 if i.id is null or i.variant_id<>new.variant_id or i.location_id<>new.location_id or i.base_quantity<>new.base_quantity or i.owner_id<>new.actor_id or i.posted_at<>new.occurred_at or i.timezone<>new.timezone or i.business_date<>new.business_date or new.pool_id::text<>f->'stock'->>'poolId' or new.review_id::text<>f->'stock'->>'eligibilityReviewId' or new.base_unit_id::text<>f->'catalog'->>'baseUnitId'
 or not exists(select 1 from stock_pools p join inventory_balances b on b.tenant_id=p.tenant_id and b.branch_id=p.branch_id and b.pool_id=p.id and b.segment_key='UNTRACKED' join inventory_location l on l.tenant_id=p.tenant_id and l.branch_id=p.branch_id and l.id=p.location_id join inventory_eligibility_review r on r.tenant_id=p.tenant_id and r.branch_id=p.branch_id and r.pool_id=p.id and r.id=new.review_id
 where p.tenant_id=new.tenant_id and p.branch_id=new.branch_id and p.id=new.pool_id and p.base_unit_id=new.base_unit_id and p.version+1=new.stock_version and b.version+1=new.balance_version and b.on_hand-new.base_quantity=new.quantity_after and l.location_type='SELLABLE' and r.status='APPROVED' and r.version=(f->'stock'->>'eligibilityVersion')::bigint and least(r.valid_until,r.next_review_at)>new.occurred_at)
 or not exists(select 1 from catalog_stock_usage s join catalog_tracking_policy t on t.tenant_id=s.tenant_id and t.id=s.tracking_policy_id join catalog_unit u on u.tenant_id=s.tenant_id and u.id=s.base_unit_id where s.tenant_id=new.tenant_id and s.variant_id=new.variant_id and s.base_unit_id=new.base_unit_id and t.historical_used and t.version=new.tracking_version and u.version=new.unit_version)
 then raise exception 'Sale stock source/current eligibility mismatch' using errcode='23514';end if;return new;
end;$$;
create trigger inventory_sale_issue_guard before insert on inventory_sale_issue for each row execute function guard_inventory_sale_issue();
create function guard_sale_allocation() returns trigger language plpgsql as $$ declare original numeric;used numeric;begin
 select m.base_quantity into original from stock_movements m join inventory_sale_issue i on i.tenant_id=m.tenant_id and i.branch_id=m.branch_id and i.pool_id=m.pool_id where m.tenant_id=new.tenant_id and m.branch_id=new.branch_id and m.id=new.receipt_movement_id and i.id=new.issue_id and m.operation='OPENING' for update of m;
 select coalesce(sum(a.base_quantity),0) into used from inventory_sale_allocation a where a.tenant_id=new.tenant_id and a.branch_id=new.branch_id and a.receipt_movement_id=new.receipt_movement_id;
 if original is null or new.available_before<>original-used or new.base_quantity>original-used then raise exception 'Receipt remaining quantity exceeded' using errcode='23514';end if;return new;
end;$$;
create trigger inventory_sale_allocation_guard before insert on inventory_sale_allocation for each row execute function guard_sale_allocation();
create function guard_sale_cost() returns trigger language plpgsql as $$ declare q numeric;v numeric;ver bigint;expected numeric;begin
 select owned_quantity,carrying_value_pkr,version into q,v,ver from inventory_cost_pools where tenant_id=new.tenant_id and branch_id=new.branch_id and variant_id=new.variant_id for update;
 if q is null or q<=0 or new.base_quantity>q then raise exception 'Sale cost source incomplete' using errcode='23514';end if;
 expected:=case when new.base_quantity=q then v else inventory_cost_quotient(v*new.base_quantity,q)end;
 if new.quantity_before<>q or new.value_before_pkr<>v or new.issued_value_pkr<>expected or new.pool_version<>ver+1 or new.average_base_cost_pkr<>(case when new.quantity_after=0 then 0 else inventory_cost_quotient(new.carrying_value_after_pkr,new.quantity_after)end)
 or not exists(select 1 from inventory_sale_issue i where i.tenant_id=new.tenant_id and i.branch_id=new.branch_id and i.id=new.id and i.variant_id=new.variant_id and i.base_quantity=new.base_quantity)then raise exception 'Exact sale cost mismatch' using errcode='23514';end if;return new;
end;$$;
create trigger inventory_sale_cost_guard before insert on inventory_sale_cost_event for each row execute function guard_sale_cost();
create function guard_sale_cash() returns trigger language plpgsql as $$ begin
 if not exists(select 1 from pos_cash_invoice i join pos_cash_session s on s.tenant_id=i.tenant_id and s.branch_id=i.branch_id and s.id=i.session_id where i.tenant_id=new.tenant_id and i.branch_id=new.branch_id and i.id=new.invoice_id and i.session_id=new.session_id and i.owner_id=new.actor_id and i.posted_at=new.occurred_at and i.gross=new.amount and i.received_cash=new.received_cash and i.change_due=new.change_due and s.status='OPEN')then raise exception 'Sale cash capture mismatch' using errcode='23514';end if;return new;
end;$$;
create trigger sale_cash_guard before insert on pos_cash_sale_movement for each row execute function guard_sale_cash();
create function guard_sale_receipt() returns trigger language plpgsql as $$ declare r jsonb;begin
 r:=new.receipt::jsonb;if not(r ?& array['invoiceId','number','branchId','registerId','operatorId','postedAt','businessDate','timezone','currencyCode','issuer','item','variantId','baseUnitId','quantity','unitPrice','net','tax','gross','receivedCash','change','scope'])or new.digest !~ '^[0-9a-f]{64}$' then raise exception 'Complete immutable receipt required' using errcode='23514';end if;
 if not exists(select 1 from pos_cash_invoice i join pos_cash_session s on s.tenant_id=i.tenant_id and s.branch_id=i.branch_id and s.id=i.session_id where i.tenant_id=new.tenant_id and i.branch_id=new.branch_id and i.id=new.invoice_id and i.id::text=r->>'invoiceId' and i.branch_id::text=r->>'branchId' and i.display_number=r->>'number' and i.owner_id::text=r->>'operatorId' and s.register_id::text=r->>'registerId' and i.posted_at=(r->>'postedAt')::timestamptz and i.business_date=(r->>'businessDate')::date and i.timezone=r->>'timezone' and i.currency_code=r->>'currencyCode' and i.issuer::jsonb=r->'issuer' and i.labels::jsonb=r->'item' and i.variant_id::text=r->>'variantId' and i.base_quantity=(r->>'quantity')::numeric and i.net=(r->>'net')::numeric and i.tax=(r->>'tax')::numeric and i.gross=(r->>'gross')::numeric and i.received_cash=(r->>'receivedCash')::numeric and i.change_due=(r->>'change')::numeric and r->>'scope'='POSTED_CASH_SALE_RECEIPT')then raise exception 'Receipt invoice mismatch' using errcode='23514';end if;return new;
end;$$;
create trigger cash_receipt_guard before insert on pos_cash_receipt for each row execute function guard_sale_receipt();
create function complete_cash_sale() returns trigger language plpgsql as $$ declare invoice uuid;i pos_cash_invoice;iss inventory_sale_issue;begin
 if tg_table_name='pos_cash_invoice' then invoice:=new.id;elsif tg_table_name in('inventory_sale_issue','pos_cash_sale_movement','pos_cash_receipt')then invoice:=new.invoice_id;elsif tg_table_name='inventory_sale_allocation' then invoice:=new.issue_id;else invoice:=new.id;end if;
 select * into i from pos_cash_invoice where tenant_id=new.tenant_id and branch_id=new.branch_id and id=invoice;select * into iss from inventory_sale_issue where tenant_id=new.tenant_id and branch_id=new.branch_id and id=invoice;
 if i.id is null or iss.id is null or not exists(select 1 from inventory_sale_cost_event c where c.tenant_id=i.tenant_id and c.branch_id=i.branch_id and c.id=i.id)or not exists(select 1 from pos_cash_sale_movement c where c.tenant_id=i.tenant_id and c.branch_id=i.branch_id and c.id=i.id)or not exists(select 1 from pos_cash_receipt r where r.tenant_id=i.tenant_id and r.branch_id=i.branch_id and r.invoice_id=i.id)
 or i.base_quantity<>(select coalesce(sum(a.base_quantity),0) from inventory_sale_allocation a where a.tenant_id=i.tenant_id and a.branch_id=i.branch_id and a.issue_id=i.id)
 or not exists(select 1 from stock_pools p join inventory_balances b on b.tenant_id=p.tenant_id and b.branch_id=p.branch_id and b.pool_id=p.id and b.segment_key='UNTRACKED' where p.tenant_id=i.tenant_id and p.branch_id=i.branch_id and p.id=iss.pool_id and b.version=p.version and p.version=(select count(*) from inventory_movement_ledger m where m.tenant_id=p.tenant_id and m.branch_id=p.branch_id and m.pool_id=p.id) and b.on_hand=(select sum(m.base_quantity) from inventory_movement_ledger m where m.tenant_id=p.tenant_id and m.branch_id=p.branch_id and m.pool_id=p.id))
 or not exists(select 1 from inventory_cost_pools p where p.tenant_id=i.tenant_id and p.branch_id=i.branch_id and p.variant_id=i.variant_id and p.version=(select count(*) from inventory_cost_ledger e where e.tenant_id=p.tenant_id and e.branch_id=p.branch_id and e.variant_id=p.variant_id) and p.owned_quantity=(select sum(e.base_quantity) from inventory_cost_ledger e where e.tenant_id=p.tenant_id and e.branch_id=p.branch_id and e.variant_id=p.variant_id) and p.carrying_value_pkr=(select sum(e.accepted_value_pkr) from inventory_cost_ledger e where e.tenant_id=p.tenant_id and e.branch_id=p.branch_id and e.variant_id=p.variant_id))
 or not exists(select 1 from command_receipt r where r.tenant_id=i.tenant_id and r.branch_id=i.branch_id and r.actor_id=i.owner_id and r.operation='CASH_SALE_POST' and r.source_type='CASH_PREPARATION' and r.source_id=i.preparation_id and r.source_version=0 and r.result_type='CASH_INVOICE' and r.result_id=i.id and r.result_version=0)
 or not exists(select 1 from audit_event a join outbox_event o on o.tenant_id=a.tenant_id and o.branch_id=a.branch_id and o.aggregate_id=a.id where a.tenant_id=i.tenant_id and a.branch_id=i.branch_id and a.actor_id=i.owner_id and a.target_type='POS_CASH_INVOICE' and a.target_id=i.id and a.action='CASH_SALE_POSTED' and a.correlation_id=i.id and o.event_type=a.action and o.correlation_id=i.id)
 then raise exception 'Cash sale transaction incomplete or unreconciled' using errcode='23514';end if;return null;
end;$$;
create constraint trigger invoice_complete after insert on pos_cash_invoice deferrable initially deferred for each row execute function complete_cash_sale();
create constraint trigger issue_complete after insert on inventory_sale_issue deferrable initially deferred for each row execute function complete_cash_sale();
create constraint trigger allocation_complete after insert on inventory_sale_allocation deferrable initially deferred for each row execute function complete_cash_sale();
create constraint trigger sale_cost_complete after insert on inventory_sale_cost_event deferrable initially deferred for each row execute function complete_cash_sale();
create constraint trigger sale_cash_complete after insert on pos_cash_sale_movement deferrable initially deferred for each row execute function complete_cash_sale();
create constraint trigger sale_receipt_complete after insert on pos_cash_receipt deferrable initially deferred for each row execute function complete_cash_sale();
create function guard_cash_sale_audit() returns trigger language plpgsql as $$ begin
 if new.action='CASH_SALE_POSTED' and not exists(select 1 from pos_cash_invoice i where i.tenant_id=new.tenant_id and i.branch_id=new.branch_id and i.id=new.target_id and i.id=new.correlation_id and i.owner_id=new.actor_id)then raise exception 'Cash sale audit source mismatch' using errcode='23503';end if;return new;
end;$$;
create trigger cash_sale_audit_guard before insert on audit_event for each row execute function guard_cash_sale_audit();
create function complete_invoice_counter() returns trigger language plpgsql as $$ begin
 if not exists(select 1 from pos_cash_invoice_counter c where c.tenant_id=new.tenant_id and c.branch_id=new.branch_id and c.last_number=(select coalesce(max(i.invoice_number),0) from pos_cash_invoice i where i.tenant_id=c.tenant_id and i.branch_id=c.branch_id))then raise exception 'Invoice counter mismatch' using errcode='23514';end if;return null;
end;$$;
create constraint trigger invoice_counter_complete after insert or update on pos_cash_invoice_counter deferrable initially deferred for each row execute function complete_invoice_counter();
create or replace function require_opening_cost_capture() returns trigger language plpgsql as $$
begin
  if not exists (select 1 from stock_movements m
      join inventory_opening_source s on s.tenant_id = m.tenant_id and s.branch_id = m.branch_id and s.id = m.source_id
      join inventory_cost_pools p on p.tenant_id = m.tenant_id and p.branch_id = m.branch_id and p.variant_id = m.variant_id
      where m.tenant_id = new.tenant_id and m.branch_id = new.branch_id and m.id = new.movement_id
        and m.variant_id = new.variant_id and m.base_quantity = new.base_quantity and s.total_cost_pkr = new.accepted_value_pkr
        and new.quantity_after = p.owned_quantity + new.base_quantity
        and new.carrying_value_after_pkr = p.carrying_value_pkr + new.accepted_value_pkr and new.pool_version = p.version + 1)
      or new.average_base_cost_pkr <> inventory_cost_quotient(new.carrying_value_after_pkr,new.quantity_after) then
    raise exception 'Opening cost source mismatch' using errcode = '23514';
  end if;
  return new;
end;
$$;
