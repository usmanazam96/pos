# Legacy system migration and batch Excel import

> **Core-first delivery priority (8 December 2026):** C6 reviewed cutover through core owners; E1 extra sources/templates. See the [approved execution roadmap](../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

## Scope
Phase 1 onboarding imports legacy Excel exports into staged, reviewable batches, not directly into live tables. Support `.xlsx`; convert older `.xls` files before upload. Provide downloadable versioned templates, sample rows and a column-mapping wizard. Import batches are separate from physical inventory batches/lots. Initially retain historical invoices as read-only references: do not replay their sales, tax, payments or stock. Full transaction-history and payroll migration are outside this importer.

## Sheets and dependency order
Every row requires a stable source ID stored as text; every job identifies tenant, source system, migration scope and cutover date. References use source IDs rather than names. Destination module validation applies in addition to these fields.

| Sheet | Required fields and optional extensions |
| --- | --- |
| Categories, Brands, Units | Source ID, name; units also dimension, precision and fractional policy. Optional category parent. |
| Manufacturers | Source ID, code, legal/display name, active status; separate from supplier and merchant tenant. |
| Products | Source ID, SKU, name, category reference, inventory/tracking mode; optional manufacturer/company, brand, Urdu name, description, tax code. |
| Variants | Source ID, product reference, SKU, base unit, status; optional size/color/model/material and warranty. |
| UnitMappings | Source ID, variant, purchase/sale unit, positive base-unit factor, whole-pack policy. Pack factors are variant-specific. |
| Barcodes, Prices | Source ID, variant/unit reference; barcode text and symbology, or tier, PKR price, tax-inclusive flag and effective dates. Optional branch scope. |
| Customers, Suppliers | Source ID, name, contact details; optional address, terms, credit limit, tax identifiers. |
| SupplierProductLinks, SupplierOffers | Source ID, supplier/variant references, inclusion/exclusion, branch scope and approval state; offers also supplier item code, purchase unit/conversion, PKR price/tax basis, MOQ/multiple, lead time and effective dates. Never infer a sole supplier from product history. |
| SupplierCompanyRules | Source ID, supplier/manufacturer, branch scope, snapshot or ongoing-reviewed mode, exclusions and resolved member preview; candidate future items require review. |
| Lots | Source ID, variant/manufacturer, raw lot code, known manufacture/best-before/expiry dates and date precision, verification state; conflicting matches require review. |
| OpeningStock | Source ID, branch/location, variant/unit, quantity, unit cost in that unit, cutover date; lot reference/expiry or serial required by tracking mode, optional historical supplier/provenance reference and quality state. Unknown provenance stays explicit, not a fabricated PO/receipt. |
| CustomerOpenItems, SupplierOpenItems | Source ID, party/branch, legacy document reference, document/due dates, remaining PKR amount and debit/credit kind. Import unpaid remainder, not original total plus remainder. |
| HistoricalInvoices | Read-only source ID/system, external invoice ID/revision as text, branch, document kind/number/date, currency, optional external customer/reference and source totals/checksum. Never a live POS invoice. |
| HistoricalInvoiceItems | Source ID, invoice source reference, line number, historical description, quantity/unit, line total; optional external product/SKU, verified variant link, factor, price/discount/tax and lot/serial text. |
| HistoricalInvoiceAttachments | Source ID, invoice source reference, authorized scanned artifact reference, filename/type/length and checksum; never arbitrary URLs or workbook executable content. |

Branches, locations, tax codes and accounting mappings must already exist and be explicitly mapped. Advances/credits are separate typed open items. If only a net party balance exists, import one labelled opening item with a supplied due date or explicit unknown-date aging bucket; never invent invoice history or import both a net balance and its underlying invoices.

## Workflow
1. Export/back up the old system, record cutover date/timezone and source control totals. Freeze writes in affected legacy and target scopes during final migration; trial runs use staging only.
2. Upload and select a source-system profile. Choose create-only, update-only or explicit upsert for master data; map headers, unit aliases, references, decimal separators and date format. Save a versioned mapping. Never guess ambiguous matches.
3. Validate dependent sheets together in staging. Preview sheet/row/column, original/normalized values, destination identity, inserts/updates/skips and errors. Show field-level update differences, quantity conversions, stock value and party balances. Blank cells preserve existing fields by default; explicit clearing requires review. Dry runs have no live effects.
4. Choose atomic or partial mode and approve the exact file hash, mapping version and staged result. Changes to the file, mapping or relevant target records require revalidation and renewed approval. Recheck permissions at execution.
5. Execute in a background job with progress and resumable checkpoints. Atomic mode publishes the whole approved job transactionally or nothing, including domain events; oversized atomic jobs are rejected before posting with advice to split into reviewed jobs. Partial mode commits independent dependency groups atomically (e.g. a variant and its unit mappings); invalid dependencies block children. Report committed, rejected, skipped and blocked rows explicitly.
6. Download a corrected-row/error workbook and reconciliation report. Compare record counts, base-unit stock quantities/value and party outstanding by branch to approved control totals. Owner sign-off is required before live trading; resolve differences or post separately approved adjustments, never conceal them by changing totals.

## Validation and posting rules
- Preserve leading zeros in barcodes, SKUs, phone numbers and source IDs, and support Urdu/Unicode. Flag numeric identifiers already damaged by Excel precision or scientific notation and request corrected source text; do not invent lost digits.
- Accept Excel date cells using the workbook date system or explicitly mapped text formats; reject ambiguous/impossible dates. Expiry is a local calendar date. Required missing expiry blocks the row; expired openings enter quarantine only after approval.
- Use decimal quantities and destination precision. Ten packs at 12 pieces/pack and PKR 600/pack preview as 120 pieces and PKR 6,000 value. Two sacks at 25 kg/sack preview as 50 kg. Variable-weight packages require actual weight, not a guessed count conversion.
- Reject duplicate source IDs, SKUs, barcodes or serials, conflicting lot dates, missing references, incompatible units, invalid factors, negative opening quantities, unauthorized branches/cost fields and changes to used base units/tracking modes. Check both staged and live data.
- Resolve [supplier-company coverage](../supplier-sourcing/README.md) after manufacturers/products/suppliers and unit mappings exist. Explicit exclusions win; a bulk rule cannot erase direct links. Import lots before opening segments and use [batch identity checks](../batch-traceability/README.md), not lot text alone. Historical supplier references on opening stock provide traceability only, never payable creation or supplier-return entitlement without reviewed evidence. Templates carry their own version; introducing these sheets must not silently reinterpret older mappings.
- Opening stock posts approved opening movements, not purchase receipts/payables. Open items create opening receivable/payable entries, not sales or purchase revenue. With accounting enabled, generate balanced opening journals against approved opening-equity/clearing mappings and reconcile control accounts. Otherwise preserve a manifest for a single later accounting opening without reposting operational balances. Suppress historical messages, payment requests and FBR submissions.

## Job records, retries and recovery
The documented [counter read schemas](../../design/contracts/counter-reads.md#legacy-excel-import-and-historical-invoices) define job/source-profile/template/mapping/manifest/history and historical invoice GET list/detail/items/protected attachments. Historical identity dedupes by tenant/source system/external invoice/revision and canonical header/item/attachment hashes across jobs; same identity with changed content conflicts rather than overwrites. Publish no sale, stock, tender, AR, AP, GL, tax or FBR business events from historical references. An authorized return can link the read-only reference as evidence, but must independently establish entitlement; no blind repost or inferred live invoice ID. Separate opening sheets keep their approved domain posting rules.

[Operation recovery](../../design/contracts/operation-recovery.md) registers durable intent and scoped outcomes; commands retain operation/idempotency identities and commit checkpoints/results with local changes. Unknown outcome resumes/reconciles existing work rather than blindly using a new key. These are documented additions, not implemented endpoints or template sheets.

Job fields: ID, tenant, actor/approver, source system, scope/cutover, file hash, template/mapping versions, mode, status, counters, timestamps, control totals and sign-off. Row fields: sheet/row, source ID, normalized payload hash, errors, dependency group, destination ID and committed event IDs. States: uploaded, validating, needs-correction, ready, approved, running, completed/partially-completed/failed/cancelled, reconciled.

Maintain a unique tenant/source-system/entity/source-ID mapping across jobs. Identical row/payload retries are no-ops; changed master data needs a reviewed update; changed posted opening data requires reversal/replacement. File hash helps detect re-uploads but is not the only deduplication key. Commit checkpoints with business changes so crash recovery cannot duplicate postings. Partial cancellation stops before the next group and reports committed groups; atomic cancellation rolls back before publication. No automatic deletion of committed records: approved reversal must account for subsequent sales, settlements and other dependencies through domain correction workflows.

## Security and limits
Separate upload/validate, master-update, opening-stock approval and financial-opening approval permissions. No self-approval of stock/financial openings. Enforce tenant/branch and sensitive-field access in staging, exports and background jobs. Quarantine uploads; validate file signatures; reject encrypted/macro workbooks, external links and formula cells rather than executing formulas or trusting cached results. Escape formula-leading text in error exports. Default job limits: 20 MB compressed, 200 MB expanded, 20 sheets and 100,000 total data rows; fail early with actionable errors and use bounded-memory parsing. Permit one publishing job per affected migration scope. Encrypt and restrict source/error files; default retention 30 days unless configured retention/legal hold applies; audit metadata follows audit retention policy.

## Acceptance criteria
- Dry runs of linked products, packs, expiry lots and opening balances change no live data and identify failures by sheet/row/column.
- Importing ten 12-piece packs then selling one piece leaves 119 pieces; importing two 25 kg sacks then selling 0.750 kg leaves 49.250 kg.
- Missing expiry, ambiguous date, duplicate barcode and unauthorized branch block the affected dependency group; atomic mode leaves the whole job unpublished.
- Retrying after a crash or uploading identical rows under a new filename creates no duplicate movements, open items or journals.
- Changed opening data cannot overwrite posted balances; partial jobs report exact committed/blocked rows and retain successful groups on retry.
- Formula/macro content and limit violations are rejected; Urdu and leading-zero IDs round-trip correctly.
- Reconciliation shows zero unexplained quantity/value or party-balance difference before cutover sign-off.
- All-company and selected-item supplier imports resolve the same coverage as manual setup; duplicate retries create no extra links. Equal lot text from different manufacturers is not merged, and supplier-labeled opening stock creates no duplicate purchase liability.

## Integrations
Coordinate cutover readiness with [merchant onboarding](../merchant-onboarding/README.md); [payment settlement](../payment-settlement/README.md) remains a live clearing workflow, not reconstruction of imported tender history.

Use [product management](../product-management/README.md), [inventory](../inventory-management/README.md), [credit](../credit-management/README.md) and [accounting](../accounting/README.md) domain operations. Import is an adapter, not a second validation or ledger engine.