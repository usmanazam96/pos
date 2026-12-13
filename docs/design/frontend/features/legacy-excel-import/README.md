# Legacy Excel import frontend design

> **Core-first delivery priority (8 December 2026):** C6 reviewed cutover through core owners; E1 extra sources/templates. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../../features/legacy-excel-import/README.md) · [Backend](../../../features/legacy-excel-import/README.md)
[Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md)

## Boundary and shared baseline
- React + strict TypeScript + Vite SPA uses React Router, TanStack Query, React Hook Form + Zod, MUI RTL and i18next.
- Import is staged onboarding, not direct live-table editing; physical lots and import jobs are labelled distinctly throughout.
- APIs below use `/api/v1`; branch routes define authorized workspace scope, never client-selected tenant authority.
- Follow [browser session](../../../contracts/browser-session.md) for credentialed same-origin HttpOnly Secure cookies and CSRF; no localStorage tokens. This is a documented, not implemented, contract.
- Amounts, costs, quantities, factors and source identifiers stay strings; server preview owns exact conversion/value calculations, never browser floats.
- Online-first commands only, with no offline publication queue, sales or queued payments; historical invoices remain read-only references, not replayed business events.

## Routes, screens and layout
- `/app/b/:branchId/migration` is the onboarding entry with prerequisites, documented job-list discovery, template download and New import.
- `/app/b/:branchId/migration/new` captures source system, affected scope, cutover/timezone, template version, workbook and master-data mode.
- `/app/b/:branchId/migration/jobs/:jobId` contains Intake, Mapping, Validation, Approval, Execution and Reconciliation steps.
- `/app/b/:branchId/migration/jobs/:jobId/errors` shows authorized row failures and protected workbook download action.
- Header persists job ID, file hash, mapping version, mode, cutover, scope and safe status; publication is visually separate from validation.
- Components: `WorkbookIntake`, `HeaderMappingGrid`, `DependencyPreview`, `RowDifferencePanel`, `ApprovalManifest`, `JobProgress`, `ReconciliationTable`.
- Desktop uses sheet navigation plus row grid/detail pane; mobile provides sheet/state filters and expandable labelled rows rather than tiny spreadsheet cells.

## Intake and mapping interactions
- Explain `.xlsx` only; `.xls` must be converted first, while macro/encrypted/formula/external-link workbooks are rejected, not executed.
- Display default limits: 20 MB compressed, 200 MB expanded, 20 sheets and 100,000 data rows; server signature/expansion validation is authoritative.
- Upload uses job-scoped URL, then upload-complete checksum; displayed client hash is not trusted intake acceptance.
- Select create-only, update-only or explicit upsert for master data; financial/stock openings cannot become overwrite operations.
- Mapping grid pairs source headers to versioned destination fields and previews original/normalized values without coercing identifiers to numbers.
- Map decimal/date formats, unit aliases, reference IDs and explicit clears; blank cells preserve existing fields by default.
- Show branch/location/tax/accounting mappings as required existing references; never infer merchant branches from arbitrary workbook labels.
- Preserve Urdu, phone/SKU/barcode/source leading zeros; damaged numeric/scientific identifiers require corrected source text, not guessed reconstruction.
- Date controls distinguish workbook 1900/1904 handling, explicit text format, local expiry and source precision; ambiguous dates block validation.
- Dependency outline follows masters, products/variants, units/barcodes/prices, parties, supplier coverage, lots, then opening stock/open items.
- Source IDs resolve references, not matching names; lot candidate conflicts and regulated assignments require their domain review.

## Review, publication and reconciliation
- Preview sheet/row/column/source ID, insert/update/skip, destination, field differences, errors and dependency group.
- Show server base quantity/value conversions: ten 12-piece packs at PKR 600/pack is 120 pieces and PKR 6,000; two 25 kg sacks is 50 kg.
- Opening stock records lot/serial/provenance and quarantine explicitly; historical supplier reference creates neither purchase payable nor return entitlement.
- Open items show unpaid remainder and typed debit/credit/advance; flag net party balance plus underlying invoices as duplication, and keep unknown due dates explicit.
- Choose ATOMIC or PARTIAL deliberately; explain that partial commits independent dependency groups, not arbitrary valid cells.
- Dry run changes staging only; Execute remains separate and requires exact file/mapping/staged/target manifest and control totals approval.
- Approval view includes legacy backup/freeze attestation, target scope freeze reference, permission classes and additional approvers needed.
- No self-approval for stock/financial openings; changed file, mapping or target requires revalidation and renewed approval.
- Running view shows committed/rejected/skipped/blocked counts and checkpoints, not a fabricated percentage when denominator is unknown.
- Cancel explains atomic rollback before publication versus partial stopping before next group; never promise deletion of committed work.
- Resume uses remaining checkpoints and reports revalidationRequired; do not create a replacement job simply because worker response was lost.
- Reconciliation groups expected/actual/difference by branch, base unit, stock value and AR/AP; owner sign-off needs zero unexplained differences.
- Completed publication is not trading-ready: only RECONCILED and released scopes permit cutover; corrections remain separate reviewed domain work.

