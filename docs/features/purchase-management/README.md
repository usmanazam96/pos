# Purchase Management

> **Core-first delivery priority (8 December 2026):** C4 procurement, partial receipts, invoice/return/AP ownership; E1 extra automation. See the [approved execution roadmap](../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

## Scope
Supplier master, purchase requisitions/orders, goods receipts, supplier returns and invoice matching for Pakistani retail/wholesale merchants. Inventory owns balances and movements; purchasing owns supplier documents and payable-facing events. Phase 1 uses PKR; foreign purchases remain disabled until multi-currency accounting and captured exchange-rate rules are implemented together.

## Workflows
For a selected supplier, use [supplier order planning](../supplier-order-planning/README.md) to build reviewed draft orders from past-month sales, minimum/target thresholds, a required stock level or an exact purchase quantity. These are alternative line calculation modes feeding the same demand/allocation and approval workflow, not separate purchasing ledgers.

1. Create supplier with contact, payment terms and optional tax registration details. Maintain [supplier-product/company coverage and offers](../supplier-sourcing/README.md). Create demand from reviewed low-stock suggestions or manual lines, compare eligible suppliers and split quantities if needed. Generate one draft PO per supplier/delivery/terms group; select variant, purchase unit, quantity, unit cost, agreed discount/tax, expected date and delivery outlet. Submit for approval, then issue a numbered PO to that supplier. A multi-supplier demand is not a mixed-supplier PO.
2. Receive against approved PO, recording actual quantity, rejected/damaged quantity and location. Permit partial deliveries and multiple receipts; record over-delivery only within approved tolerance. Post accepted quantity to inventory once per receipt line.
3. Match supplier invoice to PO and receipts, recording supplier invoice number/date, amounts, taxes and differences; approve payable only after configured quantity/price tolerances or explicit override. Phase 1 purchasing maintains the operational supplier subledger: approved invoices/credits, payments and allocations determine outstanding balances; never editable supplier totals. Reject duplicate payments and allocations above the unpaid balance; keep advances explicit. Phase 2 accounting consumes the same source events and reconciles control accounts, not a second independently editable balance.
4. Return goods to supplier against an original receipt; record quantity, reason, credit note and stock removal; reverse payable portion only when approved. Close PO when outstanding quantity is fulfilled or cancelled with reason.

## Fields and records
- Supplier: ID, name, phone/address, city, optional NTN/STRN, contact, terms, active status and duplicate detection keys.
- PO: number, supplier, outlet, creator/approver, status, dates, currency/rate, delivery location, line variant/unit/conversion, source demand/allocation ID, supplier-offer snapshot/version, ordered/received/cancelled/returned quantity, cost/discount/tax, totals, notes and audit history. States: draft, submitted, approved, issued, partially received, received, closed or cancelled; amendments preserve approved versions.
- Receipt: number, PO reference, supplier delivery note, location, received/accepted/rejected quantities, persisted lot/receipt-provenance allocations where required, actor/time and discrepancy. Supplier invoice: external number unique per supplier, invoice date, matched receipt lines, tax/charges, payable total and approval. Returning received goods does not silently reopen PO quantity; replacement requires explicit approved demand.

## Business rules and permissions
- Only approved POs can be received; receipt quantity must not exceed remaining quantity plus approved tolerance. No negative or zero accepted quantity on posted receipt lines. Capture unit cost and conversion at receipt for valuation, and retain original PO version on later amendments. Remaining = ordered minus accepted receipts minus cancelled unreceived quantity; rejected supplier-owned goods do not fulfill the order. Revalidate supplier coverage, quote validity and approved surplus before issue; cancelling releases only the linked unreceived allocation once.
- Tax rates and registration details are configurable according to merchant/supplier circumstances; do not assume every purchase includes GST. Calculate monetary values using decimal PKR and explicit rounding. A supplier invoice cannot be posted twice for the same supplier and reference; account for corrections with credit/debit notes, not deletion.
- Buyer drafts/edits POs; purchasing approver approves above threshold or changes cost/tolerance; warehouse receiver posts receipts but cannot approve own variance; finance matches invoices and views payables; manager accesses all outlets. Maintain segregation of duties and audit approvals/reversals.

## Edge cases
Handle late delivery after PO closure, duplicate supplier invoice numbers, substitute variants requiring approval, partial/rejected receipt, over-delivery, price or tax mismatch, cancelled line with receipts, return exceeding accepted-not-yet-returned quantity and failed inventory posting. Receipt and inventory posting must commit atomically or be retried idempotently.

## Reports and integrations
Integrate with catalog units/cost, inventory receipt/return movements, supplier communication and accounting payables. Reports: open/overdue POs, ordered vs received vs invoiced quantities, supplier spend, price variance, rejection/return history and unpaid invoices. Drill down from financial totals to supplier invoice and receipt; export subject to cost permissions.

## Pack, weight and expiry receiving
- Capture supplier purchase unit, positive base conversion, unit cost basis and actual accepted base quantity. For fixed packs, two 25 kg sacks create 50 kg; PKR 8,000/sack yields PKR 16,000 before discount/tax, not PKR 8,000/kg. Variable-weight packages record actual net weight and optional package count; reconcile PO/invoice tolerances using the agreed billing unit.
- Split receipt lines by [persisted lot and receipt allocation](../batch-traceability/README.md), recording manufacturer/supplier lot references, manufacture/best-before/expiry dates when applicable, rejected/quarantined quantities and every required serial. Lot allocations must sum to accepted base quantity; serial count must match integer piece quantity. Missing required tracking details prevent sellable posting. Matching the same verified manufacturer lot from different suppliers preserves each receipt's cost, supplier and returnable quantity; ambiguous identities require review.
- Reject expired deliveries for sale; authorized acceptance for supplier return enters quarantine with reason. Near-expiry goods below the product's minimum remaining shelf life require supervisor review. Quarantine creates owned, unavailable stock only for accepted quantities; rejected goods remaining supplier-owned create no stock movement or payable quantity.
- Supplier returns identify original lots/serials and captured unit conversion. Legacy opening stock is not a purchase receipt and must not create a second payable; use [Excel migration](../legacy-excel-import/README.md).

## Review contract alignment
- [Backend completion](../../design/features/purchase-management/README.md#review-contract-completion) and [business reads](../../design/contracts/business-reads.md#purchase-management) require scoped supplier/order/revision/receipt/invoice/payment lists, details and histories, not command-only screens. Draft corrections use current versions; posted evidence and derived AP balances remain immutable.
- Persist supplier/payment intent before critical dispatch and register a durable operation; response loss must be discoverable after reload without retaining sensitive browser payloads. Receipt/stock/result commit together; provider uncertainty stays reconciling until verified, never a second payment on timeout. [Payment settlement](../payment-settlement/README.md) owns provider clearing/fees, not duplicate supplier AP.

## Acceptance criteria
- Lose a supplier creation, receipt posting or payment response and reload: scoped operation discovery returns one original result or unresolved status. Payment allocations/open items reload at a fixed cutoff, while receiver-only reads and histories omit supplier costs.
- A partial receipt updates only accepted stock, retains outstanding PO quantity and cannot be double-posted on retry.
- An over-tolerance receipt or invoice mismatch blocks approval until an authorized override with reason is recorded.
- Supplier return cannot exceed net received quantity and produces linked stock and payable adjustments.
- A user who received a discrepant shipment cannot approve their own variance where segregation is configured.
- A receipt split across two expiry lots creates independently traceable balances; a missing expiry/serial prevents sellable posting, and a weighted delivery uses actual accepted net weight.
- Splitting 120 pieces between two suppliers creates separate linked POs for 72 and 48; repeated generation does not duplicate demand, stock or liabilities. A shared manufacturer lot does not allow a return against the wrong supplier receipt.