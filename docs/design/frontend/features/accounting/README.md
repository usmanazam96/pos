# Accounting — frontend design

> **Core-first delivery priority (8 December 2026):** C2/C3 operational cash, C4 AP, C5 AR; E1 full GL. Do not duplicate operational ledgers. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md) · [Requirements](../../../../features/accounting/README.md) · [Backend contract](../../../features/accounting/README.md)

## Rollout and baseline
- Proposed phase-2 finance screens map documented backend contracts, not assumed deployed APIs; phase 1 keeps drawer close in POS, AR in credit and AP in purchasing.
- Inherit React/strict TypeScript/Vite SPA, React Router, TanStack Query, React Hook Form/Zod, MUI RTL and i18next; PKR amounts remain decimal strings and server totals are authoritative.
- Show module availability and reconciled cutover state before enabling GL reports; do not represent disabled accounting or missing inventory costs as zero expense/profit.
- Online-first financial commands are never queued or automatically retried; use the proposed [browser cookie/CSRF contract](../../../contracts/browser-session.md), with no localStorage tokens or claim of deployed transport.

## Screens and route structure
- `/app/accounting/accounts` uses `ChartOfAccountsTree` with code/name/type/parent/active/control account fields; leaf/account eligibility comes from server data, not indentation alone.
- `/app/accounting/posting-rules` uses `PostingRuleForm` for source/posting kind, account, jurisdiction/tender and effective dates; expose conflicts and unmapped sources explicitly.
- `/app/accounting/periods/:periodId` uses `PeriodCloseChecklist` with open/closing/closed state, captured watermarks, missing costs, source reconciliations and approval evidence.
- `/app/b/:branchId/accounting/journals` has business-date/account/source filters and cursor rows; `/app/b/:branchId/accounting/journals/:journalId` shows balanced lines and immutable source/reversal links.
- `/app/b/:branchId/accounting/expenses/:expenseId` uses `ExpenseEditor` with document header, funding panel, attachment and review action footer.
- `/app/b/:branchId/accounting/reconciliations/:reconciliationId` uses `StatementMatchWorkbench`: statement evidence and journal candidates side by side with remaining amounts/difference.
- `/app/b/:branchId/accounting/bank-transfers/new` uses `BankTransferForm` with masked from/to accounts, amount/date/reference and required approval.
- `/app/b/:branchId/accounting/trial-balance` is scoped reporting; `/app/accounting/trial-balance` adds only explicitly authorized consolidated branch selection.
- `SourcePostingStatus` and `CutoverEvidencePanel` use the proposed read contracts below; no frontend button may manufacture a missing source posting.
- Source drill-through navigates to owning documents only after permission checks; UI branch or report filters never grant financial authority.

## Fields and accounting meaning
- Journal header includes branch business date, posted-at time, source type/ID/kind, mapping version and reversal link; lines show account, debit or credit, authorized party/funding reference and memo.
- Debits/credits are positive nonzero on exactly one side per line; display server debit/credit totals and balance status without offering edits to a posted journal.
- Expense fields are branch/date/payee/account, net PKR, configured tax PKR, returned total, funding kind/reference and receipt attachment; universal GST assumptions are forbidden.
- A cash expense needs an eligible open POS drawer; payable funding delegates to purchasing and cannot create a second supplier liability.
- Reconciliation header records account, period, statement import, statement/ledger balances and difference; matching is evidence reconciliation, not invoice settlement.
- Match rows retain statement line, journal line, matched amount and remaining amount on each side; partial matching is explicit and no auto-write-off closes a difference.
- Bank transfer prohibits identical accounts and nonpositive amount; cross-branch operation shows linked balancing entries, not revenue/expense.
- Posting-rule forms explain inventory/COGS, GRNI, price variance and write-down requirements before valuation; inactive/nonleaf accounts remain blocked.
- Trial balance shows debit, credit, balance, PKR, cutoff/watermarks and completeness; equal totals alone do not establish complete costs or final P&L.
- Phase-2 opening evidence distinguishes opening-covered source IDs from post-cutoff events, avoiding replay of phase-1 history into duplicate AR/AP/inventory/payroll balances.

## Workflow and review states
- Expense follows `DRAFT → SUBMITTED → POSTED | REJECTED`; rejection has no financial effect, and resubmission requires an explicit revised draft.
- Independent approval posts funding/journal once; preparer cannot approve their expense or variance even when holding a manager role.
- Posted journal is immutable; reversal requires date/reason/reauthentication/approval and preserves original source, with replacement handled through the authorized owner workflow.
- Source GL ingestion may lag: show blocked/unmapped/cost-incomplete status without resubmitting a sale, invoice or payroll run from accounting.
- Goods receipt accrues inventory/GRNI; matched supplier invoice clears GRNI and creates AP, not a second receipt/liability; later differences use inventory-owned approved cost events.
- Payroll lock accrues summarized wage payable once; payout clears it, and general finance views never reveal employee salary components.
- Period follows `OPEN → CLOSING → CLOSED`; unsuccessful completeness checks return to Open with reasons, not a silently partial close.
- Closed-period corrections use an authorized open period and original reference; no casual Reopen/backdate or browser-side date substitution.
- Reconciliation sign-off requires zero unexplained difference and any necessary separately approved posted adjustment; stale candidate totals require review again.