## API mapping
| UI action | Existing backend contract |
| --- | --- |
| Download template | `GET /migration/templates/{version}` with supported sheets/locale |
| Create / upload complete | `POST /migration/jobs`; `POST /migration/jobs/{id}/upload-complete` |
| Save mapping / validate | `PUT /migration/jobs/{id}/mapping`; `POST /migration/jobs/{id}/validate` |
| Preview / protected errors | `GET /migration/jobs/{id}/preview`; `GET /migration/jobs/{id}/errors` |
| Approve / execute | `POST /migration/jobs/{id}/approve`; `POST /migration/jobs/{id}/execute` |
| Progress / resume / cancel | `GET /migration/jobs/{id}`; `POST /migration/jobs/{id}/resume`; `POST /migration/jobs/{id}/cancel` |
| Reconcile / sign off | `GET /migration/jobs/{id}/reconciliation`; `POST /migration/jobs/{id}/sign-off` |
| Correct committed data | `POST /migration/jobs/{id}/correction-requests` with source IDs, requested changes and reason |

## State, loading and recovery
- Show UPLOADED, VALIDATING, NEEDS_CORRECTION, READY, APPROVED, RUNNING, COMPLETED/PARTIALLY_COMPLETED/FAILED/CANCELLED and RECONCILED explicitly.
- Poll known job GET while active using bounded intervals/backoff; leaving the page does not cancel a server job, and reconnect reads current state.
- Preview loading keeps filter context; no rows means no rows for that sheet/state, not a successful whole-job validation.
- Draft mapping/job writes send ETag/`If-Match`; commands use stable `Idempotency-Key`, with automatic mutation retries disabled.
- Unknown execution outcome queries the existing job and reconciles before a fresh key; identical explicit replay retains original payload/key.
- 412 preserves mapping edits for review; `TARGET_CHANGED`/`APPROVAL_STALE` returns to validation instead of force publication.
- `SCOPE_BUSY` explains overlapping publisher; `ATOMIC_JOB_TOO_LARGE` requires splitting into reviewed jobs, never silent downgrade to PARTIAL.
- `DAMAGED_IDENTIFIER`, `AMBIGUOUS_DATE` and `DEPENDENCY_INVALID` link to exact safe row/column; formula and size errors explain corrective export steps.
- `OPENING_ALREADY_POSTED` leads to correction request, not upsert; `CONTROL_TOTAL_MISMATCH` blocks sign-off.
- Cache keys include session authorization, job/scope, sheet/state/cursor; sensitive row data stays in memory and clears on logout/scope change.

## Privacy, permissions and inclusive use
- Separate upload/validate, master update, stock-opening approval, financial-opening approval and cutover sign-off; server rechecks execution rights.
- Mask restricted costs/party information even in staging, difference panels and downloads; use only authorized short-lived file URLs.
- Do not log raw workbook rows or place them in analytics/localStorage; source/error retention is server configured with legal-hold precedence.
- Error workbook generation is server-owned and escapes formula-leading text; browser never executes formulas or trusts cached workbook results.
- Expired/recalled/regulatory-blocked opening stock cannot be released through importer UI; unknown/missing required provenance remains quarantined or rejected.
- WCAG 2.2 AA target: keyboard mapping selectors, labelled row/column errors, non-color status text, visible focus and announced stage transitions.
- Urdu RTL preserves Unicode cell text; source IDs, SKU/barcodes, row numbers and numeric values remain LTR-isolated without lost zeros.
- Mobile supports review/approval and accessible file picker; large mappings use labelled row details and do not require drag-only column matching.

## Documented contracts and remaining release gates
- [Counter reads](../../../contracts/counter-reads.md#legacy-excel-import-and-historical-invoices) defines job list/detail/history, source-profile/template discovery, mapping/header GET with ETag and exact approved manifest/hash projection. These are documented, not implemented endpoints; approve the complete manifest hash, not only the visible page.
- Scope-freeze creation/release prerequisites and additional-approval collection need owner contracts beyond the provided approve/sign-off references.
- HistoricalInvoices/Items/Attachments use the documented versioned staging schemas, text external IDs, totals and immutable dedupe identities. `GET /migration/historical-invoices` and `/{id}` show read-only references; item/attachment access stays scoped. Display “Historical reference — not posted here”; no sale/stock/tender/AR/AP/GL events and no blind repost action. A return may link this evidence but cannot infer live POS return entitlement.
- [Operation recovery](../../../contracts/operation-recovery.md) supplies durable intent/list/detail; commands retain `Operation-Id` plus `Idempotency-Key`, checkpoint local publication atomically and reconcile unknown results before any new intent. Apply [browser session](../../../contracts/browser-session.md) and [merchant onboarding](../merchant-onboarding/README.md) cutover/sign-off flow; imported history is not [payment settlement](../payment-settlement/README.md).

## Acceptance scenarios
- Linked Urdu products/packs/lots dry run changes no live balances; leading-zero source IDs survive preview/export.
- Missing expiry blocks the dependency group in PARTIAL and all publication in ATOMIC; regulated restrictions cannot be removed by a mapping.
- Crash after group commit and same rows under a new filename produce no duplicate opening movements, open items or journals.
- Changed target invalidates approval; partial cancel/resume retains exact committed counts and never deletes successful groups.
- Reconcile openings of 120 pieces and 50 kg before sign-off; after trading release, sales of one piece and 0.750 kg leave 119 and 49.250 kg without changing the signed opening manifest.