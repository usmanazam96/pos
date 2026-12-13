# POS backend design

> **Core-first delivery priority (8 December 2026):** C2 cash sale; C3 returns/cash control; C5 credit integration; P1 extra counter convenience. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../features/pos/README.md) · [Shared architecture](../../architecture.md)

## Read and recovery contracts
- [Counter reads](../../contracts/counter-reads.md#pos) defines concrete cart/held, quote, invoice, returnable allocation, shift/close-preview, refund and delivery list/detail/history projections and permissions. These are documented additions, not implemented endpoints.
- Follow [durable operation recovery](../../contracts/operation-recovery.md): prepare `POST /api/v1/operations {operationType,sourceType,sourceId,sourceVersion,branchId}`, discover scoped list/detail states, and send `Operation-Id` plus `Idempotency-Key` on domain commands. Local results commit with domain changes; unknown provider results reconcile without a blind new key.
- [Scan handoff](../../contracts/counter-reads.md#scan-to-cart-handoff) binds `resolutionId,deviceId,eventId,cartId,cartVersion` and the exact resolved payload server-side; atomic event claim and cart mutation are POS-owned. Retry retains event identity; intentional repeat has a new event; manual input carries no fake scan.
- [Scale proof](../../contracts/counter-reads.md#scale-proof) binds quantity/unit/gross/tare/stability/device time and expiry to a specific draft line/revision. POS validates and consumes proof once with the line mutation; identical command replay is not reuse on another line.
- [Printing discovery](../hardware-integration/printing.md#asynchronous-document-to-job-discovery) uses invoice ID/receipt revision, not a mandatory checkout job ID. Sale may commit before hardware creates a job; display `pending/notRequested/jobs` independently of payment outcome.
- Adjacent owners: [pricing/promotions](../pricing-promotions/README.md) for discount decisions, [warranty/repairs](../warranty-repairs/README.md) for after-sale service, [sales-order fulfillment](../sales-order-fulfillment/README.md) for order/reservation context, and [payment settlement](../payment-settlement/README.md) for clearing reconciliation. None lets POS repost a historical invoice or printer failure.
- [Owner handoffs](../../contracts/owner-handoffs.md) specifies POS cash advances, source-typed funding reads/guards, pre-issued repair-parts billing without a second stock issue, cumulative promotion allocations and settlement fee/dispute facts. These extend the interfaces below without adding public stock-skip or balance-edit permissions.

## Ownership and components
- Runtime follows the shared architecture baseline for Java and Spring versions; Spring Boot modular monolith, PostgreSQL, Flyway; packages below are design targets.
- `com.retail.pos.api` exposes controllers/DTOs; `application` contains `CartService`, `QuoteService`, `CheckoutService`, `ReturnService`, `ShiftService` and `ReceiptService`.
- `pos.domain` owns calculation rules and document lifecycles; `pos.infrastructure` implements persistence, document numbering and payment/receipt adapters.
- POS owns captured invoices, tenders, returns, exchanges and register settlement, not catalog, stock, cost, customer profiles or AR.
- Inventory application interfaces allocate stock/lots, consume linked order reservations and price movements using MWA; batch owns physical identity, provenance and safety status.
- Customer supplies profile, loyalty and tier eligibility; credit owns AR and credit-limit enforcement. Sourcing owns order demand/allocation, not POS holds.
- Compliance supplies posting authorization; presentation supplies customer labels; cash operations records phase-1 drawer movements through its application interface.

## Storage and invariants
All tables use UUID IDs and `tenant_id`; branch-scoped rows carry `branch_id`. Composite foreign keys include tenant and, for branch-owned parents, branch.
All monetary totals use `NUMERIC(19,2)`, quantities `NUMERIC(20,6)`, unit prices/intermediates `NUMERIC(24,8)`; arithmetic uses `BigDecimal`.
| Table | Key fields and constraints/indexes |
| --- | --- |
| `pos_cart` | branch, register, operator, customer nullable, shift, status, quote reference, version; index `(tenant_id,branch_id,operator_id,status,updated_at)` |
| `pos_cart_line` | cart, variant, unit mapping, quantity, weight/source/tare/time, scan qualifier, requested discounts; unique `(tenant_id,cart_id,line_no)` |
| `pos_quote` / `pos_quote_line` | branch number, version, captured offer and conversion, validity, converted invoice; unique branch number and converted invoice |
| `pos_invoice` | branch number, type, customer, shift, operator, posted time, business date, totals, rounding, correlation; unique `(tenant_id,branch_id,number)` |
| `pos_invoice_line` | invoice/line number, identity/name/SKU/barcode snapshots, rendered label/policy version, unit/factor/base qty, tier, price, discounts/tax, warranty policy/start; unique invoice line number |
| `pos_line_allocation` | line, inventory movement/allocation ID, lot, serial, receipt provenance, base quantity; unique source allocation; no duplicate stock balance |
| `pos_tender` | invoice, method, amount, cash received/change, electronic reference, payment attempt or capture-allocation reference; positive amount; immediate-payment reference unique by provider account, split prepayments unique by capture allocation |
| `pos_payment_attempt` | branch, cart/version/hash, provider, merchant reference, amount, status, provider reference, reconciliation deadline; unique tenant merchant reference |
| `pos_return` / `pos_return_line` | original invoice/line, branch, quantity/base quantity, original financial basis, condition, restock decision, reason, approval and refund references |
| `pos_refund_attempt` | return, provider reference, status, amount, original payment reference; unique merchant refund reference; captures pending/unknown refunds |
| `pos_return_guard` | original invoice line, cumulative returned base quantity and refunded amount; unique tenant/original line; mutable concurrency guard, not an edited invoice |
| `pos_shift` / `pos_shift_close` | branch/register/operator, float, state/version; close captures tender expected/count/variance, reason and supervisor; one open shift per register by partial unique index |
| `pos_exchange` | linked return/new invoice, net settlement, immutable posting reference; unique links prevent reuse |
| `pos_audit` | tenant/branch actor, action, reason, before/after permitted values and document references; append-only |
Document sequence rows are locked per tenant/branch/document type; gaps are allowed, duplicates are not. IDs remain independent of human numbers.
Posted invoice/return/tender records are immutable; derived return guards and workflow attempts are separate mutable records. Corrections append reversals.
Invoice/time indexes cover `(tenant_id,branch_id,business_date,posted_at)` and customer/operator reporting; allocation indexes support original-line/serial return lookup.

## HTTP contracts
All paths start `/api/v1`; tenant comes only from the verified session. Branch IDs are authorized, never trusted as tenant selectors.
Draft responses carry `ETag`; draft mutations require `If-Match`. Side-effect commands require `Idempotency-Key`.
Money/quantity DTO fields are decimal strings; timestamps are UTC ISO-8601, business dates derive from configured branch timezone (Pakistan display where applicable).
| Method/path | Request fields | Response fields |
| --- | --- | --- |
| `POST /pos/shifts` | branchId, registerId, openingFloat | 201: id, status, openedAt, version |
| `POST /pos/carts` | branchId, registerId, shiftId, customerId? | 201: id, version, status |
| `PATCH /pos/carts/{id}` | customerId?, notes?, lines[{lineId?,lineRevision?,variantId,unitId,quantity,weight?,inputSource,scan?:{resolutionId,deviceId,eventId,cartId,cartVersion},scanResolutionId?,scaleReadingId?,discountRequest?}]; bound scan/scale rules above | 200: version, lines, totalsPreview, warnings; replayed event adds nothing |
| `POST /pos/carts/{id}/hold` | reason? | 200: id, status=HELD, version; no reservation |
| `POST /pos/carts/{id}/resume` | registerId, shiftId | 200: version, repricedLines, availabilityWarnings |
| `POST /pos/carts/{id}/quote` | validUntil?, notes? | 201: quoteId, number, capturedTotals |
| `POST /pos/quotes/{id}/convert` | shiftId, registerId | 201: cartId, version, priceChanges; conversion is not posting |
| `POST /pos/carts/{id}/prepare-checkout` | version, complianceRecordId?, requestedTenders | 200: checkoutHash, totals, expiresAt, requiredActions |
| `POST /pos/carts/{id}/payment-attempts` | checkoutHash, method, amount, providerToken | 202: attemptId, status, pollUrl; token is not PAN |
| `GET /pos/payment-attempts/{id}` | none | 200: status, amount, safeReference, nextAction |
| `POST /pos/carts/{id}/post` | checkoutHash, tenders[{method,amount,receivedCash?,reference?,attemptId?}], onAccountAmount?, linkedReservationId?, overrideApprovalId? | 201: invoiceId, number, totals, tenders, receiptUrl, receiptRevision; replay identical; hardware jobId not required |
| `POST /pos/invoices/{id}/returns` | lines[{lineId,quantity,unitId,condition,restockChoice}], reason, refundPlan, approvalId?, complianceRecordId? | 201: returnId, refundStatus, totals, movementIds |
| `POST /pos/exchanges` | originalInvoiceId, returnLines, newCartId, checkoutHash, settlement, approvalId? | 201: exchangeId, returnId, invoiceId, netSettlement |
| `POST /pos/invoices/{id}/reverse` | reason, approvalId, refundPlan | 201: reversalId, refundStatus; original retained |
| `GET /pos/invoices/{id}/receipt` | audience=customer, locale, format | 200: captured customer-safe receipt or authorized document download |
| `POST /pos/invoices/{id}/receipt-deliveries` | channel, approvedDestinationRef | 202: deliveryId, status; reprint/share never reposts sale |
| `POST /pos/shifts/{id}/close` | countedByTender, varianceReason?, approvalId? | 200: closeId, expectedByTender, varianceByTender |
| `GET /pos/reports/sales` | branchId, from/to business dates, register/cashier/item/category/customer?, format | 200: rows, totals, cursor or restricted CSV |
Errors use the shared `{type,status,code,title,correlationId,fieldErrors}` problem envelope without payment secrets or evidence; 401/403 cover session/permission failure and inaccessible objects return 404. Retry eligibility comes from the authoritative operation state, not a generic financial retry flag.
412 `VERSION_CONFLICT`; 409 `IDEMPOTENCY_PAYLOAD_MISMATCH`, `CHECKOUT_CHANGED`, `STOCK_UNAVAILABLE`, `SERIAL_UNAVAILABLE`, `CREDIT_LIMIT`, `RETURN_LIMIT`, `SHIFT_CLOSED`.
422 `INVALID_UNIT_PRECISION`, `FRACTIONAL_PACK`, `INSUFFICIENT_CASH`, `TENDER_REFERENCE_REQUIRED`, `OVERRIDE_REQUIRED`, `COMPLIANCE_BLOCKED`, `UNSAFE_LOT`, `UNKNOWN_WEIGHT_FORMAT`; 503 `DEPENDENCY_UNAVAILABLE`.
Unknown external payment state returns 202 `PAYMENT_RECONCILING`, not a fresh charge instruction. Rejected commands do not masquerade as invoices.

## Lifecycle and calculation
Cart states: `OPEN -> HELD -> OPEN -> POSTED` or `ABANDONED`; quotes retain immutable issued snapshots, with explicit expiry/conversion links.
Held carts and quotes reserve neither quantities nor lots. Resuming/converting re-resolves catalog, price, tax, stock, compliance and receipt policy.
Server calculates extended price, authorized line/order discount, configured line tax, currency rounding, then payable; allocate order discounts with deterministic residual cents.
Tax-inclusive prices are backed out using the configured rate; persist the full basis, per-line tax and rounding decision. No universal GST rate is built in.
Use explicit unit/pack price first, otherwise disclosed base-price derivation. Validate precision before exact base conversion; variable weight uses actual net weight, never count-to-kg guesses.
Cash change applies only to received cash; applied tenders plus approved AR must equal payable. Zero-priced lines and price/discount overrides require explicit permission.
Returns apportion original discounts/tax in base units, using deterministic final residual cents; total returned quantity and refunds cannot exceed original entitlements.
Serial warranty starts at recorded sale date using a policy snapshot. Returnable allocations retain original factor, lot, serial and provenance across pack/piece returns.

## Transaction and concurrency boundary
1. Prepare checkout computes an expiring hash over cart version, prices, policy versions, tender amount and approvals; this is a preview, not a stock/credit guarantee.
2. Before external payment authorization/capture, validate live compliance and seller authority. Make provider I/O outside database transactions/locks with a stable merchant reference.
3. Persist provider outcomes separately; timeout means unknown. Poll/query the provider or process authenticated callbacks; never assume failure or issue a second charge blindly.
4. Posting starts one database transaction through `CheckoutService`; no participating module uses `REQUIRES_NEW`.
5. Claim unique `(tenant_id,operation,key)` idempotency record with canonical payload hash; serialize concurrent duplicates, replay stored status/body, reject changed payload.
6. Acquire shared safety/branch and applicable period/compliance guards, then credit account, cart/payment document guards, shift/cash scope, inventory cost/pool and reservation/segment rows in the shared architecture order. Recheck version/hash and eligibility under these locks; never lock cart or stock first and acquire credit/safety guards later.
7. Resolve FEFO eligible physical lots via inventory/batch, constrain to scanned identity, validate serial ownership, exclude all enabled-channel firm commitments, and consume linked reservation once.
8. Inventory MWA determines cost independently of FEFO. Authorized negative-stock policy never bypasses expiry/recall/quarantine, regulatory rules or required physical tracked allocation.
9. Insert immutable invoice/allocations/tenders, inventory movements, cash movements, approved AR, compliance evidence link/entitlement consumption, outbox and idempotent response atomically.
10. If final checks fail after external approval/capture, roll back all business posting and queue void/refund reconciliation against the existing attempt; never fabricate a posted sale.
Returns lock original-line guards and allocations; stock restoration/quarantine, credit/cash adjustments and return document commit together. Provider refund delivery remains an external saga.
Exchanges execute linked return and new sale in one transaction with fresh eligibility and net settlement; they never edit the original invoice or replenish compliance allowance implicitly.
Shift close locks the same shift guard as posting, sums posted cash/refunds and operational drawer movements, then stores counts/variance/approval. Cash posting cannot race a closed drawer.

## Integration events and safety
Publish `SalePosted`, `SaleReturned`, `SaleReversed`, `ExchangePosted`, `ShiftClosed` and `ReceiptDeliveryRequested` through the same-transaction outbox.
Envelope: `eventId,tenantId,branchId,aggregateId,aggregateVersion,occurredAt,schemaVersion,correlationId`; consumers use an inbox unique on tenant/consumer/event ID.
Reports, notifications and phase-2 GL consume immutable source amounts; GL does not create another editable AR/AP ledger. Phase-1 cash operations are required.
Barcode results are hints until posting validates mappings/qualifiers; availability reads inventory, never a POS-maintained balance ledger.
Cashier sees own authorized branch/shift; supervisor approvals gate returns, shortages and overrides; managers configure limits and report scope. Reasons and before/after values are audited.
Customer receipt channels all use captured presentation labels; internal identity stays restricted. Mandatory statutory identity overrides suppression; do not expose compliance evidence via receipts.
Store provider tokens/references only, never PAN/CVV; redact callbacks, logs and exports. Evidence remains in the compliance module, not cart notes or customer history.
No offline posting is promised: disconnects block sale/credit/compliance posting. Receipt printing may be retried after a confirmed online sale.

## Channel prepayments (required before online capture activation)

`PosPaymentPort.recordVerifiedCapture` accepts an authenticated provider-account/transaction reference, amount/currency, source order and immutable verification evidence reference. Persist `pos_capture` with unique `(tenant_id,provider_account_id,provider_transaction_id)`, verified amount, refunded amount and version; an order reference replaces the cart-only context for channel attempts. This is POS-owned funding, not a channel balance or posted invoice.

`pos_capture_allocation` links a capture to an invoice tender and economic-operation key, unique per capture/invoice/allocation operation. Under the payment guard, total active invoice allocations plus confirmed refunds and reserved pending-refund amounts cannot exceed captured funds. Channel fulfillment calls `allocateCapture` within sale/stock posting; it never captures again. `pos_tender` remains the invoice allocation record. Refund reservations block concurrent spend while a provider outcome is unknown; confirmed failure releases the reservation, confirmed success appends a refund fact.

For a posted sale return, append an allocation reversal for the returned amount and reserve its refund in the same transaction, so that amount is not counted both as an active allocation and a refund. Channel sales carry a channel/order/fulfillment-branch context instead of requiring a cashier drawer; register/shift is required only when an actual cash tender is taken. Noncash channel funding never creates a fictitious drawer movement.

Capture publishes `CustomerAdvanceCaptured` (debit provider clearing, credit customer advances in GL). Fulfillment publishes the linked advance allocation as part of `SalePosted` (debit advances instead of debiting provider clearing again); pre-shipment refund publishes `CustomerAdvanceRefunded`. Provider fees/settlement are separate reconciliation facts. A source registry distinguishes immediate checkout capture recognized by its sale from channel advance recognition, so the same capture cannot post both treatments. Partial shipment/refund retries retain original references and residual cents. Failed immediate checkout still uses compensation, not an automatic order advance.

These are internal owner interfaces; an external caller cannot declare itself paid. Online activation requires their PostgreSQL concurrency tests and verified provider contract. Test two simultaneous shipments plus a refund against one capture: their combined allocation/refund commitment must never exceed captured amount; receipt/stock is absent until fulfillment actually posts.

## Jobs and recovery
Reconciliation jobs find unknown payments/refunds, query by stable reference, ingest callback inboxes and resolve to posted, voided/refunded or manual-review states.
Expired unposted captured attempts require compensation; captured-but-unmatched provider records alert finance. Never retry an external charge as ordinary outbox delivery.
Outbox retries use backoff/dead-letter alerts; receipt delivery failures do not reverse stock. Reprints read the immutable snapshot and do not allocate a new invoice number.
Projection rebuilds reconcile sales/returns/tenders/shift totals by branch/business date; reports expose watermark/lag rather than inventing authoritative availability.
Provider and receipt-sharing adapters activate only after credentials, supported retry/refund semantics and merchant approval are verified; tax/compliance settings require applicable legal review.

## Concrete backend validation scenarios
- Concurrent last-unit checkouts: exactly one invoice/movement; held cart remains unreserved and the other checkout gets `STOCK_UNAVAILABLE`.
- Mixed cash/card/AR sale retried with identical key returns identical invoice; altered tender payload gets 409 and no extra charge/movement/AR.
- Provider timeout followed by successful callback: one payment attempt is reconciled; final stock failure produces void/refund work, no invoice.
- Inject failure after inventory/credit application calls: invoice, stock, reservation consumption, cash, AR and outbox all roll back.
- 0.750 kg at PKR 320/kg equals PKR 240.00; equivalent 750 g consumes the same base quantity; stale/unknown weight input fails.
- Six-piece pack at PKR 600 permits two-piece PKR 200 return before original tax/discount; concurrent later returns cannot exceed six pieces or the original refund cap.
- Recalled/expired scanned lot cannot switch to a good lot; serial sold at another register fails, including supervisor oversell requests.
- Price/policy changes after hold require revalidation; mandatory receipt identity and compliance entitlement checks survive direct API calls and hidden badges.
- Expired/damaged/unidentified returns enter quarantine; approved exchange refreshes compliance and does not automatically restore an allowance.
- Shift-close/post race produces a deterministic winner; out-of-tolerance counts need a different authorized approval where configured.
- Cross-tenant invoice IDs, cross-branch cashiers, unauthorized price edits, protected report exports and receipt metadata disclosure are denied.
- Printer failure and later product rename leave the same invoice, receipt label, amounts and stock; report totals reconcile by business date.
