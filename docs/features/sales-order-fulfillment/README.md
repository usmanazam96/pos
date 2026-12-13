# Sales orders and fulfillment

> **Core-first delivery priority (8 December 2026):** E1 after POS/inventory/AR/AP owners and reservation/eligibility gates. See the [approved execution roadmap](../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Backend design](../../design/features/sales-order-fulfillment/README.md) · [Frontend design](../../design/frontend/features/sales-order-fulfillment/README.md)

## Scope and ownership
- Optional Phase-2 counter/telephone sales orders for merchants needing deposits, scheduled collection/delivery or partial fulfillment.
- Generic Pakistan retail keeps ordinary immediate POS checkout; not every merchant must adopt order management.
- Currency is decimal PKR; taxes, delivery charges, credit and deposit policies are explicit merchant configuration.
- POS owns quotes, sales, tenders, verified captures/advances, refunds and cash; the retail feature owns counter-order orchestration, commitments and fulfillment workflow.
- Inventory owns reservation/stock/MWA, batch owns safety, credit owns AR, purchase AP and accounting consumes Phase-2 source facts asynchronously.
- Commerce's [online store integration](../online-store-integration/README.md) retains channel-specific order/payment/publication orchestration; these are not duplicate online-order tables or webhook endpoints.
- Retail and commerce reuse inventory/POS owner interfaces, but each source order has exactly one orchestrator and source identity; both reject commands for the wrong source owner.
- [Owner handoffs](../../design/contracts/owner-handoffs.md) specifies counter cash advances, allocation and refunds; specified does not mean implemented, and activation requires tested owner integration.
- This is a design target, with activation contingent on tested POS advance allocation and inventory reservation owner contracts.

## Quote to accepted order
- A sales clerk creates or selects an existing POS quote with customer, branch, currency, lines, units, price/tax basis, terms and validity.
- Quotes and held carts do not reserve stock, receive money or create AR; a price preview is not guaranteed availability.
- Acceptance revalidates quote expiry, prices/policies, unit versions, customer authority, stock and branch eligibility before committing an order.
- Link the accepted commercial snapshot to its POS quote revision; never rewrite the issued quote or fork a second quote lifecycle.
- Customer identity/contact is required for deposits and future handover; access is limited to staff assigned to the authorized branch/workflow.
- Record delivery/collection method, destination reference where needed, promise date, cancellation terms and acceptance evidence.
- Accepted line amendments preserve fulfilled history and create explicit revisions for remaining quantities/terms.
- Price changes before acceptance require confirmation; accepted prices remain captured unless an approved customer-accepted amendment changes the unfulfilled portion.

## Reservations and shortages
- Acceptance creates inventory-owned reservations atomically with the committed order; the order stores references, not an editable stock balance.
- Policy states whether the entire basket must be reservable or explicit unreserved backorder lines are allowed.
- A backorder is an obligation, not a negative reservation, a purchase receipt or proof of availability.
- Reserved quantities reduce the shared available-to-sell once; do not subtract them again in the order UI or channel publication.
- Reserving does not guarantee later lot safety; issue rechecks recall, expiry, serial ownership and regulated-product authority.
- Reservation deadlines and extension authority are explicit; unpaid/unstarted orders may expire and release once under approved policy.
- Paid or partially fulfilled orders do not silently expire or lose commitments; send them to supervised resolution with visible funds/customer obligations.
- Changing fulfillment branch requires an explicit reviewed routing/transfer flow; a URL branch switch never moves stock or deposit liability.

## Deposits and money
- Deposit records are POS-owned verified funding or cash advance documents linked to the order, not immediate sales revenue or credit AR.
- Cash deposit requires an open permitted register/shift and POS cash movement; electronic deposit requires verified provider result and settlement readiness.
- Owner funding references distinguish `CASH_ADVANCE` from verified `PROVIDER_CAPTURE`; cash refunds require an authorized open shift, while uncertain electronic refunds retain POS's reserved entitlement.
- Order displays funded, allocated, refund-reserved and refundable amounts from POS, never a manually editable paid flag.
- Deposit terms define minimum required before confirmation and how confirmed funds are allocated across partial fulfillment.
- A deposit may be split over multiple invoices; total invoice allocations plus confirmed/reserved refunds cannot exceed verified funds.
- Remaining customer debt is posted through credit only when a sale with approved on-account amount is posted, not when the quote is created.
- Tender fees are not discounts on order gross; provider settlement handles evidence and owner-approved fee treatment separately.
- Unknown capture/refund status remains reconciling; neither cancellation nor a user-entered bank reference proves payment completion.

