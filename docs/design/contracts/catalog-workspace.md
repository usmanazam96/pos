# Installed catalog draft workspace

This document describes implemented backend behavior, not the larger [product-management design](../features/product-management/README.md). The [OpenAPI](catalog-workspace.openapi.json) enumerates exactly 36 installed CatalogController operations (7 POST, 6 PATCH, 2 PUT, 21 GET), including draft discovery, masters and status changes, variants, mappings, conversion previews, tracking policies, setup review and barcode syntax validation. The partial frontend workspace is installed at `/app/catalog`.

## Master status changes

`PATCH /api/v1/catalog/{manufacturers|brands|categories|units}/{id}/status` represents four explicit installed routes. Input is the closed record `{active:boolean,reason:string}`. The boolean must be explicit JSON true/false, not omitted, null, string or number. Reason uses the existing required normalized nonblank text rules, at most 500 characters. Identity codes, names, manufacturer links, category parents, unit dimensions/precision/fractional flags and other metadata are not writable through this command.

All four commands require live organization `catalog.manage`; unit status additionally requires `catalog.units.manage`, including on receipt replay. The verified browser session supplies business/actor identity. Exact Origin, current CSRF, UUID Idempotency-Key and the master's reviewed strong If-Match are required; all query parameters are rejected. Missing/cross-business IDs return indistinguishable `404 NOT_FOUND` after permission checks. A stale revision returns `412 VERSION_CONFLICT`. A fresh command requesting the already-current status returns `409 MASTER_STATUS_UNCHANGED` without version/evidence/receipt changes.

Status, master version increment, timestamp, full permitted master history, audit, reference outbox and local receipt commit or roll back together. The tenant command guard serializes competing commands; the versioned UPDATE is an additional stale-write guard. Same-key actor/source/payload/precondition replay rechecks live grants and returns the original result after later master changes. Success is `200 {id,version,status:"READY"}` with that master's ETag, `Cache-Control: no-store`, `Vary: Cookie`, and no Location. READY describes the existing master resource; reload detail for its current active flag. It never activates a product or grants sale/stock eligibility.

Only the selected master changes. Deactivating a parent category does not cascade to children; deactivating a manufacturer does not cascade to brands or products. Reference IDs, category paths, saved conversion factors, unit semantics, barcode reservations and historical facts remain intact. Reactivation restores that same master identity/status without reinterpreting historical quantities. No first-use lock, product activation or trade approval is implied. Existing workflow owners still validate current referenced master state at their own boundaries.

The Master data detail panel exposes status edits only with read/manage hints and, for units, the separate unit-manage hint. It freezes the reviewed master ETag, requires a reason, preserves desired values after stale errors/background reads, and offers explicit reviewed reload. Initial unverified reads cannot enable the form. Confirmed writes refresh scoped active catalog queries and adopt a fresh own-detail baseline. Unknown outcomes retain exact command data/key for explicit replay; failed follow-up reads never offer an accepted write for replay. Dirty status values require confirmation before changing master, kind, search or category level. Unmounted or replaced scopes cannot start late follow-up reads. There is no new browser persistence, schema migration or seeded grant.

## Variant setup review

`GET /api/v1/catalog/variants/{id}/setup-review` is an organization `catalog.read` diagnostic. It accepts no query parameters, including no branch/business selectors, and writes no history, audit, outbox, receipt or activation record. A verified browser session supplies tenant/actor authority; missing or cross-tenant variant IDs return the same `404 NOT_FOUND` after live permission checks. No manage, barcode or pricing grants are required because those modules' data is not returned.

The closed response is `{variantId,productId,version,asOf,scope:"DRAFT_CONFIGURATION_ONLY",activationAvailable:false,checks}`. `version` and strong ETag are the parent product revision. `Cache-Control: no-store` and `Vary: Cookie` apply. One REPEATABLE READ transaction loads current catalog references, base-unit semantics, at most 50 explicit mappings and their unit masters in a bounded bulk query, and the optional explicit tracking policy. It reuses the existing conversion/precision/tracking rules rather than implementing separate arithmetic or inferring policy defaults.

Exactly eight ordered checks are returned, each `{code,status,issueCode}`:

| Code | Meaning |
| --- | --- |
| `CATALOG_REFERENCES` | Category and selected optional manufacturer/brand references are active |
| `BASE_UNIT` | Saved base unit is active |
| `UNIT_MAPPINGS` | Explicit mappings exist and still satisfy active-unit, dimension, factor and smallest permitted quantity precision rules |
| `SALE_UNITS` | A saved mapping has its sale flag enabled; inconsistent mappings retain NEEDS_REVIEW |
| `PURCHASE_UNITS` | A saved mapping has its purchase flag enabled; inconsistent mappings retain NEEDS_REVIEW |
| `TRACKING_POLICY` | A policy is explicitly saved and compatible with current product/base semantics |
| `TRACKING_MAPPING_COMPATIBILITY` | Valid policy and valid mappings can be compared using existing tracking constraints |
| `TRADING_READINESS` | Always NOT_ASSESSED in this installed diagnostic |