## API mapping
Every listed path is relative to authoritative `/api/v1`.
- Configuration: `POST /accounting/accounts` creates account/version; `POST /accounting/posting-rules` creates effective mapping/version.
- Journals: `GET /accounting/journals` with branches/dates/account/cursor and `GET /accounting/journals/{id}` supply list and source-linked detail.
- Journal correction: `POST /accounting/journals/{id}/reversals` sends business date/reason/approval → reversal ID/replacement requirement; does not edit AR/AP.
- Expenses: `POST /accounting/expenses` creates draft; `PATCH /accounting/expenses/{id}` updates mutable draft fields with version guard.
- Expense actions: `POST /accounting/expenses/{id}/submit`, `/approve` and `/reject` return state plus journal/funding IDs on successful posting.
- Transfers: `POST /accounting/bank-transfers` sends source/destination accounts/amount/date/reference/approval → linked journal IDs and posted status.
- Matching: `POST /accounting/reconciliations` creates account/period/import review; `POST /accounting/reconciliations/{id}/matches` returns remaining amounts/version.
- Sign-off: `POST /accounting/reconciliations/{id}/sign-off` sends approval → signed status or `UNRESOLVED_DIFFERENCE`.
- Close: `POST /accounting/periods/{id}/close` sends expected watermarks/approval → closed or `SOURCES_INCOMPLETE`.
- Trial balance: `GET /accounting/reports/trial-balance` sends authorized branches/dates → rows, PKR, completeness and source watermarks.

## Server state, errors and concurrency
- Scope query keys by authenticated epoch/field permissions, branches, dates, account and resource/version; never preload payroll or restricted cost fields into the shell.
- `If-Match`/ETag protects draft PATCH; `Idempotency-Key` identifies each command intent, with no automatic mutation retries or optimistic ledger/cash changes.
- Register reviewed source/intent through [operations](../../../contracts/operation-recovery.md) before financial dispatch, with `Operation-Id` and registered `commandKey`. Unknown expense/transfer/reversal outcome uses operation discovery and strong journal/result reads; a failed poll stays unresolved, never a blind repeat.
- `412` retains draft inputs for comparison with fresh server data; a second approver cannot approve stale totals by refreshing only the button state.
- Map `INVALID_ACCOUNT`, unmapped/unbalanced and closed-period errors to account/date/mapping panels; preserve correlation reference without payee/bank data in telemetry.
- `SOURCES_INCOMPLETE` highlights failed close checks; `UNRESOLVED_DIFFERENCE` keeps sign-off disabled until approved source evidence resolves the difference.
- Distinguish loading journal skeletons, no entries in an enabled complete period, disabled phase-2 module and incomplete source feeds; none should imply zero-cost profit.
- Refresh journals/expense/reconciliation/trial balance after successful writes, preserving their cutoff; asynchronous posting lag remains visible rather than fabricating instant consolidated results.
- Concurrent period close or statement match may reject a formerly valid action; refetch remaining amounts and review, never silently shrink the match or move the business date.

## Permissions, accessibility and privacy
- Accountant posting/reconciliation/read/export, manager branch expense approval and finance-admin mapping/close are distinct grants; security administrator receives no implicit finance or salary access.
- Mask bank/payee data in ordinary tables, enforce owner-module permission at source links, and recheck current authorization for attachment/export downloads.
- Clear finance queries and remove mounted detail on 401/403 or scope loss; hidden columns and browser print are not acceptable ways to retain forbidden values.
- WCAG 2.2 AA target: keyboard-operable account tree and match selection, labeled debit/credit columns, error-summary focus and difference state expressed with text plus color.
- Mobile uses paired statement/journal cards with explicit Select match and amount inputs instead of drag-only lines; close checklist remains readable before confirmation.
- Urdu RTL mirrors panel order while preserving LTR account codes, invoice/SKU references, dates, signed amounts and PKR debit/credit values.

## Contract completion and remaining boundaries
- [Business reads](../../../contracts/business-reads.md#accounting) defines account/rule/period/history, expense, bank statement/import, match candidates, source-posting/cutover and account statements with pinned cutoff/totals. Load strong ETags before configuration edits; do not repurpose report freshness as edit version.
- [Backend additions](../../../features/accounting/README.md#review-contract-completion) specify account/rule/period edits, rejected-expense revisions, statement import and GL/cashbook/expense/statement export jobs. Match candidates show both remaining amounts; statement evidence never settles an invoice.
- Attachment ingest/download, source exception repair/retry, cutover approval and source replacement still need their owner commands; new reads do not authorize them. Final P&L remains unavailable until separately contracted and cost/source completeness proven.
- Close checklist is advisory until server revalidation; step-up follows browser session contract. API implementation, finance grants and cutover verification remain launch gates.

## Acceptance scenarios
- Load account/rule version7 in two editors: after one saves, stale PATCH fails412 with preserved local input and no historical journal change. Reload a statement/export at fixed cutoff through a backdated correction and verify stable page totals, then deny download after grant revocation.
- Mixed-tender sale and replay show one revenue journal and inventory-owned cost posting; return links reversing effects without modifying the original.
- Receipt → matched invoice → payment clears GRNI/AP without duplicate inventory; opening-covered receipt settlement likewise avoids replaying phase-1 balances.
- Self-approved expense, closed drawer, nonleaf/unmapped account and stale draft fail without journal or cash movement.
- Period-close race yields included source or explicit block; missing cost prevents final profit claim even when trial balance debits equal credits.
- Concurrent partial statement matching cannot overmatch; unexplained difference blocks sign-off and reconciliation never settles an invoice.
- Cross-branch bank transfer balances branch ledgers and nets clearing to zero; revoked finance/export access and ordinary manager payroll reads fail.
- Keyboard/mobile/Urdu matching retains amounts and source evidence, with no drag-only dependency or unauthorized cached financial detail.