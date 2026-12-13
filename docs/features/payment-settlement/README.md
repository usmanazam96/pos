# Payment settlement and reconciliation

> **Core-first delivery priority (8 December 2026):** C2/C3 cash/manual reconciliation; provider settlement gates before integrated-provider production. See the [approved execution roadmap](../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Backend design](../../design/features/payment-settlement/README.md) · [Frontend design](../../design/frontend/features/payment-settlement/README.md)

## Scope and release gate
- Settlement readiness is mandatory before any integrated provider capture/refund goes into production, regardless of nominal release phase.
- A merchant using only cash or manually recorded non-integrated tenders need not enable provider automation; document the actual pilot payment policy.
- Generic Pakistan retail uses PKR and approved provider/account contracts; do not assume every bank/wallet supports the same fee, refund or dispute semantics.
- Support verified provider reports/API imports, transaction matching, fees, payouts, unmatched items, refunds and disputes with auditable resolution.
- This is a proposed operational control design, not a provider certification or a claim that bank integrations already exist.
- POS owns sale/tender/capture/advance/refund/cash records; credit owns AR collections and purchase owns AP disbursements/credits when those sources apply.
- Settlement owns evidence, matches, exceptions and reconciliation decisions, not a second editable payment, AR/AP or bank ledger.
- [Owner handoffs](../../design/contracts/owner-handoffs.md) specifies fee/dispute ownership extensions and source guards; these are specified, not implemented, and provider production is gated on tested owner integration.
- Inventory retains stock/reservations/MWA and batch safety; accounting GL is asynchronous Phase 2 and does not delay required operational settlement controls.

## Provider setup and evidence
- Record provider account, merchant reference scope, PKR currency, branch allocation rules, settlement timezone/cutoff and credential reference.
- Configure verified external transaction/refund/payout identifiers and fee/tax/chargeback reason mappings before accepting production reports.
- Segregate credentials from browser forms/logs; production activation requires signed-webhook or authenticated-query verification as applicable.
- File import records original protected evidence, trusted checksum, account, report period, source format/version and control totals.
- Imported rows preserve exact text identifiers, signed decimal amounts, transaction/event dates and provider status; leading zeros must survive.
- API import persists provider cursor/watermark and resumes without skipping or duplicating economic events after a timeout.
- A duplicate file/row with identical economic content is a no-op; reused identity with changed amount/status requires explicit correction review.
- Provider reports are claims to reconcile, not automatic authority to create sales or mark customer debts paid.

## Matching and controls
- Prefer verified provider-account transaction reference and event kind, then exact amount/currency and original local source reference.
- Amount/date similarity may suggest candidates but cannot auto-match ambiguous transactions, refunds, pooled payouts or repeated amounts.
- Match captures to POS verified funding/tenders, refunds to POS refund attempts, collections to credit and supplier disbursements to purchase.
- Payouts aggregate settled events and fees; one bank payout does not replace each underlying customer payment or close a cash drawer.
- One provider economic event can have multiple explicit allocations only where provider aggregation permits; sums and source caps must reconcile.
- Matching across branches requires authorized account-wide scope and explicit branch allocations; never infer the branch from the current screen alone.
- Control equation compares opening provider clearing plus captures minus refunds, fees, chargebacks and payouts plus approved adjustments to closing clearing.
- Compute those controls from owner documents and provider evidence; reconciliation control totals are not a new writable ledger balance.
- Show gross captures, refunds, fees, fee tax, reserves/holds, releases, adjustments and net payout separately with signed, documented convention.
- A report cannot be closed while unexplained differences remain; carry explicit dated exceptions to a later report rather than hide them in rounding.

## Fees, unmatched items and corrections
- Provider fees must not reduce recorded sale gross, customer refund entitlement or original tender amount silently.
- Proposed POS operational settlement-charge records hold source-unique capture/payout fee evidence for its sources; other owners handle their own charges.
- Phase-2 GL maps approved owner fee/settlement events asynchronously; Phase-1 control does not require a second temporary financial ledger.
- Distinguish fee principal, provider tax, withholding and reserve holds; uncertain tax classification requires review, not guessed recoverability.
- Unmatched provider credit/debit remains an exception with assignee, reason, due date and evidence until the proper owner resolves it.
- Missing local tender, duplicate provider entry, amount mismatch, currency mismatch and payout missing at bank are different exception kinds.
- Missing local records after restore require operation/provider reconciliation, not an ad hoc synthetic sale to make totals match.
- Manual matching or write-off requires independent approval and reason; any monetary adjustment uses an approved owner command and immutable reference.
- Reversal/correction appends evidence and linked source reversal; original imported rows, decisions and monetary documents remain immutable.

