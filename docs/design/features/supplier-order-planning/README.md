# Supplier order planning backend design

> **Core-first delivery priority (8 December 2026):** C4 manual reviewed demand; E1 history/threshold planning after reliable stock and sales. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

Requirements: [supplier order planning](../../../features/supplier-order-planning/README.md). Inherits [shared architecture](../../architecture.md) and uses [sourcing demand ownership](../supplier-sourcing/README.md).

## Review contract completion

[Business reads](../../contracts/business-reads.md#supplier-order-planning) completes proposed plan inbox, immutable revisions/lines/sources, material-change diffs, reuse candidates, conversion mappings, calculation and export job DTOs. Preserve existing plan detail/source routes and command results; these specifications do not assert implementation. Child reads pin revision/hash/cursor and include zero/blocked rows, not only selected positive lines.

- Existing `POST /supplier-order-plans/{id}/calculate` additionally returns `{jobId,operationId,inputRevision}` with `202`; `GET /supplier-order-plans/{id}/calculation-jobs/{jobId}` exposes frozen snapshot, algorithm version, result revision, progress and safe failure code. Failed/cancelled calculations do not replace the last completed revision or make it newly reviewable.
- Add `POST /supplier-order-plans/{id}/calculation-jobs/{jobId}/cancel` with `{reason}`, `If-Match`, operation/idempotency headers → `{state:CANCELLED}` when not published, or `409 JOB_ALREADY_COMPLETED`. Worker cancellation fences publication; no partial calculation becomes READY.
- Existing export create accepts `{revision,format:CSV|PDF,purpose,fields?}` → `202 {jobId,operationId,status:QUEUED}`; added list/detail/download reads use private `ExportJob` and fixed source hash. Add `POST /supplier-order-plans/{id}/exports/{jobId}/cancel` with `{reason?}` → terminal cancellation or completed-state conflict. It is an internal labeled preview, never a supplier order transmission.
- Existing line PUT requires `If-Match` and explicit selected quantity/mode inputs; changing mode replaces inputs and invalidates review. Review hash binds selected line IDs, source manifest, calculation version, override reasons and surplus approval references. `GET .../changes?fromRevision&toRevision` explains material differences; `GET .../demand-candidates?lineId&revision` returns source/version/reusable quantity, never guesses reuse from an aggregate balance.
- Register `planning.calculate`, `planning.export`, `planning.convert` against plan/reviewed revision under [operations](../../contracts/operation-recovery.md), distinguishing selected scope in owner source-action uniqueness. Existing commands carry `Operation-Id` and `Idempotency-Key: commandKey`. Workers record operation result and immutable result revision/job atomically with publication; conversion records demand/allocation/PO mapping and success in the same local transaction. `/operations` discovery and conversion reads recover lost IDs; never convert again merely because polling failed.

Requirements alignment: deterministic four-mode calculations, source reproducibility and shared demand reuse remain unchanged. [Sales order fulfillment](../sales-order-fulfillment/README.md) supplies authoritative commitments/unreserved obligations; planner must not infer them from held carts or count them twice. Acceptance: the 330−30 example still yields raw100, rounded108, surplus8 after job restart; history pages and CSV retain the same source hash. Change the offer during review and conversion returns `PLAN_STALE`; a lost successful conversion response reloads the original POs rather than creating a second requirement.

## Boundary and services

Implement `SupplierPlanService`, `SalesHistoryReader`, `PlanningSnapshotService`, `OrderQuantityCalculator`, `PlanReviewService` and `PlanConversionService` in procurement. This is deterministic reviewed purchasing, not AI. It owns plan revisions and explanation evidence, never stock, sales history, supplier eligibility or a second PO/demand ledger.

Inputs come from sourcing coverage/offers, POS posted quantity events (or verified historical import records), availability/inbound/commitment queries and versioned replenishment policies. Output is linked existing/new demand and draft POs for the selected supplier only. Approval/issue/receipt stay purchasing responsibilities.

## Persistent schema

| Table | Fields and constraints |
| --- | --- |
| `supplier_order_plans` | tenant, supplier, branch/location, neededBy, history bounds/timezone, coverage days/horizon, current revision, state, creator/reviewer/version |
| `supplier_order_plan_revisions` | plan/revision, calculatedAt, algorithmVersion, source watermark/hash, completeness, input/output digest, reviewedBy/At; unique plan/revision; immutable once calculated |
| `supplier_order_plan_lines` | revision/variant, mode, sold/returned/netQty/dayCount/rate/forecast, thresholds/safety/manual input, S/C/I/D, rawQty, selectedQty, pack factor/offer revisions, roundedQty/surplus, warning/blocked reason, override evidence |
| `supplier_plan_source_refs` | revision/line, source type/id/version/role, included base quantity or exclusion; immutable reproducibility evidence |
| `supplier_plan_conversions` | plan/revision/line, demand/allocation/PO-line refs, command/generation key, quantity; unique conversion of a reviewed line/revision |

Each line has exactly one calculation mode: `PAST_MONTH_SALES`, `MIN_TARGET`, `REQUIRED_STOCK_LEVEL`, `EXACT_PURCHASE_QTY`. Mode changes create a new revision replacing old calculation inputs. Positive conversion requires selected nonblocked lines and approved surplus. Index plan supplier/location/state/calculatedAt; lines on revision/variant; sources on source type/id; generated demand/PO references for reconciliation.

Source references must resolve to immutable source events/revisions, not mutable report totals. Large history datasets may use a retained source manifest with checksum, cutoff and algorithm version. Retention must preserve reproducibility through the review/audit window.

## API contracts

All routes use `/api/v1`, verified branch access, `Idempotency-Key` for commands and revision/`If-Match` guards.

| Method/path | Request -> result |
| --- | --- |
| `POST /supplier-order-plans` | supplierId, locationId, neededBy, filters, default mode and range/coverage inputs -> draft plan ID/version |
| `PUT /supplier-order-plans/{id}/lines/{lineId}` | mode-specific input or manual selectedQty/reason -> new draft revision, prior review invalidated |
| `POST /supplier-order-plans/{id}/calculate` | expected revision, range option, coverage/safety -> `202` calculation job ID |
| `GET /supplier-order-plans/{id}` | -> current revision/state, quantities, completeness, zero/blocked candidates and warnings |
| `GET /supplier-order-plans/{id}/revisions/{revision}/sources` | line/cursor -> authorized reproducible source/exclusion evidence |
| `POST /supplier-order-plans/{id}/review` | revision/hash, selected line IDs, override reasons, surplus approval refs -> reviewed immutable revision |
| `POST /supplier-order-plans/{id}/convert` | reviewed revision, selected line IDs, reuse-demand choices -> linked demand/allocations and draft PO IDs |
| `POST /supplier-order-plans/{id}/cancel` | version/reason -> cancellation result; delegates release of only unfulfilled cancellable allocations |
| `POST /supplier-order-plans/{id}/exports` | reviewed/draft revision, allowed format -> private export job; clearly not an issued PO |

Example creation payload:

```json
{
  "supplierId": "uuid", "locationId": "uuid", "neededBy": "2026-10-15",
  "mode": "PAST_MONTH_SALES", "history": {"kind": "PREVIOUS_COMPLETE_MONTH"},
  "coverageDays": 15, "safetyBaseQty": "20.000000"
}
```

Response calculation fields include explicit `historyStart`, `historyEnd`, `calendarDays`, `baseUnit`, `rawSuggestedBaseQty`, `roundedPurchaseQty`, `roundedBaseQty`, `surplusBaseQty`, `sourceCompleteness` and reason codes. Unknown data is null with a reason, never numeric zero.

Errors: `HISTORY_INCOMPLETE`, `HISTORY_CONVERSION_UNKNOWN`, `PLAN_STALE`, `SUPPLIER_NOT_ELIGIBLE`, `PLANNING_SCOPE_CONFLICT`, `SURPLUS_UNAPPROVED`, `SOURCE_ALREADY_CONVERTED`, `MODE_INPUT_INVALID`.

## Historical source contract

Default is previous complete calendar month in branch timezone; on 30 September use 1–31 August. Explicit completed-month/range and rolling 30 complete days are different choices. Convert inclusive local date range into half-open UTC bounds using branch timezone and captured business dates. Include every calendar day, not only store-opening/selling days; display leap-day count.

Aggregate posted completed sale base quantities minus posted return base quantities by selling/fulfillment location and variant. Use each event's business date and its captured unit factor; never join current product conversion to historical quantities. Returns posted in range count even when original sale predates it. Udhar sale counts at posting, not collection. Exclude held/voided/cancelled sales, purchases, transfers, adjustments and non-stock items. Payment callbacks cannot create new sales history rows.

History includes sales of the selected supplier's currently eligible products regardless of the supplier that originally delivered them. Verified historical migration feeds use unique legacy transaction/line/event keys and do not post revenue/stock again. Opening balances are never sales history. Missing periods/unmapped rows/unknown conversions block automatic history mode; a reviewed switch to manual/threshold is allowed. Genuine zero sales is valid; negative net history is retained for explanation.

## Calculation pipeline

Take one consistent source snapshot with cutoff, availability roles, source versions and eligibility/offer revisions. For long jobs, freeze the input manifest before computing; do not page through changing totals under unrelated snapshots. `netSold = sold-returned`, `dailyRate = max(0,netSold)/calendarDays` without intermediate rounding. `F = dailyRate*coverageDays` where coverage defaults to configured lead time plus review interval and must be positive.

Let `S=eligibleOnHand`, `C=activeCommitments`, `I=qualifyingIncoming` from every supplier/transfer within horizon, `D=unreservedDemand`; `P=S-C+I-D`. Draft procurement allocations are shown separately, never included in physical stock, incoming or customer demand.

| Mode | Raw suggested base quantity |
| --- | --- |
| Past-month sales | `max(0, max(F,C+D) + safetyQty - S - I)`; known obligations form part of baseline forecast, not additional duplicated demand |
| Minimum/target | when `P <= minimum`, `max(0,target-P)` else zero; target >= minimum >= 0 and already includes safety |
| Required stock level | `max(0,requiredLevel-P)`; target must be nonnegative |
| Exact purchase quantity | entered positive additional quantity; show stock/incoming but do not subtract again; distinct-demand overlap warning/approval required |

Apply `PurchaseQuantityRounder` only for positive quantities using supplier-specific conversion/MOQ/multiple/precision. Retain raw, rounded and surplus separately. Variable-weight estimates remain estimates until receipt. Needed-by earlier than achievable lead time is an exception, not a promise; missing terms and expired quotes block conversion/approval. Warn on stockouts, promotions, return spikes, stale supply and expiry risk; never invent lost demand.

## Review and conversion concurrency

Plan lifecycle: `DRAFT -> CALCULATING -> READY -> REVIEWED -> CONVERTED`; failed calculation returns a recoverable job error, editing/refresh produces a new `READY` revision, cancellation preserves history. Selected subset becomes the converted scope; subsequent purchases require a new reviewed revision linked to existing conversion records, not replay of old unselected rows.

Conversion executes under common sorted tenant/location/variant procurement scope locks across all suppliers/modes. Revalidate current history completeness, eligible supplier membership, quantities, policy/conversion/offer revisions and existing demand allocations. A materially changed input produces `PLAN_STALE`; refresh and renewed approval are mandatory. Reuse existing shared demand or require an explicit distinct additional requirement. Never rely on plan ID uniqueness alone to prevent two supplier plans buying the same stock deficit.

Within one transaction, create/reuse demand through sourcing, attach allocations, generate draft POs for this supplier/location/compatible terms, persist conversion links, audit and outbox. Unique reviewed-revision key returns original mapping on retry. Draft PO allocations already consume procurement demand; drafts still are not incoming stock. No source stock/payable/provider write occurs. PO approval repeats material source/eligibility validation even after successful conversion.

Cancellation delegates to sourcing/purchasing: received quantities remain fulfilled; only permitted unfulfilled allocations release once. Replacement/reopening requires an explicitly linked new requirement and cannot coexist with duplicate replacement demand. Never silently reroute an ineligible selected supplier to another supplier.

## Jobs, access and events

Calculation workers use leases and record algorithm version, snapshot checksum and row errors. Restart reproduces the same revision or marks it failed/stale; a new calculation is not an overwrite. Exports reuse the authorized revision and mask confidential costs without export/cost permission. Audit calculation, exclusions, overrides, review and conversion.

Buyers operate assigned branches; inventory managers own thresholds; purchasing approvers control commitments, surplus and distinct additional-demand exceptions. Supplier-facing dispatch includes only issued PO data, never sales/customer history or competing offers. Publish `SupplierPlanCalculated`, `SupplierPlanReviewed`, `SupplierPlanConverted` with IDs/revisions; downstream reports are asynchronous, procurement allocation protection is synchronous.

## Backend verification scenarios

- 330 sold minus 30 returns over 30 days, coverage 15 -> F150; S40/C10/I30/D5/safety20 -> raw100, carton12 -> 9 cartons/108/surplus8 requiring approval.
- Minimum20/target80: projected15 ->65, projected20 ->60, projected21 ->0. Other-supplier inbound lifting projection above threshold prevents extra purchase.
- Required100/projected35 ->65 versus exact100 ->100; required25kg/projected7.5kg ->17.5kg, fixed5kg bags ->20kg with surplus2.5.
- Previous month versus rolling30, February/leap year, negative return-only month, zero history versus missing history and captured historical packs behave distinctly.
- Supplier A candidates honor company rules/exclusions; sales sourced originally from B still count; inactive/missing terms block conversion.
- Concurrent plans A/B and threshold/manual modes cannot duplicate one deficit; same revision retry yields original POs, intentional additional order requires explicit approval.
- Receipt/quote/eligibility changes invalidate review at conversion/PO approval; drafts/exports never change stock/AP or dispatch an order.