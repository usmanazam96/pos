# Credit management — frontend design

> **Core-first delivery priority (8 December 2026):** C5 authorized credit, AR, collections, allocations and statements. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md) · [Requirements](../../../../features/credit-management/README.md) · [Backend contract](../../../features/credit-management/README.md)

## Boundary and baseline
- Credit screens manage trade AR, collections, allocations and policy, not loans, interest, customer identity or a second POS invoice-entry flow.
- Use the shared React/strict TypeScript/Vite SPA, React Router, TanStack Query, React Hook Form/Zod, MUI RTL and i18next baseline; all PKR values are decimal strings with server totals.
- Mapped endpoints are documented `/api/v1` contracts, not verified implementations; selected branch is authorized context, never authority over merchant-wide exposure.
- Online-first only, no queued financial mutations or automatic retries; use the proposed [browser cookie/CSRF contract](../../../contracts/browser-session.md), with no localStorage tokens or deployed-transport claim.

## Screens and components
- `/app/b/:branchId/credit/aging` is `AgingWorkspace`: as-of date, branch scope and current/1–30/31–60/61–90/>90 buckets, customer drill-through and separate unapplied credit.
- `/app/b/:branchId/credit/customers/:customerId` uses `CreditAccountSummary` for authorized limit, posted unpaid, committed, available, unapplied, hold and as-of metadata.
- `/app/credit/customers/:customerId/policy` is the explicitly scoped organization policy editor; branch sublimits never masquerade as independent additional merchant limits.
- `/app/b/:branchId/credit/customers/:customerId/statement` shows opening, dated entries/allocations/reversals, closing and cutoff with source links.
- `/app/b/:branchId/credit/receipts/new` uses `CollectionForm` and `InvoiceAllocationTable`; entered amount and invoice allocations remain visually separate from unapplied remainder.
- `/app/b/:branchId/credit/receipts/:receiptId` shows immutable receipt/reference, allocation history and reasoned reversal using the paginated receipt-detail contract below.
- `/app/b/:branchId/credit/adjustments/:adjustmentId` stages write-off/correction with source invoice, reason and separate Submit/Approve/Reject controls.
- `CreditDecisionNotice` is embedded by checkout for live hold/limit decisions; `OverrideRequestPanel` binds reason, exposure, branch, order and expiry, not a reusable manager bypass.
- Desktop places account facts beside allocations; mobile stacks invoices with due date/outstanding/amount and a persistent unapplied summary that does not obscure errors.

## Financial meaning and fields
- Exposure is positive posted invoice outstanding plus active commitments; unapplied credit is separate and does not free limit until explicitly allocated.
- Account net balance may be negative; individual invoice outstanding must never be negative, so label these values rather than calling both Balance.
- Available credit is server `max(0,limit-exposure)`; a policy reduction below exposure blocks new credit without erasing current debt.
- Policy inputs include PKR limit, terms/due rule, overdue rule, scope/branches, effective start, reason and approval; existing invoice due dates stay historical.
- Collection inputs include customer, authorized branch, business date, channel, amount, reference, optional drawer session and invoice allocations; bank acknowledgement is not accepted funds.
- Oldest-due-first suggestions are editable proposals, not authorization; disallow cross-customer selection unless server-approved canonical merge grouping explicitly permits it.
- Display positive allocation amounts, invoice remainder and receipt remainder; overpayment becomes explicit unapplied credit, not a negative invoice or automatic refund.
- Statement has `asOf` and optional `recordedThrough`; explain effective-date view versus reproducible recorded cutoff for backdated entries/reversals.
- Aging due today is Current; unapplied credits stay outside disjoint overdue buckets, and incomplete/masked account data must not be interpreted as zero.
- Adjustment form captures kind, amount, target invoice, business date and reason; posted entries are read-only with linked correction history.

## Workflow and business states
- Policy/hold changes are distinct authorized actions; a cashier cannot enable credit by editing customer profile fields.
- Optional prepared-order authorization returns `ACTIVE` commitment, later `CONSUMED`, `CANCELLED` or `EXPIRED`; it does not finalize an invoice or stock sale.
- Immediate checkout may validate without a prior commitment; the browser must never post AR separately after POS finalization.
- Only on-account residual of mixed tender consumes credit; replacing a commitment with the invoice must not display double exposure.
- Receipt lifecycle is `DRAFT → POSTED → REVERSED`; pending provider evidence cannot release credit before server acceptance.
- Reversal confirms receipt and allocations being undone, reason/date/approval and bank-return evidence; returned exposure comes from the server.
- Adjustment lifecycle is `DRAFT → PENDING_APPROVAL → POSTED | REJECTED`; different preparer/approver is enforced and corrections append history.
- A return of a paid sale creates credit/refund through POS ownership, not a negative invoice or free-form credit-manager stock correction.
- Override cannot bypass deactivated customer, tenant/branch restrictions or recall/expiry/quarantine/regulatory safety, regardless of approver role.

