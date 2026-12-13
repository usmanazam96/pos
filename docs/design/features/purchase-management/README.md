# Purchase management backend design

> **Core-first delivery priority (8 December 2026):** C4 procurement, partial receipts, invoice/return/AP ownership; E1 extra automation. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../features/purchase-management/README.md) · [Shared architecture](../../architecture.md)

The [owner handoff contracts](../../contracts/owner-handoffs.md) define purchase-owned settlement effects and repair supplier-claim credit/replacement verification. Claim acceptance alone cannot reduce AP or receive stock; preserve the original receipt/claim entitlement and return immutable owner sources after authorized posting.

## Review contract completion

These are proposed additions, not implemented endpoints. Existing routes and response fields below remain compatible. [Business reads](../../contracts/business-reads.md#purchase-management) defines supplier, PO revision/line, receipt/provenance, invoice/match, payment/allocation, open-item and delivery-job list/detail/history DTOs, pagination and ETags. Strong detail/operation reads, not lagging purchase reports, establish posting outcomes. [Browser sessions](../../contracts/browser-session.md) supplies browser transport separately from machine token APIs.

| Additional command under `/api/v1` | Request and result |
| --- | --- |
| `POST /purchase/supplier-drafts` | `{profile:{names,contact,address,city,terms,taxIds?}}` → `201 {id,version,state:DRAFT,duplicateCandidates}`; no supplier activation or AP effect |
| `PATCH /purchase/supplier-drafts/{id}` | permitted profile fields with `If-Match` → draft/new version/duplicate candidates |
| `POST /purchase/payment-intents` | existing payment fields `{supplierId,branchId,amount,method,reference,allocations,unappliedAdvanceAmount}` → `201 {id,version,state:DRAFT}`; validates scope and totals but neither pays nor reserves invoice balance |
| `PATCH /purchase/payment-intents/{id}` | those draft fields with `If-Match` → new version; blocked while its operation is active/uncertain |
| `PATCH /purchase/receipts/{id}` | draft-only delivery note/location/lines/discrepancy changes, `reason`, `If-Match` → `{id,version,discrepancies}`; posting evidence cannot be edited |
| `POST /purchase/order-generation-requests` | `{approvedAllocationIds,allocationVersions}` → `201 {id,version,state:DRAFT,selectionHash}`; freezes exact group selection without consuming demand; existing from-allocations command accepts additive `requestId,expectedVersion` |

Supplier `PATCH` requires supplier ETag and reason; contact/tax duplicate detection returns review candidates, never automatic merge. Order/receipt ETags and immutable approved revision remain distinct. Existing `POST /purchase/suppliers` accepts additive `draftId,expectedVersion`; existing `POST /purchase/payments` accepts additive `intentId,expectedVersion`. The registered browser path requires these durable sources; older integrations remain on their existing idempotent routes until explicitly migrated, without weakening business uniqueness.

Recovery follows [durable operations](../../contracts/operation-recovery.md): `POST /operations {operationType,sourceType,sourceId,sourceVersion,branchId}` before dispatch, then the existing domain command with `Operation-Id` and `Idempotency-Key: commandKey`. Register `purchase.supplier-create` against supplier draft, `purchase.order-generate` against the durable order-generation request/version, `purchase.order-issue` against approved PO revision, `purchase.receipt-post` against receipt draft, `purchase.invoice-approve` against invoice revision and `purchase.payment-post` against payment intent. Existing supplier edits can recover by version/history. The result reference points respectively to supplier, generation request with committed order mapping, issued order, posted receipt, invoice/AP entry or payment. The generation request stores result links atomically with POs; allocation uniqueness still prevents two different requests buying the same demand. Tenant-wide supplier creation uses explicit organization scope, not a forged branch grant.

Discover through scoped `GET /operations` and `GET /operations/{id}` after reload, even when the create response ID was lost. States are `PREPARED/RUNNING/SUCCEEDED/FAILED/RECONCILING/CANCELLED`; live authorization is checked on discovery and result retrieval. Local supplier/PO/receipt/AP effects, operation result, command receipt and outbox commit atomically. Supplier communication and electronic payments persist provider dispatch outbox/attempt first, then reconcile callback/status outside locks; unknown provider result is never `FAILED` merely because a lease expired. PO issue success and delivery-job failure are separate: retry delivery under the original delivery identity, never issue a second PO. Read failure/404 or a report missing a payment never permits a blind repeat.

Requirements alignment: supplier master, partial receipts, supplier-wide invoice uniqueness and operational AP remain owned here; [payment settlement](../payment-settlement/README.md) reconciles provider clearing and fees, not a second supplier liability. Acceptance: register a payment intent, lose the posting response and reload with only authenticated context; discovery returns the same payment/allocation result or `RECONCILING`, never a second payment. A receipt posting timeout resolves to one stock movement and preserves its approved PO revision, while a receiver-only user receives no unit costs from list, detail, history or operation results.

## Ownership and Java components
- Runtime follows the shared architecture baseline for Java and Spring versions; Spring Boot modular monolith, PostgreSQL and Flyway; phase 1 supports PKR only.
- `com.retail.purchase.application` contains `SupplierService`, `PurchaseOrderService`, `ReceiptService`, `InvoiceMatchService`, `SupplierReturnService` and `PayablesService`.
- `purchase.domain` owns document states, matching tolerances and AP ledger rules; `purchase.api` exposes DTOs; infrastructure owns repositories, numbering and supplier communication adapters.
- Purchase owns suppliers, PO versions, receipts, supplier invoices/credits, operational AP entries, payments and allocations. Supplier balances are derived, never edited.
- Sourcing owns coverage/offers, reviewed demand, supplier selection and allocations, including order-planning alternatives; purchase consumes approved allocation groups.
- Inventory owns balances/movements/reservations and MWA valuation; batch owns lot identity, receipt provenance and safety state. Purchase owns captured receipt economics, not another stock ledger.
- Catalog owns units, tracking and tax classification. Customer owns profile/loyalty, credit owns AR; neither is a supplier AP ledger.
- Phase-1 cash operations records supplier cash disbursements. Phase-2 GL consumes source events and reconciles AP control accounts without creating a second editable payable balance.

## Schema and constraints
Every table has UUID IDs and `tenant_id`; documents/entries include `branch_id`. Composite FKs enforce tenant and branch consistency for branch-owned references.
Money totals are `NUMERIC(19,2)`, quantities `NUMERIC(20,6)`, unit prices/costs/intermediates `NUMERIC(24,8)`; all calculations use `BigDecimal`.
| Table | Key fields and integrity rules |
| --- | --- |
| `purchase_supplier` | legal/display name, phone/address/city, NTN/STRN optional, contacts, terms, active/version; indexed tenant/name and reviewed duplicate fingerprints |
| `purchase_order` | branch number, supplier, delivery location, terms/currency, status, current approved version, actor/approver, expected date, version; unique tenant/branch/number |
| `purchase_order_revision` | order/revision, frozen header/totals/approval, amendment reason; unique tenant/order/revision; approved snapshots immutable |
| `purchase_order_line` | revision/line, variant/unit/factor, ordered base qty, cost basis, discount/tax, demand/allocation IDs, offer snapshot/version, approved tolerance |
| `purchase_order_line_guard` | stable line identity, accepted/cancelled base qty and version; unique tenant/order/stable-line; derived guard, not replacement of receipt ledger |
| `purchase_generation_link` | source allocation revision/group, supplier/delivery/terms grouping key, PO line; unique tenant/source allocation segment/generation revision |
| `purchase_receipt` | branch number, PO/approved revision, delivery note, location, state, actor/time, discrepancy; unique tenant/branch/number |
| `purchase_receipt_line` | receipt/line, PO stable line, actual/accepted/rejected base qty, supplier unit/factor, billing unit, unit cost, gross/tare/net/source, quality state |
| `purchase_receipt_allocation` | receipt line, batch receipt-provenance ID, lot/serial, accepted base qty, captured cost allocation; unique tenant/source allocation |
| `purchase_discrepancy` | delivery/receipt, rejected-only or variance quantities, reason, independent approval, attachment reference; does not imply owned stock |
| `purchase_supplier_invoice` | supplier, raw/normalized external number, invoice/due dates, branch, matched amount/tax/charges, status/approval; unique tenant/supplier/normalized number |
| `purchase_invoice_match` | invoice line, PO revision line, receipt line, matched qty/value, tolerance decision; locked receipt-match guard prevents duplicate invoicing quantity |
| `purchase_supplier_return` / `purchase_return_line` | original receipt/allocation, quantity/factor, lot/serial, reason, approval, movement ref, supplier credit reference; immutable when posted |
| `purchase_return_guard` | original receipt allocation, cumulative returned qty; unique tenant/allocation; guards net accepted-not-returned limit |
| `purchase_ap_entry` | supplier/branch, source kind/ID, debit/credit signed amount, currency, document/due date, posting time, reversal link; unique tenant/source kind/source ID |
| `purchase_payment` | supplier/branch, amount, method, reference, state, advance flag, actor, external attempt; positive amount and unique verified provider/account/reference |
| `purchase_payment_allocation` | payment/credit entry, invoice/open-item entry, amount, reversal ref; append-only; guard outstanding balances under lock |
| `purchase_ap_guard` | supplier/open-item, settled amount/version; tenant-aware unique key; serializes payments/credits/allocations |
Supplier tax/contact duplicate keys generate review candidates, not automatic merges; optional or shared phone/tax data must not collapse distinct entities.
Index PO status/expected date by tenant/branch and supplier; receipt allocations by tenant/original provenance; AP by tenant/supplier/branch/due date.
Positive accepted quantity is required on posted receipt lines; accepted/rejected segments reconcile to actual received quantity. Rejected-only delivery uses discrepancy records, not zero-quantity stock entries.
Supplier invoice uniqueness applies across branches for that supplier. Normalize documented whitespace/case rules while retaining raw numbers and leading zeros.
Posted receipt/invoice/return/AP/payment allocations are append-only; corrections create linked reversal/credit/debit records. Mutable aggregate progress is derivable from source entries.

## REST methods and payload contracts
Prefix all paths with `/api/v1`; derive tenant from verified session and enforce branch authorization. Decimal values are strings and stored times are UTC.
Draft edits return `ETag` and require `If-Match`; mutation commands require `Idempotency-Key` with tenant/operation/key uniqueness, payload hash and identical-result replay.
| Method/path | Request fields | Response fields |
| --- | --- | --- |
| `POST /purchase/suppliers` | names, contact, address, city, terms, taxIds? | 201: supplierId, version, duplicateCandidates |
| `PATCH /purchase/suppliers/{id}` | editable fields, reason | 200: id, version |
| `POST /purchase/orders/from-allocations` | approvedAllocationIds, allocationVersions | 201: orders[{id,supplierId,deliveryBranchId,lineIds}], sourceLinks |
| `POST /purchase/orders` | supplierId, branchId, locationId, terms, currency=PKR, lines[{variantId,unitId,quantity,unitCost,tax,discount,allocationId?}] | 201: orderId, totals, version |
| `PATCH /purchase/orders/{id}` | draft header/line changes, reason | 200: version, totals, validationWarnings |
| `POST /purchase/orders/{id}/submit` | expectedVersion | 200: state=SUBMITTED, revision |
| `POST /purchase/orders/{id}/approve` | revision, approvedTolerances, reason? | 200: state=APPROVED, approvalId |
| `POST /purchase/orders/{id}/issue` | revision, communicationChannel | 200: state=ISSUED, number, deliveryJobId |
| `POST /purchase/orders/{id}/amendments` | proposedChanges, reason | 201: amendmentId, draftRevision; existing receipts retain original revision |
| `POST /purchase/orders/{id}/cancel-remaining` | lines[{lineId,baseQuantity}], reason, approvalRef? | 200: cancelledBaseQuantities, releasedAllocationIds, state |
| `POST /purchase/orders/{id}/receipts` | deliveryNote, locationId, lines[{poLineId,unitId,actualQty,acceptedQty,rejectedQty,weight?,allocations,varianceApprovalId?}] | 201: receiptId, state=DRAFT, version, discrepancies |
| `POST /purchase/receipts/{id}/post` | expectedVersion, approvals | 201: receiptId, number, movementIds, remainingByLine |
| `POST /purchase/supplier-invoices` | supplierId, branchId, externalNumber, invoiceDate, dueDate, matches, tax, charges, total | 201: invoiceId, matchSummary, version |
| `POST /purchase/supplier-invoices/{id}/approve` | expectedVersion, varianceApprovalId? | 201: invoiceId, apEntryId, outstanding |
| `POST /purchase/supplier-returns` | receiptId, lines[{allocationId,quantity,unitId}], reason, approvalRef | 201: returnId, movementIds, creditState |
| `POST /purchase/supplier-credits` | supplierId, externalNumber, returnId?, originalInvoiceId?, amount, taxBasis, approvalRef | 201: creditId, apEntryId, outstanding |
| `POST /purchase/payments` | supplierId, branchId, amount, method, reference, allocations[{openItemId,amount}], unappliedAdvanceAmount | 201 or 202: paymentId, status, allocations, unappliedAmount |
| `POST /purchase/payments/{id}/allocations` | openItemId, amount | 201: allocationId, remainingPayment, remainingOpenItem |
| `POST /purchase/orders/{id}/close` | reason, cancellationApprovalRef? | 200: state=CLOSED, unreceivedCancelled |
| `GET /purchase/reports` | report=open-orders/matching/payables/returns/spend, branchIds, supplierId?, dates, cursor/format | 200: rows, totals, nextCursor or restricted export |
Error body: `{code,message,fieldErrors,correlationId,retryable}`; 401/403 session/permission, 404 inaccessible IDs, 412 `VERSION_CONFLICT`.
409: `IDEMPOTENCY_PAYLOAD_MISMATCH`, `DUPLICATE_SUPPLIER_INVOICE`, `ORDER_CLOSED`, `RECEIPT_LIMIT`, `RETURN_LIMIT`, `PAYMENT_DUPLICATE`, `ALLOCATION_EXCEEDS_BALANCE`, `SOURCE_ALLOCATION_CHANGED`.
422: `PO_NOT_APPROVED`, `TOLERANCE_APPROVAL_REQUIRED`, `SELF_APPROVAL`, `INVALID_UNIT`, `TRACKING_REQUIRED`, `LOT_CONFLICT`, `UNSAFE_SELLABLE_RECEIPT`, `COVERAGE_INVALID`, `FOREIGN_CURRENCY_DISABLED`.
External transfer unknown outcomes return 202 `PAYMENT_RECONCILING`; no second disbursement is inferred from timeout.

## Lifecycle and calculation rules
Orders move `DRAFT -> SUBMITTED -> APPROVED -> ISSUED -> PARTIALLY_RECEIVED -> RECEIVED -> CLOSED`, with approved cancellation of unreceived amounts.
Approved/issued amendments create a reviewed revision; accepted/cancelled history cannot be rewritten. Closed orders reject late receipts pending an explicit approved correction workflow.
One PO belongs to one supplier/delivery/terms group; multi-supplier demand creates separate linked POs. Manual drafts are not a competing demand ledger.
Before issue, sourcing revalidates supplier coverage, offer validity, allocation ownership and approved surplus. Deactivated variants/suppliers cannot silently proceed.
Remaining quantity is ordered minus accepted receipts minus cancelled unreceived quantity; rejected goods do not fulfill the order and supplier returns do not reopen it.
Receiving may accept only within remaining quantity plus approved tolerance. A substitute variant requires revised approval, not changing the scanned identity on receipt.
Two 25 kg sacks at PKR 8,000/sack create 50 kg and PKR 16,000 before discount/tax. Capture original quantity, factor, base quantity and price/billing unit.
Variable-weight receipt uses actual accepted net weight with optional package count; price/quantity matching follows agreed billing unit and tolerance, not guessed piece-to-kg conversion.
Accepted quantities may enter sellable or quarantine stock; rejected supplier-owned goods create neither owned movement nor payable-matched quantity.
Expired deliveries cannot become sellable through an override. Approved custody for supplier return enters quarantine; near-expiry below receipt minimum needs independent review.
Required lot/serial allocations sum exactly to accepted base quantity; serial count equals integer pieces. Unknown tracking details prevent sellable posting.
Batch resolves manufacturer lot identity with separate receipt provenance/cost per supplier; ambiguous/conflicting dates require review, never overwrite a lot.
Supplier invoice matching uses approved PO/receipt quantities and captured price/tax; configured taxes are merchant/supplier specific, never universal GST.
Receipt valuation posts inventory cost once. Later approved invoice-cost differences use an explicit inventory valuation-adjustment interface if needed, not edited receipt costs.
AP liability arises from approved invoices/openings and approved credits; receipt-only stock recognition does not independently duplicate the invoice payable.
Return removes stock against the original supplier receipt; AP reduces only with approved credit. Replacement requires new approved sourcing demand.

## Transaction, locks and idempotency
Receipt posting is one database transaction through purchase, batch and inventory application interfaces; no `REQUIRES_NEW` and no asynchronous stock posting.
Claim idempotency and acquire safety/branch gates and sourcing procurement scopes before PO/stable-line guards, then cost/stock/provenance locks in the shared architecture order. Recheck approval/remaining/tolerance and append receipt, sourcing fulfillment, movements/outbox/result atomically; never acquire a procurement or safety gate after a PO/stock lock.
Inventory updates MWA under balance/cost locks; physical FEFO is not the costing method. Failure in any module rolls back receipt, lot allocations and stock together.
PO generation/cancellation calls sourcing inside the same transaction to consume/release linked unreceived allocations exactly once; generation-link uniqueness catches retries under new keys.
Returns lock original receipt-allocation guards plus inventory stock; cap cumulative return by net accepted quantity and available matching provenance/serial, never another supplier's lot receipt.
Invoice approval locks match guards, checks uniqueness/tolerances and appends invoice/AP/outbox atomically. Finance cannot match the same accepted quantity twice.
Payments lock supplier/open-item and available-payment guards in deterministic order; sum allocations plus explicit advance equals payment and cannot exceed unpaid/unallocated balances.
Cash payment/AP allocation and required cash operational entry commit together. Electronic provider I/O runs outside DB locks, with stored attempt/reference and reconciliation before final ledger posting.
Posted records reverse only; compensation references original source IDs and checks subsequent allocations/stock dependencies. An idempotent retry cannot produce another ledger entry.

## Events, security and recovery
Outbox events: `PurchaseOrderIssued`, `PurchaseOrderCancelled`, `GoodsReceived`, `SupplierReturnPosted`, `SupplierInvoiceApproved`, `SupplierCreditApproved`, `SupplierPaymentPosted`.
Envelope: `eventId,tenantId,branchId,aggregateId,aggregateVersion,occurredAt,schemaVersion,correlationId`; supplier-master events use null branch; consumers inbox-dedupe tenant/consumer/event.
Asynchronous reports, supplier communication and phase-2 GL use source IDs/amounts. GL must not create a second operational AP/AR or duplicate a receipt/invoice source posting.
Buyer edits drafts; approver approves cost/tolerance; receiver posts receipts but cannot approve own configured variance; finance matches/payments; manager branch scope is explicit.
Cost/tax identifiers and supplier bank/payment references are permission-gated in APIs/exports; approvals log actor, reason, source revision and before/after without provider secrets.
Jobs retry supplier communication without reissuing PO numbers; outbox/reconciliation jobs use stable IDs, backoff and dead-letter/manual-review queues.
Payment reconciliation handles unknown bank/provider results without blind resend; AP/stock/matching reports reconcile to immutable sources and expose projection lag.
Legacy stock uses inventory opening movements, never fake purchase receipts; supplier open items use opening AP, never both opening balances and invoices for the same amount.
Foreign purchases stay disabled until multi-currency accounting and captured exchange rules ship together; payment/communication providers require configured credentials and approved semantics.

## Concrete backend validation scenarios
- Split 120 pieces into supplier A 72/B 48: two linked POs; retries/new command keys cannot duplicate allocation, liability or stock.
- Concurrent partial receipts cannot exceed remaining+tolerance; retry posts one movement, and injected inventory failure leaves no posted receipt/provenance/outbox.
- Two sacks produce 50 kg/PKR 16,000; variable-weight receipt uses net weight and rejected-only delivery creates no owned stock or payable quantity.
- Missing expiry/serial and expired sellable receipt fail; approved quarantine is unavailable; receiver cannot approve own discrepancy.
- One verified manufacturer lot from two suppliers retains distinct provenance; return against the wrong supplier receipt or above net accepted fails.
- Duplicate supplier invoice across branches fails; excess matched quantity and cost/tax mismatch require independent approval.
- Concurrent payments/allocations cannot overpay an open item; explicit advance remains unallocated until an approved allocation; unknown transfer cannot double-pay.
- Cancelling remaining allocation releases only unreceived quantity once; returning accepted goods does not reopen the order or create replacement demand.
- Approved credit reduces AP once; receipt alone does not duplicate AP, and phase-2 event replay cannot duplicate GL source entries.
- Cross-tenant/branch references, unauthorized cost exports and foreign-currency purchases fail; historical receipt conversion remains unchanged after catalog edits.
