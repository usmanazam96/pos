# Purchase management — frontend design

> **Core-first delivery priority (8 December 2026):** C4 procurement, partial receipts, invoice/return/AP ownership; E1 extra automation. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md) · [Requirements](../../../../features/purchase-management/README.md) · [Backend contract](../../../features/purchase-management/README.md)

## Boundary and implementation baseline
- Proposed screens consume the documented backend contracts; this document does not assert that endpoints are deployed.
- Use React with strict TypeScript, Vite SPA, React Router, TanStack Query, React Hook Form with Zod, MUI RTL and i18next; inherit shared conventions without pinning unverified versions.
- Purchase owns supplier documents and operational AP; inventory owns movements/valuation, sourcing owns allocations, and accounting consumes source events rather than another editable supplier balance.
- Keep PKR money, cost and quantity values as decimal strings; render server totals and captured conversions, never browser floating-point financial calculations.
- Online-first only: no queued financial commands. Use the proposed [browser cookie/CSRF contract](../../../contracts/browser-session.md), not persistent browser tokens; deployment still requires verification.

## Screens, routes and components
- `/app/suppliers/:supplierId` is the organization supplier master; `SupplierProfileForm` groups contact, terms, optional tax identifiers and reviewed duplicate candidates.
- `/app/b/:branchId/purchases/orders` provides supplier/status/expected-date filters, open/overdue rows and explicit New order or From allocations actions using the paginated order read contract below.
- `/app/b/:branchId/purchases/orders/:orderId` has a document header, revision selector, lines, receipt/matching timeline and sticky permitted actions.
- `PurchaseLinesEditor` shows SKU, supplier unit, factor, base quantity, unit-cost basis, discount, configured tax, allocation reference and quote revision alongside server totals.
- `/app/b/:branchId/purchases/orders/:orderId/receive` uses `ReceiptWorkbench`: PO remainder at left, accepted/rejected quantities centrally, lot/serial and weight details in an expandable panel.
- `/app/b/:branchId/purchases/invoices/:invoiceId` uses `ThreeWayMatchTable` to compare ordered, accepted, already matched and invoice quantities/prices before approval.
- `/app/b/:branchId/purchases/returns/new` starts from an original receipt allocation, not a free SKU picker; the confirmation names supplier, lot/serial and net returnable quantity.
- `/app/b/:branchId/purchases/payables` separates unpaid invoices, approved credits, payments and unapplied advances, with report drill-through only when authorized reads exist.
- `/app/b/:branchId/purchases/payments/new` uses `PaymentAllocationForm`; show allocation sum, explicit advance and returned outstanding values separately.
- Every document header displays branch/location, state, number or Draft, revision, actor/approver and source links; URL branch context never grants resource access.

## Fields and validation
- Supplier requires identity/contact/terms appropriate to the contract; NTN/STRN remain optional and duplicate phone/tax candidates require review, not automatic merging.
- PO header includes one supplier, receiving branch/location, PKR, terms and expected date; different supplier/delivery/terms groups remain separate POs.
- Show ordered, accepted, cancelled-unreceived and returned counters separately; remaining is ordered minus accepted minus cancelled-unreceived, not minus supplier returns.
- Fixed packs retain purchase quantity, captured factor, base equivalent and billing unit; two 25 kg sacks at PKR 8,000/sack display 50 kg and PKR 16,000 before tax/discount.
- Variable-weight receiving captures gross/tare/net source and optional package count; actual accepted net weight drives receipt quantity, not estimated pack weight.
- Each positive accepted line requires exact lot-allocation totals and all required expiry/serial data; serial count must equal integer piece quantity.
- Separate sellable acceptance, approved quarantine and supplier-owned rejection; rejected-only delivery must not create a zero-quantity posted stock line.
- Invoice form preserves raw external reference and leading zeros, dates, matched receipt lines, tax/charges and server match summary; duplicate scope is supplier-wide across branches.
- Payments require positive amount, method/reference, open-item allocations and explicit advance; disable submit when draft sums do not reconcile, but server guards decide available balances.

## Workflow and immutable history
- Render `DRAFT → SUBMITTED → APPROVED → ISSUED → PARTIALLY_RECEIVED → RECEIVED → CLOSED`, plus cancellation, from returned state rather than local button clicks.
- Draft changes are editable; approved changes create an amendment revision with reason, preserving the PO revision used by existing receipts.
- Issue revalidates offer/coverage/surplus; allocation-backed generation displays existing source links and never invents a mixed-supplier order.
- Receipt creation returns a draft; posting is a separate explicit review confirming accepted stock, discrepancies and tracking allocations.
- Quantity/price tolerance exceptions require independent approval where configured; approval cannot make expired, recalled or otherwise hard-blocked stock sellable.
- Supplier return removes original receipt provenance; payable reduction waits for approved credit, and a return never silently reopens purchase demand.
- Cancel remaining and Close show the unreceived release scope; received demand stays consumed, and replacement needs an explicit approved requirement.
- Unknown electronic payment remains `PAYMENT_RECONCILING`; neither a timeout nor a pending status proves a second disbursement is needed.

