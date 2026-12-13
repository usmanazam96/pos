# Manufacturer, brand and unit name corrections

Installed extension to the [catalog workspace](catalog-workspace.md): `PATCH /api/v1/catalog/manufacturers/{id}` and `PATCH /api/v1/catalog/brands/{id}`. See the [OpenAPI contract](catalog-master-names.openapi.json).

## Unit display names

`PATCH /api/v1/catalog/units/{id}/name` accepts the closed `{name,reason}` string input and requires both live organization `catalog.manage` and `catalog.units.manage`, including replay. It shares the session, Origin/CSRF, Idempotency-Key, strong master If-Match, normalization, length limits, response and atomic evidence rules below. Unknown fields (including code, dimension, precision and fractional policy) and query parameters are rejected.

V24 adds nullable `catalog_unit.display_name`, with a nonblank/200-character database constraint. Existing rows and new unit creation retain null; reads return the immutable code as `names.en` until a name is explicitly saved. There is no rewrite/backfill, synthetic revision or historical evidence for this fallback. Unit lists match literal escaped substrings of either code or display name; existing active filtering, bounded cursor pagination and tenant scope remain. There is no new search index or representative-load claim.

Corrections affect display name, unit revision and timestamp only, including for inactive or historically used units. They preserve code, dimension, quantity precision, fractional policy, status, product/variant identity and revisions, saved mapping factors, barcode captures and historical snapshots. They do not change conversion arithmetic or posting authority. Name corrections and status changes compete on the same reviewed unit revision. History records before/after names with all other unit semantics preserved.

The existing master name editor is available for units only with catalog read and both manage hints. It displays immutable unit semantics separately, protects dirty values/ETags across background reads, and retains the original command on an uncertain response. Unit creation still accepts code and semantics only; set a display name afterward. Master pickers consume existing `names.en` reads; there is no new grant or creation default.

## Manufacturer and brand names

Both require verified business context, live organization `catalog.manage`, exact Origin, current CSRF token, UUID Idempotency-Key and the reviewed master If-Match. Tenant/actor authority comes from the verified session. Unknown fields, non-string text and all query parameters are rejected. Responses are 200 `{id,version,status:"READY"}`, with the original resulting strong master ETag, no-store and Vary: Cookie. READY describes an administrative master, including an inactive one; it does not activate products. Existing master detail/list/history reads remain unchanged.

Manufacturer input is exactly `{legalName,displayName,reason}`; brand input is exactly `{name,reason}`. All fields are required. Names use the existing catalog Unicode NFC, outer-whitespace trimming and control-character validation, with a maximum of 200 UTF-16 code units; reason has the same rules and a maximum of 500. Empty/null values are invalid. Duplicate display names remain allowed. A complete reviewed replacement can retain the same names with a new reason; it still advances the revision and records evidence, consistent with existing metadata replacement behavior.

Only names, revision and updated timestamp change. Manufacturer codes are immutable. Active/inactive status, brand manufacturer links, product classifications, product names/revisions, identifiers, unit semantics and historical snapshots are preserved. Both active and inactive masters can receive name corrections. Changing a brand's manufacturer association is outside this command: it would require reviewing affected product relationships. Use the separate status command to change status.

The command serializes through the existing tenant command mutex and checks the current master revision. Name changes compete with status changes on the same revision; one wins and the other returns 412 VERSION_CONFLICT. Full before/after master history, audit, outbox and command receipt commit atomically with the correction. Evidence failure rolls everything back and permits same-key recovery. An authorized same-key replay returns the original result even after later changes; changed input conflicts. Revoked manage permission also blocks replay. Foreign master IDs return 404 NOT_FOUND. Existing catalog problem envelopes and error codes apply.

The master workspace offers the editor only to managers for manufacturer and brand details. It freezes the reviewed ETag across background reads, validates names/reason, confirms discarding dirty edits when changing master selection/type or explicitly reloading, and preserves input on stale or failed writes. Unknown outcomes retain the exact request and command key for retry. Accepted-write/follow-up-read failures are distinct from unknown writes. Unverified reads disable editing; scope changes dispose protected form state and late responses cannot trigger follow-up reads after unmount.

No migration or new permission is required. Manufacturer legal names are catalog metadata; these commands do not modify merchant identity, supplier accounts, issued documents or compliance approvals.

The command emits the existing CATALOG_CHANGED outbox evidence. Sourcing review consumption/dispatch remains a future owner integration; no sourcing coverage or approval record is fabricated.
