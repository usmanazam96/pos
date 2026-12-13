# Operational branch setup — first C1 backend increment

The separate [reviewed branch context](branch-context.md) now captures this immutable timezone owner alongside explicit jurisdiction and PKR/2. It does not replace the timezone writer, alter posted stock values or authorize tax/compliance/catalog activation.


Verified on 9 December: final Maven verify passes 872 backend regression tests plus 13 PostgreSQL setup integration tests and backend packaging. Frontend build also passes; inherited frontend checks pass across the 361-test full/corrected-focused run. See [exact results](../../implementation-status.md). Full C1/stock posting, UI and production acceptance remain pending.

This installs two prerequisites for inventory posting: initial owner-backed branch timezone configuration and branch-owned stock locations. It does **not** install opening-stock adjustments, movements/balances, approvals, costs, catalog activation, checkout or a new UI. Those remain C1/C2 work. [Installed OpenAPI](operational-branch-setup.openapi.json) describes the five routes.

## Region policy

`POST /api/v1/settings/branch-region` accepts only `timezone` and `reason`; `GET` reads the selected branch's configured record. Tenant, branch and actor come from verified browser context, never input/query selectors. The initial timezone must be an available IANA `ZoneId` such as `Asia/Karachi` or `UTC`; numeric offsets, unknown IDs, blanks and control-bearing/overlong reasons are rejected.

Only one initial record per tenant/branch is supported. No default timezone or production policy is invented. The record includes immutable ID, branch, timezone, recorded reason/actor, version 0 and creation instant. A new-key attempt to reconfigure returns `BRANCH_REGION_ALREADY_CONFIGURED`; timezone changes need a future owner workflow with effective-date/posted-date guards. There is no generic settings key/value writer.

## Inventory locations

`POST /api/v1/inventory/locations` accepts `code`, `name`, `type` and `reason`. Code is uppercase ASCII `[A-Z0-9][A-Z0-9_-]{0,39}`, unique per tenant/branch. Name is required, at most 200 characters; reason is required, at most 500, without control characters. Types are `SELLABLE`, `QUARANTINE` or `TRANSIT`. These are configuration categories, not proof of stock/sale eligibility. Branch region configuration is required first.

`GET /api/v1/inventory/locations` returns at most 100 records in code/ID order; creation is capped at 100 per branch under the existing tenant command mutex. `GET /api/v1/inventory/locations/{id}` independently scopes the record to the active tenant/branch. Foreign-scope IDs return not found after authorization. Location records are initial version 0; rename/deactivate/delete and operational balance guards are not installed. PostgreSQL rejects mutation/truncation of both new record types until a safe lifecycle extension is implemented.

## Authorization, evidence and recovery

Every route is registered behind verified browser/session boundaries; unsafe requests use the existing Origin/CSRF handling. All queries and unknown JSON properties are rejected. Responses are no-store and vary by cookie. Reads require `settings.read` or `inventory.read`; writes require `settings.regional.manage` (`settings` / `REGIONAL_MANAGE`) or `inventory.locations.manage` (`inventory` / `LOCATIONS_MANAGE`). A selected branch, current enabled identity, authorization epoch, membership and live scoped role grant are required. Permission definitions are registered without granting them to any user or demo role.

Write commands require one UUID `Idempotency-Key`. Owner-normalized, versioned payload hashes and tenant/branch/actor/source are bound to the existing local command receipt. Replay reauthorizes and recovers the original immutable record; changed input with the same key is a conflict. Records, setup audit evidence, reference-only outbox events and receipt commit in the same transaction. Audit/outbox failure rolls everything back. No external side effects occur in the transaction. This remains the local-command foundation, not a claim that the full durable `Operation-Id` registration/discovery contract is installed.

The closed evidence types are `BRANCH_REGION_CONFIGURED` → `BRANCH_REGION` and `INVENTORY_LOCATION_CREATED` → `INVENTORY_LOCATION`. They share the tenant audit sequence and source-derived outbox envelope. The existing dispatch claim methods do not consume these new event types; no worker or downstream stock action is implied. PostgreSQL additionally enforces tenant-qualified branch/region references, setup actor membership at insertion and matching audit target/actor/branch references. Historical evidence is not removed when membership is revoked.

## Migrations and scope of verification

V25 adds both tables, constraints, event allowlists and four permission definitions. PostgreSQL V26 adds immutability, code shape and actor/audit-target triggers. Existing V1–V24 migrations are unchanged. H2 validates portable migrations; PostgreSQL tests exercise populated V24 upgrade, same/different-key races, immutable records, tenant/actor constraints and outbox-failure rollback. HTTP tests cover strict input, key/query rejection, no-store/ETag/read-back and sanitized errors. Current executed outcomes are maintained in implementation status; this contract does not establish full C1 or production acceptance.

Next: approved opening-stock source documents, independent approver rules, exact base-unit/cost capture, stock/cost pools and immutable posting/read-back, using the saved timezone and location owners. Unsupported tracking/financial policies must fail closed rather than being inferred from these setup records.
