# Product search backend design

[Product management](README.md) · [Shared architecture](../../architecture.md)

## Accepted decision and scope

Use PostgreSQL as the initial product-search engine: B-tree indexes for exact identifiers and filters, and `pg_trgm` with GIN indexes for partial-name and typo-tolerant matching. Implement within the catalog module using the shared Java/Spring baseline and Flyway. This is an accepted design, not an implemented endpoint or migration.

No Redis, OpenSearch or Elasticsearch dependency is required for initial delivery. PostgreSQL remains authoritative if a separate search index is introduced later. Search does not own a second stock, price, batch or supplier ledger.

## Components and request flow

1. `CatalogSearchController` validates input and establishes verified tenant, authorized branch and workflow context.
2. `CatalogQueryService` delegates identifier resolution to catalog/barcode interfaces and name matching to `CatalogSearchRepository` using parameterized SQL.
3. Apply tenant, workflow visibility and catalog/supplier filters before ranking and pagination. Never fetch global matches and then filter in Java.
4. Deduplicate matching names, aliases and supplier mappings to one result per variant, then rank deterministically.
5. Enrich the selected page through batched pricing, inventory availability, presentation and compliance query interfaces. Avoid one database call per result.
6. Return identity, matched unit where applicable, current advisory availability/price and display flags. Selecting an item does not reserve stock or authorize checkout.

## Search data and indexes

| Data | Storage and index decision |
| --- | --- |
| SKU identity | Existing tenant-scoped normalized SKU ownership with unique B-tree lookup; retain leading zeros and existing identifier normalization rules. |
| Barcode assignment | Tenant/canonical-identity B-tree lookup plus existing active-period constraints; resolve variant and unit at request time. Scanner/GS1/weight parsing remains in the barcode module. |
| Names and aliases | Add `catalog_search_term`: UUID id, tenantId, variantId, locale, kind (`NAME` or `ALIAS`), displayText, normalizedText, normalizationVersion, catalogVersion. Tenant-aware FK; unique `(tenant_id,normalization_version,variant_id,locale,kind,normalized_text)` permits old/new generations during rebuild. All queries restrict to the tenant's active normalization version. |
| Partial and fuzzy names | GIN `gin_trgm_ops` on `normalized_text`; separate B-tree indexes for tenant/variant and exact normalized name. Do not assume GIN itself provides tenant isolation or sorted ranking. |
| Prefix and filters | Tenant/name prefix index using a compatible operator class/collation verified by query plans; indexed tenant/status/category/manufacturer/brand paths on catalog masters. |
| Supplier selection | Effective supplier coverage from sourcing via its query interface, including all-company/selective assignments and exclusions. Use an existence predicate or equivalent deduplicated relation, not a join that multiplies variants. |

Flyway enables `pg_trgm` and creates the selected indexes; confirm extension availability and deployment permissions before rollout. Use PostgreSQL query plans to select additional composite indexes rather than indexing every field. `pg_trgm` name queries need index-supported predicates such as escaped `LIKE`/`ILIKE` or the similarity operator; sorting every tenant row by `similarity()` alone is not an indexed candidate search.

Search terms are a rebuildable catalog-owned projection, updated in the same transaction as name/alias, variant or relevant product-name changes, including imports. Product-level names expand to the appropriate variants; deleted aliases remove their terms atomically. Status and permissions are always read from authoritative records, not copied eligibility flags.

## Language and normalization

- Preserve original English/Urdu names and aliases for display. Normalize search text consistently on writes and queries using a versioned policy: Unicode NFC, trim/collapse whitespace and locale-independent case normalization where applicable.
- Do not strip Urdu letters, conflate distinct identifiers or transliterate SKU/barcode keys. Roman Urdu matching uses explicitly maintained aliases; no automatic translation or transliteration promise.
- Optional equivalence mappings for local spellings require reviewed examples and a new normalization version. Do not assume a generic accent-removal extension supplies Urdu support.
- Escape `%`, `_` and the escape character for literal user searches; parameter binding alone does not make SQL wildcard input literal. Allowlist filters and sort fields.
- During normalization changes, build a new version, verify coverage and switch the active version atomically. Maintain writes for the rebuilding version or catch up under a controlled cutover before switching; never serve partially rebuilt terms as complete.

## Matching and ranking

Explicit barcode/scan mode is exact-only: valid parsing followed by exact canonical lookup, with no fuzzy or name fallback. Unknown or invalid codes cannot silently select a similar product. Preserve qualifiers such as lot/expiry/actual weight for the relevant workflow; a parsed barcode is not proof that a lot is sellable.

For free-text search use the following ordered match classes:

1. Exact SKU or recognized exact barcode; expose the match type and resolved unit. An identifier collision across namespaces returns both labeled candidates, never an arbitrary auto-selection.
2. Exact normalized name or alias.
3. Normalized name or alias prefix.
4. Name substring.
5. Typo-tolerant trigram match above the configured, versioned similarity threshold.

Within a class, order by similarity descending where relevant, then normalized display name and variant UUID. A variant appears once using its best match. Ambiguous pack/identifier matches require selection; do not discard unit context when deduplicating. Availability and profit do not silently alter text relevance.

