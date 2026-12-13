# Owner mobile app — backend design

> **Core-first delivery priority (8 December 2026):** E1 after operational owners; reuse scoped core APIs. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

## Status and architecture
- Proposed read-focused backend; [requirements](../../../features/owner-mobile-app/README.md) and [shared architecture](../../architecture.md) define the boundaries.
- Runtime follows the shared architecture baseline for Java and Spring versions; Spring Boot modular monolith, PostgreSQL and Flyway; `ownerapp` is an API facade, not another checkout, ledger or approval authority.
- Default operation is online-first. Cached screens may be stale; offline approvals and offline sales are not supported or promised.
- Tenant comes from verified identity; selecting another business requires identity-issued authorized tenant context, never trusting a client `tenantId`.
- PKR amounts serialize as exact decimal strings backed by `numeric(19,2)`; quantities use `numeric(20,6)`, unit-price intermediates `numeric(24,8)`.

## Java components and ownership
- `ownerapp.api.OwnerDashboardController` implements summary and drill-down endpoints with bounded date ranges and cursor pagination.
- `OwnerQueryService` calls reporting read ports and composes cards only from compatible definitions and completeness watermarks.
- `ApprovalFacade` accepts a capability, target ID and reviewed target version, then delegates to a registered domain approval handler.
- `ApprovalCapabilityRegistry` exposes only explicitly implemented workflows; it contains no arbitrary class names, SQL or generic status setter.
- `OwnerDeviceService` owns mobile installation registration and push-token references; it does not issue access tokens or define account privileges.
- `OwnerSessionGuard` uses security's live session, tenant membership, branch scope and step-up checks before each sensitive operation.
- `ReportingOwnerPort` supplies net-sales, refund, discount, tender and cash-session measures with definition IDs and coverage metadata.
- `InventoryAlertPort` supplies current available quantities and safety-aware alerts; inventory owns availability/reservations, batch owns lot safety/provenance.
- `DomainApprovalPort.review/decide` belongs to the affected module and performs authoritative validation, authorization, transitions and posting.
- `NotificationDevicePort` lets notifications resolve currently eligible mobile destinations without copying session or authorization ownership.

## Data and constraints
- Application records carry UUID `tenant_id`; branch-specific approval links include `branch_id`, with composite tenant/branch foreign keys where applicable.
- `owner_device(id, tenant_id, user_id, installation_id, platform, public_key_ref, token_secret_ref, state, last_seen_at, version)`.
- Unique `(tenant_id,user_id,installation_id)`; push token fingerprint uniqueness within a tenant prevents ambiguous active registrations, with verified transfer on account change.
- `owner_device_session(id, tenant_id, device_id, session_id, created_at, revoked_at)`; tenant-qualified FKs to security sessions and device registry.
- `owner_preference(id, tenant_id, user_id, default_branch_id, timezone, locale, snapshot_ttl_seconds, version)`; unique `(tenant_id,user_id)`.
- `owner_approval_link(id, tenant_id, branch_id, capability, target_id, source_version, expires_at, state, updated_at)` is a disposable projection, not the decision record.
- Unique `(tenant_id,capability,target_id)`; index `(tenant_id,branch_id,state,expires_at,id)` for pending approvals.
- `owner_device_event(id, tenant_id, device_id, action, occurred_at, correlation_id)` stores enrollment/revocation audit references, not notification content.
- Dashboard measures stay in reporting-owned projections; do not create duplicate balance tables, stock ledgers or mutable cached financial totals here.
- Optional server response cache keys include tenant, user, authorization epoch, branch set, interval, definition version and reporting watermark.
- Invalidate cache on membership/role changes and never serve it before a live authorization check; no shared cross-user key based solely on URL.
- Idempotency records are tenant/operation/key unique, include actor and request hash, and reference the domain decision response rather than a second approval state machine.

