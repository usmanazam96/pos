# Barcode system backend design

Installed gated catalog lifecycle: [activation and active identifiers](../../contracts/catalog-lifecycle.md) now provides atomic activation/reactivation/withdrawal, permanent reservation/publication/retirement and current identity resolution with immutable history. **Production activation remains blocked:** the real tax and compliance owners are not installed; both production bindings deny readiness. Positive transaction tests use test-only owner substitutes. This is not checkout, stock eligibility or C1 completion.


> **Core-first delivery priority (8 December 2026):** C1 active identifiers, C2 operational scans, C6 necessary labels; P1 extra layouts. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

Installed checksum calculation: [contract](../../contracts/barcode-check-digit.md). The stateless browser endpoint requires catalog read and CSRF, shares the validation algorithm, and returns only syntax/checksum identity without assignment or trading authority. No schema change or new permission is needed.

[Requirements](../../../features/barcode-system/README.md) · [Shared architecture](../../architecture.md)

## Read and recovery contracts

Installed [administrative code lookup](../../contracts/catalog-draft-barcodes.md#administrative-lookup-by-code) uses a tenant/canonical indexed read and a REPEATABLE READ catalog snapshot. It requires organization catalog/barcode read grants, returns retired records explicitly, creates no records and includes no price, stock or scanner-workflow resolution.

The installed [catalog barcode validation contract](../../contracts/catalog-workspace.md#barcode-syntax-validation) is a stateless EAN-13/UPC-A syntax/checksum subset. [Draft assignments](../../contracts/catalog-draft-barcodes.md) add persistent canonical reservations, captured unit factors and immediate draft retirement with a reason and reviewed parent revision. Original assignments and code reservations remain intact. Active resolution, scheduled retirement, code reuse, scanner and printing workflows below remain proposed.
- [Counter reads](../../contracts/counter-reads.md#barcode-system) specifies assignment/profile/layout/template/logical-printer and label-job list/detail/history projections, permissions and hardware mapping. These are documented additions, not implemented endpoints.
- [Atomic scan handoff](../../contracts/counter-reads.md#scan-to-cart-handoff) requires POS `resolutionId,deviceId,eventId,cartId,cartVersion` and server-bound scope/raw digest/resolved payload. POS claims the event with cart mutation; resolution audit alone is insufficient. Retry retains event; intentional repeat creates a new event; manual entry never fakes a scan.
- [Operation recovery](../../contracts/operation-recovery.md) registers durable intent and scopes outcome list/detail; mutations use `Operation-Id` plus `Idempotency-Key`, committing local results atomically and reconciling uncertain print delivery without a blind new key.
- [Hardware printing](../hardware-integration/printing.md) maps logical printer to device/profile and owns the single physical dispatch. [Pricing/promotions](../pricing-promotions/README.md) owns effective offer rules, not encoded-price metadata; [merchant onboarding](../merchant-onboarding/README.md) gates scanner/label commissioning on tested capabilities.

## Ownership and Java components
- Runtime follows the shared architecture baseline for Java and Spring versions; Spring Boot modular monolith, PostgreSQL and Flyway; barcode behavior is generic retail unless an explicitly enabled format says otherwise.
- `com.retail.barcode.application` contains `ScanResolver`, `InternalCodeService`, `LabelJobService`, `LabelPreviewService` and `PrinterDispatchService`.
- `barcode.domain` contains `ScannerNormalizer`, symbology/check-digit validators, `Gs1Parser`, `WeightLayoutParser` and parsed qualifier value objects.
- `barcode.api` exposes workflow-aware resolution/printing DTOs; infrastructure provides allowlisted printer adapters and catalog query/command interfaces.
- Catalog owns barcode assignments, active uniqueness, variant/unit mappings and effective selling prices. Barcode parsing/printing never maintains a competing assignment master.
- Inventory owns balances, movements, reservations and MWA; batch owns lot/serial identity, receipt provenance, expiry and safety. POS owns cart mutation/payment/invoices.
- A parsed lot/serial constrains the physical workflow, not catalog identity. One GTIN with many batch payloads remains one variant/unit assignment.
- Customer profile/loyalty and credit AR are external; purchase owns receiving/AP; barcode scanning creates no financial ledger or stock movement by itself.

## Persistence and constraints
Every table uses UUID IDs and `tenant_id`; workflow/print/scan rows include `branch_id` where scoped. Composite references enforce tenant and branch ownership.
Totals use `NUMERIC(19,2)`, unit prices/intermediates `NUMERIC(24,8)`, quantities/weight/conversion factors `NUMERIC(20,6)` with catalog precision validation.
| Table / owning module | Fields and constraints/indexes |
| --- | --- |
| `catalog_barcode_assignment` / catalog | raw value, normalized identity, symbology, variant/unit mapping, captured base factor, origin, active range/status, creator/version; canonical identity active-period exclusion |
| `catalog_barcode_identity_guard` / catalog | canonical identity and reserved generation reference; unique tenant/identity; serializes assignment versus generation |
| `barcode_internal_sequence` | tenant/namespace, next value/version; unique tenant/namespace, collision-safe allocation under row lock |
| `barcode_scanner_profile` | device/profile code, allowed symbologies, documented prefix/suffix stripping, GS1 separator handling, input limit, version; unique tenant/code |
| `barcode_weight_layout` | code/version, activation, prefix, lengths, identifier/quantity/price digit offsets, decimal scale, unit, checksum, bounds; reviewed immutable active revision |
| `barcode_label_template` | code/version, dimensions, printer language/format, allowlisted fields, layout data, status; unique tenant/code/revision |
| `barcode_printer` | branch, logical printer code, adapter, trusted destination reference, capability profile, enabled; unique tenant/branch/code |
| `barcode_label_job` | branch, template revision, printer, requester, status/version, requested/confirmed quantity, source manifest hash, frozen payload/hash, priceAsOf, error code |
| `barcode_label_job_line` | job/line, assignment, variant/unit, captured name/SKU/code, quantity, optional price/tax basis, qualifiers where allowed; unique tenant/job/line |
| `barcode_print_attempt` | job/attempt, dispatch token, provider/printer receipt reference, requested/confirmed copies, state, timestamps; unique tenant/dispatch token |
| `barcode_scan_audit` | branch/workflow/device/event ID, safe raw reference/hash, parsed fields, assignment/version, outcome, actor/time; unique tenant/workflow instance/device/event ID when supplied |
| `barcode_scan_resolution` | short-lived resolution ID, actor/workflow/context hash, assignment/version, parsed quantity/qualifiers, expiresAt; advisory, not permission to post |
Active assignment exclusion is tenant+canonical identity+half-open time range, regardless of variant/unit; ambiguity is not allowed merely because symbology metadata differs.
Preserve raw UPC/EAN leading zeros. Standards-defined GTIN canonicalization may pad validated UPC/EAN into GTIN-14 for equivalence; never parse identifiers as numbers.
Generic Code 128 text remains exact under its documented normalizer; identity collisions across supported scanner forms must be checked before activation, not discovered at checkout.
Indexes cover tenant/canonical identity/active range, tenant/variant/unit, tenant/branch/job status/created time and tenant/workflow/outcome/time.
Retire historically used assignments, do not erase them. Referenced mapping/base factor cannot be changed to reinterpret historical labels or documents.

## REST request and response contracts
Prefix routes `/api/v1`; use tenant from verified session and authorize device/workflow/branch. Decimal response values are strings.
Draft configuration changes require `If-Match` against returned `ETag`; mutation commands require `Idempotency-Key` unique by tenant/operation/key with payload hash and stored response.
| Method/path | Request fields | Response fields |
| --- | --- | --- |
| `POST /catalog/barcode-assignments` | variantId, unitId, rawValue, symbology, origin, validFrom/To | 201: assignmentId, normalizedIdentity, baseQuantityPerScan, version |
| `POST /barcode/internal-codes` | variantId, unitId, namespace, validFrom? | 201: assignmentId, code, symbology, version; catalog assignment created atomically |
| `POST /catalog/barcode-assignments/{id}/retire` | effectiveAt, reason | 200: status, validTo, version |
| `PUT /barcode/scanner-profiles/{id}` | supportedFormats, normalizationRules, bounds, reason | 200: version, activationState |
| `POST /barcode/weight-layouts` | format definition, bounds, testVectors, reason | 201: layoutId, revision, status=DRAFT |
| `POST /barcode/weight-layouts/{id}/activate` | expectedVersion, approvedTestManifest | 200: status=ACTIVE, revision |
| `POST /barcode/resolve` | rawScan, symbologyHint?, scannerProfileId, branchId, workflow, workflowInstanceId, deviceId?, eventId?, customerId?; POS requires deviceId, eventId, cartId and cartVersion with workflowInstanceId=cartId | 200: resolutionId, assignmentId/version, variantId, unitId, baseQuantityPerScan, actualWeight?, qualifiers, price?, warnings, expiresAt; POS scope/payload bound server-side |
| `POST /barcode/label-templates` | code, dimensions, format, allowedFields, layout | 201: templateId, revision, validationResults |
| `POST /barcode/label-jobs` | branchId, templateId/revision, printerId, lines[{assignmentId,copies,includePrice,qualifiers?}], priceTier? | 201: jobId, status=DRAFT, version |
| `POST /barcode/label-jobs/{id}/preview` | expectedVersion | 200: previewRef, manifestHash, priceAsOf, staleWarnings |
| `POST /barcode/label-jobs/{id}/submit` | expectedVersion, approvedManifestHash | 202: jobId, status=QUEUED, attemptId |
| `GET /barcode/label-jobs/{id}` | none | 200: status, requestedQuantity, confirmedQuantity, attempts, safeError, priceAsOf |
| `POST /barcode/label-jobs/{id}/retry` | failedAttemptId, confirmedUnprintedQuantity?, reason, operatorAcknowledgement? | 202: attemptId, status; uncertain attempts require resolution first |
| `POST /barcode/print-attempts/{id}/resolve` | observedOutcome, confirmedQuantity, reason | 200: attemptStatus, remainingCopies; authorized physical reconciliation |
| `GET /barcode/label-jobs/{id}/export` | supportedFormat | 200: protected compatible-printer payload/download, payloadHash |
| `GET /barcode/reports` | kind=missing-codes/assignment-changes/print-failures/scan-exceptions, branchIds, period, cursor | 200: rows, totals, nextCursor |
Read-only resolution/preview need no command idempotency unless persisting a device event; supplied event ID binds raw payload hash and cannot be reused with different data.
Error body is `{code,message,fieldErrors,correlationId,retryable}`; no arbitrary raw control sequences, QR URLs or cost values in messages.
401/403 cover session/workflow permission, 404 unknown/inaccessible resources; 412 `VERSION_CONFLICT`; 409 `BARCODE_CONFLICT`, `AMBIGUOUS_CODE`, `STALE_PREVIEW`, `IDEMPOTENCY_PAYLOAD_MISMATCH`.
422: `INVALID_CHECK_DIGIT`, `UNSUPPORTED_SYMBOLOGY`, `UNKNOWN_CODE`, `INACTIVE_VARIANT`, `UNKNOWN_WEIGHT_LAYOUT`, `INVALID_WEIGHT`, `MALFORMED_GS1`, `LOT_DATE_CONFLICT`, `UNSUPPORTED_PRINTER_FORMAT`.
202 `PRINT_OUTCOME_UNKNOWN` means reconcile before retry, not success or permission to allocate a new barcode; 503 `PRINTER_UNAVAILABLE` reports safe adapter failure.

## Normalization and scan pipeline
1. Enforce byte/character length limits and scanner-profile permissions; preserve raw input only where audit is justified and access-controlled.
2. Remove only configured scanner prefix/suffix/terminator tokens (including Enter); preserve meaningful leading zeros, GS1 separators and payload characters.
3. Detect format using trusted scanner metadata/configuration and deterministic grammar; a client hint cannot disable check-digit or length validation.
4. For plain EAN-13/UPC-A/Code 128, validate allowed character set/length/check digit as applicable, then resolve one active catalog assignment at server time.
5. Unknown or ambiguous scan produces no cart/receipt/count line. Manual SKU selection is a separate permission-checked action and does not quietly create a new mapping.
6. Return explicit selling/receiving/count unit and base factor. One scan adds one mapped pack/unit; POS re-resolves the price for that unit and authorized customer tier.
7. With a configured embedded-weight layout, validate prefix/length/checksum/digit bounds, extract product identity and actual net quantity in the configured unit.
8. Embedded-price support is optional and separately enabled: treat price as labelled metadata, never silently infer tax or trust stale price as current POS authorization.
9. Validate measured precision, positive weight and capture source; variable-weight packages consume actual weight, not a fixed package-count factor.
10. Resolution alone has no stock side effect. POS/receiving/count services revalidate catalog, permissions, tracking and inventory safety at their own command boundary.
11. Two separate physical scan events are two units even milliseconds apart; only retries of the same device/workflow event ID deduplicate the cart mutation.
12. POS owns atomic event claim plus cart update; lookup audit deduplication alone does not prevent duplicate cart adds. Same event ID with changed payload is rejected.

## GS1 and physical tracking
Enable GS1-128/GS1 DataMatrix only with tested parser specification version and compatible scanner profiles; basic EAN/UPC does not imply GS1 support.
AI (01) validated GTIN resolves catalog variant/pack; AI (10) lot and AI (21) serial qualify physical identity rather than creating new catalog barcode assignments.
AI (17) expiry and AI (15) best-before remain distinct typed values. Preserve raw values and date precision; explicit GS1 date rules are parser-versioned and tested.
Variable-length AI fields require correct FNC1/group-separator handling and defined lengths; printed parentheses are not encoded separators.
Reject malformed/unsupported AIs/structures in enabled workflows with controlled manual-entry fallback; do not guess missing separators or silently ignore conflicting qualifiers.
At receipt, batch proposes a verified lot match; conflicting stored dates require review and cannot overwrite identity or expiry automatically.
At sale, the scan constrains allocation to that physical lot/serial; FEFO cannot substitute another eligible lot. Inventory/batch block recall, quarantine and expiry even with oversell permission.
Physical FEFO is independent of inventory MWA cost. Availability always comes from inventory, never label counts or barcode scan history.
Untrusted QR content is data only: never execute or automatically open a URL. GS1 Digital Link is optional and separately tested, not enabled by generic QR parsing.
Internal codes use a collision-safe merchant namespace (for example Code 128); no licensed GS1 prefix/GTIN is claimed without verified allocation rights.

## Transactions and print lifecycle
External assignments and internal generation call catalog within one transaction, acquiring canonical identity/namespace guards before inserting assignment, audit, outbox and idempotent result.
Sequence gaps are acceptable. If generated candidate conflicts with an external identity, allocate another under the guard; never reuse/overwrite the external assignment.
Catalog exclusion constraints remain the final race guard against concurrent assignment activation, date overlap or collisions across branches.
Label states: `DRAFT -> PREVIEWED -> QUEUED -> DISPATCHING -> PRINTED/FAILED/UNKNOWN`, with reconciled partial counts and explicit retries for known unprinted copies.
Preview resolves current product/unit/price/tax basis and template revision; submit revalidates the manifest and freezes the dispatch payload at print preparation time.
A price/assignment/template change before dispatch invalidates preview and requires fresh review; after dispatch, record priceAsOf and identify potentially stale printed labels.
Print preparation persists payload hash, print attempt, outbox and command result atomically. Driver/network I/O occurs outside database locks, never `REQUIRES_NEW` side effects inside catalog commands.
A printer timeout after submission is UNKNOWN. Query device/provider status if supported; otherwise require authorized physical count/acknowledgement before reprinting to avoid blind duplication.
A retry prints only acknowledged remaining copies and reuses the assignment; if the current price differs from a priced payload, require a new reviewed job using that same assignment rather than resending obsolete prices.
Exactly-once physical printing is not promised for devices without acknowledgements. Internal job idempotency prevents duplicate dispatch requests, not unobservable device-side output.

## Events, permissions and jobs
Outbox events: `BarcodeAssignmentActivated`, `BarcodeAssignmentRetired` (catalog), `LabelPrintRequested`, `LabelPrintCompleted`, `LabelPrintNeedsReconciliation`.
Envelope: `eventId,tenantId,branchId,aggregateId,aggregateVersion,occurredAt,schemaVersion,correlationId`; tenant-wide assignments use null branch; consumers use tenant/consumer/event inbox dedupe.
Price/catalog events invalidate lookup/preview caches and flag stale labels; final checkout resolves current price regardless of printed amount or cached assignment.
Catalog manager assigns/retires; authorized clerk previews/prints/exports; cashier/receiver/count clerk resolves only permitted workflows. Branch printer and template administration are separate privileges.
Use trusted printer registry references, not caller-supplied network destinations; escape printer-language control characters and bound copy counts/dimensions to prevent command injection or print exhaustion.
Label exports expose only approved product/price fields; cost access needs a separate permission and is absent by default. Scan audits retain no customer evidence/PAN.
Print workers claim attempts with leases/fencing and query uncertain dispatches before retry. Outbox failures retry with backoff and dead-letter alerts without generating replacement codes.
Scan exception aggregation and missing-code reports are tenant/branch scoped; audit retention is configured by purpose and raw scan data is minimized.
Offline caches are advisory only: stale/conflicting assignments block reliable resolution and this design promises no offline sale posting.
Printer/scale/provider formats require capability tests and merchant activation; regulated label identity requires compliance/legal approval, not assumed medicine standards.

## Concrete backend validation scenarios
- Valid EAN pack scan returns correct unit/factor/pack price; bad checksum, ambiguous mapping or inactive variant adds no line.
- Leading-zero UPC with Enter resolves unchanged; equivalent validated GTIN forms cannot acquire conflicting active owners.
- Concurrent internal generation at two branches returns distinct codes; racing external collision cannot overwrite the active mapping.
- Two rapid independent events add two packs; retrying one event adds once; same event ID with changed raw data fails.
- Two GS1 scans with the same GTIN/different lots yield one catalog variant/two lot identities; malformed separators and conflicting expiry fail.
- Best-before remains distinct from expiry; recalled scanned lot cannot switch to another good lot and does not bypass safety with oversell approval.
- Configured weight input consumes measured kg; unknown layout, negative/excess precision, arbitrary URL QR and injection payloads fail safely.
- Price changes invalidate an unsubmitted preview; an already printed stale label cannot override current checkout price.
- Timeout after device acceptance enters UNKNOWN; status query/manual reconciliation controls retry without new assignment or blind full reprint.
- Cross-tenant code lookup, unauthorized workflow/branch/printer and protected cost export fail; repeated outbox events create no extra dispatch attempt.