## Partial fulfillment and returns
- Each fulfillment selects remaining accepted order-line quantities and exact unit conversion, eligible lot/serial, collection/delivery evidence and funding plan.
- Inventory consumes the linked reservation in the same transaction as POS invoice/tender allocation, any approved AR and fulfillment record.
- Unreserved backorder portions must first pass live allocation/reservation policy; other orders' commitments cannot be stolen.
- A fulfillment has a stable unique source key mapping to one invoice; response loss must not create another shipment, sale or stock issue.
- Split invoices carry deterministic shares of captured order discount, tax, shipping and deposit; final slice receives the remaining paise only once.
- Keep ordered, fulfilled, cancelled-unfulfilled, reserved and backordered quantities distinct; returned quantities do not automatically reopen demand.
- Handover/proof of delivery records are separate from invoice posting; failed delivery requires owner-approved return/reversal, not deletion of fulfillment.
- Return uses original POS invoice lines, frozen price/discount/tax and stock disposition; order history links the result without issuing a second refund.
- Exchange is an owner POS return/new sale or explicit new order amendment, not a negative fulfillment line.

## Cancellation and completion
- Cancel only unfulfilled quantities; concurrent cancellation/fulfillment must serialize so the same units cannot be both cancelled and sold.
- Release associated unconsumed reservations once and retain ordered/fulfilled/cancelled counters and reason.
- Compute refundable unallocated funding through POS; refund requests reserve entitlement before external delivery to prevent double refund.
- Any cancellation charge requires disclosed terms, explicit approval and POS billing/tax treatment; do not silently net fees from the deposit.
- Cancellation can release stock while refund remains pending; show `CANCEL_PENDING_REFUND` until confirmed financial disposition.
- Fully fulfilled means goods have been invoiced/issued; closed additionally requires handover and resolution of remaining funding/obligations.
- Order states include `DRAFT`, `AWAITING_DEPOSIT`, `CONFIRMED`, `PARTIALLY_FULFILLED`, `FULFILLED`, `ON_HOLD`, `CANCEL_PENDING_REFUND`, `CANCELLED`, `EXPIRED`, `CLOSED`.
- State labels never replace the separate POS funding state, inventory reservation status and handover status.

## Permissions and recovery
- Separate order-view/draft/accept/amend/reserve/fulfill/cancel/handover/audit grants; deposit/refund/credit permissions remain with owner modules.
- Approval reasons are mandatory for expiry extension, price amendment, cancellation exceptions and below-policy deposits.
- Branch/customer/contact/cost/export fields are server-scoped; fulfilled history is immutable and corrections retain source references.
- Use optimistic versions for edits and transactional guards for remaining quantities, reservations and payment allocations.
- Follow [operation recovery](../../design/contracts/operation-recovery.md): registration returns `Operation.id` for `Operation-Id` and `Operation.commandKey` for domain `Idempotency-Key`, distinct from the registration key. State/version and `result{resourceType,resourceId,resourceVersion}` follow the shared schema, not an `operationId` response alias.
- Stable client source UUID/version zero is only for allowlisted draft/resource creation with create-permission/scope checks and registered UUID uniqueness; registration has no business side effects. Acceptance, deposits, fulfillment, refunds and financial posts require actual persisted owner drafts/reviews and current revisions.
- Scoped list/history/discovery extend shared [read-model](../../design/contracts/read-models.md) `Page<T>` including `asOf`, nullable `nextCursor`, optional `sourceWatermark` and `completeness`; details expose `allowedActions`/version. Errors use `{type,status,code,title,correlationId,fieldErrors}`.
- Never resubmit an unknown accept/deposit/fulfillment/refund with a fresh key; external delivery/provider steps use outbox reconciliation.
- English/Urdu, keyboard-only quantity selection, accessible split-fulfillment tables and explicit pending/unknown labels are required.
- Offline writes are blocked; a printed quote or locally cached order does not authorize stock or money movement.

## Acceptance and limits
- Accepting a POS quote reserves inventory once without posting a sale; quote conversion alone reserves nothing.
- Concurrent counter order and POS last-unit checkout produce one valid allocation, not negative tracked stock.
- A PKR 1,000 deposit split PKR 600/400 over two fulfillment invoices cannot also be refunded or reused elsewhere.
- Partial fulfillment and cancellation race yields one legal quantity split, one inventory consumption/release set and no duplicate invoice.
- Cancel after capture releases eligible stock but remains refund-pending after a provider timeout; reload restores the original operation.
- Unsafe reserved lot blocks fulfillment; reallocation is explicit and never rewrites original serial/lot history.
- Repeated partial returns preserve frozen order allocation; shipping/discount residuals and total funded allocations reconcile exactly.
- Online channel orders remain under existing channel orchestration; counter routes reject channel-owned source commands.
- [Pilot acceptance](../../design/pilot-acceptance.md) includes deposits, split invoices, cancellation and recovery; recurring subscriptions, route optimization and foreign-currency orders need separate scope.
