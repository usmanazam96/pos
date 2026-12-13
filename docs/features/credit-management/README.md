# Credit Management

> **Core-first delivery priority (8 December 2026):** C5 authorized credit, AR, collections, allocations and statements. See the [approved execution roadmap](../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

## Scope
Customer receivables for approved on-account retail/wholesale sales: limits, terms, collections, adjustments, aging and statements. Not a lending product; no interest or finance charges unless separately specified and approved. POS owns invoice creation, customer module owns identity, and accounting integration owns general-ledger posting where available.

## Workflows
1. Finance enables credit for a registered customer, assigns PKR limit, terms/due-date rule, outlet policy and approver; record decision and effective date. Cash-only customers have no credit exposure.
2. At checkout, atomically validate hold status and projected exposure (open invoices minus allocated receipts/credits plus pending authorized sales). Commit invoice and receivable once under concurrency; reject over-limit or overdue-blocked sales unless an authorized override with reason and expiry is recorded.
3. Record customer receipt by cash, bank or approved payment channel; allocate to one or more open invoices, optionally retain unapplied amount. Issue receipt number and reconciliation reference. Handle partial payments and payment reversals as linked entries.
4. Apply POS returns/credit notes to referenced invoice, create authorized write-off/adjustment where appropriate, and generate statement/aging as of a selected date. Collection reminders respect customer communication preference and policy.

## Fields and records
- Credit profile: customer ID, limit PKR, terms days or agreed due date, status/hold reason, effective dates, approval and override history.
- Ledger entry: immutable ID, customer, outlet, type (invoice, receipt, credit note, adjustment, reversal), signed amount PKR, posting/due date, source document and idempotency key, actor/approval, reason and audit time.
- Allocation: receipt/credit source, invoice target, applied amount, application/reversal time. Derived invoice outstanding, customer available limit and aging buckets must be calculated from posted entries.

## Business rules and permissions
- Define exposure as posted unpaid receivables plus committed credit transactions; prevent simultaneous tills from each consuming the last available limit. Limit and overdue-hold rules are server-side, with explicit outlet aggregation policy (default merchant-wide). Never change posted ledger amounts in place; correct with linked reversals.
- Allocations cannot exceed available receipt/credit or invoice outstanding, cannot cross customers, and must preserve unapplied credit. Decimal PKR arithmetic and consistent rounding are mandatory; due dates use the merchant's local business calendar/timezone.
- Cashier may request credit sale and record permitted collections; finance approves limit, holds, allocations, write-offs and reversals; manager sees aging and approves overrides above threshold. Separate creating from approving write-offs; log actor, reason and before/after exposure. Restrict customer balance visibility by role/outlet.

## Edge cases
Partial payment, overpayment, duplicate bank notification, bounced payment, retroactive credit note, overdue invoice at checkout, simultaneous orders, customer merge and return after an invoice was fully paid. An overpayment becomes unapplied credit or an authorized refund; do not produce negative invoice outstanding. Reversal of an allocated payment must restore the corresponding invoice balance.

## Reports and integrations
Consume POS invoices/returns and payment reconciliation; expose real-time available credit to POS and balance to customer records; optionally publish balanced receivable/payment journal events to accounting. Reports: customer statements, invoice aging (current, 1–30, 31–60, 61–90, 90+ days past due), collection history, limit utilization, unapplied receipts, write-offs and reconciliation against accounting. As-of reports must account for posting date and reversals and drill down to source documents.

## Review contract alignment
- [Backend completion](../../design/features/credit-management/README.md#review-contract-completion) and [business reads](../../design/contracts/business-reads.md#credit-management) require account/policy, open-invoice, collection/allocation/history and adjustment/override reads, plus reproducible statement/export jobs and finance-owned merge reconciliation.
- A collection intent has no financial effect until the registered posting command succeeds. Operation discovery and provider confirmation resolve uncertainty before another payment identity; statements pin business and recorded cutoffs across pages. [Sales order fulfillment](../sales-order-fulfillment/README.md) owns order commitments and [payment settlement](../payment-settlement/README.md) owns clearing/fees, neither creates duplicate AR.

## Acceptance criteria
- Reload after losing a1200 collection response against1000 debt: find one receipt with1000 allocated/200 unapplied, never fresh credit from an unverified provider attempt. Paged statement/export at the same cutoff agree, and revoked finance access blocks both results.
- Two concurrent credit sales cannot jointly exceed the limit; rejected sale leaves no invoice or receivable.
- Partial allocation lowers only the targeted invoice balance, with unapplied receipt visible; a duplicate payment callback has no extra effect.
- Returning a paid sale creates the correct credit/refund without negative invoice outstanding; reversing a collection restores exposure.
- Aging and customer statement totals equal the sum of open invoice balances at the same cutoff; unauthorized limit change/write-off is rejected and logged.