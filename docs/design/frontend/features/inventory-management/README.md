# Inventory management frontend design

Installed operator integration: [opening-stock workspace](../../../contracts/opening-stock-workspace.md) at `/app/inventory` now exercises existing setup/source/review/post/read-back owners with permission gates, exact strings and original-key recovery. This is frontend integration, not a new backend stock or activation feature. Trading readiness remains pending.

> **Core-first delivery priority (8 December 2026):** C1 stock/opening movements and balances; C3 returns; C4 receipts/costs; C6 reconciled counts and release. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../../features/inventory-management/README.md) · [Backend](../../../features/inventory-management/README.md)
[Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md)

## Boundary and baseline
- React + strict TypeScript + Vite SPA uses React Router, TanStack Query, React Hook Form + Zod, MUI RTL and i18next.
- Inventory alone owns quantities, reservations and MWA cost; the frontend cannot edit a balance or derive a competing availability ledger.
- All listed endpoints use `/api/v1`; branch routes are authorized scope, with tenant derived only from verified server session.
- Follow [browser session](../../../contracts/browser-session.md) for credentialed same-origin HttpOnly Secure cookies and CSRF; no localStorage tokens. This is a documented, not implemented, contract.
- Quantity, value, cost and factors remain decimal strings; display server totals/conversions and do not calculate money with JavaScript floats.
- Online-first: no offline stock-posting queue, offline sales or queued payments; network loss cannot become an authorized negative-stock policy.

## Routes and components
- `/app/b/:branchId/inventory` shows location/variant filters and physical, eligible, committed and available base quantities with asOf.
- `/app/b/:branchId/inventory/variants/:variantId` shows scoped balances, lot/segment drill-down, movement ledger and permitted valuation.
- `/app/b/:branchId/inventory/movements` filters source, variant and business-date range with immutable source-document links.
- `/app/b/:branchId/inventory/counts/new` selects explicit location and variant/segment scope, including zero-quantity items.
- `/app/b/:branchId/inventory/counts/:countId` separates Capture, Movement reconciliation, Review and Posted result.
- `/app/b/:branchId/inventory/adjustments/new` and `/app/b/:branchId/inventory/adjustments/:adjustmentId` support reasoned draft and separate approval.
- `/app/b/:branchId/inventory/cost-adjustments/new` is a valuation-permission workflow, never an inline balance edit.
- Components: `StockScopeBar`, `BalanceTable`, `SegmentBreakdown`, `MovementLedger`, `CountCaptureGrid`, `MovementBoundaryPanel`, `AdjustmentReview`.
- Desktop uses a scoped table with detail drawer; mobile cards keep base unit, safety status and location visible above expandable equivalents.
- Transfer/location configuration entry points stay disabled or owner-linked until contracts exist; no invented posting buttons for unavailable APIs.

## Balance and ledger interactions
- Distinguish physical owned stock from eligible stock and commitments; show quarantine/expired/recalled buckets separately, transit outside destination on-hand.
- Safety warnings precede deficit/shortage and decorative markers; missing freshness/completeness is Unknown, never zero or normal.
- Show packs/kg equivalents as alternatives, not additive stock rows; explain captured unit/factor beside original and base quantities.
- Lot/serial/provenance drill-down preserves immutable identities and links to traceability; FEFO physical allocation is not the cost method.
- Movement row shows type/source/line, signed base quantity, original unit/factor, locations, business time, actor, reason and reversal reference where returned.
- Expired stock remains physically owned and valued until an approved disposal/write-down; no automatic deletion or sellability checkbox.
- Posted purchase/POS/return movements are read-only here; corrections follow owner source documents or reviewed adjustment workflows.

## Count and adjustment fields
- Count creation captures location and explicit variant/segment scope; persist server count ID, snapshot sequence and version before observations.
- Observation row captures decimal quantity, unit, observedAt, observationSequence and reason, with lot/serial identity where required.
- Distinguish uncounted from observed zero; blank input cannot silently become a zero count.
- Show snapshot quantity, observed quantity, intervening movements and server reconciled variance in separate columns/labels.
- If trading continues, capture the observation boundary and reconcile snapshot-to-observation and observation-to-approval movements; ambiguous timing blocks approval.
- Submit presents unresolved movement exceptions; separate reviewer sees proposed approved delta and reason, not a force overwrite of current balance.
- Adjustment draft captures signed quantity delta, scope, reason and required cost/evidence; approval creates movements, not a manual balance assignment.
- Cost adjustment records original cost source, total difference, remaining/issued allocation and effective date for reviewed workflow.
- Provisional/missing costs and nonpositive cost-pool quantity show “Valuation provisional/unavailable”; never publish zero profit as a substitute.
- Transfers must preserve lot/serial/provenance and show dispatch, transit, receipt and discrepancy separately when an owner workflow supplies them.
- Unpack/repack of separate variants requires linked conserved quantity/value movements and approved waste; ordinary unit selection does not create stock.

