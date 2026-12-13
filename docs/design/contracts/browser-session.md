# Browser authentication and context contract

[Contract catalog](README.md) · [Security backend](../features/audit-security/README.md) · [Frontend architecture](../frontend/architecture.md)

## Boundary and session model

Use a same-origin browser-session adapter in the backend. Existing machine/mobile token contracts remain separate; browser endpoints delegate to the same identity and authorization services and never return access/refresh tokens. No second password, role or permission database is introduced. Only allowlisted domain APIs can be delegated; this is not an arbitrary proxy.

Store an opaque random session ID in `__Host-pos-session`, with `Secure; HttpOnly; SameSite=Lax; Path=/`, no Domain. Use HTTPS even for production LAN tills. Store only a one-way session-ID digest server-side; encrypt any retained identity-provider credentials separately. Return `Cache-Control: no-store` for session/context/authenticated responses. The pre-login CSRF session uses `__Host-pos-pre-session`, a separate random cookie with the same host/security attributes and five-minute lifetime; consume it on successful authentication.

Default policy: 15-minute inactivity lock, 12-hour absolute session lifetime, five-minute step-up validity and five-minute challenge lifetime; all server-enforced and configurable only under reviewed security policy. A locked browser requires reauthentication before reading business data. Background polling does not extend operator activity. Expiry or logout does not cancel committed commands or provider reconciliation.

Session fields: `sessionIdDigest`, `identitySessionId`, `userId`, verified `tenantId`, authorized context, `authorizationEpoch`, created/lastInteractive/idleExpiry/absoluteExpiry timestamps, authentication level, revocation version and CSRF digest. Audit safe event metadata, not credentials, OTPs, cookie values or response bodies.

## Endpoints

All paths below are under `/api/v1/browser`. JSON request/response DTOs use UUID strings and UTC timestamps. Every POST, including login/logout, requires `X-CSRF-Token` bound to its pre-login or authenticated session and exact allowed `Origin`; reject absent/unapproved Origin for this browser-only unsafe surface. Machine clients use separately authenticated non-cookie endpoints.

| Method/path | Request | Response and behavior |
| --- | --- | --- |
| `GET /csrf` | No credentials required; same-origin fetch | `200 {csrfToken,expiresAt}`; creates pre-login session if anonymous, otherwise token for current session. No business side effects. Never allow credentialed cross-origin reads. |
| `POST /login` | `username,password,challengeId?,factorResponse?` | `200 {status:AUTHENTICATED,context}` + new session cookie, or `202 {status:MFA_REQUIRED,challengeId,methods,expiresAt}`. Challenge grants no business access; factor fields allowed only with challenge. Invalid combinations rejected. |
| `GET /context` | Authenticated cookie | `200 Context`; `401 SESSION_EXPIRED/SESSION_LOCKED` or `409 CONTEXT_SELECTION_REQUIRED`. No tenant supplied as an authority. |
| `POST /context-switch` | `targetBusinessId,branchId?` selected from verified memberships | `200 Context`; validate membership, rotate session/CSRF and clear prior context. Deny switching while requester has unresolved critical till operations; recovering operators use authorized recovery workspace. |
| `POST /step-up/challenges` | `purpose,resourceType,resourceId,resourceVersion,payloadDigest` | `201 {challengeId,methods,expiresAt}` bound server-side to actor/session/current authorization and exact action revision. It neither approves nor executes a command. |
| `POST /step-up/verify` | `challengeId,method,factorResponse` | `200 {stepUpId,expiresAt}` opaque server-stored proof. Single-use by the bound command; no reusable MFA secrets returned. |
| `POST /rotate` | No business body; active authenticated session | `200 Context` + rotated cookie/CSRF. Does not extend absolute expiry or bypass lock. A second racing rotation receives `409 SESSION_ROTATED`, never resurrects the old session. |
| `POST /logout` | No business body | `204`, revoke current session, expire cookie and invalidate context. Repeated logout with valid CSRF is safe; an already expired session clears the cookie. Separate authorized session revocation handles all devices. |

