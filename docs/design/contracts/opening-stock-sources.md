# Opening-stock source capture and independent review

Source/review added on 10 December 2026; current verification and its posting continuation are recorded in [implementation status](../../implementation-status.md). This is a bounded C1 increment, not completed inventory or POS. [OpenAPI](opening-stock-sources.openapi.json), [inventory requirements](../../features/inventory-management/README.md) and the [core-first roadmap](../../core-first-roadmap.md) govern continuation.

## Installed scope

One immutable positive base-unit line per opening source, followed by one immutable independent review. There is no source-edit, cancel or accounting command. The subsequent [posting contract](opening-stock-posting.md) adds a separate stock-post command. Proposal returns `AWAITING_APPROVAL`, revision 0. Review returns `APPROVED_PENDING_POSTING`, revision 1. The source and review remain separate; a review does not rewrite its source. After the separate posting command, detail includes a posting reference and reports `POSTED`, revision 2. Different keys can intentionally create different sources; evidence references are human reconciliation references, not deduplication identities.

| Route | Live branch permission | Result |
| --- | --- | --- |
| `POST /api/v1/inventory/openings` | `inventory.adjust.post` | Original source ID, revision 0, `201`, `Location` |
| `GET /api/v1/inventory/openings/{id}` | `inventory.read` and `inventory.cost.read` | Source and nullable review in one read snapshot |
| `POST /api/v1/inventory/openings/{id}/approve` | `inventory.adjust.approve` and `inventory.cost.read` | Original source ID, revision 1 |

All routes use verified browser identity and selected branch; unsafe routes use the installed session CSRF and Origin boundary. No query parameters or tenant/branch payload selectors. Cross-scope IDs return `404` after permission checks. Cost-bearing detail is denied completely without the separate cost grant; no generic inventory quantity read leaks source values. Commands return references without cost fields. Responses are `no-store`, `Vary: Cookie`, with strong revision ETags. New permissions are registered without user/demo grants. Separate posting requires its full permission set, the original independent approver and an explicit cumulative opening ceiling; no production acceptance is implied.

## Capture rules

Input: `locationId`, `variantId`, `baseQuantity`, `totalCostPkr`, `evidenceReference`, `reason`. Quantity and total cost must be JSON decimal **strings**: no exponent, sign, whitespace, implicit numeric coercion or rounding. Up to 14 integer digits; quantity up to six fraction digits, cost up to eight. Quantity must be positive and satisfy current base-unit precision/fractional rules. Cost must be explicit and nonnegative; zero is a confirmed zero value, while omission is invalid. Values are normalized exact decimals on read/recovery. Evidence reference is nonblank and at most 200 characters; reasons at most 500; control characters are rejected.

Only branch-owned `SELLABLE` or `QUARANTINE` locations are supported; `TRANSIT` is rejected. The catalog owner's application port validates a stocked good with an active base unit and an explicitly configured `NONE` tracking policy, without expiry or variable weight. Missing policy, lot/serial, expiry and variable weight fail closed. Draft catalog identities are allowed for opening preparation; this confers no activation or selling eligibility. No conversion selection is accepted: original unit is the captured base unit and factor is exactly 1.

Persist variant/product/base-unit identities, product/unit/tracking revisions, tracking policy ID and base kind. The settings owner's internal port captures the configured region ID/version and IANA timezone. Server capture time determines the stored branch-local business date; backdating is not supported. Inventory does not edit catalog or settings tables.

## Review and recovery

Review body: nonblank `reason`. Require exactly one strong `If-Match: "0"`; absent header is `428`, malformed header is `400`, other revision is `412`. Approver must differ from the proposer even if the proposer has both grants. Re-read current catalog capture inside the tenant command mutex and reject any captured revision change, ineligible unit or unsupported policy. A second key cannot approve the same source twice (`409 OPENING_ALREADY_APPROVED`).

Both commands require one UUID `Idempotency-Key`. The existing local command owner serializes per tenant and binds operation, actor, branch, source, expected revision and normalized payload. Replay checks live permissions again and returns the original reference/status even after later review. Conflicting payload/identity is `409`. For approval replay retain the original `If-Match: "0"`. Source/review, audit reference, pending outbox reference and command receipt commit in the same transaction; any failure rolls them all back. Retry an unknown outcome with the original key and payload. Full durable `Operation-Id` registration/discovery is still pending and is not claimed by this API.

`V27` adds portable source/review tables, scoped FKs, unique review-per-source and evidence allowlists. PostgreSQL `V28` adds immutable update/delete/truncate guards, actor membership, source capture/date/location consistency, independent review and audit target guards. Existing migrations are preserved. Approval/review events are stored in the existing reference-only branch evidence envelope; **no delivery worker claims these event types yet** and they must never be consumed as instructions to repost stock.

## Verification and continuation

The original nine shared source/review scenarios and four MVC transport scenarios are included in the current backend verification. Five PostgreSQL-specific source/review scenarios cover real constraints, concurrency and populated upgrade. A fixture organization-scope grant and isolated-schema JDBC URL were corrected when the previously deferred tests first ran; application authorization was preserved. See [implementation status](../../implementation-status.md) for final actual results.

[Opening posting](opening-stock-posting.md) now owns immutable movements, source provenance, balances, branch/variant cost pools/events and catalog history pins in one source-unique transaction. Source capture/review remain separate, preserve their original-key results after posting and never mutate stock by themselves. Current scope is explicitly untracked base units and known exact PKR cost; no activation, sale eligibility, GL, tracked opening, operator UI, full Operation-Id discovery or downstream delivery is claimed.
