# Accounting (light ERP)

> **Core-first delivery priority (8 December 2026):** C2/C3 operational cash, C4 AP, C5 AR; E1 full GL. Do not duplicate operational ledgers. See the [approved execution roadmap](../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

## Scope and rollout

Provide a branch-aware, PKR-denominated operational ledger for a generic Pakistan POS. Phase 1 POS/purchasing/credit own cash close and operational party subledgers; inventory captures valuation and cost snapshots. Phase 2 adds (1) chart of accounts and immutable balanced journals, (2) expenses and reconciled supplier/customer control accounts, then (3) bank reconciliation and financial reports. POS sales, returns, purchases and payments post from their finalized source documents; accounting is not a second sales-entry system or costing engine. Consume inventory-owned cost events for inventory/COGS posting; defer fixed assets, alternative advanced costing methods, multi-currency, automated bank feeds and statutory tax filing. Tax rates, withholding and account mappings must be configurable rather than assumed universal across provinces or businesses.

## Workflows

1. Administrator configures fiscal year, chart of accounts, branch cash drawers/bank accounts and mappings for tender, sales, discount, tax, returns, COGS (only when inventory costing exists), purchases and supplier/customer control accounts. Reject unmapped postings; never silently book to suspense.
2. Finalizing a POS sale posts debit tender or customer receivable, credit revenue and tax liability where applicable; a finalized return posts a linked reversal/refund. A cash drawer opening float, cash-in/out and close record expected versus counted PKR, variance and approval. Closing blocks further entries in that drawer period, not later sales in a new period.
3. Staff enter expense with date, branch, category/account, payee, description, amount, tax component if applicable, receipt attachment and cash/bank or payable funding. Approval posts a journal; rejection leaves no ledger impact. Only the approved supplier invoice creates the supplier payable; a goods receipt may create the separate GRNI accrual described below, which is cleared by invoice matching rather than duplicated. Customer credit sale creates receivable.
4. Allocate partial or full payments to invoices (oldest-first suggested, user-adjustable); unapplied advances remain explicit liabilities/assets. Record bank transfer between accounts with a single linked pair of journal lines, not revenue/expense. Reconcile statement lines or counted cash against ledger transactions; unmatched items stay open for investigation, with variance adjustments requiring approval.
5. Reports: general ledger, trial balance, cashbook, account balances, expense summary, payable/receivable aging and reconciliation status by date/branch. Export CSV with filters, period, currency and generation timestamp.

## Entities and fields

- `Account`: id, code (unique), name, type (asset/liability/equity/income/expense), parentId, active, controlAccount flag; prevent posting to non-leaf accounts.
- `FiscalPeriod`: id, start/end dates, status (open/closed), closedBy/At; `JournalEntry`: id, branchId, businessDate, postedAt, sourceType/sourceId (unique together with posting kind), reference, status, reversalOfId, createdBy/approvedBy; `JournalLine`: entryId, accountId, debitPkr, creditPkr, optional customerId/supplierId/drawerId/bankAccountId, memo.
- `CashDrawerSession`: branchId, drawerId, openedBy/At, openingFloatPkr, expectedPkr, countedPkr, variancePkr, closedBy/At, approval status; `CashMovement`: sessionId, direction, amountPkr, reason, sourceId, actor, timestamp.
- `Expense`: id, branchId, businessDate, payee, accountId, netPkr, taxPkr, totalPkr, fundingAccountId, receiptUri, status, approver, journalEntryId. `PayableInvoice`/`ReceivableInvoice`: id, partyId, branchId, sourceId, invoiceDate, dueDate, totalPkr, outstandingPkr, status. `Settlement`: id, invoiceId, paymentId, allocatedPkr, postedAt; `Reconciliation`: accountId, period, statementBalancePkr, ledgerBalancePkr, matchedLineIds, differencePkr, status, signedOffBy/At.

## Business rules and permissions

- Store PKR decimal amounts to two places; sum of debits equals sum of credits per journal, with positive nonzero lines and no mixed debit/credit on one line. Use transactions and unique source keys to make retries idempotent. Posted journals are immutable: corrections are linked reversals plus replacement, never deletes or edits.
- Document balance equals payments plus outstanding (account for credit notes and advances explicitly); prohibit over-allocation, duplicate invoice posting and allocating to a different party. Backdated posting into closed periods is blocked; correction goes into an open period with original document reference. Persist branch and business date using configured branch timezone; do not infer business date from server UTC.
- Cashier: own drawer activity and own close request. Branch manager: approve drawer variance/expenses, inspect own branch. Accountant: post/allocate/reconcile and view authorized branches. Finance admin: account mappings, fiscal close, cross-branch consolidated reports. No user may approve their own variance or expense; audit permission and scope changes. Enforce authorization in API and exports, not just UI.
- For Pakistan tax, capture configured tax rate, jurisdiction, registration identifiers and tax amounts on source documents; preserve historical rates and invoice references. This module reports recorded tax liability but does not claim statutory compliance or submit returns.

## Edge cases and integrations

- Before enabling financial valuation, define inventory/COGS, received-not-invoiced (GRNI), purchase-price variance and write-down mappings. A receipt accrues inventory against GRNI; the matched supplier invoice clears GRNI and creates the supplier payable, not a second inventory receipt or liability. Differences use approved cost/variance events from inventory. At Phase 2 cutover reconcile opening inventory, uninvoiced receipts, cash and party control balances; import one approved opening rather than replaying Phase 1 history and double-posting it. Cost-incomplete periods cannot produce final profit/loss claims.
- Offline/retried POS sync must not double-post; voided draft documents do not post. Mixed-tender sales require one line per tender; refunds to a different tender need an authorized adjustment. Partial returns reverse proportional revenue/tax and linked settlement without changing the original journal.
- Handle negative drawer variance, duplicate imported statement lines, bounced payments, refunds after fiscal close, rounding differences (explicit rounding account), and invoices spanning branches; cross-branch transfers require balancing inter-branch accounts. Never conflate reconciliation matching with settlement of an invoice.
- Consume finalized POS sale/return, purchasing invoice/credit note, customer/supplier and payment events with stable IDs. Publish posting/reversal status and read-only balances to reporting; HR payroll may post an approved summarized expense/payable and its payout, never a second copy of wages. Attachments follow shared storage/retention policy; audit every transition.

## Review contract alignment

- [Backend completion](../../design/features/accounting/README.md#review-contract-completion) and [business reads](../../design/contracts/business-reads.md#accounting) require versioned account/rule/period administration, expense and statement-import/match reads, close-check evidence and fixed-cutoff account statements/exports. Used mappings and posted journals retain their original revisions; no edit silently reopens a closed period.
- Recover expense/reversal/transfer/close through registered operations and strong source results, not missing report rows. [Payment settlement](../payment-settlement/README.md) provides clearing/fee evidence while credit/purchasing retain allocation authority; matching a statement is not settling an invoice.

## Acceptance criteria

- Two editors change mapping version7: stale edit fails412, future successor8 leaves old journals on7, and a backdated correction cannot change already-pinned statement pages/CSV. Concurrent statement matching cannot overmatch; stale completeness evidence cannot close a period.

- A finalized cash/credit/mixed-tender sale posts exactly one balanced journal per source event, including a retry; a return yields a linked reversing entry with correct tax and tender.
- Approved expense and supplier invoice appear in ledger and aging; draft/rejected documents do not. Partial payments reduce outstanding exactly once, and overpayment is rejected or recorded as an unapplied advance.
- Drawer close shows expected, counted and variance; an unauthorized or self-approved variance cannot be signed off. A bank reconciliation cannot be marked complete with unmatched difference unless an approved adjustment is posted.
- Trial balance debits equal credits for any branch/period selection; closed periods reject edits/postings, reversal history stays visible, and branch-scoped users cannot read or export other branches' data.