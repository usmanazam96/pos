# Batch traceability frontend design

> **Core-first delivery priority (8 December 2026):** C1 reject unsupported tracking; C4 full traceability before enabling tracked goods. Safety is never polish. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../../features/batch-traceability/README.md) · [Backend](../../../features/batch-traceability/README.md)
[Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md)

## Boundary and baseline
- Use React + strict TypeScript + Vite SPA, React Router, TanStack Query, React Hook Form + Zod, MUI RTL and i18next.
- “Batch/lot” means physical identity, never an Excel import job; inventory owns quantity/cost and traceability owns identity, safety and lineage.
- API mappings use `/api/v1`; authorized branch context never grants tenant authority, which comes only from the verified session.
- Follow [browser session](../../../contracts/browser-session.md) for credentialed same-origin HttpOnly Secure cookies and CSRF; no localStorage tokens. This is a documented, not implemented, contract.
- Quantity, cost and factors remain decimal strings; rollups and reconciliations come from the server, never JavaScript float calculations.
- Online-first decisions only: no offline release/recall queue, offline sales or queued payments; missing safety authority blocks tracked posting.

## Screens and routes
- `/app/b/:branchId/lots` shows variant/code/supplier/expiry filters with identity, date precision, safety and scoped quantity summary.
- `/app/b/:branchId/lots/:lotId` loads documented lot detail, paged receipt segments, movement/trace and recall context with their respective permissions.
- `/app/b/:branchId/lots/:lotId/trace` offers upstream/downstream direction, cutoff and cursor with a textual lineage list.
- `/app/b/:branchId/lots/new` opens explicit identity capture, normally invoked from receiving/import review rather than independent stock creation.
- `/app/b/:branchId/lots/:lotId/corrections/new` proposes evidence-backed identity/date correction, preserving previous snapshots.
- `/app/b/:branchId/recalls/new` captures immutable scope draft; `/app/b/:branchId/recalls/:recallId` separates enforcement from investigation progress.
- Components: `LotIdentityCard`, `CandidateMatchTable`, `DatePrecisionFields`, `ReceiptSegmentTable`, `TraceEdgeList`, `QualityDecisionDialog`, `RecallScopeReview`.
- Desktop shows identity plus segment/trace panes; mobile stacks receipt provenance cards without combining supplier rows into a single lot supplier.
- Always distinguish raw manufacturer code from immutable internal lot ID/disambiguator; displayed code is not a global unique key.

## Identity, dates and provenance interactions
- Lot form captures variant, known manufacturer or explicit unknown, raw code, manufacture/best-before/expiry, source precision and evidence references.
- Preserve meaningful leading zeros/case; never infer manufacturer from supplier or fabricate a code/date for legacy unknown stock.
- Match preview lists candidate internal IDs, manufacturers, dates, verification and conflicts; require explicit reviewed selection/disambiguation.
- Equal printed code with different variant/manufacturer/date evidence cannot auto-merge; matching code alone never enables “Use existing”.
- Month-only expiry shows original precision and reviewed month-end normalization; best-before remains separate and needs its own reviewed policy.
- Manufacture after expiry and missing required expiry block eligible receipt; unknown provenance stays labelled and quarantined.
- Registering a lot creates identity only; receipt/opening owner posting creates allocations/segments/movements atomically.
- Receipt segment row shows supplier, receipt/line, supplier lot reference, received time, location, accepted base quantity and permitted cost reference.
- One verified lot can have A/B supplier segments with different cost references; supplier return entitlement remains tied to the original receipt.
- Trace edges show source/destination, original/base quantity, unit/factor and document references; transfers must not appear as duplicate owned totals.
- A GS1 scanned lot/serial is an allocation constraint; reject blocked identity rather than selecting another FEFO lot.

## Quality, recall and correction actions
- Hold/release dialog explicitly selects receipt segment or lot scope with evidence/reason and configured separation of reviewer.
- Holding damaged supplier B segment leaves healthy A eligible unless a lot-wide block applies; segment release cannot clear recall/expiry/regulatory blocks.
- Recall draft captures manufacturer/variant/lot/serial scope, authority reference and reason, then reviews the resolved scope revision before activation.
- Activation confirmation warns that all matching branches/segments and later arrivals are blocked; branch navigation does not limit a tenant-wide authorized recall.
- Show “Block enforced” separately from trace job completeness and notification success; slow trace or failed contact does not delay safety enforcement.
- Recall progress is DRAFT/ACTIVE/RECONCILING/CLOSED with an independent enforcement disposition; CLOSED never means released.
- Reconciliation shows affected starting custody, subsequent inbound/outbound, recovered/disposed and remaining stock with cutoff/completeness.
- Close requires reviewed reconciliation/evidence; separate eligible release requires its own approval and may be unavailable for statutory recall.
- Unknown walk-in customer remains unknown; only owner-authorized contact resolution can produce notices, never guessed identity/contact data.
- Correction draft captures proposed fields, evidence and reason; approval appends revision, recalculates blocks and preserves original document snapshots.
- No self-approval for corrections/exceptional release; merge/split with posted history requires a controlled migration outside ordinary edit UI.
- Quantity adjustment/disposal navigates to permitted inventory/source workflows, not a lot quantity input.

