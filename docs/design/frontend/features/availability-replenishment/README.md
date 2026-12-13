# Availability and replenishment frontend design

> **Core-first delivery priority (8 December 2026):** C1/C2 eligible availability; C4 reviewed shortages/reorder inputs; E1 automation and reservations before channels. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../../features/availability-replenishment/README.md) · [Backend](../../../features/availability-replenishment/README.md)
[Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md)

## Boundary and baseline
- Use React + strict TypeScript + Vite SPA, React Router, TanStack Query, React Hook Form + Zod, MUI RTL and i18next.
- Inventory owns authoritative availability/reservations; purchasing owns inbound, sourcing owns procurement allocation, presentation owns colors, not alternate arithmetic.
- Mapped API paths start `/api/v1`; branch routes require authorization and tenant identity comes exclusively from verified session.
- Follow [browser session](../../../contracts/browser-session.md) for credentialed same-origin HttpOnly Secure cookies and CSRF; no localStorage tokens. This is a documented, not implemented, contract.
- All quantity/threshold/factor/price values are decimal strings; display server calculations, never browser floating-point planning totals.
- Online-first: no offline reservation/conversion queue, offline sales or queued payments. Cached stock is advisory only.

## Screens, routes and layout
- `/app/b/:branchId/availability` shows location, variant selection and horizon with freshness/completeness banner.
- `/app/b/:branchId/availability/variants/:variantId` provides current availability plus paged source explanation for that location/horizon.
- `/app/b/:branchId/replenishment/policies/:policyId` edits an existing policy once a permitted ID and authoritative resource are available.
- `/app/b/:branchId/replenishment/runs/new` selects eligible scope and horizon; `/app/b/:branchId/replenishment/runs/:runId` shows persisted suggestions/exceptions.
- `/app/b/:branchId/replenishment/suggestions/:suggestionId` reviews the selected run row, revision, route and demand conversion result.
- `/app/b/:branchId/reservations/:reservationId` loads documented reservation detail/history in its authorized order context; list discovery uses the same source permissions.
- Components: `AvailabilityScopeBar`, `QuantityBreakdown`, `SourceContributionList`, `PolicyForm`, `SuggestionReview`, `ReservationObligationPanel`.
- Desktop displays planning columns alongside current stock; mobile separates “Sell now” from “Planning” cards to avoid confusing incoming with sellable stock.
- Branch/location and base unit remain visible while scrolling; other-branch stock is never silently aggregated into a local row.

## Quantity explanation and fields
- Show physicalOnHand, eligibleOnHand, activeCommitments and availableToSell, with unavailable reasons and separate transit bucket where returned.
- Explain `availableToSell = eligibleOnHand - activeCommitments` using server values; preserve negative deficits instead of clamping at zero.
- Planning section shows confirmedIncoming, unreservedDemand and projectedAvailable for the selected horizon, with source versions/asOf/completeness.
- Explain `projectedAvailable = availableToSell + confirmedIncoming - unreservedDemand`; projected stock is not a checkout authorization.
- Excluded/overdue/unconfirmed inbound is visible with reason; draft POs, RFQs and supplier claims never appear as confirmed incoming.
- A source covered by commitments must not also appear as unreserved demand; do not sum overlapping safety exclusions twice in the browser.
- Status text distinguishes AVAILABLE, LOW, OUT, DEFICIT, BLOCKED, NOT_STOCKED, NOT_STOCK_TRACKED and UNKNOWN.
- NOT_STOCKED is only a known server result; inactive catalog and non-stock services must not be labelled ordinary out-of-stock goods.
- Safety reasons are separate persistent labels, including recall; decorative markers and positive physical stock cannot conceal a block.
- Source drawer displays masked reference, quantity role, included/excluded reason and due/cutoff context; navigation respects owner permissions.

## Policy, suggestion and reservation interactions
- Policy fields: minimum, target, lead/review days, preferred route and version; show base-unit precision and target at least minimum.
- Explain that minimum/target already embody safety allowance; no second safety-stock addition or frontend-only default threshold.
- Run action saves a server snapshot; keep zero/blocked suggestion rows and policy-missing exceptions visible for review.
- Suggestion review shows policy/revision, cutoff/horizon, source contributions, proposed base quantity, exceptions, selected route and reason.
- When projected is at/below minimum, show server suggested `max(0, target - projected)`; missing policy does not invent a recommendation.
- Keep current OUT warning even if incoming prevents a purchase suggestion; another branch's excess can propose a transfer, not clear local shortage.
- Review then convert creates/reuses sourcing demand IDs, never issues a purchase order; MOQ/multiple surplus is reviewed by sourcing.
- Show draft sourcing allocations as “being worked on”, not stock or inbound; transfer and purchase compete for the same requirement.
- POS holds/quotes explicitly do not reserve quantities or lots; reservation creation is only available inside an authorized confirmed/temporary order workflow.
- Reservation panel shows requested/remaining quantity, source order line, state, expiresAt for temporary reservations and separate fulfillmentBlocked reason.
- A recalled allocated lot loses unusable assignment but retains outstanding obligation; do not cancel customer promises automatically.
- Release captures remaining quantity, expected version and reason; fulfillment consumption is internal to atomic sale/stock posting, not a UI consume toggle.
- Confirmed paid orders do not expire on a browser timer; temporary countdown is informative, with server state deciding expiry/confirmation races.

