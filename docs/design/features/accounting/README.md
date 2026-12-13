# Accounting — backend implementation design

> **Core-first delivery priority (8 December 2026):** C2/C3 operational cash, C4 AP, C5 AR; E1 full GL. Do not duplicate operational ledgers. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../features/accounting/README.md) · [Shared architecture](../../architecture.md)

The [owner handoff contracts](../../contracts/owner-handoffs.md) define advance, repair-WIP and provider settlement source events. GL consumes each economic fact once: advance receipt is not revenue, repair part issue and billing cannot both expense its cost, and settlement payout is not another sale. Operational source records remain available before full GL activation.

## Review contract completion

[Business reads](../../contracts/business-reads.md#accounting) defines proposed versioned account/rule/period, expense, bank statement/import, reconciliation/candidate, posting status, cutover and account statement reads. Existing journal/trial-balance paths and response fields remain compatible. These are design contracts, not deployed endpoints; phase-2 activation and reconciled cutover still gate finance features.

| Added command under `/api/v1` | Request → result |
| --- | --- |
| `PATCH /accounting/accounts/{id}` | `{name?,parentId?,active?,reason}` with `If-Match` → `{id,version,postingAllowed}`; reject cycles, nonleaf posting and deactivation with unresolved active mappings; posted account code/type/control meaning cannot be rewritten |
| `PATCH /accounting/posting-rules/{id}` | `{accountId?,effectiveFrom?,effectiveTo?,jurisdiction?,tenderCode?,reason}` with `If-Match` → `{id,version,successorId?}`; unused draft changes in place, used/published mapping changes create a successor effective revision |
| `POST /accounting/periods` | `{startDate,endDate,reason}` → `201 {id,version,state:OPEN}`; no overlap |
| `PATCH /accounting/periods/{id}` | `{startDate?,endDate?,reason}` with `If-Match` → version; allowed only OPEN with no affected postings/source claims, never reopen CLOSED |
| `POST /accounting/statement-imports` | `{bankAccountId,branchId,attachmentId,externalStatementId,contentHash,from,to,openingPkr,closingPkr,mapping,dryRun}` → `202 {id,version,jobId,operationId}`; private preauthorized attachment, not arbitrary URL fetch |
| `POST /accounting/expenses/{id}/revisions` | rejected draft `{expectedVersion,changes,reason}` → `{id,version,state:DRAFT}`; keeps rejection evidence, never revises POSTED expense |
| `POST /accounting/exports` | `{reportType:GL/CASHBOOK/EXPENSES/ACCOUNT_STATEMENT/TRIAL_BALANCE,branchIds,from,to,recordedThrough?,accountId?,snapshotId?,format:CSV,purpose}` → `202 {jobId,operationId,status:QUEUED}` |

Account/rule/period changes require finance configuration authority, reason, audit and live ETag; source posting captures the used immutable mapping version. Close checks return checked-at/watermarks and blocker codes; close rechecks them under its period lock, not by trusting `canClose` from the browser. Statement imports dedupe external statement/content and provider line identity, preserve legitimate equal-valued lines, and expose per-line remaining match amounts; import completion is not reconciliation sign-off. Source posting/cutover reads do not grant repair, replay or opening-journal approval commands.

Use [operations](../../contracts/operation-recovery.md) for `accounting.expense-approve`, `accounting.journal-reverse`, `accounting.reconciliation-signoff` and `accounting.period-close`, bound to their existing source/version. Store local journal/funding/result/outbox atomically; use source posting registry/inbox for asynchronous source events. Statement import/export requests first persist a bounded request draft using additive `POST /accounting/job-requests {kind,request}` → `{id,version,state:DRAFT}` and `GET /accounting/job-requests/{id}` → authorized request/version/result refs; register `accounting.statement-import` or `accounting.export` against that draft before the corresponding command, which accepts additive `requestId,expectedVersion`. Bank transfer creation uses additive `POST /accounting/bank-transfer-intents` with existing transfer inputs → `{id,version,state:DRAFT}` and `GET /accounting/bank-transfer-intents/{id}`; existing create accepts `intentId,expectedVersion` after registration. Commands supply `Operation-Id` and `Idempotency-Key: commandKey`; `/operations` recovers lost IDs, never a second journal or transfer based on timeout.

Requirements alignment: configurable GL/periods and statement reconciliation consume source ledgers; [payment settlement](../payment-settlement/README.md) supplies provider clearing/fees evidence while AR/AP allocation remains in credit/purchasing. Acceptance: two mapping editors start at version7; one publishes successor8 and the other's stale PATCH fails412, leaving historical journal mapping7 unchanged. A paged account statement and CSV at the same recorded cutoff agree through a backdated reversal; concurrent statement matching cannot exceed either line's remaining amount, and an incomplete source watermark blocks close.

## Ownership and rollout
- Runtime follows the shared architecture baseline for Java and Spring versions; Spring Boot modular monolith, PostgreSQL, Flyway; package root `com.pos.accounting`.
- Phase 1 leaves drawer sessions/movements in POS, customer AR in credit, supplier AP/settlements in purchasing, and quantities/cost snapshots in inventory.
- Phase 1 supports categorized operational expense/cash-out records and drawer reconciliation through POS cash ownership. Phase 2 adds expense accrual/GL mappings, balanced journals and control-account reconciliation, then bank statement reconciliation and financial reports; no duplicate operational expense or editable AR/AP ledger.
- `api.AccountingController` accepts finance commands; `application.PostingService`, `ExpenseService`, `PeriodCloseService`, `ReconciliationService` coordinate transactions.
- `domain.Journal`, `PostingRule`, `FiscalPeriod`, `ControlReconciliation` enforce invariants; `infrastructure.jdbc` owns persistence and Flyway migrations.
- Published application interfaces are `JournalPosting`, `AccountingRead`, `FundingValidation`; other modules never write accounting tables.
- `integration.SourcePostingConsumer` translates source facts into journals; `CostPostingAssembler` joins sale/return facts with inventory-owned cost snapshots.
- PKR-only initially; configurable tax jurisdiction/rates/accounts, no universal Pakistan tax assumptions, filing, bank feeds, fixed assets or new costing engine.

## Persistence and integrity
- All persisted rows, including mappings, inbox, jobs and audit, carry `tenant_id`; UUID IDs and `(tenant_id,id)` uniqueness support tenant-qualified foreign keys.
- Branch-scoped rows require `branch_id`; tenant-wide accounts/periods are explicitly organization-scoped rather than inheriting a null-branch grant.
- Money is `NUMERIC(19,2)`; source quantities use `NUMERIC(20,6)`, unit cost/intermediate calculations `NUMERIC(24,8)` with explicit rounding policy.
- `gl_account(id,code,name,type,parent_id,active,control_kind,version)` has unique `(tenant_id,code)` and prevents cycles; only active leaf accounts accept entries.
- `fiscal_period(id,start_date,end_date,status,closed_by,closed_at,version)` has nonoverlapping tenant date ranges and `start_date <= end_date`.
- `posting_rule(id,source_kind,posting_kind,jurisdiction,tender_code,account_id,effective_from,effective_to,version)` uses nonoverlapping effective keys; persist chosen rule version on posting.
- `journal_entry(id,branch_id,business_date,posted_at,source_type,source_id,posting_kind,status,reversal_of_id,correlation_id,created_by,approved_by)` is source-addressable.
- Unique `(tenant_id,source_type,source_id,posting_kind)` prevents duplicate GL effects; partial returns have distinct source IDs linked to their original sale.
- `journal_line(id,entry_id,branch_id,account_id,debit_pkr,credit_pkr,customer_id,supplier_id,drawer_id,bank_account_id,memo)` allows exactly one positive debit or credit.
- Composite journal-line FK includes tenant and branch; a posted entry must have at least two lines and equal total debits/credits, enforced by application plus deferred database constraint trigger.
- Posted journals/lines are append-only through restricted database privileges/triggers; reversal links do not mutate historical amounts or references.
- Index journal `(tenant_id,branch_id,business_date,id)`, lines `(tenant_id,account_id,entry_id)`, and entry source/reversal lookup.
- `expense(id,branch_id,business_date,payee,expense_account_id,net_pkr,tax_pkr,total_pkr,funding_kind,funding_ref,attachment_id,status,created_by,approved_by,journal_id,version)` checks total = net + tax.
- `bank_account(id,branch_id,account_id,masked_number,status)` stores encrypted details outside ordinary report projections; POS retains drawer definitions/session ownership.
- `bank_transfer(id,from_bank_id,to_bank_id,amount_pkr,business_date,status,journal_group_id,version)` disallows same account and nonpositive amount.
- `statement_import(id,bank_account_id,external_statement_id,content_hash,status)` dedupes tenant/account/external ID and rejects conflicting content.
- `statement_line(id,import_id,external_line_id,value_date,amount_pkr,reference)` is unique per tenant/account/provider identity; fallback fingerprints require duplicate review, not silent loss of identical legitimate lines.
- `reconciliation(id,branch_id,account_id,from_date,to_date,statement_balance_pkr,ledger_balance_pkr,difference_pkr,status,signed_by,signed_at,version)` records cutoff and evidence.
- `reconciliation_match(id,reconciliation_id,statement_line_id,journal_line_id,matched_pkr)` supports partial matches; locked totals cannot exceed either side's absolute remaining amount.
- `source_posting(id,source_type,source_id,posting_kind,source_version,payload_hash,state,error_code,attempts,next_attempt_at)` is unique by the journal source key.
- `cutover_manifest(id,cutoff_by_branch,source_watermarks,opening_journal_id,approved_by,status,hash)` and itemized reconciliation evidence prove the migration boundary.
- `outbox`, `consumer_inbox`, `command_receipt`, immutable `accounting_audit` use tenant-qualified keys; inbox unique `(tenant_id,consumer,event_id)`.

## REST contracts
- Paths below are relative to `/api/v1`; tenant comes only from verified authentication, branch/resource scope is checked server-side, and amounts are decimal strings.
- Draft PATCH uses strong `ETag`/`If-Match` version; missing version returns 428, mismatch 412. Commands use `Idempotency-Key` unique on tenant + operation + key with canonical body/target hash.
- Successful retry returns the stored response after current authorization; different request hash gives 409 `IDEMPOTENCY_CONFLICT`.
- `POST /accounting/accounts` takes `{code,name,type,parentId?,controlKind?}` → 201 `{id,version}`; inactive/nonleaf mapping is 422 `INVALID_ACCOUNT`.
- `POST /accounting/posting-rules` takes `{sourceKind,postingKind,accountId,effectiveFrom,effectiveTo?,jurisdiction?,tenderCode?}` → 201 rule/version; overlap is 409.
- `GET /accounting/journals?branchIds=&from=&to=&accountId=&cursor=` → `{items:[id,businessDate,sourceType,sourceId,postingKind,debitPkr,creditPkr,reversalOfId],nextCursor}`.
- `GET /accounting/journals/{id}` → entry metadata plus `{lines:[accountId,debitPkr,creditPkr,partyId?,fundingRef?],mappingVersion,sourceReferences}`; inaccessible ID is 404.
- `POST /accounting/journals/{id}/reversals` takes `{businessDate,reason,approvalId}` → 201 `{reversalId,replacementRequired}`; does not rewrite AR/AP.
- `POST /accounting/expenses` takes `{branchId,businessDate,payee,accountId,netPkr,taxPkr,fundingKind,fundingRef,attachmentId?}` → 201 `{id,status:DRAFT,version}`.
- `PATCH /accounting/expenses/{id}` accepts those editable fields with `If-Match` → updated draft; `POST .../{id}/submit` takes `{reason?}` → `{status:SUBMITTED}`.
- `POST /accounting/expenses/{id}/approve` takes `{approvalId}` → `{status:POSTED,journalId,fundingSourceId}`; `POST .../{id}/reject` takes `{reason}` → `{status:REJECTED}`.
- `POST /accounting/bank-transfers` takes `{fromBankId,toBankId,amountPkr,businessDate,reference,approvalId?}` → 201 `{id,journalIds,status:POSTED}`.
- `POST /accounting/reconciliations` takes `{accountId,branchId,from,to,statementBalancePkr,statementImportId}` → 201 `{id,status:OPEN,differencePkr,version}`.
- `POST .../reconciliations/{id}/matches` takes `{matches:[statementLineId,journalLineId,matchedPkr]}` → remaining amounts and new version; duplicate identity cannot double-match.
- `POST .../reconciliations/{id}/sign-off` takes `{approvalId}` → `{status:SIGNED_OFF,signedAt}`; unexplained difference is 422 `UNRESOLVED_DIFFERENCE`.
- `POST /accounting/periods/{id}/close` takes `{expectedWatermarks,approvalId}` → `{status:CLOSED,closedAt}` or 409 `SOURCES_INCOMPLETE`.
- `GET /accounting/reports/trial-balance?branchIds=&from=&to=` → `{rows:[accountId,debitPkr,creditPkr,balancePkr],currency:PKR,completeness,sourceWatermarks}`.
- GL/cashbook/expense CSV export uses the same branch/date filters plus `reportType`; async export returns 202 `{jobId}` and rechecks access on download.
- Errors use `{code,message,correlationId,fieldErrors?}`: 400 malformed, 401 unauthenticated, 403 forbidden, 404 hidden/missing, 409 state/source conflict, 422 unbalanced/unmapped/closed-period business rules.

## Posting and state transitions
- GL lifecycle is an internal `PREPARED → POSTED`; no partially balanced journal is visible. Corrections create posted reversal/replacement entries; original remains posted and linked.
- Expenses follow `DRAFT → SUBMITTED → POSTED | REJECTED`; rejection has no funding/ledger effect, and rejected drafts require an explicit revised version before resubmission.
- Approval acquires applicable branch/period and party funding guards before expense and cash scopes in shared architecture order, validates different requester/approver, source account mappings, totals and funding permissions, then posts and stores outbox atomically.
- Cash-funded expense calls POS cash application interface in the same transaction; closed drawer rejects approval. Payable expense calls purchasing AP interface, never an accounting-owned second liability.
- A payable expense must not also enter a supplier invoice as a new expense: purchasing funding source and GL posting source share an explicit economic-operation ID/kind.
- Core operational sale/stock/reservation/AR and receipt/stock operations stay synchronous in their source transaction via application interfaces; never use `REQUIRES_NEW`.
- GL ingestion is asynchronous: lock source key, insert inbox, validate envelope/payload hash, load mappings/cost facts, post complete entry and outbox in one transaction.
- Failure rolls back journal and inbox together; an independent retry bookkeeping transaction records the failure, never a partial posting.
- Source posting registry assigns one owner per economic kind: POS emits sale revenue/tax/tender/AR, credit emits subsequent collections/adjustments, purchasing emits invoices/payments, HR emits locked payroll/payouts.
- Credit's AR mirror of a sale is not another GL debit; all emitted facts carry the originating document and economic-operation ID to reject overlapping posting ownership.
- Sale: debit each tender and residual AR, credit revenue/tax; discount/rounding lines use explicit mappings. Linked returns reverse only returned revenue/tax and actual tender/AR effects.
- Channel prepayment uses POS-owned `CustomerAdvanceCaptured` to debit provider clearing/credit advances before fulfillment. Its later sale debits advances for the allocated amount, not provider clearing again; pre-shipment refunds reverse advances via `CustomerAdvanceRefunded`. Link all facts to capture/allocation economic-operation IDs and reconcile remaining advances to POS; immediate checkout captures use the sale treatment only.
- Inventory cost events alone drive inventory/COGS amounts; missing costs queue the cost posting and mark margin incomplete, not zero-cost profit.
- Goods receipt: debit inventory, credit GRNI. Matched invoice: debit GRNI and approved variance/tax as applicable, credit AP; inventory approved cost/variance IDs prevent repeated valuation.
- Payroll lock accrues summarized wage expense/payable once; payout clears payable against funding, never debits wages again.
- Bank transfer creates a single balanced entry within a branch; cross-branch transfer creates an atomic linked balanced pair using inter-branch clearing accounts that net to zero.
- Payment allocation and bouncing belong to credit/purchasing; reconciliation only matches financial evidence and cannot settle invoices.
- Period states `OPEN → CLOSING → CLOSED`; posting acquires compatible period locks, and close takes an exclusive lock to serialize against posting.
- Close verifies queues, costs, source reconciliations and approved variances at captured watermarks; failure returns to OPEN with visible reasons.
- Closed-period source/correction goes to an exception queue; authorized posting in an open period preserves original effective date/reference and records timing difference. Never silently reopen/backdate.
- Match/sign-off locks reconciliation and its lines in UUID order; sign-off requires zero unexplained difference and separately approved posted adjustment for any variance.

## Events, cutover and recovery
- Outbox envelope: `eventId,tenantId,branchId,aggregateId,aggregateVersion,occurredAt,schemaVersion,correlationId`; money/source fields belong to versioned payloads without sensitive identity.
- Consume finalized POS sale/return, inventory valuation, purchasing invoice/credit/payment, credit collection/adjustment, payroll lock/payout events; drafts never post.
- Publish `JournalPosted`, `JournalReversed`, `PostingBlocked`, `PeriodClosed`, `ReconciliationSignedOff`; reporting consumes committed facts with inbox dedupe.
- Phase 2 activation first freezes agreed source watermarks and reconciles opening inventory, GRNI, cash/banks, customer AR, supplier AP and payroll liabilities.
- Approve one balanced opening journal and cutover manifest; source IDs at/below captured watermarks are marked opening-covered, not replayed into GL.
- A late-arriving pre-cutoff document not included in opening is an exception requiring reconciliation/approved adjustment, not a blanket date-based discard.
- Post-cutoff settlement of an old invoice clears opening AR/AP; matching a previously accrued receipt clears opening GRNI without booking inventory again.
- Outbox retry has bounded exponential backoff; dead-letter items retain source/version/error and may be reprocessed after mappings or evidence are repaired.
- Scheduled reconciliation compares source control totals against GL by tenant/branch/cutoff and reports explicit timing, missing-cost and rounding differences.
- Statement imports stage validated rows then commit in chunks with stable import/line identities; failed jobs resume without duplicate lines.
- Final P&L is unavailable while costing or source reconciliation is incomplete; trial-balance equality alone is not proof of completeness.

## Security and audit
- Accountant permissions separate posting, settlement delegation, reconciliation, finance read and export; finance admin configures mappings and closes periods only with explicit finance grants.
- Branch manager may approve permitted branch expenses/variance, never their own; cashier drawer operations remain POS-authorized and own-session scoped.
- Security administrator has no implicit finance or salary read; payroll summary posting permissions expose summarized accounts, not employee pay details.
- Reversal requires reason, reauthentication and configured independent approval; financial source correction must be authorized in its owning module as well.
- Audit source IDs, actor/approver, versions, policy/mapping decisions and signed-off evidence; mask payee/bank data and never store credentials in audit.
- Attachments use shared authorized storage/retention; signed downloads recheck tenant/branch/finance permission, as do report caches and export downloads.

## Concrete verification scenarios (implementation tests)
- Replay a mixed-tender sale and inventory cost event twice; assert one revenue posting, one cost posting and balanced lines with exact source links.
- Receipt then matched invoice then payment must leave GRNI zero and AP paid, with inventory capitalized only once; test Phase 1 opening-covered receipt too.
- Reject unmapped accounts, nonleaf accounts, unbalanced lines and stale expense `If-Match`; a rejected/self-approved expense produces no journal or drawer movement.
- Race source posting with fiscal close; outcome is either included in the close watermark or explicitly blocked, never a closed-period write.
- Return a partly paid sale after close; assert open-period linked correction, proper AR/tender separation and preserved original journal.
- Import duplicate bank lines, match concurrently and bounce a payment; no double match, credit restores AR, and reconciliation does not itself allocate.
- Cross-branch bank transfer yields balanced branch ledgers and zero consolidated clearing; unauthorized branch report/export is denied.
- Cutover replay, late historical source, missing cost, consumer crash and outbox retry retain completeness warnings without duplicate liabilities or wages.