## API mapping
| UI action | Existing backend contract |
| --- | --- |
| Browse / trace | `GET /lots`; `GET /lots/{id}/trace` with direction/cutoff/cursor |
| Match preview / register | `POST /lots/match-preview`; `POST /lots` |
| Propose / approve correction | `POST /lots/{id}/corrections`; `POST /lots/{id}/corrections/{revision}/approve` |
| Quality disposition | `POST /quality-decisions` with segment/lot scope, release/hold, evidence and reason |
| Draft / activate recall | `POST /recalls`; `POST /recalls/{id}/activate` |
| Close / separately release | `POST /recalls/{id}/close`; `POST /recalls/{id}/release` |
- Match preview is read-only and cannot merge/write stock; API acceptance never implies permission to bypass final source posting eligibility.

## Loading, safety and concurrency
- Query keys include session permission scope, branch/location context, lot, direction, cutoff and cursor; do not mix trace pages from different cutoffs.
- Loading identity/trace uses labelled skeletons; empty upstream history displays unknown origin when returned, not proof of no provenance risk.
- Partial/failed trace retains completeness warning and Retry; it must not offer recall release merely because affected rows are absent.
- Draft writes use ETag/`If-Match` where applicable; commands use stable `Idempotency-Key` and expected versions; no automatic mutation retries.
- Unknown activation/release outcome must reconcile existing command/result before another key; until confirmed, do not announce safety state as successfully changed.
- 412 or changed scope revision requires re-preview/review; never activate a stale resolved member list silently.
- `LOT_IDENTITY_AMBIGUOUS`, `REQUIRED_DATE_MISSING` and `PROVENANCE_MISMATCH` keep evidence review open with safe field-level context.
- `RECALL_ACTIVE`, `EXPIRY_BLOCK`, `CORRECTION_APPROVAL_REQUIRED` and `RECALL_UNRECONCILED` block the action without a generic admin override.
- Refresh current safety after confirmed decisions and branch-local expiry boundary; cached dates or delayed alert schedules never authorize checkout.
- Preserve blocked reservation obligations during recall; frontend must not translate cleared lot assignment into released commitment.

## Permissions, privacy and accessibility
- Receiver captures identity; quality reviewer controls disposition; recall manager coordinates block; inventory approver handles corrections/disposal under granted scope.
- Warehouse trace view exposes quantities/document references, not supplier costs, buyer identities or compliance evidence without separate permission.
- Evidence references require protected owner retrieval; do not embed files/subject values in ordinary trace URLs, logs or notifications.
- WCAG 2.2 AA target: safety text/icons plus color, accessible scope summaries, keyboard match selection, visible focus and announced decision results.
- Graphical lineage, if used, always has equivalent paged textual edges; do not require drag/pan or color to understand a recall route.
- Urdu RTL preserves names/reasons, with code/serial/internal ID/date references/numbers isolated LTR and explicit date precision labels.
- Mobile presents one segment per card, large scope controls and a review summary before dangerous lot-wide actions; no swipe-only release.

## Documented contracts and remaining release gates
- [Counter reads](../../../contracts/counter-reads.md#batch-traceability) defines lot/segment detail, recall list/detail/reconciliation, serial lookup, trace-job polling and history GET DTOs. Lot filters name branchId/locationId/variantId/code/supplierId/receiptId/expiryFrom/expiryTo and scoped cursor pagination. These are documented, not implemented endpoints; server scope enforcement remains mandatory.
- Evidence upload/access and pending quality-decision approval endpoints are absent; an evidence reference is not a permission to accept arbitrary URLs.
- Recall notification/contact resolution and correction rejection remain owner gates. Serial reads link [warranty/repairs](../warranty-repairs/README.md) without granting customer/evidence access; [sales-order fulfillment](../sales-order-fulfillment/README.md) retains blocked obligations.
- [Operation recovery](../../../contracts/operation-recovery.md) registers durable intent and scopes list/detail; commands retain `Operation-Id` plus `Idempotency-Key`, commit local results atomically and reconcile unknown outcomes without a blind new key. Apply [browser session](../../../contracts/browser-session.md); recall closure remains distinct from release.

## Acceptance scenarios
- Receive 60 L1 and 40 L2: summary is 100, and a 70-unit FEFO sale traces 60/10 with original receipt segments intact.
- Same lot from suppliers A/B retains two provenances; returning B cannot consume A entitlement, while holding B does not quarantine healthy A.
- Same printed code with conflicting dates requires review; unknown legacy provenance is visibly quarantined and never given a fabricated expiry.
- Activate recall during checkout: server decides the race, blocked scanned lot cannot substitute, and future arrivals inherit the block.
- Closing recall leaves enforcement intact; an expired lot cannot be released, and corrected dates preserve earlier invoice/receipt snapshots.