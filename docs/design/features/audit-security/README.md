# Audit and security — backend design

> **Core-first delivery priority (8 December 2026):** Every core boundary and C6 operational evidence; continuous mandatory controls. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

## Purpose and architecture
- Proposed shared enforcement design; see [requirements](../../../features/audit-security/README.md) and [shared architecture](../../architecture.md).
- Runtime follows the shared architecture baseline for Java and Spring versions; Spring Boot modular monolith, PostgreSQL and Flyway; security is an enforcement module, not a replacement financial ledger.
- Authentication establishes a verified tenant membership; request body/query/header tenant identifiers never grant access or override that context.
- Online-first authorization checks current server state; an offline client screen or previously issued token is not evidence of continuing privileges.
- Business numeric types remain money `numeric(19,2)`, quantity `numeric(20,6)` and unit-price intermediate `numeric(24,8)`; safe audit deltas preserve exact decimal strings.

## Components and module contracts
- `security.api.SessionController`, `RoleAssignmentController` and `AuditQueryController` separate session management, administration and investigator reads.
- `VerifiedIdentityResolver` validates issuer/audience/signature/expiry and resolves a tenant-scoped session; it never trusts unsigned client claims.
- `AuthorizationService.require(action, tenantId, branchId, recordScope)` enforces current memberships, role grants, service-account restrictions and step-up requirements.
- `AuthorizationEpochService` exposes live per-principal/tenant revocation versions; checks are authoritative, not eventual-only cache invalidation.
- `SecurityPolicyRegistry` defines approved action names and capability grants; unknown actions, scope gaps and ambiguous membership deny by default.
- `AuditRecorder.append(change, actorContext)` accepts an explicit safe field allowlist and participates in the caller's DB transaction.
- `SecurityAttemptRecorder` persists denied/authentication attempts independently of business success without permitting unaudited protected writes.
- `AuditExportService` produces scope-limited encrypted exports; `AuditIntegrityWorker` signs ordered segment digests to an independent restricted store.
- `ApprovalEvidencePort` validates named domain approvals; security does not create a generic route to edit arbitrary posted records.
- Domain modules own record-level policy details, but must call the shared enforcement contract before reads and inside sensitive mutation boundaries.

## Storage, isolation and indexes
- All application records use UUID `tenant_id`; branch-scoped records include `branch_id`, with composite tenant/branch references and explicit scoped queries.
- `security_membership(id, tenant_id, user_id, state, authorization_epoch, version)`; unique `(tenant_id,user_id)`.
- `security_role(id, tenant_id, code, description, version)` and `security_role_action(id, tenant_id, role_id, action)`; unique role code and role/action within tenant.
- `security_assignment(id, tenant_id, membership_id, role_id, branch_id, all_branches, valid_from, valid_to, version)`; check explicit all-branch flag versus branch binding.
- Partial unique active assignment indexes distinguish tenant-wide grants from branch grants; changing grants locks the membership and increments its epoch.
- `security_session(id, tenant_id, membership_id, device_ref, refresh_hash, mfa_at, expires_at, revoked_at, authorization_epoch, version)`; unique tenant/refresh hash.
- Refresh tokens are random and stored hashed; access tokens contain session reference, never reusable password or payment material.
- `security_service_account(id, tenant_id, principal_ref, credential_ref, scope_set, rotated_at, revoked_at, version)`; no plaintext API secret column.
- `audit_event(id, tenant_id, branch_id, sequence_no, occurred_at, ingested_at, actor_type, actor_id, role_scope_snapshot, action, target_type, target_id, outcome)`.
- Audit fields also include `reason_code, safe_change_json, correlation_id, request_id, channel, session_ref, device_ref, approval_ref, schema_version, source_event_id`.
- Unique `(tenant_id,id)` and `(tenant_id,sequence_no)`; index `(tenant_id,branch_id,occurred_at DESC,id)` for branch review.
- Additional bounded indexes `(tenant_id,actor_id,occurred_at)` and `(tenant_id,target_type,target_id,sequence_no)` support investigations without indexing sensitive JSON.
- `audit_segment(id, tenant_id, first_sequence, last_sequence, digest, previous_digest, signing_key_ref, sealed_at, anchor_ref)`; segments never overlap within tenant.
- `audit_export(id, tenant_id, requested_by, scope_digest, filter_json, state, expires_at, artifact_ref, version)`; index `(tenant_id,state,expires_at)`.
- `audit_hold(id, tenant_id, range_from, range_to, reason_ref, released_at)` blocks retention deletion; legal/security owners approve retention rather than hardcoded promises.
- PostgreSQL RLS is defense-in-depth using transaction-local verified tenant context; application roles cannot bypass it and pooled connections never retain a previous tenant context.
- Schema migrations and recovery use distinct privileged roles; no application role can update/delete immutable audit rows or grant itself new database privileges.