## REST reads and representation
- Accepted design additions are specified in [platform reads](../../contracts/platform-reads.md#owner-mobile-reads), not implemented API claims. `GET /owner/preferences` supplies the current preference DTO/ETag; `GET /owner/devices` and `GET /owner/devices/{id}` discover safe device state without returning push credentials.
- Browser bootstrap and authentication use [browser session](../../contracts/browser-session.md): `/api/v1/browser` csrf, login, context, step-up challenges/verify, logout, rotate and context-switch. Only an opaque same-origin `Secure`, `HttpOnly` cookie reaches the browser; tokens stay server-side. `/owner/context` augments this verified context, never replaces it.
- All domain commands use [operation recovery](../../contracts/operation-recovery.md): register with `POST /operations`, discover with `GET /operations` or `GET /operations/{id}`, then submit `Operation-Id` plus `Idempotency-Key`. Decision/local result and receipt commit atomically; external uncertainty remains `RECONCILING`, not a new-key retry.
- [Read models](../../contracts/read-models.md) govern source freshness and scoped pagination; [pilot acceptance](../../pilot-acceptance.md) requires reload, revocation, stale-review and lost-response evidence before sign-off.
- Paths use `/api/v1`; errors use the shared architecture envelope `{type,status,code,title,correlationId,fieldErrors}` with no protected target content in denial responses.
- `GET /owner/context` → `{tenantId,branches:[id,name,timezone],currency,capabilities,authorizationEpoch,serverTime}`.
- `GET /owner/dashboard?branchId=&fromDate=&toDate=` → `{tenantId,branchId,interval,currency,cards,generatedAt,dataAsOf,coverage,stale}`.
- `interval` returns `{fromInclusive,toExclusive,timezone}` as offset-bearing timestamps; interpret input dates using the branch timezone, not the handset clock.
- Each card is `{definitionId,definitionVersion,amount,sourceType,drilldownLink,watermark}`; separate gross sales, discounts, returns and net sales.
- `coverage` includes `{completeThrough,missingSources,lagSeconds}`; never label incomplete daily totals final, even if a request was generated just now.
- `GET /owner/sales?branchId=&fromDate=&toDate=&cursor=&limit=` → `{items:[saleId,postedAt,gross,discount,refund,net,status],nextCursor,dataAsOf}`.
- `GET /owner/cash?branchId=&asOf=` → `{sessions:[sessionId,tillId,openingFloat,postedCashIn,postedCashOut,expectedCash,countedCash,variance],dataAsOf,coverage}`.
- Expected cash is a POS cash-session measure, not bank balance or GL cash; payment settlements and receivables are not presented as cash on hand.
- `GET /owner/stock-alerts?branchId=&cursor=` → `{items:[skuId,availableQty,unit,reason,sourceId],nextCursor,dataAsOf,coverage}`.
- `GET /owner/approvals?branchId=&cursor=` → `{items:[approvalId,capability,targetId,targetVersion,expiresAt,state],nextCursor}` filtered by current decision scopes.
- `GET /owner/approvals/{id}` → `{capability,targetId,targetVersion,summary,allowedDecisions,expiresAt,version}` with ETag and fresh domain review data.
- Date windows default to a configurable short range, reject over-policy ranges with `422 RANGE_TOO_LARGE`, and cap page size, for example at 100.
- Cursors are signed, tenant/user/scope/filter-bound and include watermark plus stable `(postedAt,id)` position; changed access invalidates them.

## REST commands and errors
- `POST /owner/approvals/{id}/decisions`: `{decision:APPROVE|REJECT,reason,targetVersion}` with `If-Match` and `Idempotency-Key` → `{decisionId,targetId,state,version,decidedAt}`.
- Domain decisions require a tenant/operation/key record with canonical request hash; duplicate taps return the same authorized result, changed payload returns `409 IDEMPOTENCY_CONFLICT`.
- Decision responses use `409 APPROVAL_EXPIRED|STATE_CONFLICT|UNSUPPORTED_CAPABILITY`, `412 VERSION_CONFLICT`, `428 PRECONDITION_REQUIRED`, or `403 STEP_UP_REQUIRED`.
- `POST /owner/devices`: `{installationId,platform,pushToken,publicKey,locale}` → `201 {deviceId,state,version}`; token goes directly to encrypted secret storage.
- `PATCH /owner/devices/{id}`: `{pushToken,locale}` with `If-Match` → `{deviceId,version}`; only the owning user or explicitly authorized revocation administrator may act.
- `POST /owner/devices/{id}/revocations`: `{reason}` with `If-Match` → `{deviceId,state:REVOKED,revokedAt}` and linked-session invalidation.
- `PATCH /owner/preferences`: `{defaultBranchId,timezone,locale,snapshotTtlSeconds}` with `If-Match` → `{preferences,version}` after validating permitted branch and TTL limits.
- All command POSTs use `Idempotency-Key`; edits use ETags. Missing/expired authentication is `401`; cross-tenant IDs are `404`; report capability denial is `403`.
- Identity-owned sign-in, second factor, refresh and logout are consumed server-side through security; browser clients use the browser-session facade, never token-returning security routes or a parallel password store.

## Workflow and transaction boundaries
- Request authorization precedes all cache/projection reads; re-check target scope and current capability inside approval handling to close open-session privilege gaps.
- Approval display is a projection hint; the owning module locks/reloads the target and verifies reviewed version, expiry, required quorum and transition.
- Domain transition `PENDING → APPROVED|REJECTED|EXPIRED` is illustrative only; supported states and effects come from that capability's owner.
- Decision, idempotency outcome, business changes, audit and outbox commit in one DB transaction through module interfaces, with no `REQUIRES_NEW` posting path.
- A concurrent desktop decision makes a stale mobile action fail; it cannot overwrite an already decided or posted record.
- Posted sale/credit/purchase documents are immutable; approved corrections invoke owner-defined reversals, never direct amount/status edits.
- External provider work triggered by approval is queued after commit; network I/O does not hold domain row locks, and unknown outcomes remain reconciling.
- Mobile reads after a decision return the authoritative decision immediately; dashboard lag is shown using reporting watermark until the projection catches up.
- Device states `ACTIVE → REVOKED` are monotonic for that enrollment; re-enrollment requires fresh authentication and a new trusted binding.
- Revoke device and associated sessions atomically with audit/outbox; notification eligibility checks current device/session state at send time.
- Logout revokes the session and disables its delivery eligibility; re-enrollment/another active session must not resurrect a revoked device record.

## Cross-module events and boundaries
- Use same-transaction outbox envelope `eventId,tenantId,branchId,aggregateId,aggregateVersion,occurredAt,schemaVersion,correlationId`.
- Inbox uniqueness `(tenant_id,event_id,consumer)` protects approval-link updates and device-notification projections against redelivery.
- Consume owner-module `ApprovalRequested/DecisionRecorded/ApprovalExpired`; use aggregate versions so delayed requests cannot reopen decided approvals.
- Publish `OwnerDeviceRevoked` and `OwnerPreferencesChanged`; push notifications carry hints/opaque deep links, not proof of approval or confidential card values.
- Reporting alone defines inclusion of posted sales, reversal dates and void exclusions; card/drill-down/export definitions must match for reconciliation.
- POS owns tenders/cash sessions, credit owns AR, purchase owns AP; GL is Phase 2 asynchronously reconciled reporting, not a substitute mobile balance calculator.
- POS holds do not reserve inventory; confirmed online orders do. Mobile availability displays inventory's answer without recomputing stock less orders.

## Privacy, retries and recovery
- Responses containing business data use `Cache-Control: private, no-store`; an explicitly designed app snapshot cache must be encrypted and bounded by server-provided TTL.
- Backend cannot prove immediate deletion on an offline handset; client must clear cache on logout/expiry/revocation awareness, while server denies access immediately.
- Minimize snapshots and never include passwords, PAN, full payment tokens, bulk customer identifiers or raw push tokens; notification previews omit financial details.
- Step-up freshness, rate limits and device-risk policy apply to approvals; audit actor, session, branch, capability, source version, decision and reason.
- Read timeouts may be retried; command response loss first recovers the registered operation and authoritative domain receipt, even when the target result ID was never received. Preserve the operation ID/key; do not infer success from the approval projection or retry an unknown outcome under a new key.
- Revocation events may retry with backoff; live checks are authoritative so projection lag never keeps a revoked account authorized.
- Monitor dashboard lag by source, stale-cache rejects, approval conflicts, revoked-device send suppressions and report query latency.
- Rebuild disposable links from owner records/events after restore; Phase 1 encrypted backup and successful isolated restore protect source records and device revocations.

## Concrete backend verification
- Fixture reconciliation: posted sales, discounts, returns, voids and reversal dates match reporting definitions for a branch-local day crossing UTC midnight.
- Pagination test: snapshot cursor gives no duplicate/omitted rows during concurrent posting; a changed branch scope invalidates the old cursor.
- Authorization test: remove branch membership during an active session; summary, cached response, drill-down, approval and deep-link reads all fail subsequently.
- Approval race: desktop and mobile approve the same version concurrently; one owner transition occurs and the loser receives a conflict, not a second posting.
- Idempotency test: same-key duplicate taps return one decision; same key with a new reason/decision fails hash validation; another actor cannot obtain the saved sensitive response.
- Transaction fault injection: fail audit/outbox persistence after approval validation; target, decision and idempotency changes all roll back.
- Device test: revoke during queued push delivery, rotate token, logout and re-enroll; old credentials/tokens cannot receive newly authorized notifications.
- Freshness test: delay one reporting source; dashboard exposes missing source/watermark and never calls incomplete cash or sales values final.
- Boundary test: facade cannot call repository writers for stock, POS or ledger and cannot dispatch an unregistered approval capability.
- Proposed tests only; no builds, runtime integrations or automated tests are run for this documentation change.
