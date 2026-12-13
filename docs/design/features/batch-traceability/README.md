# Batch traceability backend design

> **Core-first delivery priority (8 December 2026):** C1 reject unsupported tracking; C4 full traceability before enabling tracked goods. Safety is never polish. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

Requirements: [batch traceability](../../../features/batch-traceability/README.md). Inherits [shared architecture](../../architecture.md). Here a batch means a physical lot, not an Excel import execution.

## Boundary and application services

Implement as the inventory traceability subdomain: `LotIdentityService`, `ReceiptProvenanceService`, `LotEligibilityPolicy`, `QualityDecisionService`, `RecallService` and `TraceQueryService`. These own identity, safety and lineage; stock quantities/costs use inventory's existing posting services. Manufacturer is catalog-owned and supplier is purchasing-owned. A lot never owns a single supplier or purchase price.

Public interfaces resolve candidate lot identities, attach approved receipt provenance, evaluate current restrictions and query upstream/downstream trace. Receipt and movement creation share the purchasing/POS transaction. Bulk trace/report generation can be asynchronous; enforcement of recall cannot be eventual.

## Schema and integrity

| Table | Main fields and constraints |
| --- | --- |
| `product_lots` | tenant, id, variant, captured manufacturer, raw/normalized code, disambiguator, manufacture/best-before/expiry dates, source date precision, verification state, version; no unique global printed code |
| `lot_identity_evidence` | lot, private attachment/ref, asserted values, verification decision, actor/time; append-only |
| `lot_identity_revisions` | lot, revision, old/new identity/date values, reason/evidence, proposer/approver; unique lot/revision; prior document snapshots preserved |
| `receipt_lot_allocations` | receipt/line, ordinal, supplier, supplier lot ref, lot, accepted baseQty, unit/factor, receivedAt, cost ref; unique tenant/receipt/line/ordinal |
| `opening_lot_provenance` | migration source row, lot, known/unknown origin, captured cost/ref, approval; unique tenant/source-system/source-key |
| `lot_stock_segments` | lot, receipt or opening provenance, optional serial, current quality disposition/version; exactly one provenance type; physical quantities reference inventory balance rows |
| `quality_decisions` | segment or lot scope, decision, reason, evidence, prior decision, proposer/reviewer/time; append-only |
| `recall_cases` | scope type and immutable scope revision, reason, authority ref, state, enforcement_block, opened/closed approvals |
| `recall_scope_members` | recall, variant/manufacturer/lot/serial selectors and resolved identities; enforce stable scope and preserve later matching receipts |
| `recall_trace_runs` | recall, snapshot cutoff, job state, result manifest, unresolved origins and reconciliation totals |

Inventory's `movement_lot_allocations` links stock movements to exact segments. Add indexes on `(tenant_id,variant_id,manufacturer_id,normalized_code)`, expiry, receipt references, lot/segment and movement source. Candidate identity index is deliberately non-unique: reused codes/conflicting dates need distinct IDs and human resolution. Serial uniqueness is defined by catalog tracking policy and enforced across live custody.

An unknown manufacturer remains null/explicitly unknown, never inferred from supplier. Preserve leading zeros/case in raw code; normalization helps search, not proof of equality. Required expiry implies lot tracking; non-stock goods cannot receive stock/lot records.

## API contracts

All routes use `/api/v1`, standard authorization/idempotency and expected versions.

| Method/path | Request -> response |
| --- | --- |
| `POST /lots/match-preview` | variant, manufacturer, raw code, dates/precision, evidence -> candidate IDs, conflicts, required review; no merge/write |
| `POST /lots` | explicit identity/disambiguator, dates, evidence -> lot ID, verification state/version; no stock |
| `GET /lots` | scoped variant/code/supplier/expiry filter -> paged identity/safety/quantity summary |
| `GET /lots/{id}/trace` | direction, cutoff, cursor -> receipt/movement/document edges and unknown-origin markers |
| `POST /lots/{id}/corrections` | proposed fields, evidence, reason -> pending revision |
| `POST /lots/{id}/corrections/{revision}/approve` | approval/version -> new identity revision, blocks recalculated |
| `POST /quality-decisions` | segment/lot scope, release/hold, evidence, reason -> pending/approved decision under configured separation |
| `POST /recalls` | manufacturer/variant/lot/serial scope, reason, authority reference -> draft recall and preview scope |
| `POST /recalls/{id}/activate` | reviewed scope revision, reason -> active enforced block and trace job ID |
| `POST /recalls/{id}/close` | reviewed reconciliation/evidence -> closed case, enforcement disposition unchanged |
| `POST /recalls/{id}/release` | separately approved eligible release scope/evidence -> release decision; strict legal/expiry blocks still apply |

Release is a separate policy-controlled action and may remain unavailable for a statutory recall. Errors include `LOT_IDENTITY_AMBIGUOUS`, `REQUIRED_DATE_MISSING`, `PROVENANCE_MISMATCH`, `RECALL_ACTIVE`, `EXPIRY_BLOCK`, `CORRECTION_APPROVAL_REQUIRED`, `RECALL_UNRECONCILED`. No generic admin override endpoint exists.

