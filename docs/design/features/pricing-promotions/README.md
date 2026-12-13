# Pricing and promotions — backend design

> **Core-first delivery priority (8 December 2026):** C1/C2 base pricing and required basic discount/tax snapshots; E1 advanced campaigns; P1 screen refinements. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../features/pricing-promotions/README.md) · [Frontend](../../frontend/features/pricing-promotions/README.md) · [Architecture](../../architecture.md)

## Boundary and components
- Proposed Phase-2 optional module in the shared modular monolith; core catalog schedules remain product-management-owned.
- `PromotionRuleService` owns versioned rules; `PromotionEvaluator` produces pure deterministic candidates and explanations.
- `CatalogPricePort` resolves branch/default, tier, effective schedule and unit basis; do not introduce a second editable price table.
- `PromotionRedemptionPort` joins POS posting to claim usage/budget and freeze allocation in the same database transaction.
- POS remains owner of payable, tax, sales, tenders/refunds/cash; credit owns AR, purchase AP, inventory stock/reservations/MWA and batch safety.
- Accounting receives asynchronous Phase-2 source facts; promotion events never write a parallel financial ledger.
- Money is `NUMERIC(19,2)`, quantities `NUMERIC(20,6)`, intermediates `NUMERIC(24,8)`; JSON uses decimal strings and ISO-8601 instants.

## Storage and invariants
- Tenant-aware composite keys/FKs apply throughout; branch sets are validated against actor scope on every read/write.
- `promotion(id,tenant_id,name,state,current_revision,version)` holds identity, not a mutable historical benefit.
- `promotion_revision(id,promotion_id,revision,rule_json,rule_hash,valid_from,valid_to,timezone,approver_id)` is immutable after approval.
- `promotion_scope(revision_id,branch_id,variant_id?,tier_id?,exclusion)` represents approved inclusion/exclusion predicates.
- `promotion_coupon(id,revision_id,code_digest,customer_id?,max_uses,max_per_customer,version)` has tenant-scoped normalized-code uniqueness.
- `promotion_budget_guard(revision_id,cap_amount,consumed_amount,version)` and usage guards serialize bounded redemption.
- `promotion_redemption(id,revision_id,coupon_id?,invoice_id,source_operation,benefit_amount,status)` is unique by source/revision.
- `promotion_allocation(redemption_id,invoice_line_id,unit_slice,base_qty,discount,tax_basis,residual_rank)` stores frozen deterministic return basis.
- `promotion_transition` and `promotion_approval` retain actor, reason, before/after state, revision hash and operation reference.
- Index tenant/branch/state/validFrom/ID for lists and tenant/invoice for return lookup; never store PAN or raw provider payloads here.

## HTTP conventions and reads
- All paths below start `/api/v1`; session supplies tenant, and [browser session](../../contracts/browser-session.md) supplies cookie/CSRF behavior.
- Draft/detail responses include `ETag`; mutable writes require `If-Match` (`428` missing, `412 VERSION_CONFLICT` stale).
- Reads follow [read models](../../contracts/read-models.md): bounded cursor pages, authorized fields, `asOf`, source version and freshness metadata.
- All collection/history DTO sketches below extend `Page<T> = {items:T[],nextCursor:string|null,asOf:timestamp,sourceWatermark?:string,completeness:COMPLETE|LAGGING|PARTIAL}`; abbreviated fields never replace this envelope. Collections accept `cursor`/`limit` (50 default, 200 maximum), use stable ID-tiebroken sorting and return `400 CURSOR_INVALID` for invalid cursors.
- Detail DTO sketches extend shared `Detail<T>` with `id,version,state,allowedActions` and matching `ETag`; feature capabilities are additional metadata, not a substitute. Async status DTOs extend the shared job schema, including `operationId` as a job reference rather than an Operation response field.
- `GET /pricing/promotions?branchId=&state=&effectiveAt=&cursor=` -> `{items:[id,name,state,revision,validFrom,validTo],nextCursor,asOf}`.
- `GET /pricing/promotions/{id}` -> `{id,state,version,revision,rule,approval,capabilities}`; redact budget/coupon administration fields without grants.
- `GET /pricing/promotions/{id}/history?cursor=` -> `{items:[revision,actorId,action,reason,occurredAt,operationId],nextCursor}`.
- `GET /pricing/promotions/{id}/redemptions?branchId=&cursor=` -> `{items:[invoiceId,occurredAt,benefitAmount,reversedAmount],nextCursor}` for auditors.
- `GET /pricing/promotions/{id}/coupons?cursor=` -> `{items:[couponId,maskedCode,customerRef?,maxUses,usedCount,state,version],nextCursor}` under coupon-administration permission; never list raw codes to cashiers.
- `GET /pricing/schedules?branchId=&variantId=&unitId=&tierId=&effectiveAt=&cursor=` delegates catalog reads -> `Page<{catalogEntryId,version,price,taxInclusive,validFrom,validTo}>`.
- `GET /pricing/evaluations/{id}` -> `{evaluationId,basketHash,expiresAt,catalogVersions,ruleVersions,lines,totals,explanations}` within actor/branch scope.