## API mapping
Paths below are relative to authoritative `/api/v1`.
- `GET /credit/customers/{customerId}` → permitted account/exposure/policy snapshot; `POST /credit/customers/{customerId}/policies` → approved version/status.
- `POST /credit/customers/{customerId}/holds` and `/release-hold` apply reasoned hold/release with approval for release.
- `POST /credit/authorizations` sends order/customer/branch/amount/policy version/override → commitment/expiry or live limit/overdue rejection; `/credit/authorizations/{id}/cancel` cancels.
- `POST /credit/overrides` creates order-bound pending override; `POST /credit/overrides/{id}/approve` consumes the required independent approval reference.
- `POST /credit/receipts` sends collection and allocations → receipt/entry/allocated/unapplied amounts; browser success means only the returned documented result.
- `GET /credit/receipts/{id}/allocation-suggestions` provides oldest-due-first suggestions; `POST /credit/receipts/{id}/allocations` sends allocation list/effective date.
- `POST /credit/receipts/{id}/reversals` sends reason/date/approval/optional bank-return reference → reversed allocation IDs/restored exposure.
- `POST /credit/adjustments`, `PATCH /credit/adjustments/{id}` and `POST /credit/adjustments/{id}/submit` prepare versioned approval work.
- `POST /credit/adjustments/{id}/approve` or `/reject` → posted entry or rejected state; never manufacture a ledger row after an error.
- `GET /credit/customers/{id}/statement` and `GET /credit/aging` use authorized branches/as-of/cursor; statement also accepts recorded-through cutoff.

## State, concurrency and recovery
- Query keys include auth scope/epoch, permitted branch/customer group, cutoff, cursor and field mask; shared merchant exposure cannot leak other-branch invoice details to a cashier.
- Draft edits require `If-Match`/ETag; commands use stable `Idempotency-Key` and payload, with no automatic mutation retries or optimistic available-credit increments.
- Save collection intent, register source/version via [operations](../../../contracts/operation-recovery.md), then post with `Operation-Id` and registered `commandKey`. Timeout/unknown collection or reversal freezes repeat-payment actions while scoped operation and receipt reads establish the outcome.
- Provider state is explicit in receipt detail; `PENDING_VERIFICATION`/`RECONCILING` keeps finance recovery visible, never a new receipt/reference because a poll failed.
- Concurrent allocations, hold changes and policy versions may invalidate the form; reload balances, explain row differences and require renewed confirmation rather than auto-fitting amounts.
- `CREDIT_LIMIT_EXCEEDED`/`OVERDUE_BLOCK` offers permitted request-review options; 422 cross-party/over-allocation and closed-drawer failures preserve inputs without changing balances.
- `412` requires fresh draft review; idempotency conflict is an intent mismatch, not a transient network retry; 401/403 purges protected balances and statements.
- Show skeletons while fetching, No open invoices for successful emptiness, and Unavailable for failed balance queries; no available-limit estimate substitutes for a server decision.
- After successful collection/allocation/reversal invalidate account, statement, aging and source receipt queries; retain report cutoff/projection lag labels instead of optimistic financial totals.

## Permissions and accessibility
- Separate collection, allocation, balance read, policy/hold, override, adjustment preparation/approval, reversal and export grants; managers/security admins have no implicit finance read.
- Omit restricted account/bank/contact data from shell caches, logs, hidden panels and exports; current download authorization is required even after a job completed.
- WCAG 2.2 AA target: keyboard allocation rows, persistent labels for signed amounts, focused error summary, status text with color, and explicit confirmation of restored exposure.
- Touch cards retain invoice identity and due date near each amount; no drag-only matching or hover-only overdue explanation.
- Urdu RTL descriptions use LTR isolation for invoice/SKU references, PKR amounts, dates and account numbers; localize labels without changing stored decimal strings.

## Contract completion and remaining boundaries
- [Business reads](../../../contracts/business-reads.md#credit-management) supplies account/policy/history, open invoices, receipts/allocations, adjustment/override and merge-reconciliation DTOs plus statement/export reads. Preserve both cutoffs and snapshot totals through pagination.
- [Backend additions](../../../features/credit-management/README.md#review-contract-completion) specify collection intent drafts, provider pending state, finance reconciliation and `POST /credit/exports` with status/download. Existing receipt create remains posting; intent drafts have no ledger effect.
- Refund and invoice rescheduling remain explicit owner workflows requiring their own commands; never infer them from a generic PATCH. Provider integration must prove confirmation/reconciliation before credit is freed.

## Acceptance scenarios
- Reload a lost1200 collection response against1000 due using only operation discovery: one receipt shows1000 allocated/200 unapplied. Paginate its allocation history and export the pinned statement; revoked branch/finance access blocks both without enabling another collection.
- Two tills each attempt PKR700 against the last PKR1,000: only one succeeds, and the other shows no finalized invoice, AR or optimistic available-limit change.
- Collect PKR1,200 against PKR1,000, allocate and reverse: display 200 unapplied initially and exactly 1,000 restored invoice debt after reversal.
- Concurrent allocation cannot exceed invoice or receipt remainder; duplicate notification/replayed intent creates no second collection.
- Return a fully paid sale without negative invoice outstanding; backdated reversal reproduces statement/aging at the chosen cutoff and due-today stays Current.
- Own write-off approval, forged override, cross-customer allocation and foreign-branch statement/export fail without leaking balance details.
- Keyboard/mobile/Urdu collection entry remains usable, while revoked permissions purge balances and ambiguous bank outcomes never enable a fresh payment intent.