The implemented context-switch slice commits a closed, safe `BROWSER_CONTEXT_SELECTED` audit event in the same transaction as session rotation. Audit storage failure returns `503 AUDIT_UNAVAILABLE` in the shared problem envelope, without a replacement cookie; the original session and audit sequence remain unchanged. No cookie, CSRF value, credential or response body is recorded. This does not implement the remaining session-security or audit investigation designs; see [backend status](../../../backend/README.md).

After final credential/MFA verification, if no business context can yet be selected, login returns `409 CONTEXT_SELECTION_REQUIRED` with a restricted authenticated cookie. This cookie allows CSRF/context-options/context-switch/logout only, not business APIs. Fetch a fresh `/csrf` and `GET /context-options?cursor=&limit=` returning `Page<{businessId,name,authorizedBranches:[{id,name}]}>` using shared page metadata; choose only a verified membership. A challenge alone never grants this selection session. Bound branch lists contain only current authorized memberships and are subject to documented deployment response-size limits; never truncate authorization silently.

`Context` contains `userId`, `businessId`, `displayName`, `authorizedBranches[{id,name}]`, `activeBranchId?`, `capabilities[]`, `authorizationEpoch`, `enabledModules[]`, `locale`, `timezone`, `serverTime`, `idleExpiresAt`, `absoluteExpiresAt`, `authenticationLevel`, `csrfToken`. Membership selection is exposed only after credential/MFA verification; `GET /context-options` returns permitted businesses/branches without financial data when selection is required. A business selection is validated by identity, not converted directly into an arbitrary tenant header.

The [OpenAPI baseline](openapi.yaml) defines wire lengths, UUIDs, UTC date-time formats, nonnegative integer revisions, bounded page limits and closed request properties for these routes. Step-up `payloadDigest` is lowercase SHA-256 of the owner's canonical reviewed payload, recomputed/verified by the server; it is not a client assertion of permission. Registry codes and factor methods must belong to the server allowlist even when their schema is an extensible string.

## CSRF, rotation and authorization

- Bind CSRF tokens to random pre-session/session secrets; compare in constant time. Accept JSON only on unsafe routes; no tokens in URLs/logs. Origin and SameSite supplement, not replace, the token check. Reject credentialed CORS outside the configured origin.
- Rotate identity and CSRF after successful login, step-up when policy requires, business switch, password change and explicit rotation. Clear the old cookie/session atomically; concurrent writes with old credentials fail closed and are recovered by operation lookup, not replayed automatically.
- A valid session does not freeze grants. Recheck live authorization and resource branch on each request and dispatch; increment epoch on grants/policy changes and invalidate caches across tabs. Denied/expired step-up fails the command before mutation.
- Domain commands supply `Step-Up-Id` where required alongside operation/idempotency keys. Bind consumption to the domain transaction; a replay of an already committed command is authorized against its stored result, not a second use of the proof. A distinct approver rule still requires another actor.
- Username/password errors are uniform and rate-limited; never reveal user existence. Use `401 INVALID_CREDENTIALS`, `401 SESSION_EXPIRED`, `403 CSRF_INVALID`, `403 STEP_UP_REQUIRED`, `409 CHALLENGE_EXPIRED/CONTEXT_SELECTION_REQUIRED`, `429 AUTH_RATE_LIMITED` with safe shared error envelope. No credential details in field errors.
- Session revocation removes browser access immediately on the server, but cannot erase paper/downloads or pixels on a disconnected device. UI clears private views, queries and drafts on lock/logout; cross-tab messages contain invalidation only.

## Required verification

Prove login CSRF rejection, session-fixation prevention, MFA challenge expiry/attempt limits, step-up revision binding, cross-tenant context switching denial, concurrent rotation and logout, and revocation during export/operation discovery. Simulate response loss during login/posting; context and durable operation lookup recover without duplicate business actions. Check cookie flags, no-store headers, no browser tokens and no sensitive logging in actual deployed same-origin configuration.