## API mapping
| UI action | Existing backend contract |
| --- | --- |
| Scoped quantities | `GET /availability` with locationId, bounded variantIds and horizonEnd |
| Explain source contributions | `GET /availability/{variantId}/sources` with location/horizon and paging |
| Edit policy | `PUT /replenishment/policies/{id}` with minimum/target, lead/review days, route and version |
| Start / observe run | `POST /replenishment/runs`; `GET /replenishment/runs/{id}` |
| Review / convert suggestion | `POST /replenishment/suggestions/{id}/review`; `POST /replenishment/suggestions/{id}/convert` |
| Order reservation / release | `POST /reservations`; `POST /reservations/{id}/release` |
- Validate location belongs to authorized route branch; do not invent a branch query parameter where contract defines location scope.

## Loading, stale state and concurrency
- TanStack Query keys include session permission scope, branch/location, variant set, horizon and source cursor; scope changes discard mismatched responses.
- Initial quantity cells use skeletons; no variants selected prompts selection, while failed source lookup shows Unknown rather than zero demand/inbound.
- Active runs poll their documented GET/status URL with bounded intervals; interrupted reads preserve run identity and watermark.
- Draft policy writes use ETag/`If-Match`; commands use stable `Idempotency-Key` and expected revisions; disable automatic mutation retries.
- Unknown conversion/reservation outcome requires existing-result reconciliation or explicit same-key unchanged replay before another key.
- `STALE_SUGGESTION` returns to recalculation/review; do not edit the old snapshot totals to make conversion appear valid.
- `DEMAND_ALREADY_ALLOCATED` shows source allocation conflict where authorized, not another purchase route as an automatic workaround.
- `AVAILABILITY_UNKNOWN`, `INSUFFICIENT_AVAILABLE`, `RESERVATION_BLOCKED` and `POLICY_MISSING` retain contextual warnings and prevent unsafe actions.
- 412 preserves policy inputs for comparison; a source receipt/cancellation after review invalidates readiness even if the row was previously green.
- Confirmed mutations invalidate availability/source/run queries; no optimistic reservation subtraction or hidden local demand duplication.

## Permissions, privacy and inclusive use
- Cashiers read approved local availability; managers configure policies; buyers review/convert; only authorized order workflows create/release commitments.
- Supplier source terms, costs and other-branch quantities require separate grants; customer-facing views must not reuse unrestricted planner DTOs.
- Frontend route checks are usability only; server reauthorizes branch, source IDs and operation, and clears cached protected data on session change.
- No expiry/recall/regulatory override or badge toggle can restore eligibility; a stale success display is never permission to post.
- WCAG 2.2 AA target: labelled quantity roles, non-color warnings, keyboard-expandable source rows, visible focus and announced run status.
- Urdu RTL layout retains LTR SKU, source references, quantities and numbers; unit labels stay adjacent rather than relying on column position alone.
- Mobile stacks formula terms with text role labels and large review controls; no hover-only explanations of excluded inbound or deficits.

## Documented contracts and remaining release gates
- [Counter reads](../../../contracts/counter-reads.md#availability-and-replenishment) defines policy/run/suggestion/reservation list/detail/history GET projections, freshness and source permissions. Deep links reload detail and ETag; these are documented, not implemented endpoints. Policy creation remains a gate; arbitrary PUT ID is not create permission.
- Reservation reads show blocked remaining obligations and allocations. Confirmation/reallocation commands remain with authorized [sales-order fulfillment](../sales-order-fulfillment/README.md) workflows, not browser-edited availability.
- GET availability is bounded by variantIds, not a documented inventory-wide shortage-report endpoint; global lists/exports need an owner query contract.
- Availability status and presentation shortage vocabulary differ; preserve safety/status semantics through explicit adapter mapping, not a new formula.
- [Operation recovery](../../../contracts/operation-recovery.md) defines durable registration and scoped list/detail; commands retain `Operation-Id` plus `Idempotency-Key`, commit local results atomically and reconcile unknown outcomes without a blind new key. Apply [browser session](../../../contracts/browser-session.md); [merchant onboarding](../merchant-onboarding/README.md) can check readiness but cannot manufacture stock.

## Acceptance scenarios
- Physical 100, unavailable 15, commitments 20, incoming 30 and unreserved demand 10 show 65 sell-now and 85 projected; minimum 90/target 120 suggests 35.
- A segment both recalled and expired is excluded once; another branch's 100 cannot clear local deficit, and services show Not stock-tracked.
- Held cart changes no commitment; order reserve/consume changes stock and remaining obligation once under retries and concurrent final-unit sales.
- Recall blocks fulfillment while retaining obligation; conversion retries and competing transfer/purchase planners cannot duplicate procurement demand.
- Partial receipt reduces incoming without double-counting physical stock; stale/unknown sources block review/conversion rather than supplying reassuring zeroes.