# Sales orders and fulfillment — frontend design

> **Core-first delivery priority (8 December 2026):** E1 after POS/inventory/AR/AP owners and reservation/eligibility gates. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../../features/sales-order-fulfillment/README.md) · [Backend](../../../features/sales-order-fulfillment/README.md) · [Interaction patterns](../../interaction-patterns.md)

## Scope and boundary
- Optional Phase-2 counter/telephone-order workspace; immediate POS checkout remains available without this workflow.
- Use shared React/strict TypeScript, Router, query/form, MUI and i18next conventions; all money/quantity DTO values remain decimal strings.
- POS owns quote editing, deposits/tenders/refunds and invoices; inventory owns reservations/stock/MWA and batch safety, credit AR and purchase AP stay owner-led.
- Retail owns counter-order orchestration; commerce retains channel-specific orchestration. Both reuse inventory/POS owner interfaces and reject wrong-source commands; shared lookup links the proper workspace without copying an order between orchestrators.
- [Owner handoffs](../../../contracts/owner-handoffs.md) specifies counter cash advances, allocation and refunds; specified does not mean implemented, and activation requires tested owner integration.
- GL is asynchronous Phase 2; no browser-computed order debt, stock balance or second payment ledger is authoritative.
- Display separate order, funding, reservation and handover states so Confirmed never implies Paid or Delivered.

## Routes and layout
- `/app/b/:branchId/sales-orders` shows state/customer/promise-date filters, remaining quantities, funding warning and cursor pagination.
- `/app/b/:branchId/sales-orders/new` starts from an existing POS quote; link to the owner quote editor instead of creating a second quote form.
- `/app/b/:branchId/sales-orders/:orderId` has Overview, Lines, Funding, Fulfillments, Cancellations and History tabs.
- `/app/b/:branchId/sales-orders/:orderId/fulfill` is a reviewed quantity/allocation/tender wizard, not a one-click Ship button.
- `/app/b/:branchId/sales-orders/:orderId/fulfillments/:fulfillmentId` shows immutable invoice/movement/source allocation and handover evidence.
- `/app/b/:branchId/sales-orders/:orderId/cancel` selects only unfulfilled quantities and previews release/refund obligations.
- `OrderStateHeader` names branch, customer, revision, promise, source owner and funding/reservation status with text, not color alone.
- `OrderLineProgress` separates ordered, fulfilled, cancelled, reserved, backordered and returned-to-POS counters without folding returns into new demand.
- `FundingPanel` shows verified, invoice-allocated, refund-reserved and refundable POS amounts with asOf/freshness labels.

## Quote and acceptance journey
- Quote picker shows number/revision/expiry/branch/customer and captured totals; unavailable owner quote reads block the flow rather than invent data.
- Explain that quote/hold does not reserve stock; the accept confirmation describes exact commitment and deposit terms.
- Capture fulfillment method, promise date, protected delivery/contact reference and acceptance evidence with merchant-required validation.
- Display server price/policy changes and require explicit customer confirmation before acceptance; local totals are never accepted as a quote hash.
- All-or-nothing versus explicit backorder policy is visible; unreserved obligations show Waiting for stock, never Reserved.
- After accept, refresh order/reservation and availability reads; do not optimistically subtract local stock or mark a deposit received.
- Amendment compares old/new unfulfilled quantities/terms and preserves fulfilled revision history; approvals and customer consent are explicit.
- Paid reservation expiry offers supervised resolution; no automatic Extend or Cancel action conceals money obligations.