## API mapping
All paths below are relative to authoritative `/api/v1`; request/response details follow the backend document.
- Supplier create/edit: `POST /purchase/suppliers`, `PATCH /purchase/suppliers/{id}` → ID/version and duplicate review where returned.
- Draft generation: `POST /purchase/orders/from-allocations` with approved IDs/versions → grouped orders/source links; manual draft uses `POST /purchase/orders`.
- Draft editor: `PATCH /purchase/orders/{id}` → version/totals/warnings; lifecycle uses `POST /purchase/orders/{id}/submit`, `/approve` and `/issue` with revision/approval inputs.
- Revision/remainder actions: `POST /purchase/orders/{id}/amendments`, `/cancel-remaining` and `/close`; retain returned allocation releases and state.
- Receive: `POST /purchase/orders/{id}/receipts` → draft/version/discrepancies; `POST /purchase/receipts/{id}/post` → number/movements/remaining lines.
- Matching: `POST /purchase/supplier-invoices`, then `POST /purchase/supplier-invoices/{id}/approve` → AP entry/outstanding after required variance approval.
- Returns/credits: `POST /purchase/supplier-returns` and `POST /purchase/supplier-credits` are distinct stock and payable-facing actions with original-source references.
- Payments: `POST /purchase/payments` → posted or reconciling result; `POST /purchase/payments/{id}/allocations` → remaining payment/open item.
- Reports: `GET /purchase/reports` with documented report, branch IDs, supplier, dates and cursor/format; restricted exports retain cost permission checks.

## Server state, failures and concurrency
- Query keys include authenticated scope/authorization epoch, branch, resource, revision and field capabilities; do not preload costs in a receiver-only shell.
- Use `If-Match` on mutable draft writes and `Idempotency-Key` on commands; one intent retains its key/body, with no automatic mutation retries or optimistic stock/AP updates.
- Register critical intent before dispatch using [operations](../../../contracts/operation-recovery.md); retain `Operation-Id` and server `commandKey` as `Idempotency-Key`. After reload discover scoped operations even if the supplier/payment/receipt response ID was lost; only authoritative owner reconciliation can permit identical-intent replay.
- A failed/unavailable recovery read keeps Outcome unknown and escalation visible; `RECONCILING` never exposes a fresh payment button or implies failed disbursement.
- Show skeletons for unloaded documents, No open orders for an empty successful report, and Missing quote/history as unknown rather than zero.
- `412 VERSION_CONFLICT` preserves local input for comparison and requires a fresh revision; do not silently merge accepted/cancelled quantities.
- Map `RECEIPT_LIMIT`, `RETURN_LIMIT`, `ALLOCATION_EXCEEDS_BALANCE`, `DUPLICATE_SUPPLIER_INVOICE` and `SOURCE_ALLOCATION_CHANGED` to affected rows and refresh review.
- Map tracking, coverage, tolerance and self-approval errors to actionable blocking summaries; redact inaccessible IDs on 404 and clear restricted caches on 401/403 or scope change.
- Successful posting invalidates receipt/order/matching/payable views as applicable; report projection lag remains labeled rather than manufacturing synchronous report totals.

## Permissions, accessibility and mobile
- Buyer drafts, approver authorizes costs/tolerances, receiver posts stock, finance matches/settles; configured self-approval restrictions remain visible and server-enforced.
- Cost, tax identifiers, bank/payment references and exports require separate grants; omit restricted response fields from caches, tooltips, print views and telemetry.
- Target WCAG 2.2 AA: keyboard-operable line editors, labeled unit/quantity pairs, focusable error summary, text plus status color and non-obscured sticky actions.
- On touch screens stack receiving lines with expandable tracking details; preserve PO remainder and final confirmation without forcing precise horizontal dragging.
- Urdu uses RTL layout and translated state/error labels; isolate LTR SKU, serials, invoice numbers, decimal quantities and PKR amounts without reversing their order.

## Contract completion and remaining boundaries
- [Business reads](../../../contracts/business-reads.md#purchase-management) supplies exact supplier/order/receipt/invoice/payment lists, detail, revision/history, line/allocation pagination, open items and delivery-job DTOs. Query keys pin filters/cursor/cutoff and render allowed fields/actions without treating them as authority.
- [Backend additions](../../../features/purchase-management/README.md#review-contract-completion) specify supplier drafts, payment intents and versioned receipt correction. Draft/edit forms load ETags first; paid/posted evidence remains immutable. Registered operations recover lost create IDs through scoped discovery, not browser-held payloads.
- Rejected-only discrepancy creation and late closed-PO correction still need owner command contracts; independent variance decisions use access approval with owner-bound intent, not a stock-adjustment workaround. Catalog/location/lot lookup and attachments use their owner contracts.
- API deployment, field-mask enforcement and provider reconciliation remain implementation gates, not missing design claims. Foreign-currency controls remain unavailable.

## Acceptance scenarios
- Lose supplier creation or receipt/payment posting response, clear local draft state and reload: authorized operation discovery finds the original result, paginated history has one effect, and a revoked receiver cannot recover costs through the result reference.
- Split demand 120 into 72/48: display two supplier-specific linked POs; keyed replay shows the same mapping without duplicate demand.
- Post a partial receipt and simulate lost response: reconcile to one stock posting and correct remainder; concurrent over-tolerance receipt stays blocked.
- Receive fixed sacks and variable net weight: show captured units/cost basis; missing serial or expiry blocks sellable posting, including for managers.
- Return a shared manufacturer lot: only the original supplier receipt is selectable, net returnable cap holds, and replacement demand is not automatic.
- Duplicate invoice reference across branches and self-approved variance fail with field-level explanations and no AP effect.
- Payment timeout cannot enable a fresh disbursement; explicit advance and concurrent allocation outcomes display returned balances without overpayment.
- Receiver-only access, revoked exports, Urdu mixed-direction serials and keyboard-only lot entry expose no forbidden costs and retain usable focus.