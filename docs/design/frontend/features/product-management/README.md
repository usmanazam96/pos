# Product management frontend design

> **Core-first delivery priority (8 December 2026):** C1 operational catalog prerequisites; P1 extra administration convenience. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

Variant setup includes [exact unit-to-unit conversion](../../../contracts/catalog-unit-conversion.md) using selectors bounded to saved mappings and server-calculated decimal strings. It is read-only, protects existing editor values/ETags and hides old results after input, mapping, scope, verification or connectivity changes.

Unit master details now offer the shared name editor when catalog read and both catalog/unit manage hints are present. It edits the display label only, protects dirty state and original reviewed ETags, and uses the name-only [unit correction contract](../../../contracts/catalog-master-names.md#unit-display-names). Unit codes and semantics remain visible and unchanged; creation still uses the code as the initial display label.

The installed setup review includes status counts, an unfinished/unassessed filter and localized next steps. Navigation focuses verified unit-mapping or tracking headings, including for read-only users, while retaining entered values and original write ETags. All report-derived controls disappear while refreshing, offline or after failure. These controls use the existing diagnostic and do not implement product activation.

The installed Variant setup workspace includes an explicitly opened [setup review](../../../contracts/catalog-workspace.md#variant-setup-review) with configuration facts and current-state issues. It remains separate from mapping/tracking edit baselines and explicitly reports trading readiness as unassessed. It does not install the activation workflow described below.

[Requirements](../../../../features/product-management/README.md) · [Backend](../../../features/product-management/README.md)
[Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md)

## Scope and boundary
The backend installs a [draft/master workspace](../../../contracts/catalog-workspace.md), with an [exact OpenAPI subset](../../../contracts/catalog-workspace.openapi.json). An authenticated, tenant-wide frontend is available at `/app/catalog` for bounded master workflows, CATALOG/DRAFT product discovery, direct-ID product details/edits, variant creation, mapping/tracking configuration, conversion previews and history. Discovery searches English/Urdu names and exact product/variant SKUs, applies exact category/manufacturer/brand filters, and opens independent detail reads; dirty forms require Keep editing/Discard before navigation. Product names support English-only, Urdu-only, and bilingual create/edit; detail shows available translations separately with language and direction attributes, and edits send the complete reviewed names map. Urdu RTL treatment is limited to product names and isolated identifiers; interface labels remain English, with no application-wide localization or full RTL interface. Broader POS/STOCK search, barcode/GS1, prices/availability/compliance enrichment, lifecycle, import/export and durable operation registration remain unimplemented designs. A future extension must retain original idempotency keys/preconditions after uncertainty and reload detail after reference-only command results. Tenant-wide grants are required even when navigating a branch route.

Product create/edit forms include inline selectors for category, manufacturer and brand alongside the retained UUID inputs. Variant creation also offers a bounded active-unit selector beside its base-unit ID; search is explicit, reads one server page at a time, and category search applies only to the browsed hierarchy level. Results expose labels and IDs, and the selected ID is resolved independently of the visible page. Product brand selectors filter by the chosen manufacturer, including unlinked brands; without a manufacturer they show only unlinked brands. Changing manufacturer resets/cancels picker reads and preserves existing fields/ETags; mismatched selected brands are diagnosed in the opened picker without automatic correction. Selectors set only their owning reference field: they do not modify bilingual names, infer unit factors or flags, replace reviewed ETags, or bypass backend eligibility checks. Users without `catalog.read` retain manual ID entry but receive no picker reads.

Installed variant creation accepts only a separate required SKU, the size/color/material/model/capacity attribute map and active base-unit ID. The selector sets only `baseUnitId`; eligibility is rechecked by the command, and no mapping factor or sale/purchase/tracking flag is inferred. Send the parent product ETag as `If-Match`, retain it with the command/key on uncertainty, and reload the parent after success because its revision advances. The create response references the new variant at ETag zero, not the parent's new revision. Product detail returns the complete bounded list (maximum 200); exceeding that creation bound yields `VARIANT_LIMIT_REACHED`. Variant detail has no branch parameter or trading enrichment. There is no variant identity edit/history route or implicit unit mapping; broader unsupported fields must remain unavailable.

The separate `GET /catalog/variants/{id}/units` returns up to 50 complete mappings with the **parent product** version/ETag. Use that version for `PUT /catalog/variants/{id}/units/{unitId}` with exact decimal-string factor, explicit sale/purchase/whole-pack booleans and required reason. Both organization manage capabilities are required. The response references the parent product/new revision; reload the collection for mapping IDs/revisions. Keep the original precondition/key/body for uncertain replay. The base mapping is explicit factor one, not an automatic row. `GET .../units/{unitId}/conversion?quantity=...` is read-only exact advisory arithmetic, never trading authority. Show `HISTORICAL_UNIT_IN_USE`, inactive-unit, precision, dimension and collection-limit failures without force-save controls. Hierarchy, marking historical use, stock snapshots, variable-weight adapters and migrations remain unsupported.

`GET/PUT /catalog/variants/{id}/tracking-policy` now provide draft tracking configuration. Read uses organization `catalog.read`; save uses `catalog.manage`, parent product `If-Match`, original key and required reason. A null policy means unconfigured, not `NONE` or automatic defaults. Submit the complete explicit base kind, tracking mode, expiry/variable-weight booleans, optional nullable positive shelf-life days and required nonnegative receipt-minimum/near-expiry days; day values are JSON integers, not strings/decimals. Explicitly distinguish piece versus pack for count units; physical kinds must match the unit dimension. Services require zero expiry thresholds. Save returns the parent reference/revision; reload for policy identity/revision. Incompatible serial mappings, fixed packs under variable weight and invalid service/expiry combinations fail closed. `TRACKING_MIGRATION_REQUIRED` has no force-save path. There are no actual lot dates, serial identities, warranty or loose-sale fields, activation authority or stock effect in this API.

- React + strict TypeScript + Vite SPA uses React Router, TanStack Query, React Hook Form + Zod, MUI RTL and i18next; exact versions are not asserted.
- Catalog is shared identity, not editable stock or valuation; the branch route supplies authorized viewing/pricing context, never tenant authority.
- All mapped APIs use `/api/v1`; the CATALOG/DRAFT discovery subset in the [search contract](../../../features/product-management/search.md) is implemented, while the broader POS/STOCK and enrichment behavior remains design-only.
- Follow [browser session](../../../contracts/browser-session.md) for same-origin credentialed HttpOnly Secure cookies and CSRF; no localStorage tokens. This is a documented, not implemented, contract.
- Prices, costs, factors and quantities remain decimal strings; server resolution owns decimal calculations, financial rounding and captured conversion.

## Screens, routes and components
- Installed: `/app/catalog` contains bounded master workflows and a sibling `ProductDiscovery` panel in `ProductWorkspace`, with explicit name/SKU search, CATALOG/DRAFT scope, exact category/manufacturer/brand filters and one-page cursor navigation.
- Broader route sketches such as `/app/b/:branchId/catalog/products` below describe target POS/search screens, not installed routes; branch URL context never authorizes the tenant-wide catalog API.
- Target: `/app/b/:branchId/catalog/products` contains query/scan mode, status/category/manufacturer/brand/supplier filters and cursor-paged results.
- Result columns: English/Urdu name, SKU, matched variant/unit, lifecycle, current price basis and branch availability with timestamp.
- `/app/b/:branchId/catalog/products/new` starts a draft with required identity/classification, not an immediately tradable product.
- `/app/b/:branchId/catalog/products/:productId` has Identity, Variants & units, Prices, Tracking, Presentation and Compliance sections.
- `/app/b/:branchId/catalog/variants/:variantId` drills into a stocked identity with units, tracking policy and permission-filtered price/cost summary.
- `/app/b/:branchId/catalog/masters` is a target route sketch; installed `/app/catalog` master details support creation, category name/parent replacement and [status-only controls](../../../contracts/catalog-workspace.md#master-status-changes) for all four master kinds. Other metadata edits still require owner contracts.
- Installed components include `ProductDiscovery`, `MasterReferencePicker`, `ProductWorkspace`, and `VariantWorkspace`; target components include `CatalogSearch`, `VariantResultRow`, `UnitMappingGrid`, `TrackingPolicyPanel`, `PriceScheduleForm`, and `ActivationChecklist`.
- Desktop uses a filter rail and table; mobile uses labelled result cards and full-screen form sections, not compressed wide editable grids.
- Product header states that activation does not mean in stock; another branch's stock never becomes the selected branch's available balance.

## Fields and workflow
- Identity: SKU as text, localized names, description, category, manufacturer, brand, type, tax classification and permitted inventory metadata.
- Distinguish manufacturer/company from supplier and merchant; duplicate display names are allowed, duplicate normalized SKU identities are not.
- Variant editor captures unique attribute combination, SKU where needed, base unit, tracking mode, loose-sale policy and warranty.
- Unit form exposes dimension, precision and fractional policy; variant mapping stores direct base factor and sale/purchase/whole-pack flags.
- Preview carton/pack/piece hierarchy as one pool: twelve six-piece packs equal 72 pieces, never three separate balances.
- Sealed-only packs reject fractional quantity; separate loose/sealed identities require approved inventory transformation, not a unit toggle.
- Tracking controls distinguish stocked/service type, lot/serial mode and expiry requirement; expiry requires lot tracking, serial requires integer pieces.
- Actual manufacture/expiry dates are not product fields; shelf life is advisory, and received expiry cannot be silently generated from it.
- Variable-weight configuration must not equate a package count to kg; actual capture belongs to receipt/POS workflows.
- Price schedule form captures unit, default/branch scope, tier, decimal amount, tax-inclusive flag, effective period and approval reference.
- Show branch-before-default precedence and `DERIVED_BASE` basis returned by resolver; cost absence is not zero margin.
- Used base factors/tracking/type are read-only with migration explanation; migration request records target, allocation-plan reference and reason.
- Deactivate/discontinue dialog requires reason and explains historical retention; reactivation runs current validation rather than reviving old eligibility.
- Compliance assignments require reviewed approval; marker/receipt settings link to presentation and cannot remove restrictions.
- Bulk import launches the staged import workflow; no direct table paste can bypass mapping, validation and approval.

## Search interaction contract
- Installed CATALOG/DRAFT discovery supports English/Urdu name or exact SKU lookup, `EXACT_PRODUCT_SKU`, `EXACT_VARIANT_SKU`, exact name, prefix, substring, fuzzy and browse labels, exact classification filters, scoped authenticated cursors, and no automatic selection. Results contain no price/stock columns and are never edit authority.
- The following barcode, aliases, supplier/customer, POS/STOCK and enrichment rules describe the broader search target only; unsupported query parameters fail closed on the installed route.
- Debounce text entry, cancel/discard superseded responses and deduplicate pages by matched variant ID; preserve unit context.
- Send either `q` or `barcode`, never both; structured GS1/weight scans use barcode resolver, not fuzzy catalog text.
- Respect server exact identifier, exact name/alias, prefix, substring, then fuzzy ranking; do not rerank by stock or margin.
- Exact identifiers work at any length; under three name characters explain bounded exact/prefix matching instead of demanding a longer SKU.
- Empty query is filtered browsing; empty results differ from 503 failure, and 429 offers an actionable pause rather than aggressive retries.
- Show labelled candidates for identifier collisions and require selection; unknown scan never falls back to a similarly named item.
- Default page size 20, maximum 100 and query maximum 128 Unicode code points follow the contract; cursor resets on filter/scope change.
- Urdu/Roman Urdu aliases match only maintained terms; do not promise automatic transliteration or strip identifier leading zeros.
- Missing enrichment displays Unknown/unavailable with warnings, never fabricated zero price/stock or unrestricted sellability.

## API mapping
| UI action | Existing backend contract |
| --- | --- |
| Installed discovery / variant detail | `GET /catalog/products` (CATALOG/DRAFT subset); `GET /catalog/variants/{id}` |
| Master creation / category edit | `POST /catalog/manufacturers`, `/catalog/brands`, `/catalog/categories`, `/catalog/units`; `PATCH /catalog/categories/{id}` |
| Draft / metadata / variant | `POST /catalog/products`; `PATCH /catalog/products/{id}`; `POST /catalog/products/{id}/variants` |
| Unit mapping | `PUT /catalog/variants/{id}/units/{unitId}` with direct factor and mapping flags |
| Lifecycle | `POST /catalog/products/{id}/activate`, `/deactivate`, `/reactivate` with expected version/reason as specified |
| Prices | `POST /catalog/variants/{id}/prices`; `GET /catalog/prices/resolve` for authorized unit/customer/tier/date context |
| Controlled migration | `POST /catalog/variants/{id}/migration-requests` |
| Restrictions / export | `PUT /catalog/products/{id}/compliance-assignments`; `POST /catalog/exports` |

## Loading, errors and concurrency
- TanStack Query keys include session authorization scope, branch, context, filters, customer and cursor; clear protected caches on logout/revocation.
- Skeleton rows preserve column labels; dirty forms stay visible during validation and save, but new mutations are disabled while the outcome is pending.
- Draft edits send `If-Match` from ETag; commands send a stable `Idempotency-Key`; automatic mutation retries are disabled.
- 412 keeps local changes for comparison with an authoritative reload; never resubmit against a newer version without review.
- Unknown command outcome requires reconciliation or explicit identical replay with the same key before a new intent/key; no offline write queue.
- `SKU_CONFLICT`, `VARIANT_COMBINATION_CONFLICT` and `PRICE_PERIOD_OVERLAP` attach to relevant rows/periods; disclose conflict links only if returned as authorized.
- `HISTORICAL_UNIT_IN_USE` and `TRACKING_MIGRATION_REQUIRED` route to reviewed migration, not a force-save checkbox.
- `INVALID_CONVERSION`, `CATEGORY_CYCLE`, precision and compliance errors retain entered values and focus the first invalid field.
- Invalidate affected catalog/price/presentation views after confirmed writes; never optimistically mark activation or stock eligibility successful.

## Permissions, privacy and inclusive use
- Clerk edits permitted descriptions; pricing manager handles price/tax/below-cost approval; administrator controls units/import/activation; compliance review remains separate.
- Omit cost/margin from unauthorized DTOs, cached rows, error details and exports; hidden table columns are not access control.
- Treat names/Urdu descriptions as plain text; image references require authorized scanned assets and must not accept executable content.
- WCAG 2.2 AA target: labelled filters, sortable headers, keyboard row actions, error summary links, touch-sized controls and non-color status labels.
- Urdu RTL mirrors layout, while SKU/barcode/factors/numbers use isolated LTR; preserve unit association and original localized names.
- On mobile, price periods and conversions use stacked labels; no hover-only explanations for derived prices or historical locks.

## Documented contracts and remaining release gates
- [Counter reads](../../../contracts/counter-reads.md#product-management) supplies product/variant detail, master list/detail, paged category children, price schedules and metadata history DTOs with ETags and cost permissions. Use these documented GET contracts for reload/deep links, not list envelopes as editable detail; implementation is still required.
- Variant identity edits, alias management and image-upload contracts are absent; tracking save is limited to the installed draft PUT above, not an invented variant PATCH or migration override.
- Export polling/download and tracking-migration approval/execution remain separate owner gates. [Operation recovery](../../../contracts/operation-recovery.md) now defines durable intent/list/detail: commands carry `Operation-Id` plus `Idempotency-Key`, retain original payload and reconcile unknown results instead of a blind new key. [Browser session](../../../contracts/browser-session.md) governs bootstrap/CSRF.
- Cross-branch/global catalog write scope must be visibly confirmed; authorized branch navigation alone does not grant tenant-wide administrative permission.
- Link [pricing/promotions](../pricing-promotions/README.md) for offer rules, [warranty/repairs](../warranty-repairs/README.md) for captured warranty behavior and [merchant onboarding](../merchant-onboarding/README.md) for reviewed catalog/import readiness; these do not expand catalog edit rights.

## Acceptance scenarios
- Installed: leading-zero product/variant SKUs and English/Urdu names preserve identity; bilingual matches deduplicate to one best row per subject, and zero-variant roots remain visible. Broad-target cases such as barcode/Urdu aliases remain future work.
- Unknown barcode adds nothing; literal wildcard text, short queries and changed cursor filters follow server semantics without leaking another scope.
- Concurrent overlapping prices show a conflict; a historical invoice keeps its earlier unit/price after a future schedule is saved.
- Used conversion edits are blocked; kg-to-litre conversion, half sealed pack and serial-weight configuration cannot be activated.
- Cashier search/export contains no costs; stale enrichment remains Unknown, and a product becoming recalled after search fails POS posting.

The product workspace includes an explicitly opened maintained search alias editor for English, Urdu and Roman Urdu. It preserves dirty entries and reviewed parent ETags through background refreshes, confirms replacement through explicit reload and replays unknown commands with the original request. Urdu aliases carry language/direction attributes. See [alias contract](../../../contracts/catalog-search-aliases.md).

The master detail editor supports manufacturer legal/display and brand name corrections with required reasons and frozen master ETags. Background reads preserve edits; changing master selection/type or explicitly replacing edits through reload requires confirmation. Unknown writes retain the original request; accepted writes with failed follow-up reads are distinct. See [master name corrections](../../../contracts/catalog-master-names.md).

Draft variant descriptive details now support manufacturer part numbers, supplied country of origin and multiline storage notes through scoped GET/PUT, a reasoned parent-version command and an on-demand editor. Explicit empty strings clear fields; identifiers, conversions, tracking and trading status are preserved. V21 adds tenant-qualified current detail storage; all changes commit with history/audit/outbox/receipts. Origin is supplied text, not verification or compliance approval. See [variant descriptive details](../../../contracts/catalog-variant-details.md).

Draft pack hierarchy is installed with at most 50 unit relationships, exact saved-factor validation, cycle/duplicate checks, parent revisions, both live manage grants and atomic history/audit/outbox/receipts. Unit-factor edits revalidate the saved graph; variable-weight tracking and historical relationship changes are guarded. The on-demand editor preserves independent reviewed baselines and uncertain request identities. V22 adds current tenant-qualified edges. This is configuration, not inventory unpack/repack or trading authority. See [pack hierarchy](../../../contracts/catalog-pack-hierarchy.md).

Draft catalog discovery now includes literal case-sensitive exact/prefix manufacturer part-number matches. Leading zeros and punctuation are preserved, duplicate parts remain separate variant candidates, and pagination binds the literal query independently from name/SKU normalization. V23 adds a PostgreSQL lookup index without rewriting metadata or evidence. See [part-number search](../../../contracts/catalog-part-number-search.md).

Catalog product/master history now expands recorded before/after values, revisions, reason, timestamp and actor reference. Review uses existing authorized history pages, adds no profile lookup or write, preserves dirty forms/ETags and hides cached values during refetch/offline/error/access loss. Explicit retry and invalid-cursor restart are available. See [recorded-change review](../../../contracts/catalog-history-review.md).