## Deposit and partial fulfillment
- Deposit panel launches POS-owned funding flow with required register/shift for cash or verified provider attempt for electronic funds.
- Show required minimum, confirmed funding and remaining requirement separately; a typed transaction reference cannot set Paid.
- Keep typed `CASH_ADVANCE`/`PROVIDER_CAPTURE` funding references from POS for allocation and refunds; cash refund requires authorized register/shift, and electronic refund uncertainty retains the reserved amount. Quote conversion cannot leave a second independently postable cart for the same acceptance.
- Electronic provider activation requires settlement readiness even if the merchant otherwise uses Phase-1 functions.
- Fulfillment wizard selects positive remaining quantities and displays captured selling unit/factor/base equivalent.
- Lot/serial selection shows server availability and safety status; a reserved item can still become unsafe and block issue.
- Preview server-allocated discount/tax/shipping/deposit and residual amounts alongside any new tender or approved AR.
- Show reservation consumption versus unreserved backorder allocation explicitly; do not subtract the order's own reservation twice.
- Final review binds planHash/expiry and selected quantities; changed remainder or funding forces re-prepare rather than silent adjustment.
- Successful result links one POS invoice and fulfillment; receipt reprint and handover confirmation cannot repost the sale.
- Handover captures recipient/acknowledgement/delivery reference separately; failed delivery directs to owner return/reversal rules.

## Cancellation, returns and close
- Cancellation screen excludes fulfilled quantities and shows reservation releases, unallocated funding, fees requiring separate POS approval and expected refund method.
- After cancellation, show Released stock and Refund pending independently; a provider timeout cannot become a green Refunded badge.
- Refund action uses the existing cancellation/advance reference and POS entitlement; no editable order balance or generic manual refund field bypasses caps.
- Return action opens original POS invoice/line with frozen pricing allocation and links the resulting return into history.
- Partial returns do not reopen ordered quantity; replacement demand requires an explicit new order/amendment decision.
- Close confirms goods/handover/funding obligations from server; unfinished refund or excess funding blocks close with a concrete owner link.
- A fully cancelled order and a partially fulfilled order with cancelled remainder retain different visible histories.

## API mapping and cache state
- All domain endpoints are under `/api/v1`; `GET /sales-orders` returns items/nextCursor/asOf and `GET /sales-orders/{id}` returns versioned detail/capabilities.
- Every collection/history summary extends shared `Page<T> = {items:T[],nextCursor:string|null,asOf:timestamp,sourceWatermark?:string,completeness:COMPLETE|LAGGING|PARTIAL}`; use bounded `cursor`/`limit`, restart on `CURSOR_INVALID`, and distinguish lagging/partial results from empty success.
- Detail DTOs include shared `id,version,state,allowedActions` and matching `ETag`; capabilities are additional metadata. Async status reads extend the shared job schema with its `operationId` reference, not an Operation response alias.
- `GET /sales-orders/{id}/history`, `/fulfillments`, `/fulfillments/{fulfillmentId}`, `/funding` and `/cancellations` support reloadable tabs and source links.
- `POST /sales-orders` sends quote/customer/promise/terms; `PATCH /sales-orders/{id}` updates allowed draft fields only.
- `POST /sales-orders/{id}/accept` sends quote revision/commercial hash/policies/evidence; `/amendments` sends basedOnRevision/changes/consent/reason.
- `/reservation-extensions` uses `POST` with reservation IDs/deadline/approval; `/deposits` uses `POST` with method/amount/shift or verified provider attempt.
- `POST /sales-orders/{id}/prepare-fulfillment` sends line quantities/funding/tender plan and returns expiring planHash/totals/requiredActions.
- `POST /sales-orders/{id}/fulfillments` sends stable fulfillmentKey, planHash, allocations and owner payment/compliance inputs; use returned invoice/movements.
- `POST /sales-orders/{id}/fulfillments/{fulfillmentId}/handovers` records recipient/acknowledgement; no stock DTO is accepted there.
- `POST /sales-orders/{id}/cancellations`, `/refund-requests`, `/close` send remaining-line/refund/source/reason DTOs and render exact returned status.
- [Read models](../../../contracts/read-models.md) govern freshness; keys include authorization epoch/branch/order/revision/filter, and cross-branch navigation clears protected detail.
- Invalidate order/funding/fulfillment/history/availability after success; never optimistically mutate stock, refundable funds or financial totals.

