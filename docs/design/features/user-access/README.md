# User access — backend implementation design

> **Core-first delivery priority (8 December 2026):** C1-C6 live authorization and usable staff/role administration; continuous mandatory security. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../features/user-access/README.md) · [Shared architecture](../../architecture.md)

## Review contract completion

[Business reads](../../contracts/business-reads.md#user-access-and-shortcuts) specifies proposed user/role/grant/session/approval lists, details/history, permission/delegation metadata and invitation status. Existing `/access` token login/refresh remains a compatible machine/mobile contract; the browser uses the separate [cookie/CSRF/session/step-up adapter](../../contracts/browser-session.md). Neither design asserts implementation. Browser approval commands send `Step-Up-Id` bound to exact intent; existing machine `reauthToken` semantics remain for those clients, never a token stored by the SPA.

| Additional administration command under `/api/v1` | Request → result |
| --- | --- |
| `PATCH /access/users/{id}` | `{displayName?,reason}` with `If-Match` → `{id,version}`; credentials, contacts, employee binding and status are not mass-assignable |
| `PATCH /access/grants/{id}` | pending-only `{effectiveFrom?,effectiveTo?,reason}` with `If-Match` → `{id,version,status}`; active scope/role changes revoke and replace through existing grant workflow |
| `POST /access/invitations/{userId}/resend` | `{expectedVersion,reason}` → `202 {userId,version,deliveryStatus,expiresAt}`; rate-limited, invalidates old single-use challenge, no token in response |
| `POST /access/approvals/{id}/cancel` | `{expectedVersion,reason}` → `{state:CANCELLED,version}`; requester or independently authorized manager before consumption; consuming race is409 |

Approval `CANCELLED` is a terminal administrative disposition in addition to rejected/expired; owner commands still require APPROVED, exact target/version/hash, live independent approver and atomic consumption. Role/permission edits and grant replacement apply delegation limits, prohibit indirect self-escalation and atomically bump affected authorization epochs/revoke sessions. Session lists are own by default, another user's devices require explicit security authority and never expose bearer/refresh secrets. Sensitive identity recovery/linkage remains separately governed, not implied by PATCH.

### Shortcut configuration ownership and API

Access owns persisted `ShortcutPreset` and per-user context overrides, version/audit and live permission-filtered effective reads. The frontend shell owns keyboard dispatch and runtime focus/state predicates; domain services own authorization and transaction safety. Branch/till IDs are validated against stored till ownership, never trusted as authority. See [keyboard behavior](../../frontend/keyboard-shortcuts.md) for dispatcher rules; its previously pending configuration ownership is specified here, not in browser storage.

| Endpoint under `/api/v1` | Request → response |
| --- | --- |
| `GET /preferences/shortcuts?branchId={branchId}&tillId={tillId}` | authenticated current user/context → `200 EffectiveShortcuts`, composite ETag over action catalog/system/branch/till presets, override revision and authorization epoch |
| `GET /shortcut-presets` | `scopeKind?,branchId?,tillId?,active?,cursor?,limit?` → `Page<ShortcutPreset>`; only visible/administerable scope |
| `GET /shortcut-presets/{id}` | → `ShortcutPreset`, ETag, allowed actions; immutable system preset is read-only |
| `POST /shortcut-presets` | `{name,scopeKind:BRANCH/TILL,branchId,tillId?,platformProfile,actionCatalogVersion,bindings,reason,approvalId?}` → `201 {id,version}`; delegated preset administration only |
| `PATCH /shortcut-presets/{id}` | `{name?,active?,bindings?,reason,approvalId?}` with `If-Match` → `{id,version}`; full proposed map validates before atomic save; deactivation is audited, not destructive delete |
| `PUT /preferences/shortcuts` | `{branchId,tillId,baseEffectiveVersion,overrides:[{actionId,scope,chord,enabled}]}` with composite `If-Match` → `200 EffectiveShortcuts` + new ETag; replaces only this user's override layer |
| `DELETE /preferences/shortcuts?branchId={branchId}&tillId={tillId}` | `If-Match` → `200 EffectiveShortcuts` + new ETag after resetting own overrides; does not delete system/admin presets |

`ShortcutBinding`, `ShortcutPreset` and `EffectiveShortcuts` fields are defined in the read registry. Preset precedence is system → branch → till → permitted user overrides. `chord:null` means deliberately unbound; no override row means inherit, `enabled:false` disables if allowed. System/admin locked bindings cannot be changed, disabled or shadowed by a lower layer; conflicting administrator layers fail publication rather than silently overriding a lock. At most one active preset per context/platform; system versions are installed release artifacts, not writable via tenant APIs. Saves/resets require `Idempotency-Key`; create replay returns the same preset, same-key different payload is409. CAS/preset changes apply audit/version in one transaction. Missing/stale `If-Match` is428/412, including upstream preset changes between effective GET and PUT/reset.

Server validates installed action allowlist and action catalog version, supported semantic `KeyboardEvent.key`/modifier normalization, platform reserved chords, overlapping scopes/modal shadowing and lock precedence against the entire resulting map. Reject duplicate/ambiguous chords with `422 SHORTCUT_CONFLICT` and `{actionIds,scope,reasonCode}`; unsupported action/scope/chord gives `422 SHORTCUT_ACTION_INVALID`/`SHORTCUT_RESERVED`, locked change gives403, changed catalog gives409. Conservative conflicts across concurrently reachable workspace/shell/component scopes are rejected; disjoint feature contexts require explicit installed metadata. Preserve Tab/focus traversal, browser/OS keys, editable controls, AltGraph and Urdu IME; no printable global single-character keys. OS delivery is a tested capability, never promised by configuration.

Initial bindable action allowlist includes `pos.focusSearch`, `pos.selectCustomer`, `pos.editQuantity`, `pos.requestDiscount`, `pos.holdCart`, `pos.resumeCart`, `pos.reviewPayment`, `pos.openReceipt` plus installed unbound review/navigation actions. Unknown action IDs, arbitrary scripts/macros/URLs, direct financial posting/refund/approval and chained commands are rejected. Effective read omits unauthorized actions or returns safe disabled metadata without private domain state; saving another user's ownerId or ungranted context is denied. Permission filtering does not replace live domain authorization. Runtime unknown outcome, scan/IME/input focus, active modal or held/repeat key prevents dispatch regardless of a saved binding. F9 opens review only. A saved map becomes active at an idle boundary, never mid-scan/payment; logout/context switch purges the prior operator's overrides.

### Recovery, alignment and acceptance

Register high-risk `access.grant-activate`, `access.grant-revoke`, `access.user-disable` and `access.approval-decide` against the governed subject/approval revision under [operations](../../contracts/operation-recovery.md); existing commands send `Operation-Id` plus registered `commandKey` as `Idempotency-Key`. Role/grant source-action uniqueness and delegation approval are checked in the same transaction as epoch/result/outbox. A create without a grant ID uses the target user's current version as source; a stale version requires a new review, not another uncertain activation. `/operations` discovers lost results under live management permission. Disabling the caller may prevent their own result lookup; an authorized independent administrator recovers it without impersonation.

Requirements alignment: least privilege, independent approval and safe per-user counter customization share one authorization owner. [Merchant onboarding](../merchant-onboarding/README.md) establishes controlled initial owner/data-steward setup, never an ordinary administrator bypass. Acceptance: two administrators edit role version4; stale PATCH fails412 and no additional privilege appears. Cashier sets F9 to payment review, cannot bind final posting or reserved Ctrl+P, and conflicting till/user mappings fail without partial save; reset reloads admin defaults, signing out clears overrides, and revoked discount authority immediately disables that action on both button and key paths.

## Ownership and application boundary
- Runtime follows the shared architecture baseline for Java and Spring versions; Spring Boot modular monolith, Spring Security, PostgreSQL and Flyway; module/package `com.pos.access`.
- Use the Spring Boot security starter and Boot-managed dependency/BOM versions compatible with the selected Boot release. Do not independently pin Spring Security or copy a version from a separate latest-release announcement. This is a design dependency decision, not a change to the application or `pom.xml`.
- Access owns tenant identities, credentials/sessions, permissions, grants, approval authorization and immutable access audit; HR owns employee facts and sensitive payroll data.
- `api.IdentityController`, `GrantController`, `ApprovalController` delegate to `application.IdentityService`, `SessionService`, `GrantService`, `ApprovalService`, `AuthorizationService`.
- `domain.AccessDecision`, `GrantScope`, `ApprovalIntent` model explicit decisions; `infrastructure.security` supplies authentication filters, password hashing and key adapters. Offline snapshots are outside the selected online-first scope.
- Publish `AccessPolicy.require(actor,permission,resourceContext)`, `ApprovalPolicy.consume(intent,actor)`, `IdentityLifecycle.revoke(...)`; modules enforce their own business invariants after authorization.
- `ResourceContext` contains tenant, resource ID/version, branch scope, owner/employee IDs, action and sensitivity; caller-controlled resource branch is never authoritative.
- Decision returns `{allowed,decisionId,policyVersion,grantIds,fieldMask,requiredApproval}`; mutation audit stores decisionId and actual actor identity.
- Do not use role-name checks such as owner/admin as a substitute for permission evaluation; no universal superuser bypass for business or salary rules.

## Tables, indexes and security constraints
- UUID IDs and `tenant_id` on every record; unique `(tenant_id,id)` and tenant-qualified FKs protect user, role, session, employee link and approval references.
- Tenant-wide identities/roles have explicit organization scope; grants/audit/approvals carry `branch_id` when scoped. Null branch is valid only with `scope_kind=ORGANIZATION`.
- `access_user(id,display_name,normalized_email,normalized_phone,password_hash,idp_subject,status,verified_at,employee_id,authorization_epoch,credential_epoch,created_at,last_login_at,version)` retains disabled identities.
- Partial unique `(tenant_id,normalized_email)`/phone when present; normalize Unicode/email/phone consistently, including Pakistan-compatible phone formatting, before conflict checks.
- User login contacts may be unique even though customer contact phones are not; do not share these uniqueness policies across modules.
- `role(id,name,description,system_defined,active,version)` has unique tenant/name; a disabled role grants nothing even if grants remain historically present.
- `permission(id,code,resource,action,risk_level,sensitivity,delegation_class)` stores a tenant-installed catalog with unique `(tenant_id,code)`; no arbitrary client-defined permission semantics.
- `role_permission(id,role_id,permission_id,valid_from,valid_to)` records grantable capabilities; role edits affecting sensitive capabilities undergo the same delegation checks as direct grants.
- `user_grant(id,user_id,role_id,scope_kind,branch_id,effective_from,effective_to,granted_by,approved_by,reason,revoked_at,version)` checks valid scope/time ranges.
- Index live grants `(tenant_id,user_id,effective_from,effective_to)` and branch grants `(tenant_id,branch_id,user_id)`; overlapping duplicate grants are rejected for clarity.
- `access_session(id,user_id,device_id,refresh_token_hash,issued_at,expires_at,revoked_at,last_seen_at,credential_epoch,authorization_epoch)` has unique token hash; plaintext bearer tokens are not stored.
- `identity_challenge(id,user_id,kind,token_hash,expires_at,consumed_at,attempts,created_at)` stores invite/reset/verification hashes and supports single-use atomic consumption.
- `mfa_factor(id,user_id,kind,encrypted_secret,verified_at,revoked_at)` and hashed single-use recovery codes are isolated from ordinary profile reads.
- `approval(id,action_type,target_type,target_id,target_version,branch_scope,payload_hash,amount_limit,requester_id,approver_id,status,expires_at,consumed_at,decision_id)` is bound to exact intent.
- `delegation_policy(id,permission_class,scope,grantor_role_id,approver_role_id,requires_independence,version)` is controlled by separately authorized governance, not generic user-admin CRUD.
- `service_identity(id,name,allowed_audiences,permission_scope,key_id,status,expires_at)` is not an interactive admin user; integration keys are rotated and least-privilege.
- No offline snapshot table or issuance service is required by this release; any future schema belongs to a separately approved offline design.
- `access_audit(id,actor_id,subject_id,branch_id,action,redacted_before,redacted_after,outcome,reason_code,request_id,origin,occurred_at)` is append-only with retained attribution.
- `command_receipt`, `outbox`, `consumer_inbox` use tenant keys; inbox unique tenant/consumer/event, commands unique tenant/operation/key with request hash.
- Grant/audit lookup indexes include tenant first; session revocation index `(tenant_id,user_id,revoked_at)` and token/challenge expiry indexes support bounded cleanup.

## Authentication and request enforcement
- Spring Security request matchers explicitly allow only the designed public authentication/challenge and verified integration boundaries; all remaining requests deny unless mapped. Enable method security on application entry points (for example `@EnableMethodSecurity` and `@PreAuthorize` delegating to `AccessPolicy`), including non-controller entry paths. Request authentication or a page-read grant alone never authorizes a command.
- Domain/object checks load tenant/branch/owner/sensitivity from authoritative records, enforce state and independent approval, and recheck inside the mutation transaction. Repository query predicates restrict lists, counts, joins, search, filter/sort/group dimensions and exports before projection; do not fetch all data then hide it in the browser.
- Enforce field read/write allowlists on DTOs, nested references, history, error bodies, print previews, exports and downloads. Reject unauthorized submitted fields, including mass-assigned role/branch/employee IDs; omit forbidden response fields. Derived costs/margins, salary aggregates and downloadable artifacts retain source sensitivity. See the [page/section/action/field registry](permission-matrix.md).
- Browser cookie/CSRF/origin/step-up transport is already specified in the shared adapter. Preserve CSRF on unsafe cookie-authenticated requests, including login; isolate compatible machine token endpoints rather than globally disabling CSRF or exposing tokens to browser JavaScript.
- API prefix `/api/v1`; authenticate tenant membership through verified issuer/audience/tenant claims or a server-resolved tenant login context, never trust a body/header tenant ID alone.
- Authentication validates signature, expiry, intended audience, active user, current session and credential/authorization epochs; auth-state storage unavailable means fail closed.
- Authorization evaluates active role, unrevoked effective grant, explicit branch coverage, resource ownership, sensitivity and required approval on every request.
- Query repositories require tenant plus permitted branch predicates; fetch-by-ID and update paths use the same predicates, not a UI-supplied branch filter.
- Missing branch on a branch-required record is a integrity error/quarantine condition, never organization scope; organization grants must be explicit and separately authorized.
- Cache decisions only with tenant/user/epoch/resource/action/sensitivity context; synchronously read current epochs so invalidation events are an optimization, not the security boundary.
- Revoke grant, disable role/user or change credential and increment affected epochs in the same transaction; revoke affected sessions and invalidate queued exports before returning success.
- Resource mutations recheck authorization inside their transaction under compatible subject/approval locks; concurrent disable waits or the mutation sees disabled state, giving a defined ordering.
- Export generation and every download re-evaluate current grants; private blobs never become public bearer URLs that remain usable after revocation.
- Sensitive URLs are routed through a permission-checking download gateway, with short-lived single-use tokens as an additional control rather than a replacement for current authorization.

## REST contracts and errors
- Bodies/responses omit password hashes, challenge hashes, factors and internal policy secrets. Security errors use the shared `{type,status,code,title,correlationId,fieldErrors}` envelope without revealing inaccessible identities.
- Draft user/role/grant edits require `If-Match` and returned `ETag`: 428 missing and 412 stale. Authenticated management commands require `Idempotency-Key`, canonical target/body hash and stored response.
- Reusing a tenant/operation/key with different content returns 409 `IDEMPOTENCY_CONFLICT`; successful retries still require live access and never reveal a previously issued secret.
- `POST /access/invitations` takes `{displayName,email?,phone?,branchIds,requestedRoleIds}` → 201 `{userId,status:INVITED,deliveryStatus}`; requested grants still pass delegation approval.
- `POST /access/invitations/accept` takes `{token,password,verificationCode?}` → `{status:ACTIVE}`; token consumption, credential creation and approved grant activation are atomic.
- `POST /access/users` takes `{displayName,email?,phone?,onboardingMode,requestedGrantIds?}` → 201 `{id,status,version}`; creating an account does not authorize sensitive roles or employee linkage.
- `POST /access/sessions` takes `{tenantLoginContext,identifier,password,deviceId,mfaResponse?}` → `{accessToken,refreshToken,expiresAt,sessionId}` or `{mfaChallengeId}`; generic 401 avoids account enumeration.
- `POST /access/sessions/refresh` takes `{refreshToken,deviceId}` → rotated token pair; refresh reuse revokes the token family and returns 401.
- `POST /access/recovery-requests` takes `{tenantLoginContext,identifier}` → 202 generic acknowledgement; `POST /access/password-resets` takes `{token,newPassword}` → 204 after consuming token/revoking sessions.
- Public login/recovery/challenge endpoints use challenge/token single-use semantics and abuse limits instead of tenant-scoped command keys before identity is verified.
- `POST /access/sessions/{id}/revoke` takes `{reason}` → 204; `POST /access/users/{id}/disable` takes `{reason,approvalId?}` → `{status:DISABLED,authorizationEpoch}`.
- `GET /access/me` → `{userId,displayName,authorizedBranches,permissions,fieldCapabilities,authorizationEpoch}`; never use this UI response instead of server checks.
- `POST /access/roles` takes `{name,description,permissionCodes}` → 201 `{id,version,pendingApproval}`; `PATCH /access/roles/{id}` takes permitted edits plus `If-Match`.
- `POST /access/users/{id}/grants` takes `{roleId,scopeKind,branchId?,effectiveFrom,effectiveTo?,reason,approvalId?}` → 201 `{grantId,status,version}`.
- `POST /access/grants/{id}/revoke` takes `{reason}` → `{revokedAt,authorizationEpoch}`; history remains, and restored access requires a new grant decision.
- `POST /access/approvals` takes `{actionType,targetId,targetVersion,branchIds,payloadHash,reason}` → 201 `{id,status:PENDING,expiresAt}`; server reconstructs/hash-checks intent from owner module.
- `POST /access/approvals/{id}/approve` takes `{reauthToken,reason?}` → `{status:APPROVED,expiresAt}`; `POST .../{id}/reject` takes `{reason}` → `{status:REJECTED}`.
- The previously proposed `POST /access/offline-snapshots` is deferred, not an enabled browser or release contract; future offline support needs separate approval. Existing machine/mobile login/refresh and business routes above remain compatible.
- `GET /access/audit?subjectId=&branchIds=&from=&to=&cursor=` → `{items:[actorId,subjectId,action,outcome,occurredAt,requestId],nextCursor}`; sensitive detail/export requires separate permission.
- Use 403 `DELEGATION_DENIED`/`SELF_APPROVAL`/`SENSITIVE_GRANT_REQUIRED`, 404 for hidden IDs, 409 invalid lifecycle/conflicting identity, 422 invalid scope and 429 throttling.

## Lifecycle, approvals and privilege separation
- Effective permission is the union of applicable permissions from active roles with live scoped grants, intersected with tenant/branch/owner/field policy and domain restrictions. Absence of a matching grant denies. No direct user-permission allow/deny table, precedence engine or exception endpoint is introduced.
- For a user exception, create/reuse a minimal role and assign a reasoned grant with explicit bounded expiry and permitted scope. Revocation/replacement removes excess rights; adding a restrictive role cannot cancel another role's broader live grant. Role edits recompute impact for every holder before publication and use the same sensitive delegation review as new grants.
- Delegation checks permission class, target, scope, duration and required independent steward approval against the grantor's separate live delegation authority. A branch grantor cannot assign organization scope or outlive their delegable window. Evaluate indirect escalation through shared roles, governance changes, service identities, alternate accounts, employee/IdP linkage and recovery. No generic settings or role-editor authority can modify its own delegation ceiling.
- User transitions `INVITED → ACTIVE ↔ LOCKED → DISABLED`; unlocking requires verified policy/recovery, and disabled users are never silently reactivated by login or HR import.
- Invitation expires or is single-use consumed; contact verification and credential setup precede activation. Resending invalidates prior challenge tokens.
- Passwords use Argon2id with calibrated work factors and rehash migration; require length/breached-password policy, rate-limit by tenant/identity/IP/device without relying on one dimension.
- Short-lived reset tokens are random and hashed; consume with row lock/conditional update. Password change rotates credential epoch and revokes sessions atomically.
- Privileged actions require recent reauthentication and MFA when supported; unsupported MFA must be explicitly surfaced in security policy, not claimed as enforced.
- Approval states `PENDING → APPROVED | REJECTED | EXPIRED`; approved intent transitions once to CONSUMED in the owning command's transaction.
- Owning module locks approval and target, validates payload hash/version/scope/amount/expiry, requester != approver and approver's still-live permission, then consumes with business mutation.
- Failed business validation rolls back consumption; changed amount/target/version requires new approval. No `REQUIRES_NEW` for approval, audit, outbox or core sale/stock/reservation/AR writes.
- High-risk refund, price override, stock adjustment, cash variance, payroll approval and fiscal close each have distinct action permissions and configured approval thresholds.
- Supplier-company assignment, offers, demand splitting, procurement surplus, lot correction, quality release and recall management have separate catalog permissions.
- Recall/quarantine/expiry/regulatory hard blocks remain owner-module invariants; badge editing, file import, negative-stock permission and manager approval never waive them.
- Delegation authority is narrower than possession of a permission: grantor must be authorized to delegate that class/scope and cannot increase their own effective privileges indirectly via role edits.
- Salary read/payroll approval and sensitive finance grants require an independent designated data steward; generic security-admin/user-admin cannot approve or provision them alone.
- Prevent alternate-account escalation: creation plus role assignment, changing employee linkage, adding MFA/recovery factors, impersonation and identity-provider relinking all pass sensitive-subject governance.
- Admin-created accounts cannot inherit salary access from an employeeId; HR verifies employee linkage independently, and salary-granted identity recovery requires independent protected-channel verification.
- No admin password-set/login-as path can impersonate a salary-enabled subject; emergency access, if introduced, requires dual control, bounded scope/expiry and a separately audited design.

## Online-first policy, integrations and recovery
- The selected SPA requires online authorization; no cached snapshot grants, offline financial posting or queued risky commands. Disconnect disables protected work; reconnect refreshes context and discovers already-submitted operations without automatic replay or new command identities.
- Offline selling, signed authorization snapshots, device-clock protection and synchronization conflict policy are future work requiring a separate approved design. Earlier snapshot/replay wording is not release authorization.
- Outbox envelope: `eventId,tenantId,branchId,aggregateId,aggregateVersion,occurredAt,schemaVersion,correlationId`; organization-scope identity events declare scope explicitly.
- Publish `UserDisabled`, `GrantChanged`, `SessionRevoked`, `ApprovalConsumed`, `OffboardingReviewRequired`; consumers use tenant/event inbox dedupe and do not receive credentials or raw contacts.
- HR termination can synchronously revoke access through `IdentityLifecycle` plus emit a review event; retain user IDs for historic sales, payroll and audit attribution.
- POS, accounting, reporting, HR and branch modules use the same decision contract; scheduled jobs carry scoped service identity and recheck requester's current scope for user-requested exports.
- Expiry jobs revoke old challenges, detect expired grants and purge only policy-eligible secrets; expiry checks occur at use time even if jobs lag.
- Audit/outbox are committed with administrative mutation; critical denied-access/security audits use a separate secure append path without recording passwords, OTPs, salary or full national IDs.
- Bootstrap requires a controlled deployment-time tenant owner and independent sensitive-data steward setup; ordinary account creation never recreates bootstrap authority.

## Effective-access preview

Proposed additive `GET /api/v1/access/users/{id}/effective-access?scopeKind=BRANCH&branchId={id}&module={slug}&cursor={cursor}&limit=50` is a read-only diagnostic, not impersonation or a permission grant. Require `access.effective.read`, authorized subject visibility and explicitly allowed inspection scope. Organization inspection requires `scopeKind=ORGANIZATION` and separate organization authority; omitted branch never broadens scope. `module` is an installed allowlist filter; limit maximum 200. Current self-context remains `/access/me` and `/browser/context`, not this administrative endpoint.

Return `{subjectId,scope,asOf,authorizationEpoch,policyVersion,registryVersion,items,nextCursor,completeness:COMPLETE}` consistent with the shared `Page` envelope for authoritative reads, where each item is `{module,pageId,sectionId,actionId,permissionCodes,decision:ALLOW|DENY|CONDITIONAL,reasonCodes,fieldCapabilities:[{fieldId,read,write}],conditions,provenance:[{roleId,roleVersion,grantId,scope,effectiveFrom,effectiveTo,source:ROLE_GRANT}]}`. Conditions identify ownership, object state, amount limits, step-up and independent approval still needed; a page-level ALLOW is never proof that an arbitrary object command will succeed. No object contents, salary values, secret policy internals or approval tokens are returned. Sensitive capability/provenance details require dedicated inspection authority (`access.sensitive.inspect`) and independent governance; otherwise return only a safe restricted marker without hidden role/grant IDs or counts. Inspection does not grant the underlying salary/finance read.

Evaluate subject grants and inspector authority live on every page; return `Cache-Control: private, no-store`. Bind cursor to inspector and subject epochs, scope, registry/policy versions and filters; changed state returns `409 ACCESS_PREVIEW_STALE`, requiring first-page refresh. Use 401/403/404/422 and unavailable-authority 503 consistently with shared contracts, never cached allow on failure. Preview writes no grant, issues no subject session, executes no domain action and cannot simulate future access as current authority. Redacted inspection auditing records inspector, subject, scope, time and outcome.

## Unified settings authorization boundary

The [matrix](permission-matrix.md) maps general settings to `settings.read`, `settings.business.manage`, `settings.regional.manage` and `settings.preferences.manage-own`. The [general-settings feature](../general-settings/README.md) owns business/regional/preference settings; access continues to own roles, grants and shortcut presets/overrides. Own preference writes derive user identity from session. Settings navigation may link to invoice/receipt content, printing, devices, tax and accounting/fiscal configuration, but dispatches to their owning services with their permissions, versions and approval rules. `settings.read` reveals safe settings only; none of these four permissions grants domain administration, payroll or finance reads. Currency is read-only PKR; reject foreign-currency/FX changes. Regional timezone/locale edits are effective-dated as required by their owners, preserve posted instants/business dates and cannot reopen fiscal periods or renumber invoices.

## Concrete implementation tests
- Cashier at A guesses B's IDs, export token or branch filter: reads/writes/downloads fail; organization view requires explicit scope and correct field permissions.
- Race login/refresh/export with disable or grant revocation: post-revocation requests fail immediately against epochs, including a cached authorization result.
- Concurrent reset/invite consumption succeeds once; expired token, refresh reuse, duplicate normalized phone and rate-limit exhaustion are rejected without secret leakage.
- Forge/replay approval, change target amount/version, revoke approver and self-approve: reject each; rollback of stock failure leaves approval unconsumed.
- Create alternate account, link payroll employee, edit shared role or reset protected identity as security admin: none yields salary-read without independent authorization.
- Disconnect and reconnect with a pending high-risk review: no local command queue/replay; live authorization is required and an already-submitted uncertain operation is only reconciled.
- Termination and staff branch transfer preserve audit attribution while revoking old scope; service identity cannot call unrelated admin/finance APIs.
- Crash/retry grant change or approval-consuming command: one mutation/outbox/audit identity with hash-conflicting retries rejected.
- Deny unmapped requests/methods/DTO fields; a page reader cannot invoke actions, mass-assign protected fields, infer salary through sort/filter/count/export or fetch a print artifact without source permission.
- Preview reflects grant expiry/revocation and role changes, invalidates stale cursors and redacts sensitive provenance. Inspection cannot impersonate or grant access; system/settings admins cannot self-escalate through exception roles or governance edits.

## Implementation status

The backend now has an initial browser-session implementation and `GET /api/v1/access/me`; see [backend implementation status](../../../../backend/README.md) for its installed behavior and verification command. The self-read uses a freshly verified cookie/session context, selected business membership, live branch membership and role grants; it does not authorize domain commands or administrative preview. Field capabilities remain empty because no domain field-policy handlers are installed.

The shared `AccessPolicy.require` foundation is also implemented for authenticated browser actors and low-risk internal resources. It rechecks live identity/epoch, explicit organization/branch scope, optional self ownership and exact permission metadata, returning immutable grant provenance and a request-local decision ID. Restricted/high-risk policies fail closed; the field mask is empty and conveys no field authority. No domain endpoint is installed, and owner record lookup, transaction lock ordering, domain/field registry, approvals and audit persistence remain separate gates. See the backend status for precise limitations and tests.

The installed transport registry now binds the eight existing browser/current-access HTTP method/path pairs to their controller methods, authentication boundary and CSRF owner. Request authorization, the browser authentication bridge and the four session-adapter CSRF exceptions share that immutable allowlist. Startup validates discovered API handlers against it and fails on unmapped, missing, method-unrestricted, substituted or ambiguous bindings. Exact methods only are allowed, including denial of implicit HEAD/OPTIONS. This is not the complete page/action/field/query/artifact/export registry and enables no additional domain route; see [installed endpoint boundaries](../../../../backend/README.md#installed-endpoint-boundaries).

The database initialization foundation now targets PostgreSQL with Boot-managed Flyway, versioned access/session migrations, fail-closed unmanaged-schema handling and a composite session branch/business constraint. H2 is confined to fast tests using those migrations. JDBC timestamp bindings are PostgreSQL-compatible; Testcontainers acceptance is installed but execution remains blocked until a Docker daemon is available. This preserves the existing global login identities and installed permission catalog, not the complete tenant-qualified administration schema above. See the [database setup and verification](../../../../backend/README.md#postgresql-and-versioned-initialization) for required environment variables, migration adoption limits and precise test evidence.

The remaining contracts above are designs, not runtime implementation or validation evidence. The registry must be mapped to installed endpoints, DTO schemas and policy handlers before implementation acceptance. Settings ownership and screens are specified in the [general-settings backend](../general-settings/README.md) and [general-settings frontend](../../frontend/features/general-settings/README.md) designs.