Statuses are `CONFIGURED`, `NOT_CONFIGURED`, `NEEDS_REVIEW` or `NOT_ASSESSED`. No mappings or no saved policy is NOT_CONFIGURED; no default conversion or tracking policy is invented. Compatibility is NOT_ASSESSED when inputs are absent or invalid. A sanitized existing owner validation code accompanies NEEDS_REVIEW; inactive catalog references use `INACTIVE_CATALOG_REFERENCE`. Storage/authorization failures remain failed reads rather than being disguised as missing configuration.

These are configuration facts, not a universal mandatory-fields list: sale/purchase flags depend on the product and intended workflow. CONFIGURED never means activation approved. Prices, barcode safety/lifecycle, tax classification, compliance, actual inventory/lot/serial state, first-use guards, legal eligibility and posting permissions are not assessed. This read cannot activate a product, authorize trading or replace a complete owner-approved activation workflow.

The Variant setup UI offers Review saved setup only after opening a verified variant with catalog read access. The report is fetched explicitly, scoped to verified user/business/branch/epoch and kept only in memory. Loading, offline, failed and replaced-variant reads hide previous rows; cancellation prevents late data from restoring an old result. Report refreshes do not alter entered mapping/tracking values or their reviewed write ETags. Labels, statuses and known issue explanations are localized English resources; no production accessibility, Urdu or real-browser acceptance is implied by mocked tests.

The setup review also provides a guided checklist: counts for all four server statuses, an optional filter excluding CONFIGURED rows, and localized next steps for unfinished checks. NOT_ASSESSED trading readiness stays visible under that filter; no completion percentage or activation approval is inferred. Unit/flag checks can move keyboard focus to the existing unit-mapping heading; tracking/compatibility checks can move it to tracking settings. Navigation appears only when that destination has a verified read, works for read-only operators, and does not save, reset form values or adopt the review's product revision as a write ETag. Reference and base-unit checks explain the owning workspace without changing IDs or master status. Refresh/loading/failure/offline hiding applies to the summary, filter and navigation together with the report. These are frontend controls over the existing eight-check API; there are no new endpoints, grants or migrations.

## Barcode syntax validation

`POST /api/v1/catalog/barcodes/validate` accepts only `{rawValue,symbology}` and requires live organization `catalog.read`, a verified browser session, exact allowed Origin and current CSRF token. No query parameters are accepted. This stateless read uses POST to keep barcode text out of URLs; it needs no idempotency key, operation registration or ETag. It creates no assignments, history, audit, receipt or outbox record.

`symbology` is exactly `EAN_13` or `UPC_A`. `rawValue` is a JSON string of exactly 13 or 12 ASCII digits respectively. Numeric/boolean tokens and unknown fields return `400 INVALID_REQUEST`; malformed values return `422 INVALID_BARCODE_VALUE`; unsupported or missing formats return `422 UNSUPPORTED_SYMBOLOGY`; wrong checksums return `422 INVALID_CHECK_DIGIT`. No whitespace, scanner prefix/suffix, separator or leading zero is stripped. Valid responses are `200 {symbology,value,canonicalGtin14}`, with the exact input value and its left-zero-padded 14-digit identity, `Cache-Control: no-store` and `Vary: Cookie`. Equivalent zero-prefixed EAN and UPC representations share the same canonical identity.