## REST authentication and administration
- The token routes below are trusted server-side/native integration contracts, **not browser login endpoints**. Browser traffic exclusively uses [browser session](../../contracts/browser-session.md): `GET /api/v1/browser/csrf`, `POST /browser/login`, `GET /browser/context`, `POST /browser/step-up/challenges`, `/browser/step-up/verify`, `/browser/logout`, `/browser/rotate` and `/browser/context-switch` (all under `/api/v1`).
- The facade retains access/refresh tokens server-only and issues an opaque same-origin `Secure`, `HttpOnly` cookie, with parent-defined CSRF/origin controls. No token response is forwarded to browser JavaScript, browser storage or client telemetry. Tenant switching resolves fresh membership; step-up challenges bind session/action and expire after one use.
- Non-authentication domain/admin commands follow [operation recovery](../../contracts/operation-recovery.md): durable `POST /operations` registration, then `Operation-Id` and `Idempotency-Key`; `GET /operations`/`GET /operations/{id}` recheck current permissions. Local receipts commit with mutation/audit/outbox; external uncertainty is `RECONCILING`, never a new-key retry. Authentication/refresh/challenge secrets are excluded from generic replay receipts.
- Paths start `/api/v1`; all errors use the shared architecture envelope `{type,status,code,title,correlationId,fieldErrors}` with no protected data or account enumeration hints.
- `POST /security/sessions`: `{login,password,tenantSelector,secondFactorResponse?}` → `{sessionId,accessToken,refreshToken,expiresAt,stepUpRequired}` after credential/membership verification.
- A tenant selector is only a requested membership lookup, never an authoritative tenant claim; multi-business switching requires fresh verified membership/session context.
- `POST /security/sessions/refresh`: `{refreshToken}` → rotated token pair; token-family reuse revokes the family and records a security event.
- `POST /security/sessions/{id}/step-up`: `{challengeId,response}` → `{mfaAt,validUntil}`; one-use challenges, attempt caps and credential values never enter logs.
- Authentication commands use one-use challenge/token semantics rather than caching secrets in generic idempotency responses; unauthenticated tenant context is not fabricated.
- `POST /security/sessions/{id}/revocations`: `{reason}` → `{state:REVOKED,revokedAt}`; current user may revoke their own session, admins need explicit scope.
- `GET /security/role-assignments?userId=&branchId=` → `{items:[assignmentId,role,scope,validTo,version],nextCursor}` with assignment-management authorization.
- `POST /security/role-assignments`: `{userId,roleId,branchId?,allBranches,validFrom,validTo}` → `201 {assignmentId,authorizationEpoch,version}`.
- `PATCH /security/role-assignments/{id}`: `{roleId,branchId?,allBranches,validTo}` → `{assignmentId,authorizationEpoch,version}`; `409 LAST_RECOVERY_ADMIN` where policy prevents lockout.
- Administrative command POSTs require `Idempotency-Key`; unique `(tenant_id,operation,key)` plus actor/request hash prevents duplicate grants and returns `409 IDEMPOTENCY_CONFLICT` on changed content.
- Edits require `If-Match`: missing `428 PRECONDITION_REQUIRED`, stale `412 VERSION_CONFLICT`; cross-tenant IDs return `404`, valid but forbidden action `403`, expired session `401`.

