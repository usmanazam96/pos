# Legacy Excel import backend design

> **Core-first delivery priority (8 December 2026):** C6 reviewed cutover through core owners; E1 extra sources/templates. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../features/legacy-excel-import/README.md) · [Shared architecture](../../architecture.md)

## Read, historical-reference and recovery contracts
- [Counter reads](../../contracts/counter-reads.md#legacy-excel-import-and-historical-invoices) specifies job/source-profile/template discovery, mapping/header reads, exact approved manifest, history and historical-invoice list/detail/item/attachment schemas. These are documented additions, not implemented import sheets or routes.
- Historical headers/items/attachments publish only immutable read-only references through existing staged approval. Deduplicate tenant/source-system/external-invoice/revision plus canonical payload and child source identities across jobs; changed same-identity payload conflicts. Preserve text external IDs, optional verified catalog links, source totals and protected scanned artifacts.
- Historical references emit no sale, stock, tender, AR, AP, GL, tax or FBR business events. Separate opening sheets keep their domain-owned accounting rules. Returns may link the historical GET reference as evidence but must separately establish entitlement; never blind-repost an invoice or treat its ID as a live POS invoice.
- [Operation recovery](../../contracts/operation-recovery.md) provides durable registration and scoped list/detail; execute/resume/approval commands use `Operation-Id` plus `Idempotency-Key`. Commit operation/checkpoint results with the corresponding local publication; partial runs retain committed groups and reconcile, not blindly start with a new key.
- [Merchant onboarding](../merchant-onboarding/README.md) coordinates cutover/sign-off readiness; [payment settlement](../payment-settlement/README.md) owns live clearing, not imported historical tender reconstruction.

## Ownership and implementation
- Runtime follows the shared architecture baseline for Java and Spring versions; Spring Boot modular monolith, PostgreSQL and Flyway; `.xlsx` is the only accepted workbook input, with prior conversion required for `.xls`.
- `com.retail.migration.api` exposes upload/mapping/preview/approval/job endpoints, not direct stock or party-balance setters.
- `migration.application` contains `WorkbookIntakeService`, `MappingService`, `ValidationService`, `DependencyPlanner`, `PublicationService` and `ReconciliationService`.
- `migration.infrastructure` uses bounded-memory OOXML event parsing (for example Apache POI SAX), encrypted file storage and a leased database-backed worker.
- Domain adapters call catalog, sourcing, batch, inventory, customer, credit and purchase application interfaces; import does not clone their validation or ledger rules.
- Inventory owns opening movements, balances, reservations and MWA; batch owns lot identity/provenance/safety; sourcing owns supplier coverage/demand/allocation.
- Customer owns profile/loyalty, credit owns opening AR; purchase owns suppliers and opening AP. Phase-2 GL is an event consumer, not another operational balance.
- Historical invoices are read-only references only; do not replay sales, stock, tax, payments or FBR. Full history and payroll migration are explicitly out of scope.

## Schema and tenant isolation
All rows use UUID IDs and `tenant_id`; scoped row/group/opening references include `branch_id`. Composite foreign keys prohibit cross-tenant and invalid branch relationships.
Money totals are `NUMERIC(19,2)`, quantities `NUMERIC(20,6)`, unit costs/prices/intermediates `NUMERIC(24,8)`; normalized payloads retain decimal strings.
| Table | Fields and constraints/indexes |
| --- | --- |
| `migration_job` | actor/approver, source system, scope, cutover UTC/timezone, file hash/ref, template/mapping versions, mode, status/version, counters, totals, sign-off |
| `migration_mapping_version` | source profile/version, sheet/header mapping, unit aliases, decimal/date formats, workbook date system, explicit clear semantics; immutable approved revision |
| `migration_row` | job/sheet/row number, source ID text, raw protected ref, normalized payload/hash, action, errors, destination ID, target version, group, state; unique tenant/job/sheet/row |
| `migration_source_identity` | source system, entity, source ID text, destination ID, last applied hash/version; unique `(tenant_id,source_system,entity,source_id)` across all jobs |
| `migration_dependency` | job, parent/child row or group, dependency kind; unique edge; cycle checks before approval |
| `migration_group` | job, deterministic group key, member hash, order, state, lease/fencing version, commit time; unique tenant/job/group key |
| `migration_checkpoint` | job/group, committed rows/destination IDs/event IDs, result hash; unique tenant/job/group; written with domain changes |
| `migration_approval` | job, file/mapping/staged hashes, target-version manifest, approved control totals, actor/time, permission class, scope-freeze version |
| `migration_scope_guard` | tenant, affected branch/location/entity resource, publishing job, lease/fence, trading freeze/sign-off; unique tenant/resource key |
| `migration_reconciliation` | job/branch/entity/base unit, expected/actual quantity/value/AR/AP, difference, unknown-date bucket, signer/time; immutable signed revision |
| `migration_opening_manifest` | job/source entry, module source ID, branch, signed amount/value, GL mapping/version, later-accounting status; unique tenant/module/source entry |
| `migration_audit` | job/row reference, action/actor/reason/time, safe before/after metadata; no raw sensitive values |
Index rows by tenant/job/state/sheet/row and group; source identity exact lookup is indexed; jobs by tenant/scope/status/created time.
All source IDs, SKUs, barcodes and phone numbers are text; never coerce identifier identity through floating point or Excel numeric formatting.
Opening manifests are traceability/control records, not stock/AP/AR balances. Posted destination records remain immutable and use domain reversal/replacement.
Raw/normalized values in staging remain access-controlled; error codes reference row/column without echoing unmasked financial or identity secrets to unauthorized users.

## REST request and response contracts
Paths use `/api/v1`; tenant comes from the verified session and all supplied branches/locations must already be mapped and authorized.
Draft mapping/job changes require `If-Match` against response `ETag`; side-effect commands require `Idempotency-Key` with tenant/operation/key uniqueness and canonical payload hash.
| Method/path | Request fields | Response fields |
| --- | --- | --- |
| `GET /migration/templates/{version}` | entitySheets?, locale? | 200: signed authorized download, version, supportedSheets, sampleRows |
| `POST /migration/jobs` | sourceSystem, scope, cutoverAt, timezone, templateVersion, filename, byteLength, sha256, masterMode | 201: jobId, scopedUploadUrl, version, status=UPLOADED |
| `POST /migration/jobs/{id}/upload-complete` | checksum | 202: intakeStatus, validationJobId; server computes actual hash/signature |
| `PUT /migration/jobs/{id}/mapping` | headerMap, referenceMap, unitAliases, decimal/dateFormats, explicitClears, create/update/upsert mode | 200: mappingVersion, version, invalidatedApproval |
| `POST /migration/jobs/{id}/validate` | mappingVersion, publicationMode=ATOMIC/PARTIAL | 202: validationId, status=VALIDATING |
| `GET /migration/jobs/{id}/preview` | sheet?, state?, cursor | 200: rows[{sheet,row,column,sourceId,action,destinationId,differences,errors,group}], totals, nextCursor |
| `POST /migration/jobs/{id}/approve` | fileHash, mappingVersion, stagedHash, controlTotals, mode, scopeFreezeRef, reason | 200: approvalId, requiredAdditionalApprovals, status |
| `POST /migration/jobs/{id}/execute` | approvalId, approvedManifestHash | 202: runId, status=RUNNING, progressUrl |
| `GET /migration/jobs/{id}` | none | 200: status, counters{committed,rejected,skipped,blocked}, checkpoints, version, reconciliationStatus |
| `POST /migration/jobs/{id}/resume` | approvalId, reason | 202: runId, remainingGroups, revalidationRequired |
| `POST /migration/jobs/{id}/cancel` | reason | 202: cancellationRequested, committedGroupCount |
| `GET /migration/jobs/{id}/errors` | format=xlsx, authorized fields? | 200: protected download, expiryAt, rowCounts |
| `GET /migration/jobs/{id}/reconciliation` | branchId? | 200: controlTotals, actualTotals, differences, manifestHash, unknownDateBuckets |
| `POST /migration/jobs/{id}/sign-off` | reconciliationHash, ownerAttestation, reason | 200: status=RECONCILED, releasedScopeRefs |
| `POST /migration/jobs/{id}/correction-requests` | sourceIds, desiredCorrections, reason | 201: reviewId, affectedDomainDependencies; never bulk delete/overwrite |
Error body is `{code,message,fieldErrors,correlationId,retryable}` with safe sheet/row/column references; 401/403 auth/permission, 404 inaccessible jobs and 412 `VERSION_CONFLICT`.
413 `FILE_LIMIT_EXCEEDED`; 415 `UNSUPPORTED_WORKBOOK`; 422 `FORMULA_NOT_ALLOWED`, `EXTERNAL_LINK_NOT_ALLOWED`, `AMBIGUOUS_DATE`, `DAMAGED_IDENTIFIER`, `DEPENDENCY_INVALID`, `CONTROL_TOTAL_MISMATCH`.
409 `IDEMPOTENCY_PAYLOAD_MISMATCH`, `SOURCE_ID_CONFLICT`, `TARGET_CHANGED`, `APPROVAL_STALE`, `SCOPE_BUSY`, `OPENING_ALREADY_POSTED`, `ATOMIC_JOB_TOO_LARGE`.
Destination module codes are retained as safe row-level causes, including barcode conflicts, missing expiry, unauthorized costs and regulated classification review.

## Intake, mapping and validation pipeline
1. Quarantine upload and verify ZIP/OOXML signature; reject encrypted/macro workbooks, embedded executable content, external links and all formula cells, including cached formula values.
2. Apply default limits before and during streaming: 20 MB compressed, 200 MB expanded, 20 sheets, 100,000 total data rows; also bound entry count, cell size and decompression ratio.
3. Compute trusted file hash; decode Unicode/Urdu without losing leading zeros. Numeric identifiers damaged by precision/scientific notation require corrected source text, not guessed digits.
4. Read Excel dates using workbook 1900/1904 date system, reject invalid dates including fictitious leap-day values, or parse explicitly mapped text formats; reject ambiguity.
5. Preserve expiry as a local calendar date and original date precision. Never invent expiry from a shelf-life default or confuse best-before with expiry.
6. Stage normalized rows and build references using entity/source IDs, not names; validate against both staged identities and current live module state.
7. Preview insert/update/skip, field differences, quantities/value/open balances and dependencies; blank cells preserve existing values and explicit clears require separate review.
8. Create-only rejects existing identities, update-only requires an existing reviewed match, and upsert never resolves ambiguous natural-key matches automatically.
9. Resolve master dependencies: categories/brands/units/manufacturers, products, variants, unit mappings, barcodes/prices, customers/suppliers, then coverage/offers/company rules.
10. Validate category cycles, SKU/barcode/serial uniqueness, unit precision/dimension/factors, used-unit/tracking immutability, branch/tax mappings and compliance assignments through destination services.
11. Resolve supplier-company membership after required masters exist; exclusions win, direct links survive bulk rules, future candidates require review and source retries create no duplicate links.
12. Resolve lots before opening segments using manufacturer/variant/verified identity/date rules; identical lot text alone is never a merge key.
13. Validate opening-stock quantity/cost basis and actual weight, required serial/lot/expiry and approved quarantine. Negative openings and unauthorized cost/branch fields fail.
14. Validate open items as unpaid remainders by debit/credit kind; advances are explicit. Reject importing a net balance alongside its underlying documents in the same approved party scope.
15. Preview supplied due dates or explicit unknown-date aging buckets; no invented invoice/due-date history. Prior branches, locations, tax codes and GL mappings require explicit mapping.
16. Approval binds exact file hash, mapping/template versions, normalized rows, target versions, dependency graph, control totals, mode and frozen scope; any relevant change invalidates approval.

## Publication, transaction and lock strategy
States: `UPLOADED -> VALIDATING -> NEEDS_CORRECTION/READY -> APPROVED -> RUNNING -> COMPLETED/PARTIALLY_COMPLETED/FAILED/CANCELLED -> RECONCILED` where sign-off is valid.
Trial/dry-run validation writes staging only, creates no live domain rows/movements/ledgers/outbox and sends no historical notifications.
Approval is not execution permission: recheck requester/approver rights, branch/cost/financial access, active scope freeze and target versions immediately before publishing.
Lock all affected scope resource guards in deterministic order, including shared tenant masters, to prevent overlapping scopes from publishing concurrently under differently named jobs.
Target write freeze is server-enforced while publishing/cutover is pending; legacy freeze/backup needs operator attestation because this service cannot control an external legacy database.
A leased worker claims jobs with a fencing token; only the current owner may publish. Domain changes use one connection/transaction through application interfaces, never `REQUIRES_NEW`.
Atomic mode preflights row/group/lock estimates against configured operational limits; oversized atomic jobs are rejected before publishing, not silently downgraded to partial.
Atomic publication checks all approved target versions, applies every row, source mapping, checkpoint, outbox and completion result in one transaction, or rolls all back.
Partial mode commits independent dependency groups atomically (such as variant plus unit mappings), with source mappings/checkpoint/outbox in each group transaction.
Parents may commit before dependent groups; invalid/failed parents block children. A valid committed parent is not deleted when a later child fails; report states explicitly.
Claim the unique source identity under lock; identical applied payload is a no-op even with a new filename/job/key. Changed master payload needs reviewed update and changed posted opening needs reversal/replacement.
Each destination operation also carries a stable import source reference; crash after commit before worker acknowledgement finds the checkpoint and never repeats the opening.
Financial/stock openings require separate authorized approval with no self-approval; an atomic mixed job waits for all required approval classes.
Inventory posts opening movement/cost initialization, credit posts AR opening and purchase posts AP opening; supplier provenance on opening stock creates no PO, receipt, payable or automatic supplier-return entitlement.
With GL active, balanced opening-equity/clearing journals consume the same approved source/manifest once and reconcile controls; without GL retain one later-accounting manifest without reposting operational balances.
Atomic cancellation checks persisted cancellation state between groups and immediately before commit; use a final job guard to define the cancellation/publication winner and roll back if cancellation won.
Partial cancellation stops before the next group and reports committed groups. Deadlock/transient retries reuse hashes and stable source IDs; stale-target failures require renewed review.

## Reconciliation and recovery
Compare approved and actual counts, base quantity/value by branch/variant/lot/unit and party outstanding by branch/type using committed source references, not inflated original document totals.
Only zero unexplained differences allow owner sign-off and trading release; approved domain adjustments must remain visible as separate reconciliation entries.
Corrected/error workbook contains exact committed/rejected/skipped/blocked rows and safe destination references; escape formula-leading strings so exported text cannot execute on open.
Resume scans checkpoints and source mappings, revalidates only uncommitted work plus changed dependencies, and preserves successfully committed groups.
Recovery after dead worker releases only fenced stale leases; no automatic deletion of committed records. Reversals inspect subsequent sales, returns and settlements via destination correction workflows.
An immutable reconciliation hash binds owner sign-off; publication-completed is not automatically trading-ready or reconciled.

## Events, security and jobs
Outbox events: `MigrationGroupPublished`, `MigrationJobCompleted`, `MigrationReconciled`, plus destination-owned opening/master events with import source references.
Envelope: `eventId,tenantId,branchId,aggregateId,aggregateVersion,occurredAt,schemaVersion,correlationId`; job-wide events may have null branch; consumers inbox-dedupe tenant/consumer/event.
Mark origin as legacy opening/reference and suppress historical customer messages, payment requests and FBR submissions; do not suppress required operational opening records/reconciliation events.
Permissions separate upload/validate, master update, stock-opening approval, financial-opening approval and cutover sign-off; staging/download/background jobs enforce the same tenant/branch/field rules.
Encrypt source/error files, restrict signed downloads and audit reads/exports. Default file retention is 30 days unless configured retention/legal hold applies; audit metadata has its own retention.
Workers perform upload scanning, validation, publication, protected export, reconciliation and retention with bounded memory, progress counters and retry/dead-letter visibility.
No provider/legal assumptions are imported as fact: unresolved regulated rows remain inactive/blocked, tax codes must exist, and financial opening mappings require review.

## Concrete backend validation scenarios
- Dry run across products/packs/lots/open items changes staging only; atomic missing expiry leaves every live module and outbox unchanged.
- Ten packs of 12 pieces at PKR 600/pack previews 120 pieces/PKR 6,000; selling one leaves 119; two 25 kg sacks minus 0.750 kg leaves 49.250 kg.
- Urdu and leading-zero identifiers round-trip; damaged numeric identifiers, ambiguous dates, formulas/macros/external links and compressed/expanded limits fail early.
- Crash after committed group before acknowledgement and reupload under new name both produce no duplicate movement/open item/GL source entry.
- Mapping/file/target edit after approval blocks execution; revoked permission and overlapping scope publisher fail before domain mutation.
- Partial invalid dependency blocks children while independent groups commit; cancellation/resume preserves exact counts and never deletes committed data.
- Opening-stock supplier reference creates no payable; equal lot codes from different manufacturers remain distinct and coverage retries create no extra links.
- Net party balance plus underlying invoices is rejected; credits/advances and unknown due dates remain explicit; changed posted opening requires reviewed correction.
- Financial/stock self-approval and cross-branch downloads fail; error workbook protects restricted fields and escapes formula-leading text.
- Reconciliation requires zero unexplained stock/value/party difference; later GL activation consumes the manifest once without reposting AP/AR or stock.
