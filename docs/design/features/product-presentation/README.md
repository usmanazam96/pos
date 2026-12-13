# Product presentation backend design

> **Core-first delivery priority (8 December 2026):** C2 receipt identity and essential blocked/shortage cues; P1 decorative presentation. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../features/product-presentation/README.md) · [Shared architecture](../../architecture.md)

## Read and recovery contracts
- [Counter reads](../../contracts/counter-reads.md#product-presentation) defines marker detail, product assignment, receipt-policy/revision, theme/threshold and history DTOs. These are documented additions, not implementation claims; configuration reads remain separate from cashier/customer resolved display.
- [Operation recovery](../../contracts/operation-recovery.md) registers durable intent and scopes list/detail discovery. Policy/marker/threshold commands send `Operation-Id` and `Idempotency-Key`; local changes and results commit together, and uncertain responses never trigger a blind new key.
- Full artifact preview uses [printing profiles](../hardware-integration/printing.md#concrete-http-contracts). [Pricing/promotions](../pricing-promotions/README.md) owns monetary offers; a badge or alias cannot create a discount or hide mandatory invoice identity.

## Ownership and implementation
- Runtime follows the shared architecture baseline for Java and Spring versions; Spring Boot modular monolith, PostgreSQL and Flyway; this document specifies backend contracts, not screen implementation.
- `com.retail.presentation.api` contains marker, policy, preview and resolved-display controllers with audience-specific DTOs.
- `presentation.application` contains `MarkerService`, `AssignmentResolver`, `ReceiptPolicyService`, `ReceiptLabelResolver`, `HighlightResolver` and `PresentationQueryService`.
- `presentation.domain` owns inheritance, ordering, localized-label fallback and status precedence; infrastructure owns repositories and invalidation consumers.
- Presentation owns marker definitions/assignments, approved receipt-name policies and shortage display thresholds, but no stock, prices, costs or compliance authorization.
- Catalog owns original identity and variant relationships; inventory owns authoritative balances/reservations/MWA; batch owns lot identity/provenance/safety status.
- Compliance provides mandatory disclosure and restriction decisions; POS captures finalized labels and owns immutable invoice/receipt snapshots.
- Precious is an ordinary configurable marker: no valuation changes, extra inventory ledger, automatic sales restriction or substitute compliance flag.

## Tables, keys and validation
Every table uses UUID IDs, `tenant_id`, audit timestamps and an optimistic version where editable. Tenant-aware foreign keys include product/variant ownership.
Branch-scoped threshold rows include `branch_id`; tenant defaults have no branch. Monetary snapshots remain POS-owned `NUMERIC(19,2)` and unit prices `NUMERIC(24,8)`.
Thresholds are `NUMERIC(20,6)` base quantities validated against catalog precision; no quantity or valuation ledger is stored here.
| Table | Fields and constraints/indexes |
| --- | --- |
| `presentation_marker` | stable code, English/Urdu labels, optional allowlisted icon, foreground/background hex colors, priority, active, version; unique `(tenant_id,code)` |
| `presentation_marker_assignment` | product, nullable variant, marker, action ADD/EXCLUDE, show_on_pos/show_on_stock default true, version; separate product and variant unique partial indexes |
| `presentation_receipt_policy` | product, nullable variant, mode ORIGINAL/ALIAS/SUPPRESS, default locale, status, current approved revision, version; one policy per scope |
| `presentation_receipt_revision` | policy, revision number, localized aliases, reason, approver/time, content hash; unique tenant/policy/revision; approved revisions immutable |
| `presentation_highlight_theme` | tenant default labels/colors for statuses, enabled surfaces, version; unique tenant; plain text and fixed color schema |
| `presentation_threshold` | product default or product+variant+branch override, base unit, minimum, version; CHECK valid scope shape and minimum >= 0 |
| `presentation_audit` | actor, action, aggregate/version, reason, approved change, before/after fields, time; append-only |
| `presentation_delivery_projection` | optional cached resolved markers/policy per variant with source versions and invalidated_at; never authoritative safety/stock data |
Product marker assignment uniqueness is `(tenant_id,product_id,marker_id)` where variant is null; variant uniqueness adds variant ID where nonnull.
A variant exclusion targets an inherited marker; reject contradictory add/exclude records for the same scope rather than allowing order-dependent resolution.
Variant belongs-to-product is enforced by a composite FK or catalog application validation under its identity guard, not just caller-provided IDs.
Receipt policy uniqueness similarly uses separate product/variant indexes; approved revision references cannot cross tenant or policy.
Threshold unique indexes distinguish product default from `(tenant_id,branch_id,variant_id)` override; variant overrides are explicitly attached to their product.
Index assignments by tenant/marker for filters; index revisions by tenant/policy/revision and audit by tenant/aggregate/time.
Colors accept only fixed hex values, labels accept bounded plain Unicode text, icons accept approved IDs; reject HTML/CSS/URLs/scripts.
Validate text contrast against each configured badge background and supported theme preview; reject unreadable combinations and missing text labels.

## REST request and response contracts
All paths start `/api/v1`; session supplies tenant. Authorize branch and surface access server-side even for read/preview requests.
Responses expose `ETag` on editable resources; mutations require `If-Match`. Commands require `Idempotency-Key` with tenant/operation/key uniqueness and payload-hash comparison.
| Method/path | Request fields | Response fields |
| --- | --- | --- |
| `POST /presentation/markers` | code, labels, icon?, foreground, background, priority, active | 201: id, version, validatedContrast |
| `PATCH /presentation/markers/{id}` | labels?, icon?, colors?, priority?, active?, reason | 200: id, version; stable code cannot be repurposed |
| `GET /presentation/markers` | active?, cursor | 200: items, nextCursor |
| `PUT /presentation/products/{id}/marker-assignments` | variantId?, assignments[{markerId,action,showOnPos,showOnStock}], reason | 200: version, resolvedMarkers |
| `POST /presentation/products/{id}/receipt-policy-revisions` | variantId?, mode, aliases?, defaultLocale, reason | 201: revisionId, status=DRAFT, version |
| `POST /presentation/receipt-revisions/{id}/preview` | branchId, locale, sampleLineReference, channels | 200: renderedLabel, mandatoryIdentity, warnings, contentHash |
| `POST /presentation/receipt-revisions/{id}/approve` | reason, previewHash, branchApplicability | 200: approvedRevision, status, policyVersion |
| `PUT /presentation/highlight-theme` | labels, colors, enabledSurfaces, reason | 200: version, contrastResults |
| `PUT /presentation/products/{id}/thresholds` | minimum, baseUnitId, variantId?, branchId?, reason | 200: thresholdId, scope, version |
| `DELETE /presentation/thresholds/{id}` | reason | 204: no threshold; deletion is audited, not interpreted as zero |
| `POST /presentation/resolve` | branchId, locationId?, surface, locale, variantIds | 200: items[{variantId,markers,shortage,safety,emphasis,asOf,stale}], sourceVersions |
| `GET /presentation/items` | branchId, locationId?, surface, markerCode?, shortageState?, cursor | 200: items, filteredCount, asOf, stale, nextCursor |
| `POST /presentation/receipt-labels/preview` | branchId, variantId, locale, lineReference | 200: label, mode, policyVersion, mandatoryIdentity; authorized preview only |
`resolve` and preview are read-only POSTs; idempotency keys are required only on mutations, not pure queries.
Shortage DTO is `{state,availableBaseQuantity,baseUnitId,minimum?,asOf,stale}`; safety DTO includes non-sensitive reason codes, never protected evidence.
Errors are `{code,message,fieldErrors,correlationId,retryable}`; 401/403 session/permission, 404 inaccessible IDs, 412 `VERSION_CONFLICT`.
409: `CODE_CONFLICT`, `IDEMPOTENCY_PAYLOAD_MISMATCH`, `PREVIEW_STALE`, `RECEIPT_IDENTITY_CONFLICT`, `ASSIGNMENT_CONFLICT`.
422: `INVALID_COLOR`, `LOW_CONTRAST`, `MISSING_LABEL`, `ALIAS_REQUIRED`, `INVALID_SCOPE`, `NEGATIVE_THRESHOLD`, `EXCESS_QUANTITY_PRECISION`.
503 `COMPLIANCE_UNAVAILABLE` blocks activation requiring disclosure checks; availability failure returns `UNKNOWN` with stale metadata rather than fabricated zero/normal.

## Marker and stock resolution algorithm
1. Load active product assignments, then apply variant exclusions and additions; variant ADD may explicitly override visibility for an inherited marker.
2. Remove inactive markers; apply the requested surface visibility flag independently. Neither flag filters the product itself out of search or stock lists.
3. Order visible markers by priority ascending, then stable code; return the complete ordered collection so clients can provide accessible overflow details.
4. Obtain authoritative branch/location availability from inventory: exclude firm commitments, expired/recalled/quarantined and in-transit stock.
5. Resolve branch+variant threshold before product threshold, in the variant base unit. A product default must be compatible with every inheriting variant's base unit or require overrides.
6. Non-stock services return `NOT_APPLICABLE`. Missing/untrusted/stale availability returns `UNKNOWN`, regardless of a cached positive quantity.
7. Negative available is `DEFICIT`; zero is `OUT_OF_STOCK`; positive at or below a configured minimum is `LOW`; positive above it is `NORMAL`.
8. With no threshold, negative/zero statuses still apply; positive stock has no low-stock comparison (`NORMAL`, `minimum=null`), never an implied zero threshold.
9. Safety/compliance blocks take row emphasis before shortage; decorative markers remain present. Colors never determine sellability or override authorization.
10. Filtering/counts use the same tenant/branch/location/filter/watermark as rows. Do not combine current rows with a company-wide or stale unlabelled count.
Presentation may cache display data but returns its timestamps; checkout always rechecks live inventory and safety through module application interfaces.

## Receipt policy lifecycle and snapshots
Policy revisions move `DRAFT -> APPROVED -> SUPERSEDED`; approved values are immutable and the policy points to its active approved revision.
Variant policy overrides product policy; otherwise use ORIGINAL. ALIAS requires approved nonempty text with fallback to the approved default locale, never the hidden original name.
SUPPRESS renders a localized neutral label plus invoice line reference, not an empty label or removed line; all quantity/unit/discount/tax/total fields remain intact.
At approval, preview all declared applicable jurisdictions and mandatory identity conflicts; reject incompatible policy activation rather than relying on a warning.
At final sale, re-resolve current compliance disclosure requirements. Mandatory identity supersedes a preference and conflicting configuration blocks posting until corrected.
POS stores original identity/name, policy ID/version, locale, rendered customer label and mandatory identifiers separately in its invoice-line snapshot.
If multiple customer locales are supported for later reprints, capture approved localized label variants at posting; unsupported locale uses the captured default, never today's policy.
Thermal/A4/PDF/email/WhatsApp/SMS/customer-view adapters consume a single customer receipt DTO; do not pass internal product descriptions or metadata to templates.
Authorized internal invoice, return lookup, accounting/audit and statutory exports use explicitly separate DTOs retaining real identity.
Reprints never re-resolve catalog names or policies. Legally required corrections create a separately authorized linked document, not an updated original snapshot.
Aliases are presentation choices, not access control for catalog records; no one-off cashier template flag may suppress a line or bypass mandatory fields.

## Transactions, events and integration boundary
Marker/policy/threshold updates lock their aggregate, check `If-Match`, and atomically persist revision, audit, outbox and idempotent response.
Approval rechecks preview hash, catalog relationship and current compliance applicability; a changed policy or restriction invalidates an earlier preview.
POS invokes `ReceiptLabelResolver` inside its single sale/stock/reservation/credit transaction; the interface joins that transaction, never `REQUIRES_NEW`.
`PresentationChanged`, `ReceiptPolicyApproved` and `HighlightPolicyChanged` events contain affected IDs/versions, not customer evidence or unrestricted identity payloads.
Envelope fields: `eventId,tenantId,branchId,aggregateId,aggregateVersion,occurredAt,schemaVersion,correlationId`; tenant-wide changes have null branch.
Outbox publishes only committed changes; consumers dedupe through a tenant/consumer/event inbox and invalidate affected cache keys by source version.
Receipt/sale/return/transfer/adjustment/reservation and batch-eligibility events invalidate availability display caches; inventory remains the quantity authority.
Phase-2 GL and reporting use actual invoice identity/amounts, not decorative labels or Precious valuation. Presentation never creates AP/AR/cash postings.

## Security, jobs and recovery
Separate permissions: `marker.manage`, `marker.assign`, `receiptPolicy.configure`, `receiptPolicy.approve`, `threshold.configure`; cashiers can only read resolved settings.
Audit approver, reason, before/after and source versions. Server enforces authorization on direct API, preview, bulk assignment and export paths.
Escape labels at each rendering boundary and omit original names from customer DTO descriptions, filenames, attachment metadata and diagnostic messages.
Stale-cache sweep marks aged availability unknown; expiry boundary scheduling triggers refresh even without a new stock movement.
Outbox failure retries with backoff; projection rebuild resolves from authoritative policies/catalog and inventory, never from prior rendered colors.
Receipt delivery retry uses the same captured payload. Printer/sharing outages do not mutate policy or cause invoice/stock reposting.
Channel/provider support is activated only after adapter and privacy review; no claim that a color scheme or alias meets a particular law without compliance review.

## Concrete backend validation scenarios
- Precious assigned only to one variant with POS on/stock off appears only on that POS variant; stock/search still returns the item.
- Inherited marker exclusion and addition resolve deterministically; inactive markers disappear without deleting historical audit or assignments.
- Two markers plus a recalled-lot warning retain both labels and safety-first emphasis; malicious icon/CSS/HTML and unreadable colors fail validation.
- Branch A has 5 pieces/minimum 20 and branch B has 100: A is LOW; 20 is LOW, 21 NORMAL, zero OUT_OF_STOCK, negative DEFICIT.
- Missing threshold preserves zero/negative rules; missing or aged availability is UNKNOWN; non-stock service has no shortage state.
- 0.750 kg/minimum 1.000 kg is LOW; displaying packs cannot compare pack counts with a piece threshold; invalid precision fails.
- Original/alias/suppressed receipt lines retain identical financial fields across every customer channel without hidden original-name metadata.
- Catalog rename and alias revision after posting do not change reprints; fallback locale uses a captured approved alias rather than original identity.
- Mandatory disclosure rejects suppression approval and blocks stale conflicting checkout even through a different template or direct API.
- Concurrent receipt-policy edits yield 412; same command key replays, altered payload fails and no duplicate revision/audit appears.
- Unauthorized assignments/approvals, cross-tenant variant links and cross-branch shortage queries fail without mutation or leakage.
- Lost invalidation is repaired by stale sweep/rebuild; posting still refuses unavailable/unsafe stock while a stale display cache exists.
