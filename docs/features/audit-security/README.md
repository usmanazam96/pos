# Audit and security

> **Core-first delivery priority (8 December 2026):** Every core boundary and C6 operational evidence; continuous mandatory controls. See the [approved execution roadmap](../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

## Scope and boundaries
Define a shared authorization and audit contract for retail ERP operations across stores, tills and integrations. Enforcement belongs at the server/API layer even when the UI hides actions. Audit records support investigation; they do not replace financial ledger entries or provider logs.

## Workflows
1. Admin assigns a user role and allowed tenant/store scopes; any role change takes effect at the next server authorization check and is itself audited.
2. Each sensitive operation authenticates the actor, checks action and record scope, then commits the business change and its audit event together or via a durable outbox. Denied attempts generate security events without exposing protected data.
3. Authorized reviewers search events by store, actor, action, record and date; export is gated, time-limited and audited. Security operations review unusual login and privilege patterns.

## Data and business rules
Capture immutable event ID, occurred-at UTC, tenant/store, actor type and ID, role/scope, action, target type and ID, outcome, reason, correlation/request ID and safe before/after change summary. Include source channel, device/session reference and approval reference when applicable. Avoid passwords, tokens, payment secrets, raw customer identifiers or unredacted payload dumps. Define retention, tamper-evidence and legal-hold policy with legal/security owners; do not silently edit or delete history. Use least-privilege role/action matrices for cashier, supervisor, store admin, owner and service account; deny by default and isolate tenants at query level.

## Edge cases, permissions and acceptance
Cover shared terminals, service-account key rotation, failed login throttling, expired sessions, privilege changes during open sessions, clock skew and delayed event delivery. A correlation ID ties asynchronous actions to the initiating request; retries keep event identity or record distinct attempts without duplicate business changes. Only designated auditors may view/export logs; ordinary users see only their permitted operational history. Acceptance: cross-store/cross-tenant reads and writes fail; a sale void, price override, role change and failed access each leave searchable attributed events; log write failures cannot silently allow protected mutations; secrets never appear in audit exports.

## Accepted review closure requirements
- Provide scoped `GET /api/v1/audit/integrity`, hold list/detail and versioned `POST /audit/holds/{id}/releases {approvalRef,reason}` per [platform reads](../../design/contracts/platform-reads.md#audit-integrity-and-holds). Integrity states VERIFIED/DEGRADED/FAILED/UNKNOWN apply to an explicit checked range, not all history; missing or unsafe-to-disclose proof cannot be labeled verified.
- Hold release requires a distinct grant, current approval and ETag. Preserve authorized scope, immutable placement/release evidence and reason; release neither deletes audit history nor triggers immediate purge.
- [Browser session](../../design/contracts/browser-session.md) owns `/api/v1/browser` csrf/login/context, step-up challenges/verify, logout/rotate/context-switch. The browser receives an opaque same-origin `Secure`, `HttpOnly` cookie; access/refresh tokens stay server-only. Token-returning `/security/sessions` is a trusted server/native boundary, never the browser login API.
- [Operation recovery](../../design/contracts/operation-recovery.md) registers durable operations before admin/domain commands, carries `Operation-Id` and `Idempotency-Key`, and rechecks live scope on list/detail recovery. Receipt/local mutation/audit/outbox commit atomically; unknown external work remains RECONCILING without new-key retry. Authentication secrets/challenges are not generic replay receipts.
- Acceptance: reload holds/integrity, reject stale or unapproved release, deny revoked reads/results, and recover a lost hold/export response once. Browser login/rotation never exposes token bodies, and expired one-use step-up proof cannot replay. [Read models](../../design/contracts/read-models.md) and [pilot acceptance](../../design/pilot-acceptance.md) define shared evidence gates; this is accepted design, not implemented runtime behavior.