## Commands and DTOs
- `POST /pricing/promotions` `{name,branchIds,rule,validFrom,validTo,timezone}` -> `201 {id,state:DRAFT,revision,version}`.
- `PATCH /pricing/promotions/{id}` `{name?,rule?,validFrom?,validTo?,branchIds?}` -> `{id,revision,version,approvalInvalidated}`; used revisions require amendment.
- `POST /pricing/promotions/{id}/revisions` `{basedOnRevision,changes,reason}` -> `201 {revision,state:DRAFT,version}` without altering active revision.
- Rule DTO: `{kind,priority,stackingGroup,exclusive,basis,eligibleVariantIds,excludedVariantIds,tierIds,quantityBreaks:[minBaseQty,mode,value],bundleComponents:[groupId,baseQty],benefit:{type,value,maxAmount},budgetCap?,maxUses?,couponPolicy?}`.
- `POST /pricing/promotions/{id}/submit` `{revision,ruleHash}` -> `{state:IN_REVIEW,version}`.
- `POST /pricing/promotions/{id}/approve` `{revision,ruleHash,reason}` -> `{approvalId,state:APPROVED,version}`; approver must satisfy separation policy.
- `POST /pricing/promotions/{id}/publish` `{revision,approvalId}` -> `{state:SCHEDULED|ACTIVE,version}`; revalidate overlaps and policy versions.
- `POST /pricing/promotions/{id}/suspend` `{revision,reason}` -> `{state:SUSPENDED,version}`; `/resume` `{revision,approvalId,reason}` revalidates remaining interval.
- `POST /pricing/promotions/{id}/coupons` `{revision,code,customerId?,maxUses,maxPerCustomer}` -> `201 {couponId,maskedCode,version}` under coupon-admin permission.
- `POST /pricing/evaluations` `{branchId,cartId?,cartVersion?,customerId?,lines:[lineId,variantId,unitId,quantity],couponCodes}` -> `{evaluationId,basketHash,expiresAt,lines:[basePrice,discount,tax,net,allocations],totals,explanations}`.
- Evaluation is a non-reserving preview; server supplies effective instant and tier, ignoring untrusted client price/tier assertions.
- Existing `POST /pos/carts/{id}/prepare-checkout` binds evaluation/rule versions into checkout hash; `POST /pos/carts/{id}/post` performs final redemption via owner port.
- `PromotionRedemptionPort.claim` accepts `{invoiceId,operationId,basketHash,revisionRefs,allocationPlan}` and returns immutable redemption/allocation IDs.
- POS returns call `originalAllocationForReturn(invoiceLineId,baseQty,priorReturns)`; the pricing module exposes no independent refund command.

## Evaluation and transaction rules
- Select exact catalog branch/default/unit/tier interval, then quantity break, automatic line/bundle rules, coupon and permitted manual discount.
- Same-scope schedule overlap is a catalog constraint; publication validates references without duplicating catalog writes.
- Evaluate exclusivity by priority, benefit and stable ID; exclusions win, consumed component units cannot be reused without explicit stacking permission.
- Apply fixed benefits only to eligible value; clamp by approved caps and reject policies that can yield negative net lines.
- Allocate order/bundle benefit proportionally to qualifying value; largest remainder uses stable line/unit rank and preserves exact total paise.
- Prepare captures versions and expiring hash, not stock/coupon guarantees; recheck current time, customer tier and suspension at posting.
- Follow shared lock order: safety/branch/policy and credit gates, deterministic document/promotion guards, shift, then inventory cost/pool/reservation guards.
- POS owns the outer transaction; claim coupon/budget, insert invoice/frozen allocations, stock/MWA, tender/cash/AR, audit/outbox and operation result atomically.
- No `REQUIRES_NEW`; failing stock, regulatory or credit checks rolls back redemption with the sale.
- Refunds serialize using POS original-line guards; proportional cumulative entitlement yields a final residual only once and cannot exceed sold base quantity/net.
- Return does not restore coupon usage unless the captured rule permits an explicit full-return reversal; uniqueness ties reversal to original redemption.

