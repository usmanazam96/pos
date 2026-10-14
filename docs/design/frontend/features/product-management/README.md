# Product management frontend design

[Requirements](../../../../features/product-management/README.md) · [Backend](../../../features/product-management/README.md)
[Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md)

## Scope and boundary
- React + strict TypeScript + Vite SPA uses React Router, TanStack Query, React Hook Form + Zod, MUI RTL and i18next; exact versions are not asserted.
- Catalog is shared identity, not editable stock or valuation; the branch route supplies authorized viewing/pricing context, never tenant authority.
- All mapped APIs use `/api/v1`; [search contract](../../../features/product-management/search.md) governs search behavior and is a design, not an implementation claim.
- Follow [browser session](../../../contracts/browser-session.md) for same-origin credentialed HttpOnly Secure cookies and CSRF; no localStorage tokens. This is a documented, not implemented, contract.
- Prices, costs, factors and quantities remain decimal strings; server resolution owns decimal calculations, financial rounding and captured conversion.

## Screens, routes and components
- `/app/b/:branchId/catalog/products` contains query/scan mode, status/category/manufacturer/brand/supplier filters and cursor-paged results.
- Result columns: English/Urdu name, SKU, matched variant/unit, lifecycle, current price basis and branch availability with timestamp.
- `/app/b/:branchId/catalog/products/new` starts a draft with required identity/classification, not an immediately tradable product.
- `/app/b/:branchId/catalog/products/:productId` has Identity, Variants & units, Prices, Tracking, Presentation and Compliance sections.
- `/app/b/:branchId/catalog/variants/:variantId` drills into a stocked identity with units, tracking policy and permission-filtered price/cost summary.
- `/app/b/:branchId/catalog/masters` uses documented master list/detail reads and existing creation/category-edit commands; other master edits require their owner command contract.
- Components: `CatalogSearch`, `VariantResultRow`, `ProductIdentityForm`, `UnitMappingGrid`, `TrackingPolicyPanel`, `PriceScheduleForm`, `ActivationChecklist`.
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
| Browse / variant detail | `GET /catalog/products`; `GET /catalog/variants/{id}` |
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
- Variant edit/tracking-policy save, alias management and image-upload contracts are absent; display supported summaries without inventing PATCH endpoints.
- Export polling/download and tracking-migration approval/execution remain separate owner gates. [Operation recovery](../../../contracts/operation-recovery.md) now defines durable intent/list/detail: commands carry `Operation-Id` plus `Idempotency-Key`, retain original payload and reconcile unknown results instead of a blind new key. [Browser session](../../../contracts/browser-session.md) governs bootstrap/CSRF.
- Cross-branch/global catalog write scope must be visibly confirmed; authorized branch navigation alone does not grant tenant-wide administrative permission.
- Link [pricing/promotions](../pricing-promotions/README.md) for offer rules, [warranty/repairs](../warranty-repairs/README.md) for captured warranty behavior and [merchant onboarding](../merchant-onboarding/README.md) for reviewed catalog/import readiness; these do not expand catalog edit rights.

## Acceptance scenarios
- Exact leading-zero SKU and Urdu alias searches preserve identity; two variants of one product appear once each with correct matched units.
- Unknown barcode adds nothing; literal wildcard text, short queries and changed cursor filters follow server semantics without leaking another scope.
- Concurrent overlapping prices show a conflict; a historical invoice keeps its earlier unit/price after a future schedule is saved.
- Used conversion edits are blocked; kg-to-litre conversion, half sealed pack and serial-weight configuration cannot be activated.
- Cashier search/export contains no costs; stale enrichment remains Unknown, and a product becoming recalled after search fails POS posting.