## API mapping
| UI action | Existing backend contract |
| --- | --- |
| Balances / ledger | `GET /inventory/balances`; `GET /inventory/movements` with scoped filters |
| Start count | `POST /inventory/counts` returns ID, snapshot sequence and version |
| Record observation | `PUT /inventory/counts/{id}/lines/{lineId}` with quantity/unit/time/sequence/reason and `If-Match` |
| Submit / approve count | `POST /inventory/counts/{id}/submit`; `POST /inventory/counts/{id}/approve` |
| Draft / approve adjustment | `POST /inventory/adjustments`; `POST /inventory/adjustments/{id}/approve` |
| Cost adjustment | `POST /inventory/cost-adjustments` starts reviewed workflow, not a direct valuation overwrite |
| Safety/provenance drill-down | `GET /lots`; `GET /lots/{id}/trace` from traceability contract |
| Badge enrichment | `POST /presentation/resolve` with selected branch/location/surface and variant IDs |
- There is no public arbitrary receive/issue/balance setter; source posting remains inside purchasing, POS, imports and other owner workflows.

## State, errors and concurrency
- Counts display DRAFT, COUNTING, REVIEW, POSTED or CANCELLED; state visibility does not imply an available cancel API.
- Initial balances load skeleton quantities, empty scoped stock explains known no rows, and read failure offers Retry without pretending zero inventory.
- Draft writes use `If-Match` from ETag; commands use stable `Idempotency-Key` and expected revision; no automatic mutation retries.
- On 412 retain entered observations for comparison, fetch authoritative draft when contracted and require a deliberate merge/recount rather than overwriting.
- Unknown approve/post outcome must reconcile existing document/movement IDs or explicitly replay unchanged payload/key before any fresh key.
- `COUNT_MOVEMENTS_UNRESOLVED` keeps review blocked and lists permitted movement-boundary issues; switching approver does not remove the conflict.
- `TRACKING_REQUIRED`, `LOT_INELIGIBLE` and `SERIAL_ALREADY_ISSUED` preserve failed row identity; never replace the serial/lot silently.
- `STOCK_INSUFFICIENT` requires changing the proposal or a separately authorized applicable untracked policy; no expiry/recall/regulatory override.
- `COST_RECONCILIATION_REQUIRED` disables final valuation claims; invalid precision/unit focuses observation fields without rounding stock.
- Query keys include session scope, branch/location, variant, cutoff/filter and cursor; confirmed writes invalidate balances, movements and related availability.
- Cache is advisory and cleared on scope/session change; stale count snapshots remain labelled even when balance reads refresh.

## Permissions, privacy and accessibility
- Stock clerks view/count/propose; separate approvers post adjustments/cost corrections; valuation, disposal, negative-stock override and export are separate permissions.
- Receivers and transfer discrepancy approvers retain owner workflow roles; branch access is rechecked server-side on every document.
- Hide protected cost/provenance/customer evidence at DTO/cache level, not just table columns; audit reasons contain no protected identity documents.
- WCAG 2.2 AA target: accessible table headers, keyboard observation entry, error-summary links, visible focus and labelled positive/negative quantities.
- Count scanning has explicit focus; scan input cannot overwrite the currently edited reason/quantity field without operator intent.
- Urdu RTL mirrors panels; SKU, lot/serial IDs, decimal amounts and movement references remain LTR-isolated with adjacent unit labels.
- Mobile offers one observation card per segment with large touch controls; all warnings and approved variance details remain reachable without hover.

## Documented contracts and remaining release gates
- [Counter reads](../../../contracts/counter-reads.md#inventory-management) specifies count/adjustment list/detail/history, count-line discovery/reconciliation and balance/movement detail GET DTOs. Reload authoritative line IDs and ETags, preserve uncounted versus zero and mask valuation fields. These are documented, not implemented endpoints; count cancellation remains a command gate.
- Location CRUD, transfer/discrepancy, unpack/repack, disposal and cost-adjustment approval/read APIs are not defined in this backend file; gate those actions.
- Stock aging/cutoff valuation/exports need read/export contracts; movement date filters alone do not establish an as-of balance report.
- Adjustment evidence upload and approval selection remain owner gates. [Operation recovery](../../../contracts/operation-recovery.md) provides durable registration and scoped list/detail: retain `Operation-Id` plus `Idempotency-Key`, atomically record local posting/results, and reconcile unknown outcomes without a blind new key. [Browser session](../../../contracts/browser-session.md) governs protected cache/session scope.
- [Sales-order fulfillment](../sales-order-fulfillment/README.md) consumes commitments atomically; [warranty/repairs](../warranty-repairs/README.md) distinguishes custody from owned/sellable stock; [merchant onboarding](../merchant-onboarding/README.md) uses signed opening reconciliation.

## Acceptance scenarios
- Zero count differs from uncounted; sale between snapshot and observation is reconciled and ambiguous movement timing blocks approval.
- Two tills cannot consume final tracked stock; recalled/expired lot stays blocked even with supervisor or negative-stock permission.
- Server MWA for ten pieces at PKR 100 plus ten at 140 is PKR 120; five issued pieces show PKR 600 cost independently of FEFO lot.
- Transfer partial receipt remains in transit/discrepancy rather than destination availability; retries preserve one set of movements and value.
- Expired return is quarantined, missing cost is provisional, and unauthorized valuation reads/exports never reveal cost through errors or hidden UI.