The algorithm follows the [GS1 check-digit calculation](https://gs1.org.sg/check-digit-calculator/): alternating weights 3/1 from the rightmost data digit, followed by the complement to a multiple of ten. Validation establishes syntax and checksum only; it does not verify allocated ownership, resolve an assignment, detect existing mappings, parse embedded quantities, or authorize trading. Full assignment/resolution remains future work. The catalog Barcode checker tab exposes this read only with live `catalog.read`, retains no browser storage, cancels replaced/unmounted requests and hides prior results on input changes, offline state, errors and loading.

## Session and permissions

Use the existing [browser session](browser-session.md) flow to sign in and select a business. The secure HttpOnly `__Host-pos-session` cookie supplies identity; neither URL branch context nor tenant headers grant authority. Unsafe requests require the current session's `X-CSRF-Token` and exact `Origin` matching `pos.browser.allowed-origin` (default `https://localhost:5173`). There is no Basic, Bearer, local-storage or role-name fallback.

Deployment-managed organization grants are required:

| Operation | Installed capability |
| --- | --- |
| Master lists/details, product/variant detail, variant-unit collection, conversion preview and tracking-policy read | `catalog.read` |
| Manufacturer/brand/category/product/variant creation; category/product metadata edit; draft tracking-policy PUT (including receipt replay) | `catalog.manage` |
| Unit creation and draft variant-unit mapping PUT (including receipt replay) | `catalog.manage` and `catalog.units.manage` |
| Any metadata history | `catalog.read` and `catalog.history.read` |

Migrations install capabilities but **no grants/users**. Revoked grants, stale authorization epochs, missing business membership and invalid selected branch membership fail closed. Cross-tenant object/reference IDs return indistinguishable `404 NOT_FOUND` after action authorization. Responses omit costs, stock, supplier terms, tax/compliance policy and credentials rather than trusting hidden UI controls. History actor references are pseudonymous, `readable=false`, and confer no user-profile access.

## Draft workflow

All paths below start with `/api/v1/catalog`. Every POST/PATCH/PUT needs a fresh UUID `Idempotency-Key` for a new intent, retained unchanged for uncertain-outcome recovery. Commands accept no URL query parameters. JSON properties not in the DTO are rejected. Sizes are measured in Java UTF-16 code units; text inputs normalize NFC and trim outer Unicode whitespace, never transliterate Urdu. Controls and malformed Unicode are rejected. Names/descriptions/reasons are plain text, not HTML. Decimal strings follow their exact untrimmed grammar below, not the text normalization rules.

1. Create an optional manufacturer with `POST /manufacturers`:
   ```json
   {"code":"ACME","legalName":"Acme Ltd","displayName":"Acme","active":true}
   ```
2. Create an optional `POST /brands` with `{"name":"Example","manufacturerId":"<manufacturer UUID>"}`. A linked brand must agree with a product's explicit manufacturer; it never silently infers/replaces one.
3. Create root/child categories through `POST /categories` with `{"name":"Tools","parentId":null}`. Parent is optional on create; creation has no reason field. Category `names.en` contains the supplied label, which can itself contain Urdu text; master labels are not separately localized by this slice.
4. Optionally register a unit with `POST /units`:
   ```json
   {"code":"kg","dimension":"MASS","precision":3,"fractionalAllowed":true}
   ```
   Dimensions are `COUNT`, `MASS`, `VOLUME`, `LENGTH`; precision is 0..6. This defines a unit, **not** a product/base-unit mapping or authority to convert packs into mass.
5. Create `POST /products`:
   ```json
   {"sku":"TOOL-001","names":{"en":"Hand drill","ur":"ڈرل"},"description":"Draft description","categoryId":"<category UUID>","manufacturerId":null,"brandId":null,"type":"STOCKED_GOOD"}
   ```
   At least one nonblank `en` or `ur` name and a category are required. Type is `STOCKED_GOOD` or `NON_STOCK_SERVICE`. Product creation accepts no caller-set status, nested variants, tax code, inventory toggle or activation flag. Status is always `DRAFT`; the server derives `inventoryPolicy.trackInventory` from type. A service has no inventory tracking. Products initially have an empty `variants` array; add draft identities separately below.
6. Add `POST /products/{id}/variants` with the **parent product** `If-Match: "<version>"`, plus the usual `Origin`, `X-CSRF-Token` and UUID `Idempotency-Key`:
   ```json
   {"sku":"TOOL-001-RED","attributes":{"color":"Red","size":"Small"},"baseUnitId":"<active unit UUID>"}
   ```
   This closed `VariantInput` has exactly three mandatory, nonnull fields: `sku`, `attributes`, `baseUnitId`. The separate SKU is required even for a sole/default variant and cannot alias the parent product SKU. The base unit must be active and tenant-local; creation requires organization `catalog.manage` only, not `catalog.units.manage`. No tracking fields, sale/purchase flags, conversions, prices, reason, status or activation are accepted.

   Attribute keys are the exact case-sensitive optional allowlist `size`, `color`, `material`, `model`, `capacity`. Each supplied value is nonnull/nonblank plain text, NFC-normalized and outer Unicode whitespace trimmed by `CatalogText`, at most 100 UTF-16 code units; controls and malformed Unicode are rejected. Display case and internal whitespace are retained. Canonical combination identity uses sorted keys and `Locale.ROOT` uppercase followed by NFC for values, hashed with SHA-256 over key/value pairs each framed by its four-byte big-endian UTF-8 byte length. JSON key order, value case, outer whitespace and canonical Unicode differences do not distinguish combinations. An explicit `{}` is allowed for one default combination per product; missing/null attributes are invalid, not defaulted. A default/sole variant has no special identity relationship with its parent.

   The parent must remain `DRAFT`. A new variant is immutable `DRAFT` version `0`; its exact `Variant` projection is `id,productId,sku,attributes,baseUnitId,status,version`. The parent product version advances by one, but the response ID/version/ETag refer to the **variant**, not the parent. Reload `GET /products/{id}` for the new parent ETag before another edit or addition. Each product may have at most 200 variants; an addition beyond that fails with `409 VARIANT_LIMIT_REACHED`, never a truncated detail list.

Create responses are `201`, with `Location`, `ETag: "0"`, `Cache-Control: no-store`, `Vary: Cookie` and `{"id":"...","version":0,"status":"DRAFT"}` (`READY` for master records). For a variant, `Location` is `/api/v1/catalog/variants/{id}` and the body ID is the variant ID. Status `READY` only denotes an existing master, not product activation/eligibility. Use a separate detail read to load editable data.

Names are at most 200 units, descriptions 4000, reasons 500 and codes/SKUs 64. Product names can duplicate. Identity v1 normalizes codes and SKU keys to NFC/outer-trim/locale-independent uppercase and rejects internal whitespace/formatting characters. Product/variant SKU display casing is retained; manufacturer/unit codes are canonical uppercase. A normalized SKU remains permanently reserved in the shared tenant-wide product/variant namespace. No rename, recycling, deletion or post-creation variant SKU edit command is installed.

## Persistent draft variant-unit mappings

`GET /variants/{id}/units` accepts **no query parameters**. It returns the closed `VariantUnits` record `variantId,productId,version,items`, where `version` and the strong quoted ETag are the **parent product revision**, not the immutable variant revision or a mapping revision. `items` is the complete collection, initially empty, ordered by `unitId` ascending, at most 50 and never truncated. Each closed `VariantUnit` item has exactly `id,variantId,unitId,baseFactor,saleAllowed,purchaseAllowed,wholePackOnly,historicalUsed,version`. Its `version` belongs to that mapping. No implicit base-unit mapping is inserted or backfilled; even the base unit requires an explicit PUT with factor `"1"`.

`PUT /variants/{id}/units/{unitId}` is a full replacement of the draft mapping's factor and flags, not a partial update. Send the **parent product** `If-Match` from the collection or product detail, the usual `Origin`, `X-CSRF-Token` and UUID `Idempotency-Key`, and all five mandatory, nonnull input fields:

```json
{"baseFactor":"6","saleAllowed":true,"purchaseAllowed":true,"wholePackOnly":true,"reason":"Reviewed fixed six-unit pack"}
```

`VariantUnitInput` is closed: `baseFactor` is a JSON **string**, the three flags are explicit JSON **booleans** (no omitted/null/default flags), and `reason` is nonblank NFC/outer-Unicode-whitespace-trimmed plain text, at most 500 UTF-16 code units. The factor must match `[0-9]{1,16}(\.[0-9]{1,8})?`, at most 25 characters, strictly positive and representable in `NUMERIC(24,8)`. Signs, exponents, whitespace and numeric JSON are not accepted. Output factors are canonical plain decimal strings; `"6.00"` and `"6"` express the same normalized intent. Both `saleAllowed` and `purchaseAllowed` may be false to disable a draft mapping; neither flag activates the product or grants permission to trade.

Both parent and variant must remain `DRAFT`. Mapping and base units must be active; otherwise PUT/preview fails with `422 INACTIVE_UNIT`. Same-dimension mappings are allowed. Explicit `COUNT` packaging may target a measured base only with `wholePackOnly=true`; other physical-dimension crossings and measured-to-count mappings fail with `422 INCOMPATIBLE_DIMENSION`. Recognized canonical codes `KG/G`, `L/ML`, `M/CM` must match their exact global ratios when both codes are recognized: `KG` to `G` and `L` to `ML` have factor `1000` (reverse `0.001`); `M` to `CM` has factor `100` (reverse `0.01`). Custom codes receive no global conversion inference. Base-to-itself requires factor `1`. The minimum representable mapping-unit quantity (integer `1` for whole packs or nonfractional units, otherwise the unit precision quantum) must convert exactly within base precision and quantity bounds. No rounding is applied. Invalid factors/ratios return `422 INVALID_CONVERSION`; unit/base fractional precision or whole-pack violations return `422 EXCESS_QUANTITY_PRECISION`; overflow beyond 14 significant integer digits returns `422 QUANTITY_OUT_OF_RANGE`.

Mapping creation/replacement also validates compatibility with any saved tracking policy, including disabled mappings. Serial tracking requires whole effective mapping-unit quantities (a fractional unit is allowed only with `wholePackOnly=true`) and an integer factor. Variable-weight tracking forbids fixed `COUNT` packs mapped into mass, even with both sale/purchase flags false. Incompatibility returns `422 INVALID_TRACKING_POLICY`; otherwise the mapping contract is unchanged. Recognized physical canonical codes must also have the correct declared dimension; mismatches remain `422 INCOMPATIBLE_DIMENSION`.

A newly created mapping gets a stable UUID, `historicalUsed=false` and mapping version `0`; replacement retains the UUID and increments its version by one. Every successful new PUT advances the parent product revision exactly once, including a replacement with unchanged factor/flags. The immutable `Variant` identity stays at version `0`, and product child variants have no mapping enrichment. A mapping marked `historicalUsed` rejects replacement with `409 HISTORICAL_UNIT_IN_USE`; there is no marking API or inventory integration. Creating a 51st mapping returns `409 UNIT_MAPPING_LIMIT_REACHED`; replacement of an existing mapping at the limit remains allowed. Missing or foreign parent/variant/unit references return `404 NOT_FOUND`; an absent mapping is created by PUT, but cannot be previewed until explicitly installed. Failed commands leave no receipt, history, audit or outbox evidence.

PUT returns **200**, never 201, with `MutationResult(id=<parent product UUID>,version=<expected parent revision + 1>,status=DRAFT)`, the same parent ETag, `Cache-Control: no-store`, `Vary: Cookie` and **no Location**. Reload the collection for the mapping ID/revision and current editable parent revision. Receipts bind the parent identity/version and normalized input including both variant and unit IDs. An identical authorized same-key replay with the original parent `If-Match` preserves the original 200 result and ETag even after later parent/mapping changes; it does not increment either revision again. Decimal formatting differences such as `"6.00"` versus `"6"` and normalized reason whitespace/Unicode do not change intent. Both organization grants are rechecked on initial execution and replay.

### Exact conversion preview

`GET /variants/{id}/units/{unitId}/conversion?quantity=2` requires exactly one `quantity` query parameter and no others, including no `branchId`. Its untrimmed plain decimal grammar is `[0-9]{1,14}(\.[0-9]{1,6})?`, at most 21 characters; signs, exponents, whitespace, missing/empty/malformed values, duplicates and unknown parameters return `400 INVALID_QUERY`. A syntactically valid zero returns `422 INVALID_CONVERSION`, not a query error. Quantity must be positive and satisfy mapping-unit precision, integer-only whole packs, base precision and overflow limits through the existing exact `ConversionPolicy`; no rounding occurs. Missing/foreign mappings or resources return 404; inactive mapping/base units return `422 INACTIVE_UNIT`.

The closed `ConversionPreview` record is `variantId,productId,version,mappingId,mappingVersion,unitId,baseUnitId,quantity,baseFactor,baseQuantity`. `version` and ETag are the parent product revision; `mappingVersion` is the mapping revision. All three decimal values are canonical plain decimal **strings**, never JSON numbers or exponent notation. Both collection and preview use `REPEATABLE READ` for coherent parent, mapping rows and unit-master state, require organization `catalog.read` in a verified browser session, and return `Cache-Control: no-store`, `Vary: Cookie`. Preview writes no audit/history/outbox/receipt and establishes no sale, purchase or stock eligibility, regardless of draft flags.

The additive V11 mapping table uses tenant-qualified foreign keys, tenant/variant/unit uniqueness and `NUMERIC(24,8)`, with the historical marker initially false. It adds no mappings to existing variants and changes no variant identity schema.

## Persistent draft tracking policies

`GET /variants/{id}/tracking-policy` requires organization `catalog.read` and accepts **no query parameters**, including no `branchId`. It returns the closed `VariantTracking` record `variantId,productId,version,policy`. `version` and the strong quoted ETag are the **parent product revision**, not the immutable variant or policy revision. `policy` is explicitly null when none has been saved: no automatic default, insertion or backfill occurs, including no default near-expiry interval. `REPEATABLE READ` keeps the parent revision and policy consistent. The response is `200`, `Cache-Control: no-store`, `Vary: Cookie`; the read writes no history, audit, receipt or outbox evidence.

`PUT /variants/{id}/tracking-policy` creates or fully replaces the draft policy. It requires organization `catalog.manage` only, **not** `catalog.units.manage`, on initial execution and receipt replay. Send the **parent product** `If-Match` from the tracking read or product detail, plus the usual `Origin`, `X-CSRF-Token` and UUID `Idempotency-Key`; no query parameters are accepted.

```json
{"baseKind":"PIECE","trackingMode":"LOT","expiryRequired":true,"shelfLifeDays":365,"minimumRemainingDays":30,"nearExpiryDays":60,"variableWeight":false,"reason":"Reviewed draft lot and expiry policy"}
```

The closed `VariantTrackingInput` has exactly these eight fields:

| Field | Required input |
| --- | --- |
| `baseKind` | Nonnull `BaseKind`: `PIECE`, `PACK`, `MASS`, `VOLUME`, `LENGTH` |
| `trackingMode` | Nonnull `TrackingMode`: `NONE`, `LOT`, `SERIAL`, `LOT_AND_SERIAL` |
| `expiryRequired` | Explicit nonnull JSON boolean |
| `shelfLifeDays` | Optional, nullable JSON integer, positive when present, at most `2147483647`; omitted/null clears it |
| `minimumRemainingDays` | Required nonnull JSON integer, `0..2147483647` |
| `nearExpiryDays` | Required nonnull JSON integer, `0..2147483647`; no default |
| `variableWeight` | Explicit nonnull JSON boolean |
| `reason` | Required nonblank plain text, NFC-normalized/outer-Unicode-whitespace-trimmed, at most 500 UTF-16 code units |

Day values accept **JSON integer tokens only**: strings, floating-point tokens (even `1.0`), exponent tokens and coercion are not accepted. Booleans are not strings or numbers; enums accept exact case-sensitive names only, never numeric ordinals or ordinal strings. Invalid transport types/names and unknown fields return `400 INVALID_REQUEST`; `looseSale`, warranty fields, actual dates, `productType`, unit IDs and historical-use flags are not writable. The server obtains product type and base-unit semantics from tenant-local owner data, never caller assertions.

Both parent and variant must be `DRAFT`, otherwise `409 INVALID_PRODUCT_STATE`. The base unit must be active, otherwise `422 INACTIVE_UNIT`. The caller explicitly supplies `baseKind`: a `COUNT` base allows `PIECE` or `PACK`, never code-based guessing; `MASS`, `VOLUME` and `LENGTH` bases require the exact corresponding kind. Recognized physical canonical unit codes must have the correct declared dimension; a known-code dimension mismatch returns `422 INCOMPATIBLE_DIMENSION`. Incompatible kind/policy combinations return `422 INVALID_TRACKING_POLICY`.

The existing owner `TrackingPolicy` rules apply:

- Expiry-required implies `LOT` or `LOT_AND_SERIAL`.
- `NON_STOCK_SERVICE` requires `NONE`, no expiry, null shelf life, zero minimum/near-expiry days and `variableWeight=false`.
- Serial modes require `PIECE` with a nonfractional base unit.
- Variable weight requires `STOCKED_GOOD`, a `MASS` base, `fractionalAllowed=true` and precision greater than zero.
- Policy create/replace checks **all** persisted mappings, including disabled ones: serial modes require whole effective mapping-unit quantities (fractional units only with `wholePackOnly=true`) and integer factors; variable weight forbids fixed `COUNT` packs into mass. Mapping create/replace performs the same compatibility check against the saved policy. Incompatibility in either direction returns `422 INVALID_TRACKING_POLICY`.

Policy creation or replacement is blocked by `409 TRACKING_MIGRATION_REQUIRED` when the existing policy is `historicalUsed` **or any mapping for the variant is historically marked**, even if disabled. Historical marking, document integration and an approved migration executor remain unsupported; this command cannot reinterpret historical tracking.

The exact closed `TrackingSettings` projection is `id,variantId,baseKind,trackingMode,expiryRequired,shelfLifeDays,minimumRemainingDays,nearExpiryDays,variableWeight,historicalUsed,version`. IDs are UUIDs; `version` is a separate nonnegative long policy revision. New policies have a stable UUID, policy version `0` and server-set `historicalUsed=false`; replacement retains the UUID and advances policy version by one. Shelf life remains nullable. Every successful new command advances the **parent** product revision exactly once, even if settings are unchanged; immutable variant identity remains version `0`, and product child variants have no tracking/mapping enrichment. The additive V12 table is unique per tenant/variant, uses tenant-qualified foreign keys and numeric day checks, and inserts no defaults/backfill.

PUT always returns **200**, including first creation, with `MutationResult(id=<parent product UUID>,version=<expected parent revision + 1>,status=DRAFT)`, that parent ETag, `Cache-Control: no-store`, `Vary: Cookie` and **no Location**. Reload the tracking-policy read for policy ID/revision and the current parent revision. Receipts bind the parent identity/version and normalized input including the variant ID and normalized reason. An authorized same-key replay with the original parent `If-Match` preserves the original parent result and ETag after later changes, without another revision or evidence. Every new success atomically commits the policy, parent revision, bounded product history, audit, receipt and outbox; failure commits none of them.

## Metadata edits and retries

`PATCH /categories/{id}` requires `If-Match: "<version>"` and a body with a complete `name`, desired `parentId` (omitted/null means root) and nonblank `reason`.

`PATCH /products/{id}` replaces only these descriptive fields:

```json
{"names":{"en":"Updated drill"},"description":"Updated description","categoryId":"<category UUID>","manufacturerId":null,"brandId":null,"reason":"Reviewed correction"}
```

Names/category/reason are required; omitted description becomes empty, and omitted optional manufacturer/brand clears the link. This is a closed full replacement of descriptive fields, **not JSON Merge Patch**. Send the reviewed full metadata form, not a partial form relying on implicit preservation. SKU, type, lifecycle, unit mappings, tracking, tax, prices, costs, stock and compliance cannot be changed through this DTO. `PATCH` returns `200` with the resulting ETag/reference. Category path IDs include root through current category; reload detail for the current derived path. Moving a category serializes the tenant tree, rejects cycles and caps the entire affected subtree at depth 32.

For both metadata PATCHes, variant creation, mapping PUT and tracking-policy PUT, missing `If-Match` returns `428 PRECONDITION_REQUIRED`; wildcard/weak/multiple/unquoted/malformed tags return `400 INVALID_PRECONDITION`; stale revisions return `412 VERSION_CONFLICT` (the parent revision for variant creation and both PUTs). Preserve the form for reviewed reload/retry, never silently overwrite with the newer ETag. `409 SKU_CONFLICT`/`CODE_CONFLICT` disclose no conflicting IDs; `422 CATEGORY_CYCLE`, `CATEGORY_DEPTH_EXCEEDED` and `BRAND_MANUFACTURER_MISMATCH` leave no receipt/evidence. Variant creation additionally returns `409 VARIANT_COMBINATION_CONFLICT` for duplicate canonical attributes (including a second `{}`), `409 VARIANT_LIMIT_REACHED` beyond 200 children, `409 INVALID_PRODUCT_STATE` for a non-draft parent, `422 INVALID_VARIANT_ATTRIBUTES` for invalid/missing/null attributes, and `422 INACTIVE_BASE_UNIT` for an inactive tenant-local unit. Both PUTs also return `409 INVALID_PRODUCT_STATE` unless parent and variant are DRAFT. Tracking-policy conflicts/validation and mapping-policy compatibility are described above. Nonexistent/cross-tenant product/variant/unit references remain `404 NOT_FOUND`, duplicate product/variant SKUs remain `409 SKU_CONFLICT`, and unknown body fields return `400 INVALID_REQUEST`. Failed commands commit no receipt/evidence.

Receipts bind tenant/operation/key to actor, organization scope, source identity/version and canonical normalized input. An identical authorized retry returns the **original** ID/version/status and ETag, even if the resource has subsequently changed. It is not the current detail representation. Changed input, actor or source revision returns `409 IDEMPOTENCY_PAYLOAD_MISMATCH`; changes in JSON map order do not create a new intent. Replay rechecks current grants, not cached session capabilities. New keys do not bypass SKU/version constraints.

For variant creation, an authorized same-key replay with the original body and original **parent** `If-Match` returns the same `201`, variant ID/version `0`/`DRAFT`, `/api/v1/catalog/variants/{id}` Location and `ETag: "0"`, even after the parent changes. It neither creates another child nor advances the parent again. Do not substitute the current parent ETag when recovering the original intent.

On timeout or `503 CATALOG_UNAVAILABLE`, do not assume failure or create a fresh key. Retain the original body, key and precondition; explicitly replay that original intent while still authorized, then reload detail. This implements local atomic receipts only: no `Operation-Id` registration, pending-operation list/detail or external side-effect recovery exists. A changed key is a changed intent, not a recovery action.

## Reads, history and evidence

`GET /manufacturers`, `/brands`, `/categories`, `/units` return `items,nextCursor,asOf,completeness`. Allowed filters are `q` (up to 128, case-insensitive literal display-label substring), `active`, `limit` (default 50, 1..200), `cursor`; category alone adds `parentId`. Without parent, categories return roots; with parent, only direct children. This bounded administrative substring lookup is not POS product search/ranking. SQL wildcard characters are literal input. Unknown, duplicate and inapplicable query parameters fail instead of being silently ignored.

Each master has `GET /<collection>/{id}` plus `GET /<collection>/{id}/history`; products have detail/history but **no installed collection GET/search**. `GET /variants/{id}` returns the immutable `Variant` projection, strong `ETag: "0"`, `Cache-Control: no-store` and `Vary: Cookie`, requiring `catalog.read`; it accepts no query parameters, even `branchId`. Product detail contains the complete `List<Variant>` ordered by creation time ascending then UUID ascending, at most 200, never truncated and without unit-mapping or tracking-policy enrichment. It uses `REPEATABLE READ` so the parent revision/strong quoted ETag and child list match. Mapping and tracking-policy writes advance that parent revision without changing the child identities. Other detail reads also use strong quoted ETags.

History pages support only limit/cursor and return actor reference, timestamp, action, reason, before/after changed fields and versions. Variant creation adds one **parent product** `UPDATED` revision event with exactly the change fields `version` and `variantAdded`; the latter has null `before` and the immutable new `Variant` projection as `after`, with system `safeReason` `Draft variant created`. Descriptive product metadata history omits nested variants, so it does not grow with child count. There is no new variant history route. History includes only the allowed administrative metadata owned by this workspace, not an audit investigation feed or owner-profile access.

Mapping PUT adds one bounded **parent product** `UPDATED` event with exactly `version` and `unitMapping`: `before` is null for a new mapping or the previous `VariantUnit` projection for replacement; `after` is the new projection. `safeReason` is the caller's normalized reason. No variant or mapping arrays are captured in these product-history changes, and no variant history route is introduced. Preview and collection reads create no evidence.

Tracking-policy PUT adds one bounded **parent product** `UPDATED` event with exactly `version` and `trackingPolicy`: `before` is null for first creation or the previous `TrackingSettings` projection; `after` is the new projection. `safeReason` is the caller's normalized reason. No arrays or standalone policy history route are introduced; use product history with the usual history grants. Tracking-policy reads create no evidence.

Cursors authenticate tenant/user/epoch/filter/limit/resource and bind a 30-minute insertion cutoff and unique `(time,id)` keyset position. Modified/expired/restarted-process/rebound tokens return `400 INVALID_CURSOR`; restart without a cursor. Cursors are in-memory-key navigation hints, not reusable authorization. Rows created after the cutoff are excluded, but master/history pages remain live `READ COMMITTED` reads and do not freeze metadata/filter membership/paths across pages. The coherent product detail read does not make paginated reads snapshots. Deduplicate by ID and reload after edits or scope changes. `COMPLETE` means no failed enrichment or intentional partial fetch, not a database snapshot guarantee. Every response is non-cacheable; catalog controller responses vary by cookie, while browser-filter problems do not emit `Vary`.

Each command commits catalog data, immutable-version `catalog_change` before/after fields, global tenant audit sequencing, a reference-only `CATALOG_CHANGED` outbox event and its receipt in one transaction. Failure anywhere rolls everything back. Catalog claims and context-selection claims are separated by event type; workers still use leased, at-least-once delivery and fenced acknowledgement. No worker, external consumer or audit backfill is enabled. PostgreSQL protects history against update/delete/truncate, validates actor membership at insertion and binds audit targets to an existing same-tenant/actor/correlation change. Historical evidence retains durable actor identity without pinning live business membership: removing membership revokes authority and leaves existing evidence intact. These are not tamper-evidence against a database superuser.

## Limits and verification

The partial `/app/catalog` workspace now also supports direct-ID master details, category name/parent replacement with a reason and strong ETag, and cursor-paginated history for manufacturers, brands, categories, and units. Product create/edit forms provide bounded inline category, manufacturer, and brand selection with explicit search, server cursors, visible IDs, independent current-reference details, and retained manual UUID entry; variant creation also has bounded base-unit selection, while mapping-unit selection remains subsequent frontend work. Product brand selection uses the supplemental manufacturer-compatible query, preserves current IDs and warns about mismatches in the opened picker; backend linked-brand consistency remains authoritative. Master history requires both live `catalog.read` and `catalog.history.read`; category cycle/depth decisions and all command authorization remain backend-enforced.

Frontend refresh is scoped to active verified-session catalog queries. Cross-tab messages are constant, versioned invalidation hints with no catalog/session payload and cause no automatic refetch or write; explicit refresh retains form values and ETags, while a reviewed reload replaces form baselines only after all active reads succeed. Confirmed command success is kept distinct from follow-up read failure so committed commands are never offered for replay because a refresh failed.

Draft variant identity creation/read, persistent fixed draft unit mappings, exact conversion preview and persistent draft tracking-policy administration are installed. The partial `/app/catalog` frontend covers bounded master browsing/creation, direct-ID product/variant workflows, draft metadata and variant creation, unit mapping/tracking forms, server conversion previews and product history. Product creation and metadata edits accept English-only, Urdu-only, or bilingual names; details render each available locale separately, with Urdu direction and LTR-isolated identifiers. Urdu handling is confined to product names: labels remain English and this is not application-wide localization or full RTL acceptance. The broader design remains planned: product collection/search, variant identity edits/lifecycle/history, actual-weight capture adapters, persistent pricing, lifecycle activation, compliance approval, stock/document posting, actual lot/serial identities and dates, historical marking/migration execution, import/export, archive commands, master updates other than category and durable operation registration. Tracking configuration does not install stock, lot/serial identity or actual-weight capture adapters; shelf life is advisory and never generates actual expiry dates. Fixed mapping administration/preview is not the full unit/trading design. Requests to uninstalled routes remain denied. Draft data and sale/purchase flags are not authority to sell, purchase or move stock. Rate limits, general field registries, reviewed permission-administration APIs, database privilege separation, race-proof authorization-revocation ordering and isolated reconciled restore remain release gates.

Fast tests use real application services, live grant storage, shared Flyway migrations and test-only H2; browser tests use real cookie/session CSRF checks. They do not establish PostgreSQL trigger/locking correctness. `PostgreSqlCatalogWorkspaceIT` adds real PostgreSQL 17.6 concurrency, upgrade, FK and trigger scenarios under mandatory Testcontainers, alongside the existing foundation suites. Run `mvn '-pl' 'backend' 'verify'` with Java 25, working Maven repository access and Docker/Linux containers. Missing Docker is a failure, not a skipped acceptance or H2 fallback.

Maintained English, Urdu and Roman Urdu product search aliases are installed for draft catalog exact/prefix discovery, with a full-list editor, parent ETags and atomic command evidence. See [search aliases](catalog-search-aliases.md).

Manufacturer and brand name corrections extend the installed workspace through two supplemental PATCH routes. Codes, status and relationships are preserved. See [master name corrections](catalog-master-names.md).

Draft variant descriptive details now support manufacturer part numbers, supplied country of origin and multiline storage notes through scoped GET/PUT, a reasoned parent-version command and an on-demand editor. Explicit empty strings clear fields; identifiers, conversions, tracking and trading status are preserved. V21 adds tenant-qualified current detail storage; all changes commit with history/audit/outbox/receipts. Origin is supplied text, not verification or compliance approval. See [variant descriptive details](catalog-variant-details.md).

Draft pack hierarchy is installed with at most 50 unit relationships, exact saved-factor validation, cycle/duplicate checks, parent revisions, both live manage grants and atomic history/audit/outbox/receipts. Unit-factor edits revalidate the saved graph; variable-weight tracking and historical relationship changes are guarded. The on-demand editor preserves independent reviewed baselines and uncertain request identities. V22 adds current tenant-qualified edges. This is configuration, not inventory unpack/repack or trading authority. See [pack hierarchy](catalog-pack-hierarchy.md).

Draft catalog discovery now includes literal case-sensitive exact/prefix manufacturer part-number matches. Leading zeros and punctuation are preserved, duplicate parts remain separate variant candidates, and pagination binds the literal query independently from name/SKU normalization. V23 adds a PostgreSQL lookup index without rewriting metadata or evidence. See [part-number search](catalog-part-number-search.md).

Catalog product/master history now expands recorded before/after values, revisions, reason, timestamp and actor reference. Review uses existing authorized history pages, adds no profile lookup or write, preserves dirty forms/ETags and hides cached values during refetch/offline/error/access loss. Explicit retry and invalid-cursor restart are available. See [recorded-change review](catalog-history-review.md).
