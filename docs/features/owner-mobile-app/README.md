# Owner mobile app

> **Core-first delivery priority (8 December 2026):** E1 after operational owners; reuse scoped core APIs. See the [approved execution roadmap](../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

## Scope and boundaries
Offer store owners a read-focused, multi-store view of sales, cash position, stock alerts and approvals backed by ERP APIs. This is not a second checkout or ledger: the server remains authoritative for totals, authorization and mutations. Define a capability-based approval endpoint only for workflows explicitly supported by the ERP; no direct database access from the app.

## Workflows
1. Sign in with account credentials and a second factor where enabled; select an authorized business/store and time range. Show last successful refresh and whether displayed data is stale.
2. Fetch summary cards and drill down to source sales, returns, expenses or stock movements with pagination and filters. Values reflect the selected store timezone and currency (PKR), with refunds and discounts presented separately.
3. Open an alert, review its underlying record, and, if permitted, approve or reject with a reason. Submit an idempotency key and refresh the server-side status; conflicting or expired approvals require a fresh review.
4. On logout, session expiry or device revocation, clear cached sensitive data and stop notification delivery for that device.

## Data and business rules
API contracts include tenant ID, store ID, timestamp with timezone, reporting interval, exact decimal amount, aggregation definition, source record ID, cursor, generated-at timestamp and data-as-of timestamp. The initial browser workspace holds private cards in memory only, with no offline approvals or persisted financial snapshots. A future approved native cache must be minimal, encrypted and time-limited; never cache passwords or full payment credentials. Aggregates must reconcile against the ERP reporting source and exclude voided transactions according to the same accounting rule used on the server. Notifications are hints, not evidence of a completed approval. Limit date ranges and paginate large reports.

## Edge cases, permissions and acceptance
Handle poor connectivity, duplicate taps, delayed sync, invalidated sessions, reassigned stores and clock/timezone changes. Never show another tenant's data; revoke access immediately on server even if a cached screen remains visible. Owners see only assigned businesses; delegated managers receive only explicitly granted report and approval scopes. Require reauthentication for sensitive actions as policy dictates and audit approval decisions. Acceptance: numbers reconcile for a specified store and period; stale/offline data is labelled; cross-tenant requests are denied; duplicate approval submissions produce one decision; revocation prevents subsequent access and clears local sensitive cache.

## Accepted review closure requirements
- Reload preferences with `GET /api/v1/owner/preferences` and optional devices with list/detail reads, preserving version/ETag and excluding push secrets; see [platform read DTOs](../../design/contracts/platform-reads.md#owner-mobile-reads). Optional enrollment does not imply native push support in responsive web.
- Use [browser session](../../design/contracts/browser-session.md) under `/api/v1/browser` for csrf/login/context, step-up challenges/verify, logout/rotate/context-switch: opaque same-origin `Secure`, `HttpOnly` cookie, tokens server-only. `/owner/context` adds authorized owner capabilities; it is not authentication authority.
- Apply [operation recovery](../../design/contracts/operation-recovery.md): register `POST /operations {operationType,sourceType,sourceId,sourceVersion,branchId}`, then send `Operation-Id` and `Idempotency-Key`. Current-scope `GET /operations`/`GET /operations/{id}` recovers PREPARED/RUNNING/SUCCEEDED/FAILED/RECONCILING/CANCELLED state after reload; local decision/receipt commits atomically and unknown external work never retries with a new key.
- Acceptance: lose the approval response before its decision ID is known, reload and recover one domain decision; revoke/switch context and deny former scope, including operation results. Preferences and device status reload without exposing credentials; projected approval hints cannot override stale domain versions.
- [Read models](../../design/contracts/read-models.md) governs coverage; [pilot acceptance](../../design/pilot-acceptance.md) requires evidence before sign-off. This is accepted design, not implemented APIs or completed runtime acceptance.