## Refunds and disputes
- Refund reported before capture or before local acknowledgement waits for verified correlation; do not issue another refund to resolve ordering.
- Refund entitlement and pending-refund reservations remain POS-owned; settlement can request reconciliation but cannot exceed captured funds.
- Capture/refund timeout is unknown until authenticated lookup/callback establishes outcome; never treat transport failure as provider rejection.
- A dispute records original capture, disputed amount, reason, deadline, protected evidence, provider status and assigned reviewer.
- Fee/dispute owner effects retain provider-account/event-kind identity and evidence digest; identical replay returns the same economic fact and changed evidence conflicts. Facts exceeding remaining source entitlement are quarantined for investigation, never silently capped or discarded.
- Inquiry, provisional hold, chargeback and final loss/win are distinct; do not count a provisional hold and final debit twice.
- Chargeback does not erase the sale, restock goods or automatically reopen customer AR; financial treatment needs owner policy and explicit source adjustment.
- Won disputes reverse the approved original owner adjustment where applicable, not create an unrelated positive receipt.
- Customer refund racing a chargeback locks shared POS funding exposure; unresolved double-debit risk requires review before further refund.
- Provider communication/evidence submission uses stable outbox operations and receipt tracking; browser retries cannot submit duplicate appeals.

## States, permissions and recovery
- Import states: `UPLOADED -> VALIDATING -> READY -> RECONCILING -> REVIEW -> CLOSED`, with `NEEDS_CORRECTION`, `FAILED` and `CANCELLED` before appropriate effects.
- Match state, owner-posting state and dispute state are separate; import success does not prove payment verification or financial closure.
- Grant scoped settlement-view/import/match/review/close/dispute/evidence/export permissions; owner payment/adjustment rights are checked independently.
- Approvals bind report/row/source versions and control hash; configured separation of duties prohibits self-approval.
- Concurrent match/owner resolution uses report/event/source guards; repeated processing yields the same owner adjustment references.
- Use [operation recovery](../../design/contracts/operation-recovery.md): registration returns `Operation.id` for `Operation-Id` and `Operation.commandKey` for domain `Idempotency-Key`, distinct from the registration key. State/version and `result{resourceType,resourceId,resourceVersion}` follow the shared schema, not an `operationId` response alias.
- Stable client source UUID/version zero is only for allowlisted draft/resource creation with create-permission/scope checks and registered UUID uniqueness; registration has no business side effects. Fee/dispute adjustments, refunds and financial posts require actual persisted owner drafts/reviews and current revisions.
- Scoped discovery/list/history extend shared [read-model](../../design/contracts/read-models.md) `Page<T>` including `asOf`, nullable `nextCursor`, optional `sourceWatermark` and `completeness`; details expose `allowedActions`/version. Errors use `{type,status,code,title,correlationId,fieldErrors}`.
- Never resubmit unknown money/provider work with a fresh key; external work remains reconciling via outbox, and checkpointed apply cannot declare failed while successful effects still require reconciliation.
- Reads/history/export are branch/account-scoped and redact bank/customer/provider secrets; report freshness and incomplete import coverage are explicit.
- English/Urdu screens support keyboard review, non-color differences, accessible signed amounts and deadline warnings.

## Acceptance and production limits
- Reimport the same report under another filename: economic rows and owner fees apply once; changed identity content enters correction review.
- PKR 10,000 capture, 1,000 refund and 200 fee reconcile to PKR 8,800 payout without changing sale gross or creating AR/AP duplicates.
- Same-amount payments from different customers never auto-match by amount alone; provider/account/reference scope prevents cross-account collision.
- A refund-first import, duplicate webhook and lost local response converge on one verified owner refund and preserved original attempt.
- Partial payouts/reserve release span reports with explicit carry-forward controls and no hidden balancing entry.
- Concurrent match approval, refund and dispute adjustment preserve source caps and produce one approved financial effect.
- Restore/restart recovers import watermark, row decisions and external operations without recharging/refunding or rewriting posted sources.
- Activation requires [pilot acceptance](../../design/pilot-acceptance.md), verified provider contract, exception owner, daily reconciliation and tested payout/refund/dispute recovery.
- Automated bank feeds, foreign currency, universal fee tax treatment and automatic chargeback debt collection require separately approved scope.
