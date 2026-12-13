# Product management backend design

Installed gated catalog lifecycle: [activation and active identifiers](../../contracts/catalog-lifecycle.md) now provides atomic activation/reactivation/withdrawal, permanent reservation/publication/retirement and current identity resolution with immutable history. **Production activation remains blocked:** the real tax and compliance owners are not installed; both production bindings deny readiness. Positive transaction tests use test-only owner substitutes. This is not checkout, stock eligibility or C1 completion.


> **Core-first delivery priority (8 December 2026):** C1 operational catalog prerequisites; P1 extra administration convenience. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

Installed [unit-to-unit preview](../../contracts/catalog-unit-conversion.md) reuses catalog conversion/tracking rules under one read snapshot, validates both saved mappings and refuses rounding. It requires catalog read, returns parent/mapping revisions and changes no stock, mapping or business evidence.

Installed unit display-name corrections: [contract](../../contracts/catalog-master-names.md#unit-display-names). V24 adds an optional display name; code fallback preserves existing reads. A name-only command requires both manage grants and the unit ETag, with atomic existing evidence and no semantic/mapping changes.

[Requirements](../../../features/product-management/README.md) · [Shared architecture](../../architecture.md)

## Read and recovery contracts
- [Counter reads](../../contracts/counter-reads.md#product-management) specifies the broader product/variant detail, price, enrichment and history target. A limited CATALOG/DRAFT product-discovery GET is now installed in the workspace contract; barcode and POS/STOCK search/enrichment remain target design.
- [Operation recovery](../../contracts/operation-recovery.md) supplies durable registration and scoped outcome list/detail; commands carry `Operation-Id` plus `Idempotency-Key`, with atomic local result recording and no blind new key after timeout.
- [Pricing/promotions](../pricing-promotions/README.md) consumes catalog selling-unit prices rather than creating a competing price master. [Warranty/repairs](../warranty-repairs/README.md) uses captured warranty policy/serial identity; [merchant onboarding](../merchant-onboarding/README.md) coordinates reviewed catalog/import readiness without granting activation permission.

## Module boundaries
- Runtime follows the shared architecture baseline for Java and Spring versions; Spring Boot modular monolith, PostgreSQL and Flyway; component names here describe the intended implementation.
- `com.retail.catalog.api` exposes product, unit and price DTOs; `catalog.application` contains `ProductService`, `ActivationService`, `UnitMappingService`, `PriceResolver` and `CatalogQueryService`.
- `catalog.domain` contains `UnitPrecision`, `ConversionPolicy`, `TrackingPolicy` and `PricePeriod`; infrastructure implements persistence, search projections and image references.
- Catalog owns products, variants, manufacturer/brand/category masters, units, effective prices, barcode assignments and product compliance assignments.
- Barcode parsing/printing is a separate adapter using catalog application interfaces; compliance reviews restrictions, while presentation owns receipt policies and decorative markers.
- Inventory alone owns balances, movements, MWA cost and reservations. Batch owns actual lots, receipt provenance, serial identity and safety status.
- Purchase owns suppliers/POs/receipts/AP; sourcing owns coverage/offers/demand/allocation; customer owns profile/loyalty and tier eligibility; credit owns AR.
- Catalog stores reference/quoted cost only under cost permission; it never exposes that value as inventory valuation or an editable stock balance.

## Data model
All rows have UUID IDs, `tenant_id` and audit timestamps; scoped rows include `branch_id`. Tenant-aware foreign keys prevent cross-tenant parent links.
Editable aggregates have a version. Amounts use `NUMERIC(19,2)`, unit prices/intermediates `NUMERIC(24,8)`, quantities/conversion factors `NUMERIC(20,6)` with exact conversion validation.
| Table | Fields and constraints |
| --- | --- |
| `catalog_product` | SKU, normalized SKU key, English/Urdu name, description, category, manufacturer, brand, status, type, image reference, tax code, track-inventory, reorder defaults, version |
| `catalog_variant` | product, SKU identity, canonical attribute signature, base unit, status, tracking mode, loose-sale policy, variable-weight flag, weight, version |
| `catalog_sku_identity` | normalized SKU, product or variant owner; unique `(tenant_id,normalized_sku)` across both owner types; CHECK exactly one owner |
| `catalog_category` | name, parent, version; tenant-aware self-reference; prohibit self-parent and cycles under serialized tree changes |
| `catalog_manufacturer` / `catalog_brand` | manufacturer code/name/status; brand optional manufacturer link; manufacturer is neither supplier nor merchant |
| `catalog_unit` | code, dimension, precision, fractional flag; unique tenant code; precision 0..6, count/pack/carton integer defaults |
| `catalog_variant_unit` | variant, unit, direct base factor, sale/purchase flags, whole-pack policy, historical-use marker/version; unique tenant/variant/unit |
| `catalog_pack_edge` | variant, parent/child unit mapping, child count; positive factors, acyclic hierarchy, computed direct factor must agree |
| `catalog_tracking_policy` | variant, expiry-required, shelf-life days, receipt minimum remaining days, near-expiry days default 30, warranty duration/unit, policy version |
| `catalog_attribute_value` | variant, key, normalized value/display value; unique tenant/variant/key; supported size/color/material/model/capacity plus approved extensibility |
| `catalog_price` | variant/unit, nullable branch, tier, start/end timestamps, PKR unit price, tax-inclusive, approver, version; nonnegative price |
| `catalog_reference_cost` | variant/unit, branch optional, source/as-of date, restricted unit cost; not an MWA ledger |
| `catalog_barcode_assignment` | normalized identity, raw code, symbology, variant/unit, active period, origin and version; constraints owned here, detailed barcode design applies |
| `catalog_compliance_assignment` | product/variant, classification, profile/version references, effective dates, reviewer/approval, version; controlled via compliance validation |
| `catalog_change` | actor, reason, aggregate/version, before/after permitted fields, timestamp; append-only audit |
| `catalog_migration_request` | old/new identity/mapping, approval, allocation plan reference, state; does not replace inventory migration execution |
Base FKs are `(tenant_id,id)`; branch-scoped price/reference-cost rows also validate branch ownership. Historical identifiers are retained, not recycled silently.
A single product SKU identity may also serve its sole variant via an explicit relation; never create two independent owners of one normalized SKU.
Unique `(tenant_id,product_id,attribute_signature)` rejects equivalent variant combinations even if attribute input order differs.
Price exclusion constraints use half-open `tstzrange` and `btree_gist` per tenant/variant/unit/tier/scope; separate default and branch predicates avoid nullable-scope gaps.
Catalog locks the variant/unit price key before checking/inserting ranges; DB constraints are the final guard against concurrent overlapping periods.
Search uses the accepted [PostgreSQL-first search design](search.md): tenant-scoped B-tree identifier/filter indexes and `pg_trgm` GIN name/alias matching, without an initial external search engine. That contract defines ranking, Urdu aliases, supplier filtering, pagination, live enrichment and validation. Do not transliterate Urdu into identity keys.
Barcode active-period exclusions use canonical identity across supported scanner forms, not `(symbology,value)` alone where that permits ambiguity.

## REST contract
Paths have `/api/v1` prefix. Tenant is taken from the verified session; branches are checked against server permissions.
Draft/update responses include `ETag`; edits need `If-Match`. Commands use `Idempotency-Key`, unique tenant/operation/key with canonical payload hash and stored response.
| Method/path | Request | Response |
| --- | --- | --- |
| `POST /catalog/manufacturers` | code, legalName, displayName, active | 201: id, version |
| `POST /catalog/brands` | name, manufacturerId? | 201: id, version |
| `POST /catalog/categories` | name, parentId? | 201: id, version |
| `PATCH /catalog/categories/{id}` | name?, parentId? | 200: id, path, version |
| `POST /catalog/units` | code, dimension, precision, fractionalAllowed | 201: id, version |
| `POST /catalog/products` | sku, names, categoryId, manufacturerId?, brandId?, type, taxCode?, inventoryPolicy | 201: id, status=DRAFT, version |
| `PATCH /catalog/products/{id}` | editable metadata fields, reason | 200: id, version, reviewWarnings |
| `POST /catalog/products/{id}/variants` | sku?, attributes, baseUnitId, trackingMode, looseSalePolicy, warranty? | 201: variantId, version |
| `PUT /catalog/variants/{id}/units/{unitId}` | baseFactor, saleAllowed, purchaseAllowed, wholePackOnly, hierarchy? | 200: mappingId, version |
| `POST /catalog/products/{id}/activate` | expectedVersion, approvalRef? | 200: id, status=ACTIVE, version |
| `POST /catalog/products/{id}/deactivate` | reason, discontinue | 200: id, status=INACTIVE or DISCONTINUED, version |
| `POST /catalog/products/{id}/reactivate` | expectedVersion, reason | 200: id, status=ACTIVE, version after full validation |
| `POST /catalog/variants/{id}/prices` | unitId, branchId?, tier, amount, validFrom/To, taxInclusive, approvalRef? | 201: priceId, version |
| `GET /catalog/prices/resolve` | variantId, unitId, branchId, customerId?, tier?, at | 200: priceId?, tier, unitPrice, taxInclusive, source, factor, version, validUntil |
| `GET /catalog/products` | q?, barcode?, branchId?, context?, categoryId?, manufacturerId?, brandId?, supplierId?, status?, customerId?, limit?, cursor?; [search contract](search.md) | 200: items[{id,sku,names,status,variants}], nextCursor; matched variant and authorized enrichment per search contract |
| `GET /catalog/variants/{id}` | branchId? | 200: identity, units, trackingPolicy, pricing summary; permitted cost fields only |
| `POST /catalog/variants/{id}/migration-requests` | targetMappingOrTracking, allocationPlanRef, reason | 201: requestId, status=PENDING_REVIEW |
| `PUT /catalog/products/{id}/compliance-assignments` | assignments, effective dates, complianceApprovalRef, reason | 200: version, restrictionSummary |
| `POST /catalog/exports` | filters, fields, branchIds, format | 202: exportId, status; includes stable IDs/unit mappings when authorized |
Master-data batch import delegates to the legacy import staging API; no direct bulk endpoint bypasses preview, mode selection, approval or per-row validation.
Error body is `{code,message,fieldErrors,correlationId,retryable}`. Use 401/403 for session/permission failure, 404 for inaccessible IDs and 412 `VERSION_CONFLICT`.
409 codes: `SKU_CONFLICT`, `BARCODE_CONFLICT`, `VARIANT_COMBINATION_CONFLICT`, `PRICE_PERIOD_OVERLAP`, `HISTORICAL_UNIT_IN_USE`, `TRACKING_MIGRATION_REQUIRED`, `IDEMPOTENCY_PAYLOAD_MISMATCH`.
422 codes: `INVALID_CONVERSION`, `INCOMPATIBLE_DIMENSION`, `EXCESS_QUANTITY_PRECISION`, `CATEGORY_CYCLE`, `INVALID_TRACKING_POLICY`, `NEGATIVE_PRICE`, `COMPLIANCE_APPROVAL_REQUIRED`.
Conflict details disclose conflicting IDs only when readable in the same tenant. Prices/quantities are decimal strings, never binary-floating JSON arithmetic contracts.

## Resolution and lifecycle

Installed [master status commands](../../contracts/catalog-workspace.md#master-status-changes) activate/deactivate selected manufacturers, brands, categories and units with versioned, reasoned, audited commands. Unit status requires both manage capabilities. No cascades, metadata/conversion edits, product lifecycle changes or trading authority are added; active master references remain one input to future owner-approved activation.

Installed diagnostic: [variant setup review](../../contracts/catalog-workspace.md#variant-setup-review) rechecks current references, units, conversions and tracking without writes or inferred defaults. Its results do not assess prices, barcode lifecycle, tax, compliance, inventory or first-use guards. The separate gated lifecycle engine is installed, but real tax/compliance readiness bindings remain absent; no all-configured result authorizes trading.
Products/variants move `DRAFT -> ACTIVE -> INACTIVE/DISCONTINUED`; reactivation repeats identity, unit, price and applicable compliance checks.
New sale/PO eligibility requires active product and variant. Historical lookup includes inactive identities but cannot turn that lookup into a new trade permission.
SKU whitespace/case rules are explicit and tenant-consistent; duplicate display names remain valid. Barcode normalization preserves leading zeros.
Resolve authorized customer tier through customer policy; within that tier choose active branch entry before default at the requested instant.
Prefer explicit selling-unit price; otherwise derive from compatible base-unit price and exact factor, returning `source=DERIVED_BASE` so POS can disclose it.
Price snapshots include tier, source, unit, factor and tax basis. Future prices do not modify past invoices, labels or receipt snapshots.
Below-cost approval uses a permission-gated cost comparison and a recorded source/as-of value; absence of cost is not a fabricated zero margin.
Stocked variants have one base unit. Global conversions apply only within dimension; packaging count-to-base factors are variant-local mappings.
Default kg/litre/metre entry precision is three decimals; piece/pack/carton is integer unless explicitly valid. Reject excess precision rather than rounding stock.
Fixed packaging is one stock pool; sealed-only stock uses pack base units and no fractional sale. Separate loose/sealed identities require inventory unpack/repack conserving quantity and cost.
Variable-weight goods require positive actual net weight and capture source/time/operator; gross minus tare must equal net. Package count is supplementary.
Expiry-required implies lot tracking; non-stock services cannot carry lots/serials or create movements. Lot-only tracking supports measured kg; serial and lot-plus-serial modes require integer pieces and unique tenant serials owned by batch.
Real manufacture/expiry/best-before dates stay on lots with original date precision. Shelf life is advisory and never silently produces a received expiry date.
Used base unit/factor, stocked/service type or tracking mode changes require approved migration rather than metadata edits; tracking activation can require explicit existing-stock allocations.

## Transactions and domain integrations
Application services run one database transaction for each catalog command, audit, idempotency result and outbox; participating interfaces never use `REQUIRES_NEW`.
Lock product/variant identity guards while changing lifecycle or immutable mappings; inventory posting uses the same agreed guard when marking first historical use.
This prevents a race in which a mapping is changed while its first stock movement or invoice captures the old factor. New mappings create new IDs rather than reinterpret history.
Serialize category reparenting per tenant tree (or acquire ordered subtree guards); checking a recursive query without a guard does not prevent concurrent cycles.
Compliance assignment changes are catalog-owned but require an approved compliance decision in the same transaction; ordinary edits/imports cannot remove restrictions.
Manufacturer edits emit sourcing-review work; ongoing manufacturer coverage must be reviewed by sourcing, and historical lot manufacturer snapshots remain unchanged.
Availability/reorder exports query inventory by branch, excluding commitments/unsafe/in-transit stock; catalog never persists a second editable balance.
Events include `ProductActivated`, `ProductDeactivated`, `ProductMetadataChanged`, `UnitMappingAdded`, `PriceScheduled`, `TrackingMigrationRequested` and `ComplianceAssignmentChanged`.
Each outbox envelope has `eventId,tenantId,branchId,aggregateId,aggregateVersion,occurredAt,schemaVersion,correlationId`; branch is null for tenant-wide catalog changes.
Consumers maintain inbox deduplication by tenant/consumer/event; projections can rebuild from catalog versions. Stock, AR and AP are not created by catalog events.
Price activation timers invalidate caches but resolution always evaluates effective dates directly; a missed job cannot keep an expired price valid at checkout.

## Permissions, jobs and release limits
Catalog clerk drafts/describes; pricing manager edits price/tax and approves below-cost cases; administrator manages units/imports/activation; compliance approval remains separate.
Server DTO allowlists and export projections omit restricted cost/margin fields, including search filters/error details that could indirectly reveal them.
Images are references to scanned, authorized assets; descriptions and Urdu labels are plain text. Audit preserves actor/reason/before/after without secrets.
Outbox/rebuild jobs use tenant partitions and watermarks. Initial search terms update transactionally with catalog edits; versioned normalization rebuilds switch only when complete. A failed background rebuild leaves the previous complete version active and does not change authoritative activation or price selection; see [search recovery rules](search.md).
Scheduled reports identify missing prices/barcodes and inactive mappings; migration requests stay pending until stock/history reconciliation and authorized domain migration complete.
Imports use the same command validators; no partial hidden overwrites, classification removal or mass unit reinterpretation is permitted.
Tax codes and regulated settings are merchant/legal-review configuration, not presumed Pakistani tax or medicine rules; external imagery/search providers require explicit setup.

## Concrete backend validation scenarios
- Concurrent product/variant creations with the same normalized SKU produce one identity; equal names with distinct SKUs remain valid, including Urdu names.
- Overlapping default or branch price periods fail under concurrent inserts; adjacent periods succeed and branch wholesale price wins at the exact boundary.
- Unprivileged readers cannot obtain cost via detail/search/export/errors; unprivileged tax/price or compliance removal requests make no mutation.
- A carton of twelve six-piece packs receives 72 pieces through inventory; selling two packs plus three pieces leaves 57 with captured factors unchanged.
- 750 g and 0.750 kg resolve PKR 240 at PKR 320/kg; kg-to-litre global conversion, fractional sealed packs and excess precision fail.
- Concurrent first receipt versus base-factor edit cannot reinterpret stock; approved new mapping preserves old invoice and return conversion.
- Variable-weight package without actual weight fails; serialized fractional kg configuration and expiry-required/no-lot configuration fail.
- Simultaneous category reparenting cannot create a cycle; attribute key order cannot create duplicate variant combinations.
- Deactivation blocks new POS/PO use but not historical reports; reactivation validates current identifiers and compliance instead of reviving invalid mappings.
- Manufacturer change requests sourcing review without rewriting existing lot identity; two suppliers still reference one stocked variant.
- Two receipts retain distinct expiries; presentation markers do not alter tracking/cost, and compliance assignments cannot be removed through importer paths.
- Repeated command key returns the original result; altered payload fails; outbox failure rolls back catalog changes and audit together.

## Current implementation status

The initial `com.pos.catalog.domain` unit-conversion slice now implements positive quantity precision/storage validation, exact same-dimension measured conversions, business/variant-bound direct pack factors, whole-pack rejection, displayed pack-edge consistency and immutable quantity/mapping snapshots. See [backend implementation status](../../../../backend/README.md#catalog-unit-conversion-foundation) for concrete precision defaults, validation codes, tests and limitations. The shared architecture's factor storage boundary (`NUMERIC(24,8)`) is used instead of the abbreviated `NUMERIC(20,6)` factor proposal above.

Further pure domain slices now implement `TrackingPolicy`, `VariableWeightCapture`, `PricePeriod` and `PriceResolver`; see [tracking, weight and pricing status](../../../../backend/README.md#catalog-tracking-actual-weight-and-pricing-rules). They validate service/lot/serial/expiry/mass combinations, capture exact actual base-mass gross/tare/net with provenance and supplementary package counts, check half-open price ranges, and resolve explicit-unit-before-derived-base and branch-before-default prices within an independently authorized exact tier. Snapshots retain policy/mapping/price revisions without rewriting history. Explicit default-unit prices take precedence over branch base-unit derivation. No customer-tier fallback or intermediate rounding policy is introduced: direct and derived unit prices must fit `NUMERIC(24,8)` exactly. Internal validation additionally uses `INVALID_WEIGHT_CAPTURE`, `INVALID_PRICE`, `INVALID_PRICE_PERIOD`, `EXCESS_PRICE_PRECISION` and `PRICE_OUT_OF_RANGE`; HTTP adapters for these codes remain unimplemented.

The [installed draft workspace](../../contracts/catalog-workspace.md) now adds 29 secured routes (6 POST, 2 PATCH, 2 PUT, 19 GET) for masters, draft product/variant identities, metadata, mappings, previews, tracking policies, history and catalog-only product discovery. `GET /catalog/products` accepts only CATALOG/DRAFT name or exact SKU search, exact classification filters and bounded authenticated cursors; transactional v1 terms are maintained with product/variant commands and backfilled before startup. The `/app/catalog` frontend includes bounded discovery and safe result navigation into independent detail reads. The [executable OpenAPI](../../contracts/catalog-workspace.openapi.json) is the precise installed subset; the broader REST table below remains a target design. Metadata PATCH is a complete closed descriptive replacement, command results are original ID/version/status references, and no `Operation-Id` API is installed. Unknown or unsupported query/body fields fail closed.

Draft variant creation accepts only required `sku`, `attributes` and `baseUnitId`, not the broader tracking/warranty proposal above. Attributes are an allowlisted map of size/color/material/model/capacity, max 100 UTF-16 units per value; NFC/outer trim preserves display text and canonical uppercase values sorted by key determine a length-framed SHA-256 combination signature. Empty attributes permit one default combination. `V10` adds tenant-qualified variants and extends the existing SKU table with an exclusive variant owner while preserving product reservations/FKs. A variant always has a separate SKU: the optional sole-product identity relation is not implemented. Creation requires the parent `If-Match`, advances its revision and records a bounded `variantAdded` projection in product history, rather than copying all children. Product detail reads the revision and complete bounded collection (maximum 200, creation-time/UUID order) within repeatable-read isolation. Variant detail is identity-only with no branch query, costs, units/mappings or policy enrichment.

`V11` now persists direct variant-unit factors and explicit sale/purchase/whole-pack flags. The installed PUT is a closed full replacement of `baseFactor` (decimal string), all three flags and required reason; no hierarchy input is supported. Both organization manage capabilities are required. Its precondition/result use the parent product revision, while mapping identities/revisions are retained separately. A complete repeatable-read unit collection is bounded at 50; the base mapping must be explicitly created with factor one. Exact previews capture mapping/product revisions without posting. Known physical code pairs enforce exact ratios and dimensions; whole COUNT packs may map explicitly to measured base units, never variable-weight goods. Minimal-entry precision validation prevents unusable rounded mappings. Replacements of historically marked mappings are refused, but protected marking/first-document use is not installed. Product history stores only the changed mapping and version, not full arrays. See the installed contract for precise errors, replay and decimal grammar.

`V12` adds an optional unique tenant/variant tracking policy with stable identity/revision and historical-use guard, without backfill. `GET/PUT /catalog/variants/{id}/tracking-policy` use the parent product revision, organization read/manage respectively and the same atomic replay/history guarantees. PUT is a closed complete replacement of explicit base kind/mode/expiry/variable-weight flags, nullable shelf-life and required receipt-minimum/near-expiry integer days plus reason; actual dates, warranty and loose-sale input are not installed. The owner validates declared piece/pack kinds against COUNT and physical kinds against the stored dimensions, never inferring custom code semantics. Existing domain rules reject invalid service, serial, expiry and variable-weight combinations. All existing mappings are batch-loaded and checked; subsequent mapping saves/previews respect the policy. Serial mappings permit only whole effective quantities and integer factors; variable-weight policies forbid fixed count-to-mass packs even when disabled. Marked policies or any marked mapping reject policy writes with `TRACKING_MIGRATION_REQUIRED`. No first-use marker API or stock integration is implied.

Broader POS/STOCK search and enrichment, barcode/GS1 parsing, actual lot/serial/expiry handling, capture-source authentication/label layouts, persistent price schedules/exclusions, real tax/compliance activation enablement, broader policy/mapping migration and atomic document/stock integration remain unimplemented. Catalog discovery remains advisory and confers no sale, stock, price or compliance eligibility. The resolver still needs a complete bounded owner-loaded candidate set and live posting rechecks; its snapshots and matching scope are not permission decisions or evidence of stock movements. The required isolated reconciled restore is still a production release gate, not supplied by these domain slices. PostgreSQL search/index acceptance is pending when Docker-backed verification is unavailable; H2 tests do not validate `pg_trgm` behavior.

Maintained English, Urdu and Roman Urdu search aliases now have tenant-scoped exact/prefix discovery and a bounded product editor. Changes are versioned, reasoned and atomic; see [alias contract](../../contracts/catalog-search-aliases.md).

Installed manufacturer legal/display and brand name corrections use current master revisions and commit complete evidence atomically. These name-only commands preserve identity and coverage relationships; the broader sourcing-review dispatcher remains pending. Existing CATALOG_CHANGED outbox evidence remains available for future owner subscribers. See [master name corrections](../../contracts/catalog-master-names.md).

Manufacturer-compatible brand selection is installed through a bounded, tenant-scoped read and product create/edit pickers. Compatibility predicates apply before pagination; cursors bind the manufacturer/unlinked scope. Existing IDs, form values and write ETags are preserved. No migration or new grant is added. See [compatible brands](../../contracts/catalog-compatible-brands.md).

Draft variant descriptive details now support manufacturer part numbers, supplied country of origin and multiline storage notes through scoped GET/PUT, a reasoned parent-version command and an on-demand editor. Explicit empty strings clear fields; identifiers, conversions, tracking and trading status are preserved. V21 adds tenant-qualified current detail storage; all changes commit with history/audit/outbox/receipts. Origin is supplied text, not verification or compliance approval. See [variant descriptive details](../../contracts/catalog-variant-details.md).

Draft pack hierarchy is installed with at most 50 unit relationships, exact saved-factor validation, cycle/duplicate checks, parent revisions, both live manage grants and atomic history/audit/outbox/receipts. Unit-factor edits revalidate the saved graph; variable-weight tracking and historical relationship changes are guarded. The on-demand editor preserves independent reviewed baselines and uncertain request identities. V22 adds current tenant-qualified edges. This is configuration, not inventory unpack/repack or trading authority. See [pack hierarchy](../../contracts/catalog-pack-hierarchy.md).

Draft catalog discovery now includes literal case-sensitive exact/prefix manufacturer part-number matches. Leading zeros and punctuation are preserved, duplicate parts remain separate variant candidates, and pagination binds the literal query independently from name/SKU normalization. V23 adds a PostgreSQL lookup index without rewriting metadata or evidence. See [part-number search](../../contracts/catalog-part-number-search.md).
