# Inventory management backend design

Installed operator integration: [opening-stock workspace](../../contracts/opening-stock-workspace.md) at `/app/inventory` now exercises existing setup/source/review/post/read-back owners with permission gates, exact strings and original-key recovery. This is frontend integration, not a new backend stock or activation feature. Trading readiness remains pending.

Current C1 continuation: [approved opening-stock posting](../../contracts/opening-stock-posting.md) adds immutable source-unique movements, exact balances, branch cost pools/events, catalog historical pins and an explicit cumulative opening ceiling. Quantity and valuation reads have separate permissions. Verification is recorded in implementation status; C1 still needs activation, identifier and trading-eligibility prerequisites; the opening operator workflow is now installed.

10 December increment: [opening source capture and independent review](../../contracts/opening-stock-sources.md) adds immutable exact quantity/cost sources, independent review, scoped valuation reads and atomic command/evidence recovery. The formerly deferred source/review tests are now part of the posting verification batch; see current implementation status. Review is `APPROVED_PENDING_POSTING`; the separate posting command advances the source to `POSTED`. The opening operator workspace is now linked above. C1 remains incomplete.

> **Core-first delivery priority (8 December 2026):** C1 stock/opening movements and balances; C3 returns; C4 receipts/costs; C6 reconciled counts and release. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

The [owner handoff contracts](../../contracts/owner-handoffs.md) add repair-WIP issue/unused-return allocations and shared counter/channel fulfillment interfaces. Customer repair custody never becomes stock; billing an already-issued repair part never creates another inventory issue. These constraints complement the existing movement/reservation ownership below.

Requirements: [inventory management](../../../features/inventory-management/README.md). Inherits [shared architecture](../../architecture.md); the global transaction/lock order applies to every caller.

## Boundary and components

Installed prerequisite: [initial location ownership](../../contracts/operational-branch-setup.md), requiring the settings owner's configured branch timezone. The inventory module uses an application policy port rather than editing settings tables. The opening-only posting/costing continuation is linked above; broader allocation and posting services below remain targets.

Inventory is the only writer of physical quantities, reservations and operational moving weighted-average (MWA) cost. Batch traceability and availability are subdomains of this module, not independently updated stock databases. Purchasing, POS, imports and transfers call application interfaces inside their own posting transaction.

| Component | Contract |
| --- | --- |
| `StockPostingService` | `receive`, `issue`, `returnStock`, `transfer`, `adjust`; require immutable source/line key, scope and captured units |
| `StockAllocationService` | Choose eligible FEFO/receipt segments or honor scanned lot/serial constraints |
| `ReservationService` | Reserve/release/consume commitments using the same stock-pool lock as sales |
| `InventoryCostService` | Serialize branch/variant carrying quantity/value, produce immutable cost snapshots |
| `CountService` | Freeze count scope, collect observations, reconcile intervening movements and approve variance |
| `StockQueryService` | Read balances/movements and masked cost views; no write-through caches |

Services return movement IDs, segment allocations, cost snapshot/status and source version. They do not send messages, post GL journals or create supplier invoices.

## Physical schema

All tables have tenant-aware keys; branch/location references are validated within tenant. Quantities and values use the shared decimals.

| Table | Important columns and constraints |
| --- | --- |
| `stock_locations` | branch, code, type `SELLABLE/QUARANTINE/TRANSIT`, active, version; unique tenant/branch/code; block deactivation with balance or commitments |
| `stock_pools` | location, variant, version; unique tenant/location/variant; precreated/upserted lock scope even with zero stock |
| `inventory_balances` | pool, segment key, on_hand, version; one row per pool/provenance/serial combination; untracked stock uses an explicit segment key, not nullable uniqueness |
| `stock_movements` | source_type/id/line/operation/allocation ordinal, pool, signed base_qty, unit/factor version, business_date, occurred_at, actor, reversal_of, reason; immutable and unique source operation/allocation |
| `movement_lot_allocations` | movement, receipt/opening provenance, lot, serial, from/to location, quantity; allocations sum to movement base quantity |
| `inventory_cost_pools` | branch, variant, owned_qty, carrying_value, average_base_cost, provisional_reason, version; unique tenant/branch/variant |
| `inventory_cost_events` | source movement/revision, signed quantity/value, remaining/issued adjustment portions, rounding residual, valuation status; unique source operation |
| `stock_counts` | location/scope, snapshot sequence, state, counter/reviewer, version |
| `stock_count_lines` | count, pool/segment, snapshot_qty, observed_qty, observation sequence/time, intervening movements, approved_delta; unique count/segment |
| `inventory_adjustments` | source/reason, count reference, lines, approved revision, posted movement refs, state |