## Operation recovery and error handling
- Use [browser session](../../../contracts/browser-session.md) cookie/CSRF transport, with no credentials/contact data in localStorage.
- Register `POST /api/v1/operations` with a stable registration `Idempotency-Key` and `{operationType,sourceType,sourceId,sourceVersion,branchId?}`; consume shared `Operation` with identity field `id`, not `operationId`. Uncertain registration uses source/action discovery or the same registration key.
- Stable client source UUID/version zero is only for allowlisted draft/resource creation with server create-permission/scope checks and registered UUID uniqueness. Registration has no business side effects; acceptance, deposits, fulfillment, refunds and financial posts require actual persisted owner drafts/reviews and current revisions.
- Bind `Operation-Id: Operation.id`, `Idempotency-Key: Operation.commandKey` and applicable `If-Match`; do not invent a domain key or substitute the registration key.
- Follow [operation recovery](../../../contracts/operation-recovery.md): scoped `GET /api/v1/operations?branchId=&sourceType=&sourceId=&cursor=` returns `Page<Operation>`, and `GET /api/v1/operations/{id}` restores authoritative state. Preserve `version`, `result?{resourceType,resourceId,resourceVersion}`, `safeErrorCode?`, `nextCheckAt?`, `allowedActions[]`; owner result fetches reauthorize.
- Render `PREPARED/RUNNING/SUCCEEDED/FAILED/RECONCILING/CANCELLED` separately; never resubmit unknown accept/deposit/fulfillment/refund under a new key.
- Follow shared transitions and immutable terminal results; `FAILED` requires owner-proven absence of a successful effect needing reconciliation, not a timeout. Cancelling unclaimed `PREPARED` is distinct from cancelling goods or refunding funds.
- Disable automatic mutation retries; only identical-key/body replay permitted by authoritative recovery can resume an uncompleted intent.
- `RECONCILING` keeps source references visible and offers refresh/escalation; no second fulfillment or capture button appears because a request timed out.
- `412 VERSION_CONFLICT` preserves unsent form data for comparison and reloads quantity/funding version; accepted quantities are never silently merged.
- `QUOTE_EXPIRED`, `PRICE_CHANGED`, `ORDER_REMAINDER_CHANGED`, `STOCK_UNAVAILABLE` and `FUNDING_UNRESOLVED` focus the exact review step.
- `REFUND_LIMIT`, `SOURCE_OWNER_CONFLICT`, `SHIFT_CLOSED`, `INVALID_UNIT`, `UNSAFE_LOT`, `DEPOSIT_POLICY` and `COMPLIANCE_BLOCKED` give owner-directed next actions.
- `401/403/404` clear inaccessible data; offline and `503` preserve recovery references without declaring failed money movement.
- Parse shared problem envelope `{type,status,code,title,correlationId,fieldErrors}`, not local `message`/`retryable` fields; operation binding/active-source conflicts require authoritative discovery.

## Permissions, accessibility and verification
- Branch order-view/draft/accept/amend/reserve/fulfill/cancel/handover permissions are separate from POS refund/deposit, credit approval and cost/contact/export grants.
- Target WCAG 2.2 AA: keyboard quantity allocation, labeled unit pairs, focusable error summaries, accessible progress tables and non-color pending state.
- Urdu layout isolates LTR order IDs/serials/PKR; small screens stack split fulfillment rows without hiding source quantities or final payable.
- Test quote acceptance without premature sale, partial 600/400 deposit allocations, concurrent cancellation conflict and frozen partial-return display.
- Test lost fulfillment response/reload yields one invoice and reprint cannot resubmit; unknown provider refund remains blocked for new intent.
- Test source-owner routing, cross-branch denial, protected contacts/costs, keyboard-only wizard and revoked permissions on an open form.
- [Pilot acceptance](../../../pilot-acceptance.md) requires owner integration and recovery evidence; offline fulfillment and duplicate online orchestration are excluded.
