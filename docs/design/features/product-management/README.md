# Product management backend design

[Requirements](../../../features/product-management/README.md) · [Shared architecture](../../architecture.md)

## Read and recovery contracts
- [Counter reads](../../contracts/counter-reads.md#product-management) specifies product/variant detail, manufacturer/brand/category/unit list/detail, effective price schedules and metadata history DTOs, with ETags and field-level cost permissions. Existing search routes/ranking remain unchanged; these are documented, not implemented additions.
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