Stock balances are transactionally maintained projections, reconcilable to movements. Segment quantity in the batch design refers to these same balance rows, never a second writable copy. Index movement `(tenant_id,location_id,variant_id,business_date,id)`, source references and reversal IDs; index cost pools by tenant/branch/variant and count lines by count/state.

## Read and recovery contracts

[Counter reads](../../contracts/counter-reads.md#inventory-management) specifies balance/movement detail, count and adjustment list/detail, count-line discovery/reconciliation and history DTOs with stock/valuation separation. These are documented additions, not implemented APIs. [Operation recovery](../../contracts/operation-recovery.md) registers durable intent and scopes list/detail discovery; domain commands carry `Operation-Id` plus `Idempotency-Key`, and posting/result/checkpoint commit together. Unknown outcome requires owner reconciliation, never a blind new key or editable balance repair.

[Sales-order fulfillment](../sales-order-fulfillment/README.md) consumes reservations and issues stock in the same posting transaction. [Warranty/repairs](../warranty-repairs/README.md) cannot convert custody into sellable stock without inventory inspection/movements; [merchant onboarding](../merchant-onboarding/README.md) uses approved openings and signed reconciliation.

## REST and internal APIs

Public routes are under `/api/v1`; posting sources normally call internal services, not a public arbitrary quantity endpoint.

| Method/path | Request and result |
| --- | --- |
| `GET /inventory/balances` | branch/location/variant, cursor; physical, eligible, committed, available, baseUnit, asOf; cost fields only with valuation permission |
| `GET /inventory/movements` | scoped source/variant/date range; immutable movement and masked provenance page |
| `POST /inventory/counts` | location, explicit variant/segment scope; returns count ID, snapshot sequence, version |
| `PUT /inventory/counts/{id}/lines/{lineId}` | observedQty, unit, observedAt, observationSequence, reason; `If-Match`; returns reconciled draft variance |
| `POST /inventory/counts/{id}/submit` | expected revision; returns review state or unresolved movement exceptions |
| `POST /inventory/counts/{id}/approve` | revision, reason; separate reviewer; approved adjustment/movement IDs |
| `POST /inventory/adjustments` | lines with quantity delta, reason, cost/evidence; creates draft, never directly edits balance |
| `POST /inventory/adjustments/{id}/approve` | revision, reason; idempotent stock/cost posting |
| `POST /inventory/cost-adjustments` | original cost source, approved total difference/allocation/effective date; creates reviewed adjustment workflow |

Errors include `STOCK_INSUFFICIENT`, `TRACKING_REQUIRED`, `LOT_INELIGIBLE`, `SERIAL_ALREADY_ISSUED`, `COUNT_MOVEMENTS_UNRESOLVED`, `COST_RECONCILIATION_REQUIRED` (`409`); invalid precision/unit is `422`. Cross-tenant identifiers return `404`.

## Atomic posting algorithm

1. Resolve the source document and candidate scope without changing balances; authorize source/branch/action and verify tracking/conversion versions.
2. Acquire safety, source-document, costing and stock scope locks in shared order. Re-read current source state, commitments, lot restrictions and local expiry under those locks.
3. Compute base quantity using captured conversion. For an unconstrained issue, select eligible FEFO then receipt timestamp/stable ID; a scanned lot/serial restricts the candidate set. Lock selected segments and revalidate sums.
4. Check available-to-sell net of other commitments. For a fulfillment, identify the order's own commitment and consume it with the issue; it is not charged twice. Strict tracked safety blocks remain non-overridable.
5. Insert source-unique movements, provenance allocations and cost events, update balances/reservation state, and update aggregate versions. Insert audit and outbox in the same transaction as source document posting.
6. Commit once. Duplicate source requests resolve to original movement IDs; any failed allocation/cost rule rolls back all document, quantity and money writes.

Negative-stock override is limited to an explicitly enabled untracked policy and a recorded authorized reason. Preserve the deficit and flag cost provisional; never manufacture lot/serial allocations or consume another order's reserved units.

## Costing implementation

Serialize MWA across every location in the same tenant/branch/variant pool, not independently per lot or bin. Accepted owned receipt value includes configured nonrecoverable acquisition charges; recoverable tax stays outside inventory value. Persist high-precision carrying values and rounding residuals before publishing two-place amounts.

`newAverage = (oldCarryingValue + receiptValue) / (oldOwnedQty + acceptedBaseQty)` only when the denominator is positive and costs are complete. Quarantine/expired stock remains owned. Sales store the current cost for issued quantity independently of which lot FEFO selects. Customer returns restore original sold cost; supplier returns remove current carrying cost with explicit variance against agreed credit. A transfer carries source value into transit and blends at destination only on accepted receipt, with transit reconciliation preventing double valuation.

When quantity is nonpositive or source cost unknown, record provisional status and require approved reconciliation; do not divide by zero or publish zero as known profit. Later invoice differences generate dated remaining-stock/issued-cost allocations rather than rewriting historical sale lines. Cost adjustments publish `InventoryCostAdjusted`; accounting determines journal period/mapping separately.

## Count and transformation lifecycles

Count: `DRAFT -> COUNTING -> REVIEW -> POSTED`, or `CANCELLED` before posting. Scope contains zero-quantity products as well as existing rows. A location freeze is preferred for a small-store count. If trading continues, each observation needs a stock-movement boundary; reconcile from the opening snapshot to observation and from observation to approval. Ambiguous physical movement timing blocks approval instead of guessing. Lock current scopes when applying the approved delta; preserve snapshot, observation, movement set and reviewer.

Same-variant pack conversion is a display/transaction unit change, not new stock. Repack across distinct variants creates linked input/output movements with retained provenance and conserved base-equivalent quantity/value; waste is separate and approved. Missing valid conversion or traceability blocks the transformation.

## Events, access and recovery

Publish `StockMovementPosted`, `InventoryCostAdjusted` and reservation/quality changes as versioned facts after atomic source posting. Availability invalidation, low-stock alerts and reports consume them; none repost stock from those notifications. MWA and source balances are synchronous, not outbox eventual consistency.

Inventory clerk can count/propose; separate approver posts adjustments or cost corrections. Valuation, override, disposal and exports are separate permissions. Trace views omit supplier costs and customer evidence unless specifically granted. Scheduler alerts cannot determine eligibility. Run a reconciliation job comparing movements, balances, reservations and cost pools; report divergence, do not silently repair posted history. Approved projection rebuild uses a frozen cutoff and excludes concurrent double application.

## Backend verification scenarios

- PostgreSQL concurrent last-unit issue/reserve: only one succeeds; duplicate receipt creates one movement and cost event.
- Two locations receive concurrently into one MWA pool: serial result equals total quantity/value regardless of execution order.
- Receive 10 at PKR 100 and 10 at 140; five issued pieces snapshot PKR 600. Return two restores PKR 240 even after a later receipt changes average.
- FEFO 60 from L1 plus 10 from L2 posts 70 with exact provenance; scanned blocked L1 cannot substitute L2.
- Branch-midnight expiry and concurrent recall block eligibility independently of a stopped scheduler.
- Count with concurrent movement/zero line, serial duplicate, return cap, kg precision and stale approval fail without partial writes.
- A transfer retry preserves transit value once; missing cost and approved negative stock mark margin provisional.
- Read/export across tenants or unauthorized branches/cost fields is denied; movement-to-balance reconciliation survives restore.
