# Credit management — backend implementation design

> **Core-first delivery priority (8 December 2026):** C5 authorized credit, AR, collections, allocations and statements. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../features/credit-management/README.md) · [Shared architecture](../../architecture.md)

The [owner handoff contracts](../../contracts/owner-handoffs.md) define source-unique fee/dispute effects and settlement reads for credit-owned collections. A provider chargeback never silently reopens customer AR; an authorized linked credit adjustment is a distinct economic action. Orders consume their own commitments on invoice posting, not a second receivable.

## Review contract completion

[Business reads](../../contracts/business-reads.md#credit-management) defines proposed account directory, policy/history, open invoice, receipt/allocation, adjustment/override, reconciliation and statement/export DTOs. Existing routes remain; no endpoint is asserted deployed. Statement pages pin both effective `asOf` and recorded-through cutoff with snapshot-wide totals. Receipt create remains the posting command, not an undocumented draft/post split.

| Additional command under `/api/v1` | Request → result |
| --- | --- |
| `POST /credit/collection-intents` | existing receipt inputs `{customerId,branchId,amountPkr,channel,reference,businessDate,drawerSessionId?,allocations}` → `201 {id,version,state:DRAFT}`; no collection/exposure effect |
| `PATCH /credit/collection-intents/{id}` | draft inputs/reason with `If-Match` → new version; deny edits while registered action is active/uncertain |
| `POST /credit/merge-reconciliations` | `{mergeId,sourceCustomerId,targetCustomerId,expectedSourceVersion,expectedTargetVersion,policyDecision,reason}` → `201 {id,version,state:REVIEW,exposureSnapshot,conflicts,expiresAt}`; locks/read snapshot from credit, not browser totals |
| `PATCH /credit/merge-reconciliations/{id}` | `{policyDecision,reason}` with `If-Match` → new review/version; invalidates approval |
| `POST /credit/merge-reconciliations/{id}/approve` | `{expectedVersion,sourceVersions,approvalId}` → `{id,version,state:APPROVED,expiresAt}`; finance authority independent of customer merge role |
| `POST /credit/exports` | `{reportType:STATEMENT\|AGING,customerId?,branchIds,from?,asOf,recordedThrough?,snapshotId?,format:CSV\|PDF,purpose}` → `202 {jobId,operationId,status:QUEUED}`; snapshot/query must match |

Existing policy creation additionally requires current account `If-Match` and returns new account/policy versions; it appends an effective policy rather than overwriting invoice terms. Existing draft adjustment PATCH remains versioned. Existing `POST /credit/receipts` accepts additive `intentId,expectedVersion`; the registered browser flow requires intent source. Accepted cash posts receipt/AR/allocation/POS funding and operation result atomically; electronic requests may return additive `202 {id,operationId,state:PENDING_VERIFICATION}` without releasing exposure before verified funds. A provider timeout maps to operation `RECONCILING`, not a posted receipt or proven failure. New reads expose both domain and provider/operation state.

Register `credit.collection-post` against collection intent, `credit.receipt-allocate`/`credit.receipt-reverse` against receipt revision, `credit.adjustment-approve` against submitted adjustment, and `credit.statement-export` against a frozen statement snapshot using [operations](../../contracts/operation-recovery.md). Commands carry `Operation-Id` plus `Idempotency-Key: commandKey`. Callback inbox/provider outbox and original reference enforce one effect; no new receipt reference/key until an unknown outcome is resolved. Operator recovery uses `/operations` and strong receipt detail, not aging projection absence.

Requirements alignment: collections/aging derive from immutable AR and allocations; [sales order fulfillment](../sales-order-fulfillment/README.md) consumes/replaces its own credit commitment rather than creating duplicate pending exposure. [Payment settlement](../payment-settlement/README.md) owns provider settlement/fees, not another AR collection. Acceptance: collect1200 against1000, lose response, discover the same receipt with allocated1000/unapplied200, and reverse once to restore1000 invoice debt. Approving a merge reconciliation then changing a commitment invalidates consumption; customer merge cannot silently sum limits or forgive balances.

## Ownership and components
- Runtime follows the shared architecture baseline for Java and Spring versions; Spring Boot modular monolith, PostgreSQL and Flyway; module/package `com.pos.credit` owns customer AR, credit policy, allocations and exposure.
- Customer owns identity/consent/loyalty, POS owns invoices/returns and phase-1 cash sessions, purchasing owns AP, accounting owns phase-2 balanced GL only.
- `api.CreditController`, `ReceiptController`, `StatementController` delegate to `application.CreditAuthorizationService`, `ReceivableService`, `CollectionService`, `AllocationService`, `AdjustmentService`.
- `domain.CreditPolicy`, `Exposure`, `ReceivableEntry`, `Allocation`, `CreditOverride` encode business rules; `infrastructure.jdbc` owns tables, migrations and locks.
- Public application interfaces: `AuthorizeCredit`, `PostInvoiceReceivable`, `ApplyReturnCredit`, `RecordCollection`, `CustomerCreditRead`, `ReconcileCustomerMerge`.
- POS calls credit application interfaces inside its transaction, alongside inventory sale/reservation work; an asynchronous event cannot safely enforce a checkout limit.
- This is trade credit, not lending: no interest, finance charges or invented legal rules. Due-date/holiday policy is merchant configured and versioned.

## Tables and invariants
- UUID IDs and `tenant_id` on every table; tenant-qualified FKs and `(tenant_id,id)` uniqueness prohibit cross-tenant customer, invoice or allocation references.
- All financial entries carry originating `branch_id`; merchant-wide policy is an explicit scope. Amounts `NUMERIC(19,2)` PKR; intermediates `NUMERIC(24,8)`, source quantities `NUMERIC(20,6)`.
- `credit_account(id,customer_id,canonical_group_id,status,policy_version,version)` has unique `(tenant_id,customer_id)`; no balance column editable through APIs.
- `credit_policy(id,account_id,scope_kind,branch_id,limit_pkr,terms_days,due_rule,overdue_rule,effective_from,effective_to,approved_by)` checks limit >= 0 and nonoverlapping effective scope ranges.
- Default limit is merchant-wide across all branches; explicit branch limits are additional sublimits, not independent ways to spend the merchant limit again.
- `credit_exposure_guard(id,canonical_group_id,currency,version)` is a stable lock row unique `(tenant_id,canonical_group_id,currency)`; optional stored totals are transactional caches of ledger/commitments.
- `credit_commitment(id,account_id,branch_id,order_id,amount_pkr,status,expires_at,version)` is unique `(tenant_id,order_id)`; active statuses consume exposure.
- `receivable_entry(id,account_id,customer_id,branch_id,kind,signed_amount_pkr,business_date,recorded_at,due_date,source_type,source_id,posting_kind,reversal_of_id,actor_id,approval_id,reason)` is append-only.
- Unique `(tenant_id,source_type,source_id,posting_kind)` prevents duplicate invoice/receipt/return effects; journal source identity is shared with originating economic operation.
- Invoice entries are positive; receipts/credit notes reduce account net balance, but only allocations reduce an individual invoice's outstanding.
- `allocation(id,source_entry_id,invoice_entry_id,amount_pkr,effective_date,recorded_at,reversal_of_id,actor_id)` has positive amount; reversals are new linked rows, never destructive edits.
- A full allocation reversal has unique `(tenant_id,reversal_of_id)` when nonnull; partial undo is represented by reversing the original allocation then creating explicit replacement allocations.
- `collection(id,branch_id,account_id,receipt_number,channel,amount_pkr,provider,external_ref,status,funding_source_id,business_date,version)` is unique tenant/branch/receipt number.
- Partial unique `(tenant_id,provider,external_ref)` dedupes provider notifications; conflicting amount/customer payload is quarantined rather than applied.
- `credit_override(id,account_id,branch_id,order_id,allowed_exposure_pkr,reason,expires_at,requested_by,approved_by,consumed_at)` is bound to one order and policy context.
- `credit_adjustment(id,account_id,branch_id,kind,amount_pkr,target_invoice_id,reason,status,created_by,approved_by,entry_id,version)` stages write-offs and manual corrections.
- `merge_reconciliation(id,source_account_id,target_account_id,exposure_snapshot,policy_decision,approved_by,consumed_at,version)` retains financial provenance across customer merges.
- Index entries `(tenant_id,account_id,business_date,id)`, `(tenant_id,branch_id,due_date,id)` and allocations by both source and target.
- Index active commitments on `(tenant_id,account_id,status,expires_at)`; job claims use `(tenant_id,next_attempt_at)` where relevant.
- `command_receipt`, `outbox`, `consumer_inbox`, `credit_audit` carry tenant; unique inbox `(tenant_id,consumer,event_id)` and command `(tenant_id,operation,key)`.

## REST contracts
- All paths use `/api/v1`; authenticated tenant is authoritative and submitted tenant IDs are rejected. Branch/customer scope is checked before returning balances or idempotent responses.
- Money is decimal strings; ISO dates are branch business dates. Draft edits require `If-Match` (`428` absent, `412` stale); commands require `Idempotency-Key` with stored canonical request hash.
- Same tenant/operation/key and body returns original status/body, different body/target returns 409 `IDEMPOTENCY_CONFLICT`.
- `GET /credit/customers/{customerId}` → `{accountId,status,policyVersion,limitPkr,postedUnpaidPkr,committedPkr,availablePkr,unappliedPkr,scope,asOf}`; limited branch viewers cannot infer unauthorized balances.
- `POST /credit/customers/{customerId}/policies` takes `{limitPkr,termsDays?,dueRule?,overdueRule,scope,branchIds?,effectiveFrom,reason,approvalId}` → 201 `{policyId,version,status}`.
- `POST /credit/customers/{customerId}/holds` takes `{reason,effectiveAt}` → `{status:HELD}`; `POST .../release-hold` takes `{reason,approvalId}` → `{status:ENABLED}`.
- `POST /credit/authorizations` takes `{orderId,customerId,branchId,creditAmountPkr,expectedPolicyVersion,overrideId?}` → 201 `{commitmentId,expiresAt,availablePkr}` or 422 `CREDIT_LIMIT_EXCEEDED`/`OVERDUE_BLOCK`.
- Authorization is optional for prepared orders; immediate checkout may validate and post without a separate commitment. It never means an invoice has already been finalized.
- `POST /credit/authorizations/{id}/cancel` takes `{reason}` → `{status:CANCELLED}`; expiry/consumption conflicts are 409.
- `POST /credit/overrides` takes `{customerId,branchId,orderId,allowedExposurePkr,reason,expiresAt}` → 201 `{id,status:PENDING}`.
- `POST /credit/overrides/{id}/approve` takes `{approvalId}` → `{status:APPROVED,expiresAt}`; requester cannot approve.
- `POST /credit/receipts` takes `{customerId,branchId,amountPkr,channel,reference,businessDate,drawerSessionId?,allocations:[invoiceId,amountPkr]}` → 201 `{id,receiptNumber,entryId,allocatedPkr,unappliedPkr}`.
- `POST /credit/receipts/{id}/allocations` takes `{allocations:[invoiceId,amountPkr],effectiveDate}` → `{allocationIds,unappliedPkr}`; suggestions from `GET .../{id}/allocation-suggestions` are oldest-due-first, not automatic authorization.
- `POST /credit/receipts/{id}/reversals` takes `{reason,businessDate,approvalId,bankReturnRef?}` → 201 `{reversalEntryId,reversedAllocationIds,restoredExposurePkr}`.
- `POST /credit/adjustments` takes `{customerId,branchId,kind,amountPkr,targetInvoiceId?,businessDate,reason}` → 201 `{id,status:DRAFT,version}`.
- `PATCH /credit/adjustments/{id}` changes draft amount/target/reason using `If-Match`; `POST .../{id}/submit` → `{status:PENDING_APPROVAL}`.
- `POST /credit/adjustments/{id}/approve` takes `{approvalId}` → `{status:POSTED,entryId}`; `POST .../{id}/reject` takes `{reason}` → `{status:REJECTED}`.
- `GET /credit/customers/{id}/statement?asOf=&recordedThrough=&branchIds=&cursor=` → `{openingPkr,entries,closingPkr,unappliedPkr,nextCursor,cutoff}`.
- `GET /credit/aging?asOf=&branchIds=&cursor=` → `{rows:[customerId,currentPkr,days1To30Pkr,days31To60Pkr,days61To90Pkr,over90Pkr],totals,cutoff,nextCursor}`.
- Statement/export endpoints share filters and a permission-bound async job; download rechecks authorization and redacts contacts unless separately permitted.
- Structured errors `{code,message,correlationId,fieldErrors?}` use 401/403 for auth, 404 for inaccessible IDs, 409 for lifecycle/duplicate-source conflicts and 422 for cross-party/over-allocation/inactive-customer rules.

## Exposure and checkout transaction
- Exposure = positive posted invoice outstanding + active committed credit sales; unapplied customer credit is shown separately and does not free limit until explicitly allocated.
- Account net balance = signed posted entries; it can be negative for unapplied credit, while every invoice outstanding remains >= 0.
- Available credit = max(0, effective limit − exposure); policy reductions below exposure are allowed with approval but block additional credit, not rewrite debts.
- After applicable safety/branch/period/compliance gates in the shared architecture, acquire canonical exposure guard before policy/commitment/invoice locks; every invoice, receipt, return, reversal and merge writer follows this convention.
- Multi-group operations lock guards by UUID order; source coordinators acquire credit guards before inventory/POS funding locks to avoid opposite lock ordering.
- Under PostgreSQL READ COMMITTED plus row locks, recompute current exposure and overdue status after lock; a cached UI limit is advisory only.
- Checkout verifies active customer via customer application interface, branch authorization, live policy/hold and commitment expiry; deactivation and merges serialize on the same customer/group context.
- Replacing commitment with invoice removes that commitment's amount from pending exposure before adding actual credit residual; mixed tenders contribute only the on-account amount.
- POS invoice, inventory reservation/stock changes, AR entry, command receipt and source outbox commit in one database transaction through module interfaces; never `REQUIRES_NEW`.
- Any credit or stock rejection rolls everything back, including invoice finalization and commitment consumption; a retry may safely reuse the same key.
- Overrides are reasoned, short-lived, amount/order/branch-bound, consumed atomically and cannot bypass tenant scope, customer deactivation, recall, expiry or regulatory blocks.
- Commitment states `ACTIVE → CONSUMED | CANCELLED | EXPIRED`; expiration worker takes the same guard lock as checkout, so consumption and expiry cannot both succeed.

## Collections, returns and adjustments
- Receipt `DRAFT → POSTED → REVERSED` has immutable posted evidence; bank pending confirmations do not free credit until policy says funds are accepted.
- Receipt posting locks exposure and affected entries, validates totals/customer/currency, posts ledger/allocation rows and invokes POS cash movement for cash receipts in the same transaction.
- Closed drawer rejects a cash collection; bank/provider acceptance needs stable confirmation identity and a configured clearing account, not an arbitrary browser success flag.
- Overpayment remains unapplied credit. Concurrent allocators lock the receipt and invoices; source remainder and invoice outstanding are recalculated before inserting allocations.
- Allocation cannot cross legal customer accounts unless an explicit merge reconciliation authorizes their canonical financial group; historical customer IDs are never rewritten.
- Receipt reversal appends linked ledger and allocation reversals atomically, restoring original invoice exposure; downstream use of that receipt must first be unwound or reversal fails visibly.
- POS return calls `ApplyReturnCredit` within its own return/refund/stock transaction, reducing original invoice outstanding at most to zero.
- Returning a paid invoice creates unapplied credit or an authorized refund; refund consumption of credit is separately recorded, not a negative invoice outstanding.
- Write-off states `DRAFT → PENDING_APPROVAL → POSTED | REJECTED`; creator and approver differ, and posted correction uses linked reversal plus replacement.
- As-of calculations select entries and allocation/reversal facts by effective business date, optionally bounded by `recordedThrough` to reproduce a previously generated statement.
- Aging uses invoice remaining amounts at that cutoff: due today is current; 1–30, 31–60, 61–90 and >90 days are disjoint buckets. Unapplied credit appears outside aging buckets.
- Limit, hold and terms changes never mutate historical invoice due dates; explicit authorized rescheduling records a new dated decision with the old due date retained.
- Merge requires finance reconciliation of both histories, policy/limit choice, overrides and commitments; block new checkout while guards are held and never silently forgive/combine debt.

## Events, jobs and recovery
- Same-transaction outbox envelope: `eventId,tenantId,branchId,aggregateId,aggregateVersion,occurredAt,schemaVersion,correlationId`; payload includes source/economic-operation IDs, decimal totals and effective date.
- Emit `ReceivablePosted`, `CollectionPosted`, `AllocationApplied`, `CollectionReversed`, `CreditAdjusted`, `CreditPolicyChanged`; report consumers use inbox dedupe and preserve source attribution.
- Accounting consumes collections/adjustments once; POS sale revenue/AR posting already represents the invoice. Credit's invoice mirror is not a second GL posting source.
- Customer receives read-only credit status/summary; messaging asks customer consent at delivery. Transactional collection notices use separately configured policy, never promotional opt-out bypass.
- Signed provider callbacks validate signature, provider identity and amount/currency/account before dedupe; out-of-order returns wait for their referenced receipt or enter review.
- Scheduled overdue evaluation and reminders are advisory; checkout always recalculates overdue rules synchronously so worker lag cannot authorize forbidden credit.
- Rebuild exposure caches from entries/allocations/active commitments under per-group lock; surface reconciliation drift and block unsafe additional credit until repaired.
- Compare AR control totals with accounting by branch/date including opening-cutover references and documented posting lag; no automatic journal or ledger balancing write.
- Expired commitments, failed callbacks and outbox deliveries use bounded retries/dead-letter review; replay is keyed by original source, never a fresh command identity.

## Permissions, privacy and concrete tests
- Separate credit policy/limit/hold, collection, allocation, balance read, override approval, write-off preparation/approval and reversal permissions; each also requires branch/customer visibility.
- A merchant-wide exposure check may see all debts internally but returns only a safe decision to a branch cashier, not another branch's invoices/balances.
- Audit before/after exposure, reason, policy version, requester/approver and source IDs; mask bank/contact details and protect statements/export links with short expiry.
- Race two tills for the last PKR 1,000 of limit: only one PKR 700 sale succeeds, and loser leaves no invoice, AR, stock movement or consumed reservation.
- Race commitment expiry with checkout and policy hold with collection; assert deterministic locked decisions and no double pending/posted exposure.
- Post PKR 1,200 receipt against PKR 1,000 invoice, allocate twice concurrently, then bounce it; expect 200 unapplied initially and exactly 1,000 restored invoice debt after reversal.
- Return a fully paid sale and retry bank callbacks; expect no negative invoice outstanding, one credit/refund and no duplicated GL economic operation.
- Check backdated credit/reversal across statement cutoffs and each aging boundary; totals reconcile to open invoices with unapplied credit shown separately.
- Reject self-approved write-off, forged override, cross-customer allocation, stale policy edit, cross-tenant source and cross-branch statement/export download.
- Merge accounts with conflicting open credit must block until approved reconciliation; crash/retry across sale, receipt cash movement and outbox must remain atomic.