## Read and recovery contracts

[Counter reads](../../contracts/counter-reads.md#batch-traceability) specifies scoped lot detail/search, segment provenance, serial lookup, recall list/detail/reconciliation, trace-job polling and history DTOs. These are documented additions, not implemented APIs; quantity reads use inventory and protected customer evidence/costs remain separately authorized. [Operation recovery](../../contracts/operation-recovery.md) registers durable intent and scoped outcomes; commands use `Operation-Id` plus `Idempotency-Key`, with atomic local results and no blind new-key retry of uncertain work.

[Warranty/repairs](../warranty-repairs/README.md) uses serial/sale provenance without rewriting it; [sales-order fulfillment](../sales-order-fulfillment/README.md) retains blocked obligations when a recalled allocation becomes ineligible. Closure of recall investigation still does not release its enforcement block.

## Receipt and issue transactions

Receipt workflow chooses/matches the lot before posting, then revalidates its revision and evidence inside the receipt transaction. Save receipt allocation, segment, balance movement and cost reference atomically. Missing required evidence goes to a documented quarantine workflow, never a fabricated expiry/lot code. Healthy and damaged receipts of the same verified lot can have different segment dispositions.

Issue uses FEFO among eligible segments with receipt-time/stable-ID ties. Persist every segment split. A GS1 lot/serial scan is a selection constraint, not a hint; if blocked, reject even when a different lot is sellable. Return caps and provenance are checked against original sale/receipt allocations under locks. Supplier A's entitlement cannot be used to return supplier B's receipt stock.

Transfers create lineage edges from source to transit to destination without replacing lot/serial/provenance IDs. Customer returns restore their original identity subject to inspection; unknown/expired/recalled returns enter quarantine. Inventory movements handle disposal or write-down, not an edit to a lot's quantity.

## Recall and correction concurrency

Use the shared tenant safety gate before any stock-scope lock. Activation takes the exclusive gate, persists authoritative scope/block and audit/outbox, then commits. Checkout/receipt/transfer/release acquire the shared gate and evaluate active scopes and lot/segment states. This covers lots/receipts arriving after activation, not just IDs enumerated by an earlier preview.

`DRAFT -> ACTIVE -> RECONCILING -> CLOSED` describes investigation progress; `enforcement_block` is independent and remains until a valid separate release. A slow trace job or failed notification cannot delay activation. Blocked reservation obligations remain committed at variant scope while unusable lot assignments are cleared/reallocated through inventory. No orphan customer promise is deleted.

Corrections use `PROPOSED -> APPROVED/APPLIED` or `REJECTED`. Approval takes exclusive safety gate and checks identity evidence, affected source versions and separate approver. Append prior values; update current identity/safety policy revision. Do not rewrite historical sale snapshots. An identity merge with posted history is out of ordinary edit scope and needs a controlled traceability migration.

## Dates and quality rules

Default expiry permits sale through printed branch-local date and blocks next day; stricter approved policy may move cutoff earlier. Evaluate at posting time using an injected clock, not scheduler flags. Best-before stays independent and needs a reviewed warning/sale policy. Month-only expiry keeps raw precision and approved month-end normalization; invalid date order or unsupported scanner semantics blocks approval.

Segment release cannot clear lot-wide recall, expired status or regulatory handling block. No self-approval for correction or exceptional release. Receipt minimum remaining shelf-life comes from captured product/supplier terms; a rejected delivery does not become eligible merely because its printed expiry is in the future.

## Events, privacy and recovery

Publish `LotRegistered`, `LotIdentityCorrected`, `QualityDecisionApplied`, `RecallActivated`, `RecallClosed` and `RecallReleaseApproved` with immutable scope/revision IDs; quantity effects have their own inventory movements. Consumers refresh projections and create authorized notification intents; sensitive recipient identities stay in their owner module.

Warehouse trace permission exposes quantities and document IDs, not supplier costs or regulated/customer evidence. Recall manager may request authorized contact resolution from CRM/compliance; anonymous walk-ins remain unknown. Large trace jobs traverse indexed provenance edges in pages, storing cutoff/completeness and resumable cursor. Reconciliation compares starting affected custody, subsequent inbound/outbound, recovered/disposed and remaining quantities without counting transfers twice.

## Backend verification scenarios

- Receive 60 of L1 and 40 of L2; restart database/API and verify 100 physical and exact 60/10 allocations for a 70-unit FEFO sale.
- Same verified lot from A/B has two provenance/cost records; B return cannot consume A entitlement; repeated receipt has one effect.
- Equal lot text across manufacturer/variant or conflicting dates never auto-merges; month-only date retains precision.
- Hold B segment only, then activate lot-wide recall: first excludes B only, second excludes every segment/branch and later receipt.
- Concurrent activation/checkout and release/expiry preserve safety; closure alone never releases stock.
- Scanned recalled lot rejects substitution; partial returns and transfer retry retain lineage; unknown opening stock remains visibly quarantined.
- Rebuild trace after restore, verify unknown customers remain unknown and unauthorized exports reveal neither costs nor protected evidence.