## States, operation recovery and errors
- Rule lifecycle is `DRAFT -> IN_REVIEW -> APPROVED -> SCHEDULED -> ACTIVE -> ENDED`; `SUSPENDED` disallows new use, history remains immutable.
- Register `POST /operations` with a stable registration `Idempotency-Key` and `{operationType,sourceType,sourceId,sourceVersion,branchId?}` -> `201 Operation`; see [operation recovery](../../contracts/operation-recovery.md). Retry uncertain registration only with its original key or discover by source/action.
- `Operation` uses `id,operationType,sourceType,sourceId,sourceVersion,branchId?,state,commandKey,createdAt,updatedAt,version,result?{resourceType,resourceId,resourceVersion},safeErrorCode?,nextCheckAt?,allowedActions[]`; there is no `operationId` response field.
- Stable client source UUID with `sourceVersion:0` is allowed only for allowlisted draft/resource creation: check create permission and scope and register UUID uniqueness. Registration has no business side effects; publication/redemption and other financial posts require the actual persisted owner draft/review and its current revision.
- Bind domain `Operation-Id: Operation.id` and `Idempotency-Key: Operation.commandKey`, plus applicable `If-Match`; canonical payload hashing rejects changed-body reuse and final result commits with business writes.
- Scoped `GET /operations?branchId=&sourceType=&sourceId=&cursor=` returns shared `Page<Operation>`; `GET /operations/{id}` returns `Operation` from authoritative storage and reauthorizes result reads.
- States follow `PREPARED -> RUNNING -> SUCCEEDED|FAILED|RECONCILING`, `RECONCILING -> SUCCEEDED|FAILED`, `PREPARED -> CANCELLED`; terminal results are immutable. `FAILED` requires owner-proven absence of a successful effect needing reconciliation, never a timeout; provider uncertainty stays in POS/outbox recovery without fresh keys.
- Shared problem envelope `{type,status,code,title,correlationId,fieldErrors}`: `401/403` authentication/grant, `404` inaccessible resource, `409 IDEMPOTENCY_PAYLOAD_MISMATCH|OPERATION_BINDING_MISMATCH|SOURCE_OPERATION_ACTIVE`; no feature-specific `message`/`retryable` envelope.
- `409 PRICE_CHANGED|COUPON_EXHAUSTED|PROMOTION_SUSPENDED|APPROVAL_STALE` requires refresh; `422 INVALID_THRESHOLD|INVALID_STACKING|UNKNOWN_COUPON|INVALID_UNIT` highlights the rule/input.
- `503 DEPENDENCY_UNAVAILABLE` cannot imply a sale failed; recover operation state before offering any new attempt.

## Security, events and verification
- Enforce branch-scoped view/draft/approve/publish/suspend/audit grants, independent approvals, and separate coupon/cost/export capabilities.
- `PromotionPublished`, `PromotionSuspended`, `PromotionRedeemed` and reversal facts use same-transaction outbox and consumer inbox deduplication; they never repost sales.
- Test deterministic schedule boundaries, tier changes, kg/pack thresholds, exclusivity ties, bundle unit reuse and residual-paise allocation.
- Test concurrent last-coupon/budget use, suspend-versus-post, failed stock rollback, duplicate operation and changed-payload rejection using PostgreSQL transactions.
- Test repeated partial returns after campaign edits, full-return coupon policy, forged branch/tier, cost masking and operation reload after lost response.
- External provider capture/refund recovery tests remain POS/settlement-owned; activation requires [pilot acceptance](../../pilot-acceptance.md) evidence, not just evaluator unit tests.