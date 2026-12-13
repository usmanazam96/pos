# Availability and replenishment backend design

> **Core-first delivery priority (8 December 2026):** C1/C2 eligible availability; C4 reviewed shortages/reorder inputs; E1 automation and reservations before channels. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

Requirements: [availability and replenishment](../../../features/availability-replenishment/README.md). Inherits [shared architecture](../../architecture.md).

## Read and recovery contracts

[Counter reads](../../contracts/counter-reads.md#availability-and-replenishment) defines policy/run/suggestion/reservation list/detail/history DTOs and source projections with scoped permissions and freshness. These are documented additions, not implemented APIs or authority to create arbitrary reservations. [Operation recovery](../../contracts/operation-recovery.md) supplies durable registration, scoped list/detail and `Operation-Id` plus `Idempotency-Key` for commands; local outcomes commit atomically and unknown external outcomes reconcile without a blind new key.

[Sales-order fulfillment](../sales-order-fulfillment/README.md) owns customer order intent and cancellation; inventory owns remaining obligations and atomic consumption. [Merchant onboarding](../merchant-onboarding/README.md) checks opening-stock/policy readiness without creating competing stock totals.

## Ownership and services

Implement `AvailabilityQueryService`, `EligibilityPolicy`, `ReservationService` and `ReplenishmentService` inside inventory. Purchasing exposes authoritative remaining inbound quantities; sourcing exposes purchase-demand allocations; catalog supplies units and tracking. Availability does not store an independently editable stock balance. Reporting/mobile/channel adapters reuse its response definitions.

Authoritative query scope is one tenant/branch/location/variant and base unit. An optional batch selector narrows physical selection, not the definition of the branch's commitments. Return `asOf`, source versions, completeness and exclusion reasons with every planning snapshot.

## Query model and arithmetic

| Field | Definition |
| --- | --- |
| `physicalOnHand` | Owned stock in the selected location, including unavailable segments; transit shown separately |
| `eligibleOnHand` | Stock passing location, product, quality, expiry, recall and regulated checks |
| `activeCommitments` | Outstanding firm quantities, including blocked-fulfillment obligations; a quantity is counted once |
| `availableToSell` | `eligibleOnHand - activeCommitments`, retaining negative values |
| `confirmedIncoming` | Remaining approved/issued PO and approved transfer supply due within the selected horizon, excluding overdue/unconfirmed dates unless reviewed |
| `unreservedDemand` | Approved customer/fulfillment demand not already counted in commitments; purchase suggestions are never customer demand |
| `projectedAvailable` | `availableToSell + confirmedIncoming - unreservedDemand`; planning only |

Compute segment eligibility as a boolean conjunction and aggregate once; overlapping quarantine/expiry/recall reasons must not subtract a segment multiple times. Product inactive/non-stock/unknown status is distinct from physical zero. Customer-facing responses exclude costs, supplier claims and unauthorized branch quantities.

Status resolution: non-stock returns `NOT_STOCK_TRACKED`; missing/unreliable source gives `UNKNOWN`; policy prohibits trade gives `BLOCKED`; otherwise negative/zero/positive-at-or-below-minimum gives `DEFICIT/OUT/LOW`, else `AVAILABLE`. A genuinely unstocked variant/location can return `NOT_STOCKED` with a known zero only when the stock source confirms it. Return safety reason labels independently of quantity status so an active recall is never hidden by a decorative status.

## Persistent records and indexes

| Table | Columns and constraints |
| --- | --- |
| `stock_reservations` | tenant, branch/location, variant, source_type/order_line_id, requested/remaining baseQty, state, expires_at, version; unique tenant/source/order-line/reservation generation |
| `reservation_segment_allocations` | reservation, segment, allocated_qty, state/version; active allocation sum cannot exceed remaining obligation |
| `reservation_events` | reservation, operation/source key, quantity delta, reason, actor, timestamp; unique source transition |
| `replenishment_policies` | scope, minimum, target, lead_time_days, review_interval_days, safety metadata, preferred_route, version; unique active scope; target >= minimum >= 0 |
| `replenishment_suggestions` | scope, policy version, snapshot_id, horizon, raw_qty, exceptions, revision, reviewer/state, demand references |
| `planning_snapshot_sources` | snapshot, source type/ID/version, quantity role, included/excluded reason; unique snapshot/source/role |

Indexes: reservations on `(tenant_id,location_id,variant_id,state)` and temporary expiry; policies on scoped variant; suggestions by branch/state/calculatedAt. Supplier planning reuses snapshots/source references instead of copying another availability ledger. A source role validation prevents an obligation appearing in both commitment and unreserved-demand buckets.

## REST contracts

All routes use `/api/v1`, tenant/branch authorization and shared command/version conventions.

| Method/path | Request -> response |
| --- | --- |
| `GET /availability` | locationId, variantIds (bounded), horizonEnd -> quantities, status/reasons, unit, versions/asOf/completeness |
| `GET /availability/{variantId}/sources` | location/horizon -> paged masked stock, commitments and qualifying/excluded inbound source references |
| `PUT /replenishment/policies/{id}` | minimum/target, lead/review days, route, version -> policy revision |
| `POST /replenishment/runs` | branch/location, eligible scope, horizon -> `202` run ID, status URL |
| `GET /replenishment/runs/{id}` | -> suggestions, exceptions, source watermark, state |
| `POST /replenishment/suggestions/{id}/review` | revision, selected route, reason -> reviewed immutable revision |
| `POST /replenishment/suggestions/{id}/convert` | reviewed revision, selected sourcing route -> demand IDs, not an issued PO |
| `POST /reservations` | authorized orderLineId, location, variant, quantity, temporary/confirmed intent -> reservation ID/version/remaining |
| `POST /reservations/{id}/release` | quantity/reason, expected version -> released quantity and remaining obligation |

Order services call internal reservation consumption in their sale/fulfillment transaction; no client-supplied arbitrary consume flag. Reservation creation validates the authoritative source order and supported workflow. Errors include `AVAILABILITY_UNKNOWN`, `INSUFFICIENT_AVAILABLE`, `RESERVATION_BLOCKED`, `STALE_SUGGESTION`, `DEMAND_ALREADY_ALLOCATED` and `POLICY_MISSING`.

## Reservation state machine

`TEMPORARY -> CONFIRMED -> PARTIALLY_CONSUMED -> CONSUMED`; release/cancel applies only to remaining quantity. `TEMPORARY -> EXPIRED` is allowed after its deadline; confirmed paid obligations never time out automatically. Track `fulfillmentBlocked` and reason separately from the obligation state so recalling a lot does not cancel a customer's order.

Creation locks the same inventory stock pool as immediate sales and checks eligible stock minus other commitments. Fulfillment locks source order, inventory scopes and reservation; only its own reserved quantity is added back when testing consumable availability. Deduct physical stock and remaining reservation atomically. A delayed release callback after consumption returns current state and does not add stock.

Expiry worker leases due temporary reservations and delegates to the same locked command used by checkout. If confirmation wins, the worker cannot expire it. Recall clears unusable segment assignments but preserves total outstanding commitment; allocation to another eligible segment is explicit, audited and honors a scanned/customer-specific lot constraint. Availability still deducts the blocked obligation and may become negative.

## Replenishment conversion

1. Obtain a coherent inventory/inbound/demand snapshot using the shared database snapshot contract; record exclusions and policies used.
2. When projected <= minimum, suggest `max(0,target-projected)`; otherwise zero. Missing threshold is an exception. Target already includes safety; do not add it twice.
3. Store all candidates including zero/blocked rows. Preferred transfer and purchase routes compete for the same procurement requirement, not separate copies.
4. At review/conversion acquire tenant/location/variant procurement scope locks, read existing demand/allocation coverage and validate stock, inbound, policy and source versions. A changed meaningful input requires recalculation and review.
5. Reuse linked demand or create only the approved incremental requirement through sourcing; record conversion key/revision unique constraint. Draft allocations reserve work, not stock or incoming. Packaging/MOQ surplus is approved in sourcing, not hidden in the suggestion.

Conversion and PO approval both revalidate. A later receipt/cancellation changes the snapshot and causes a stale suggestion, never an automatic additional order. Procurement demand never recursively increases `unreservedDemand`.

## Integration, authorization and recovery

Publish `ReplenishmentSuggested`, `ReservationChanged` and `SuggestionConverted`; stock/cash are not changed by suggestions. Listen to committed stock/PO/demand changes to mark candidate snapshots stale. Synchronous checkout queries bypass any eventual dashboard cache.

Cashiers may read approved branch availability; only authorized order workflows create reservations. Inventory managers configure thresholds, buyers review/convert, approvers authorize surplus. Source drill-down and cost views are independently protected. Replenishment workers dedupe by scope/policy/cutoff and have bounded batches; interrupted runs resume the same source snapshot or restart as a new revision, never mix cutoffs.

## Backend verification scenarios

- Physical 100 with disjoint unavailable 15, commitments 20, incoming 30, unreserved demand 10 -> available 65/projected 85; minimum 90/target 120 -> suggestion 35.
- One segment both expired and recalled is excluded once; delayed alert worker has no impact on eligibility.
- Held POS cart changes no commitment; confirmed external order reduces available once and consumption removes physical and commitment together.
- Concurrent reserve/sale of final unit, temporary expiry/confirmation and recall/fulfillment serialize correctly.
- Draft PO/supplier stock claim excluded; partial receipt shifts incoming to physical without duplication; other-branch stock cannot clear local deficit.
- Missing/stale data remains unknown; negative projection and threshold equality are preserved.
- Concurrent transfer/purchase plans reuse the same demand; retry conversion creates one requirement, canceled fulfilled allocation cannot be ordered again.