## Audit REST and authorization matrix
- [Platform reads](../../contracts/platform-reads.md#audit-integrity-and-holds) defines accepted `AuditIntegrity` and `AuditHold` DTOs: `GET /audit/integrity`, `GET /audit/holds`, `GET /audit/holds/{id}` and versioned `POST /audit/holds/{id}/releases {approvalRef,reason}`. These are design additions, not deployed endpoint claims.
- Hold persistence additionally records authorized scope, version, placement/release actors, approval reference and reason; the release evidence is immutable. Create returns the hold version/operation ID; release requires a distinct grant and current approval/ETag, and does not delete events or invoke retention purge.
- Integrity status is `VERIFIED|DEGRADED|FAILED|UNKNOWN` for a specific checked range/verified-through boundary. Return scoped evidence or UNKNOWN when a branch-only auditor cannot safely inspect tenant segment proofs. Missing anchors or delayed ingestion cannot be reported as globally verified.
- Apply [read models](../../contracts/read-models.md) and [pilot acceptance](../../pilot-acceptance.md): current-scope list/detail/release, evidence freshness, secret-free browser sessions and lost-response recovery must be demonstrated before implementation acceptance.
- `GET /audit/events?branchId=&actorId=&action=&targetId=&from=&to=&cursor=` → `{items:[eventId,occurredAt,actor,action,target,outcome,safeChange,correlationId],nextCursor}`.
- `GET /audit/events/{id}` → scoped immutable detail with safe references; raw provider payloads and secret values are not audit fields.
- `POST /audit/exports`: `{filters,format,reason}` → `202 {exportId,state,expiresAt}`; bounded date windows and mandatory reviewer capability.
- `GET /audit/exports/{id}` → `{state,recordCount,expiresAt,downloadLink?}`; access rechecked before issuing a short-lived, single-purpose link.
- `POST /audit/holds`: `{from,to,reasonRef}` → `{holdId,state}`; release requires distinct hold-release permission, approval evidence and current version.
- Cashier: assigned-till sales and permitted operational history, no global audit search, device setup, role changes or exceptional drawer opens.
- Supervisor: explicit branch override/void/refund approvals and exceptional drawer authority; no implied tenant-wide role administration.
- Store admin: assigned-branch users/devices/settings within delegable grants; cannot grant permissions or scopes beyond their own administrative authority.
- Owner: assigned-business reports and explicitly registered approval capabilities; financial ownership does not automatically include security export or recovery credentials.
- Auditor: scoped immutable audit search/export, no sale posting or role modification by virtue of audit access.
- Service accounts: narrow named integration actions and branches, no interactive owner endpoints or human approval delegation.

## Transactional enforcement and event identity
- Sensitive command order: authenticate, preliminary scope check, start transaction, lock/reload target and relevant authorization state, validate current grant, mutate, append audit/outbox, commit.
- Serialize role revocation against membership checks used by sensitive mutations; a revocation completed before the authorization check must deny the mutation.
- POS sale/stock reservation/credit effects remain one DB transaction through module interfaces; no `REQUIRES_NEW` business posting or audit escape hatch.
- If audit/outbox insertion fails, protected mutation fails and rolls back; returning success with a dropped audit record is forbidden.
- Posted documents are immutable; void/correction/reversal commands preserve original history and produce attributed new records and audit events.
- Replayed business idempotency keys return the existing result after fresh authorization; record an optional distinct retry-attempt event, never a second business-change audit.
- Durable outbox envelope is `eventId,tenantId,branchId,aggregateId,aggregateVersion,occurredAt,schemaVersion,correlationId`; tenant-wide events use null branch explicitly.
- Consumer inbox unique `(tenant_id,event_id,consumer)` and source-event uniqueness prevent duplicate projected audits when delivery is retried.
- Denied requests never enter a protected business mutation; persist their security event in a dedicated request transaction or durable ingress queue, not the rolled-back business transaction.
- Failure to persist denial telemetry never grants access; alert via an independent operational channel and continue denying the operation.
- Unknown-user/unattributed preauthentication failures go to restricted platform security telemetry without inventing a tenant UUID; assign tenant audit only after trustworthy context exists.
- Capture server UTC occurrence/ingestion times plus reported client time if necessary; do not use untrusted client timestamps to order grants or retention.

## Privacy, tamper evidence and recovery
- Safe-change schemas allow field names, masked values, exact approved numeric deltas and reason codes; free-text reasons are length-limited and sanitized.
- Exclude passwords, token strings, PAN/CVV, full addresses/phone numbers, request dumps and raw provider responses from events, exports and error logs.
- Audit write role is insert-only; read role is scoped; retention runs through a separate approved process with its own immutable deletion-range evidence.
- Ordered segment digests and externally anchored signatures make tampering detectable; they do not claim immunity against a compromised DB plus signing authority.
- Key rotation preserves verification metadata for older segments; monitor missing anchors, sequence gaps, delayed ingestion and clock skew.
- Throttle failed logins by account/network/device with privacy-safe keys; shared tills require explicit cashier identity or supervisor reauthentication, not a shared anonymous actor.
- Re-evaluate export scope at job execution and download; revoked reviewers cannot fetch already-generated files, and expiration deletes only that job's artifact.
- Export/job workers lease briefly, retry bounded transient failures and retain actionable failed state; no network/file generation while holding authorization row locks.
- Backup/isolated restore in Phase 1 must include membership/session revocations, audit history and anchors; reconcile externally recorded revocations after recovery before reopening access.
- GL is Phase 2 from asynchronous source events; audit trails and reporting watermark/completeness cannot be mistaken for reconciled financial balances.

## Concrete backend verification
- Tenant isolation matrix exercises every read/write/export endpoint with a foreign tenant ID, cross-branch assignment and forged tenant header; assert no row or existence leakage.
- Connection-pool test alternates tenants on one physical connection and verifies transaction-local RLS context cannot leak between requests.
- Revocation race test pauses before authorization, removes a grant, then resumes; operation denies, including cached dashboards and queued export download.
- Transaction fault test fails audit/outbox insert during sale void, price override and role change; business data and idempotency outcomes roll back together.
- Attribution test checks sale reversal, override, grant change and failed access are searchable with actor/session/branch/correlation and safe deltas.
- Authentication test covers second-factor expiry, refresh-family replay, clock skew, shared till reauthentication and service-account key rotation.
- Privacy test seeds secrets, PAN and raw identifiers into inputs/errors; automated scan of audit export confirms none are serialized.
- Integrity/retention test detects edited/deleted/reordered event segments, honors legal holds and records approved purge boundaries.
- Redelivery test consumes duplicate source events once while retaining distinct legitimate attempts and immutable original postings.
- Proposed verification only; this documentation-only task runs no tests or builds.
