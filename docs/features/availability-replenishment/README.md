# Product availability and replenishment

> **Core-first delivery priority (8 December 2026):** C1/C2 eligible availability; C4 reviewed shortages/reorder inputs; E1 automation and reservations before channels. See the [approved execution roadmap](../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

## Need and rollout
Essential Phase 1: explain whether an item can actually be sold, show branch-local shortages and prepare reviewed reorder suggestions. Conditional: shared reservations for confirmed orders when online/wholesale fulfillment is enabled. Defer probabilistic forecasts and automatic purchasing until reliable demand and supplier history exist. Catalog active status, supplier coverage and warehouse availability are different concepts.

## Authoritative quantities
- Evaluate per tenant, branch/location, variant and base unit with lot/serial eligibility from inventory. `physicalOnHand` includes owned quarantined, expired and recalled stock; in-transit stock is a separate bucket and not destination on-hand.
- `eligibleOnHand` is stock in sellable locations satisfying quality, expiry, recall, tracking and regulatory constraints. `activeCommitments` includes firm outstanding reservations against that stock pool. `availableToSell = eligibleOnHand - activeCommitments`. Keep negative deficits visible; never clamp them away in the ledger or shortage reports.
- Reservations that lose eligibility through expiry/recall become blocked fulfillment obligations, not silently cancelled promises. Remove blocked lot assignments but retain the obligation against the variant pool until reallocated or explicitly cancelled. Consequently availability may be negative despite positive physical stock.
- `confirmedIncoming` includes only unreceived, uncancelled approved/issued PO quantities and expected transfer receipts due within the planning horizon; do not count a PO receipt and its remaining order quantity twice. Drafts, RFQs and supplier claims are excluded. Late or unconfirmed arrival dates show an exception and are excluded from the default horizon calculation until reviewed.
- `unreservedDemand` covers approved demand due within the horizon not already included in commitments. `projectedAvailable = availableToSell + confirmedIncoming - unreservedDemand`. Each source demand ID participates exactly once. Projections are planning estimates, not stock that can be sold today; flag inbound lots whose remaining shelf life is unverified.
- Example: physical 100, with 10 quarantined and 5 expired (disjoint), gives eligible 85. With commitments 20, available is 65. Confirmed incoming 30 and separate unreserved demand 10 give projected 85, not 105. The POS can sell at most 65 now under the default policy.

## Screens and lookup
[Counter reads](../../design/contracts/counter-reads.md#availability-and-replenishment) documents policy/run/suggestion/reservation list/detail/history and source projections with permissions, versions and freshness. [Operation recovery](../../design/contracts/operation-recovery.md) supplies durable intent and scoped outcomes; retries retain operation/idempotency identities and reconcile uncertainty without a blind new key. These are documented contracts, not implemented APIs, and reads never grant stock mutation permission.

Search results, product detail and stock report show available quantity/unit, local branch/location, freshness timestamp and status: Available, Low, Out, Deficit, Blocked, Not stocked, or Unknown/stale. Show physical, unavailable, committed, incoming and next expected date in details. Low means positive available at or below the configured minimum; the presentation feature owns colors and text accessibility. Catalog-inactive products are not orderable/sellable even with stock; non-stock services display Not stock-tracked rather than Out of stock.

Another branch's 100 units or a supplier's reported 100 must never appear as local availability. Offer a transfer/order action instead, respecting permissions and realistic lead times. Publish only approved customer-facing availability; do not expose costs or confidential supplier quantities. Stale/offline cache must carry a timestamp and cannot bypass checkout revalidation or tracked-item blocks.

## Replenishment workflow and records
For orders to a selected supplier, [supplier order planning](../supplier-order-planning/README.md) adds past-month sales coverage and explicit required-stock/exact-purchase modes alongside the threshold calculation below. It uses these same availability quantities, counts qualifying incoming from every supplier, and reconciles existing draft demand allocations without treating drafts as stock. Historical sales baselines are Phase 1 explainable suggestions, not automatic purchasing or AI forecasts.

1. Configure `ReplenishmentPolicy`: branch/location, variant, minimum, target maximum, lead time, review interval, planning horizon, optional safety stock, preferred supply route and version. Quantities use base-unit precision; target must be at least minimum, all thresholds nonnegative. The minimum/target already embody the chosen safety allowance: do not add it twice.
2. Run a dated/versioned suggestion: when projected is at or below minimum, suggested base quantity is `max(0, target - projectedAvailable)`. If no threshold is configured, no automatic suggestion is made. Independently warn when currently out of stock even if an incoming order avoids a new purchase recommendation.
3. Persist `ReplenishmentSuggestion`: policy/version, calculation timestamp, quantities and contributing demand/inbound IDs, proposed quantity, exceptions, reviewer and state. Show excluded overdue supply and stale data for review. Reject conversion from a stale suggestion unless refreshed/reapproved.
4. Prefer an authorized transfer if suitable excess exists elsewhere; do not reserve both a transfer and purchase for the same demand. Send remaining need to [supplier sourcing](../supplier-sourcing/README.md); compare vendors and round per supplier MOQ/order multiple, displaying approved surplus. Never issue an order merely because a screen shows Low stock.
5. Demand allocation prevents overlapping planners from creating duplicate purchases. Draft sourcing allocations are shown as being worked on and exclude their linked demand from another conversion; they do not inflate confirmed incoming stock. Recompute suggestions after order approval, receipt, cancellation and demand change.

## Reservation rules (when enabled)
- `StockReservation`: tenant/branch, source/channel/order-line ID, variant/base quantity, optional lot allocation, state, expiresAt when temporary, version and idempotency key. A POS held cart or quotation does not reserve stock; the UI states this. A confirmed fulfillment order does reserve, whether online or a future wholesale-order module.
- Reserve/release/consume under one inventory concurrency boundary; conversion of a reservation into a sale decrements physical stock and removes that reservation together, not a second independent stock deduction. All channels read the same commitments. Payment timeout/webhook retry cannot create duplicate holds or sales.
- Temporary checkout reservations expire at configured times; confirmed paid orders stay committed until fulfillment/cancellation, not arbitrary timeout. Expiry jobs and checkout serialize; reserved lot expiry/recall blocks fulfillment and prompts eligible reallocation or customer resolution. Manual release requires reason and authorization.

## Ownership, permissions and reporting
[Sales-order fulfillment](../sales-order-fulfillment/README.md) owns customer order intent; inventory retains reservation/consumption authority. [Merchant onboarding](../merchant-onboarding/README.md) checks stock/policy readiness without creating a separate availability ledger.

Inventory owns balances/commitments and authoritative eligibility, purchasing owns inbound PO state, sourcing owns procurement allocation, catalog owns units, presentation owns visual rules. Managers configure thresholds; buyers review suggestions; cashiers view availability but cannot create commitments outside authorized workflows. Audit policy edits, overrides, reservations and ordering; apply tenant/branch restrictions to every query/export.

Reports: branch availability with freshness, stockout/low-stock lists, blocked lots, open commitments, overdue inbound, reorder candidates, days of cover only when reliable demand exists, and suggestion-to-order conversion. Report definitions must match checkout and stock highlighting; no separate availability formula in mobile, reporting or online adapters.

## Acceptance criteria
- The 100/10/5/20/30/10 example shows physical 100, available 65 and projected 85; target 120/minimum 90 suggests 35 base units before supplier packaging rules.
- A held cart leaves availability unchanged; a confirmed order reservation reduces it once and a fulfilled reservation is consumed with the sale exactly once.
- Two channels attempting the last unit cannot both reserve/sell it; recalling a reserved lot blocks fulfillment without losing the customer's outstanding obligation.
- Draft POs, RFQs and supplier availability reports never increase available-to-sell or confirmed incoming. Partial receipts reduce open incoming by precisely the received quantity.
- Converting the same suggestion twice cannot order twice; cancelling an allocation releases only its linked unfulfilled demand. Stale snapshots require recalculation before approval.
- Another branch's stock cannot clear a local shortage; blocked, stale and non-stock items are not falsely displayed as Available or Out of stock.