Always try exact identifiers regardless of length. For fewer than three normalized name characters, allow bounded exact/prefix matching only; skip broad substring/fuzzy matching to avoid ineffective trigram scans. Empty text is filter-based browsing, not an unbounded fuzzy query. Use transaction-local similarity settings so pooled connections cannot leak settings between tenants/requests.

## REST contract

Extend `GET /api/v1/catalog/products` rather than introducing a separate search service. Query fields: `q`, `barcode`, `branchId`, `context` (`POS`, `STOCK`, `CATALOG`), `categoryId`, `manufacturerId`, `brandId`, `supplierId`, `status`, `customerId`, `limit`, `cursor`. `q` and `barcode` are mutually exclusive; use the existing barcode resolution endpoint for structured scans. Context is a requested workflow, not an authorization grant.

- Default context `CATALOG`; POS/STOCK require an authorized branch. POS defaults to active, branch-visible products; draft/inactive inclusion requires catalog-management permissions. Out-of-stock products remain discoverable with a shortage label; no stock reservation is implied.
- `customerId`, if supplied, must be authorized and pricing derives the customer's permitted tier; do not trust an arbitrary client price tier.
- Initial limits: 20 results by default, maximum 100, text maximum 128 Unicode code points. Reject invalid limits/filters with the shared validation error envelope. Barcode payload limits belong to the barcode contract.
- Preserve the existing `items[{id,sku,names,status,variants}]` envelope, returning one matched variant entry per item for search. Add `matchType`, `matchedUnitId`, `selectableUnits`, `effectivePrice`, `priceVersion`, `availability`, `availabilityAsOf`, `markers`, `restrictions` and `nextCursor` as applicable. A product can occur in multiple items for different variants; each variant occurs once.
- Prices/quantities serialize as decimal strings with unit context. `availability` comes from inventory's sellable/available-to-sell rules, excluding unsafe/expired/recalled quantities and reservations as defined there. Do not sum supplier offers or all physical lots into sellable stock.
- Missing price or unavailable enrichment is explicit (`UNKNOWN`/unavailable with warnings), not zero stock or a fabricated price. Enrichment errors cannot turn a restricted product into a sellable one. Return no restricted costs/margins, sensitive compliance evidence or supplier terms to cashiers.
- Use a tamper-resistant cursor bound to tenant, principal authorization scope, filters, normalization/ranking version and last sort tuple. Reauthorize each page and reject mismatched cursors. Keyset pagination gives deterministic ordering for unchanged data, not a frozen catalog; concurrent edits can change later pages and clients refresh/deduplicate by variant ID.
- Normal no-match results are an empty page. Invalid input is `400`, unauthorized branch/context is `403`, throttling is `429`; database timeout/unavailability returns a retryable `503`, never an empty successful result. Follow shared non-disclosure rules for inaccessible object IDs.

## Live data and safety boundaries

Retrieve availability, current effective price, presentation markers (including Precious and shortages), and non-sensitive regulatory requirements through their owning modules. Show base-unit quantities and valid pack/kg conversions, not interchangeable counts. Full lot selection/history is a separate authorized drill-down, not one search row per batch.

Search is advisory and may race with another till. Cart quote and final posting must revalidate current permissions, branch/product state, price, unit conversion, actual weight, stock/reservations, expiry/recall and regulatory evidence through existing transaction/locking rules. Neither a cached search result nor a successful barcode match bypasses these checks. Receipt-name suppression never rewrites catalog identity or required regulatory disclosures.

## Operations, validation and growth gates

- Set finite database statement timeouts, per-user/tenant request limits and cancellation support; autocomplete clients debounce and discard superseded responses. Keep expensive searches from consuming checkout's database connection budget.
- Record latency by exact/prefix/fuzzy path, error/timeout rates, result counts and pool utilization. Avoid raw queries/barcodes/customer details in logs. Track term coverage/version during imports and rebuilds.
- Before implementation sign-off, benchmark representative English/Urdu catalogs, variants, aliases, supplier fan-out, tenant skew, import volumes and concurrent tills. Record dataset sizes, hardware, concurrency, p50/p95/p99 latency and throughput; agree measured budgets instead of promising untested timings. Inspect `EXPLAIN (ANALYZE, BUFFERS)` in a safe test environment.
- Test exact leading-zero SKU/barcodes, pack/GS1 resolution, no fuzzy barcode fallback, identifier collisions, Urdu and Roman Urdu aliases, literal wildcard input, short queries, rank ties and cursor validation.
- PostgreSQL integration tests must cover migrations/index use, transactional term updates/rollback/import, normalization rebuild cutover, supplier all-company exclusions, duplicate variant prevention, cross-tenant/branch isolation and cost masking.
- Test out-of-stock/expired/recalled lots, kg/pack availability, enrichment failure, permission revocation between pages, effective-price changes, and checkout rejecting an item that became unsafe or unavailable after search.
- Redis is optional later for versioned catalog metadata only, with authorization-aware keys/invalidation; never make cached stock/prices authoritative. First optimize queries, indexes and resource limits if benchmarks miss agreed budgets.
- Evaluate OpenSearch/Elasticsearch only when measured database limits or required advanced relevance justify it. Feed it through transactional outbox events with tenant-scoped documents, deduplication, version ordering, deletion handling, lag monitoring and rebuild/cutover procedures. PostgreSQL still owns truth; current authorization and checkout validation remain mandatory.