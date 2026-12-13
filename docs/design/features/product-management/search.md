# Product search backend design

[Product management](README.md) · [Shared architecture](../../architecture.md)

## Accepted decision and scope

Use PostgreSQL as the initial product-search engine: B-tree indexes for exact identifiers and filters, and `pg_trgm` with GIN indexes for partial-name and typo-tolerant matching. Implement within the catalog module using the shared Java/Spring baseline and Flyway. The first catalog-only subset is now installed; the broader POS/STOCK and enrichment contract below remains a target design.

No Redis, OpenSearch or Elasticsearch dependency is required for initial delivery. PostgreSQL remains authoritative if a separate search index is introduced later. Search does not own a second stock, price, batch or supplier ledger.

### Installed CATALOG/DRAFT subset

`GET /api/v1/catalog/products` is installed for `context=CATALOG` and `status=DRAFT` only. It browses draft roots and variants, searches frozen v1 English/Urdu name terms and exact product/variant SKU identities and maintained exact/prefix aliases, applies exact category/manufacturer/brand filters before ranking, and returns advisory rows without prices, stock, barcode resolution or eligibility. Ranking is exact product SKU, exact variant SKU, exact name/alias, name/alias prefix, literal name substring, then trigram fuzzy match; queries under three normalized code points use exact/prefix only. Unknown and duplicate parameters fail closed.

The installed projection is tenant-safe `catalog_search_term` with `NAME` terms only; product names remain on the authoritative product and expand to each current variant. `V13` adds portable ownership/uniqueness constraints, PostgreSQL `V14` installs `pg_trgm` plus exact/prefix/trigram indexes, and Java `V15` backfills with the frozen normalizer before startup. Create, metadata replacement and variant creation update terms transactionally. Alias terms, multi-generation online rebuild/cutover, barcode/GS1/weight parsing, POS/STOCK scope, supplier/customer filters and live price/availability/presentation/compliance enrichment are not installed. PostgreSQL 17.6 acceptance requires Docker and `pg_trgm` installation privileges; the integration fixtures are present, but a local run without Docker is blocked, not passed.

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
| Names and aliases | Installed v1 stores tenant, product, optional variant, subject kind/ID, locale, `NAME`, display/normalized text, normalization version and source revision. Maintained aliases use the separate bounded `catalog_product_search_alias` table, joined dynamically to current draft variants; active-generation switching and rebuild cutover remain target design. |
| Partial and fuzzy names | GIN `gin_trgm_ops` on `normalized_text`; separate B-tree indexes for tenant/variant and exact normalized name. Do not assume GIN itself provides tenant isolation or sorted ranking. |
| Prefix and filters | Tenant/name prefix index using a compatible operator class/collation verified by query plans; indexed tenant/status/category/manufacturer/brand paths on catalog masters. |
| Supplier selection | Effective supplier coverage from sourcing via its query interface, including all-company/selective assignments and exclusions. Use an existence predicate or equivalent deduplicated relation, not a join that multiplies variants. |

Flyway enables `pg_trgm` and creates the selected indexes; confirm extension availability and deployment permissions before rollout. Use PostgreSQL query plans to select additional composite indexes rather than indexing every field. `pg_trgm` name queries need index-supported predicates such as escaped `LIKE`/`ILIKE` or the similarity operator; sorting every tenant row by `similarity()` alone is not an indexed candidate search.

Search terms are a rebuildable catalog-owned projection, updated in the same transaction as product-name creation/replacement and variant creation. Product-level names expand to current variants; a no-variant product keeps root terms. Backfill is bounded and creates no history/audit/outbox evidence. Current aliases are independent of name projections and persist through renames/new variants. Alias imports and online generation rebuilds remain future work. Status and permissions are always read from authoritative records, not copied eligibility flags.

## Language and normalization

- Preserve original English/Urdu names and aliases for display. Normalize search text consistently on writes and queries using a versioned policy: Unicode NFC, trim/collapse whitespace and locale-independent case normalization where applicable.
- Do not strip Urdu letters, conflate distinct identifiers or transliterate SKU/barcode keys. Roman Urdu matching uses explicitly maintained aliases; no automatic translation or transliteration promise.
- Optional equivalence mappings for local spellings require reviewed examples and a new normalization version. Do not assume a generic accent-removal extension supplies Urdu support.
- Escape `%`, `_` and the escape character for literal user searches; parameter binding alone does not make SQL wildcard input literal. Allowlist filters and sort fields.
- During normalization changes, build a new version, verify coverage and switch the active version atomically. Maintain writes for the rebuilding version or catch up under a controlled cutover before switching; never serve partially rebuilt terms as complete.

## Matching and ranking

The broader target keeps explicit barcode/scan mode exact-only: valid parsing followed by exact canonical lookup, with no fuzzy or name fallback. That barcode path is not part of installed CATALOG/DRAFT discovery; unknown or invalid future scan codes must not silently select a similar product.

For free-text search use the following ordered match classes:

1. Exact SKU or recognized exact barcode; expose the match type and resolved unit. An identifier collision across namespaces returns both labeled candidates, never an arbitrary auto-selection. Installed catalog discovery implements exact product SKU and exact variant SKU as separate match classes; barcode matching is future work.
2. Exact normalized name or alias.
3. Normalized name or alias prefix.
4. Name substring.
5. Typo-tolerant trigram match above the configured, versioned similarity threshold.

Within a class, order by similarity descending where relevant, then normalized display name and variant UUID. A variant appears once using its best match. Ambiguous pack/identifier matches require selection; do not discard unit context when deduplicating. Availability and profit do not silently alter text relevance.

Always try exact identifiers regardless of length. For fewer than three normalized name characters, allow bounded exact/prefix matching only; skip broad substring/fuzzy matching to avoid ineffective trigram scans. Empty text is filter-based browsing, not an unbounded fuzzy query. Use transaction-local similarity settings so pooled connections cannot leak settings between tenants/requests.

## Broader REST and enrichment target (not installed)

The installed route uses only `q`, `context` (`CATALOG`), `status` (`DRAFT`), exact `categoryId`/`manufacturerId`/`brandId`, `limit` (default 20, maximum 100) and authenticated `cursor` (maximum 4096 characters). The broader target would extend that same route with `barcode`, `branchId`, POS/STOCK contexts, `supplierId` and `customerId`. Those parameters are rejected by the installed controller; `q` and `barcode` are not yet a supported pair, and structured scans still belong to a future barcode resolver. Context is never an authorization grant.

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
### Installed manufacturer part-number candidates

The current descriptive part field joins draft variants directly for case-sensitive NFC/outer-trim exact and literal-prefix matches, with no part substring/fuzzy candidates or uniqueness assumption. V23 indexes tenant and C-collated part text; query binding retains significant part case separately from name/SKU normalization. Current filters/ranking/deduplication/timeouts apply. See [part-number search contract](../../contracts/catalog-part-number-search.md).
