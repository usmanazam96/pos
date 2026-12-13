# User access — frontend design

> **Core-first delivery priority (8 December 2026):** C1-C6 live authorization and usable staff/role administration; continuous mandatory security. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md) · [Requirements](../../../../features/user-access/README.md) · [Backend contract](../../../features/user-access/README.md)

## Boundary and shared baseline
- Implementation status: the [frontend access slice](../../../../../frontend/README.md) provides browser sign-in/context selection and a live, read-only `/access/me` summary with scoped query isolation and fail-closed loading/error states. The administration, approval and domain screens below are still proposed; UI permission codes never authorize server operations.
- These proposed screens map documented backend APIs without asserting deployment; access owns identity/grants/approval authorization, while each business module still enforces its invariants.
- Use React/strict TypeScript/Vite SPA, React Router, TanStack Query, React Hook Form/Zod, MUI RTL and i18next; permission codes come from installed server capabilities, not invented client role semantics.
- Branch URLs and client permission checks guide navigation only; active user/session, live grants, ownership, scope, sensitivity and target state remain server-authoritative.
- This SPA is online-first and does not request offline snapshots or queue financial/high-risk commands. Any future offline capability needs its own approved design; earlier backend snapshot descriptions do not enable it.
- Approval amount summaries preserve decimal strings and server-authoritative values; no client arithmetic can expand an approval's bound amount or scope.

## Routes and screen composition
- `/app/sign-in`, `/app/invitations/accept`, `/app/recovery` and `/app/password-reset` are public authentication-boundary routes, outside protected application content.
- `/app/access/users` uses `UserDirectory`; `/app/access/users/:userId` shows identity/status and independently authorized Grants, Sessions and redacted Audit sections.
- `/app/access/roles/:roleId` uses `RoleCapabilityEditor` grouped by resource/action/risk/sensitivity; selecting a role never implies unrestricted finance/payroll access.
- `/app/access/users/:userId/effective-access` uses `EffectiveAccessPreview`: read-only page → section → action → field tree, authorized scope selector, role/grant provenance, start/expiry, safe deny reasons and conditional requirements. It is not a Login as user screen and never fetches the subject's domain data.
- `/app/access/users/:userId/grants/new` uses `GrantScopeForm` for role, BRANCH/ORGANIZATION, branch, effective dates, reason and required independent approval.
- `/app/b/:branchId/access/approvals/:approvalId` is a branch intent review; `/app/access/approvals/:approvalId` handles explicitly authorized organization/multi-branch intents.
- `/app/access/audit` uses subject/branch/date filters and cursor rows; details/exports stay independently permissioned and require their own contract.
- `/app/access/sessions` is the current-user session/device view using the contracted masked session list; `SessionRevocationDialog` identifies target and consequences, not a password takeover tool.
- `AccessBoundary` gates protected routes, `CapabilityAction` renders permitted actions and `ReauthenticationDialog` uses the shared browser step-up contract, not another operator's password.
- Desktop displays subject and current effective scope beside proposed changes; mobile retains a clear Subject/Action/Scope/Expiry summary before any approval.

## Browser session decision and compatibility
- Follow the proposed [browser-session contract](../../../contracts/browser-session.md): same-origin HttpOnly Secure cookie, CSRF/origin checks, context bootstrap, rotation, logout and action-bound step-up. It is specified, not claimed deployed; no access/refresh tokens reach JavaScript or localStorage.
- Existing `POST /access/sessions` and refresh remain compatible machine/mobile token contracts; this SPA uses `/browser/login`, `/browser/context`, `/browser/rotate` and `/browser/logout` under `/api/v1`, not a silent token-storage fallback.
- Fetch `/browser/csrf` before unsafe browser actions, including login; use returned context capabilities/epoch and `/access/me` only as an authorized supplemental access read. Login/MFA challenge never grants business scope before successful completion.
- `/browser/step-up/challenges` and `/browser/step-up/verify` return single-use action/version-bound proof sent as `Step-Up-Id`; independent approval still requires another authorized actor. Never automatically resubmit the interrupted command after verification.
- Bootstrap/network/auth-state storage failure fails closed with service-unavailable explanation; authenticated empty scope differs from expired/locked session. Context-switch rules preserve unresolved critical till recovery.
- On 401/epoch change revoke the local authorized view, cancel requests and purge protected queries; reauthentication does not silently resubmit an interrupted business mutation.
- Keep passwords, OTPs, invitation/reset challenges and reauthentication material out of URLs after capture, logs, analytics and persistent form stores; use a no-referrer policy on token-entry pages.

## Forms and privilege semantics
- Browser sign-in sends the adapter's username/password and optional bound MFA challenge response; tenant/business selection comes only from verified memberships and context options. Machine login's tenant context/device fields are not copied into a different browser payload; errors avoid revealing user or tenant membership existence.
- Recovery always shows the same acknowledgement; password reset/accept validates token presence and policy without echoing secrets in validation messages.
- Invitation/account creation captures display name, normalized email/phone and requested roles/branches; activation depends on verified contact, credential setup and approved grants.
- Login identity contacts may be unique; do not reuse customer shared-phone uniqueness rules for access identities.
- Grant editor requires explicit organization scope selection or a permitted branch, effective dates and reason; null branch alone never means organization access.
- Show current versus proposed effective permission difference and sensitive delegation requirements; holding a capability is not permission to delegate it.
- Build the editor from the installed registry mapped to the [permission matrix](../../../features/user-access/permission-matrix.md), not hard-coded role names. Page, section, action and field controls are distinct; checking a page does not select every child action or protected field. Unspecified access stays denied; show explicit prerequisites rather than silently expanding grants.
- User exceptions are additional narrow, scoped, expiring roles with reason and required approval. Do not provide direct user Allow/Deny toggles or claim that a restrictive role subtracts another role's grants; reduction uses explicit revocation/replacement and a new effective-access review.
- Show delegation ceilings for class/scope/expiry and all affected holders when editing shared roles. Block self/alternate-account escalation, sensitive recovery/linkage shortcuts and settings-admin payroll escalation; backend checks remain authoritative.
- Role edits, alternate-account creation, employee linkage and protected-identity recovery must not indirectly increase the administrator's own salary/finance privileges.
- Approval summary binds requester, target/version, branch scope, payload hash, amount limit, reason and expiry; changing any bound intent requires new approval.
- No Login as user, administrator-set password takeover or universal Superuser bypass is provided; sensitive grants require an independent designated data steward.

## Workflows and state transitions
- User lifecycle is `INVITED → ACTIVE ↔ LOCKED → DISABLED`; disabled users do not reactivate on login or HR import, and historic attribution is retained.
- Invite/reset tokens are single-use and expiring; expiration shows explicit fresh-recovery guidance, not automatic replay of a consumed challenge.
- Approval follows `PENDING → APPROVED | REJECTED | EXPIRED`, then successful owner command consumes approved intent once; approval alone does not execute the business action.
- A failed owner-module validation leaves approval unconsumed as contracted; stale target/version/expiry or revoked approver must be re-reviewed, not bypassed locally.
- Grant revocation/disable invalidates server sessions/epochs and pending export access; UI removes old scope without waiting for eventual notification.
- Non-waivable expiry, recall, quarantine and regulatory hard blocks never expose Request override, including to owners/managers or import/badge/negative-stock administrators.
- Missing MFA support is disclosed as a policy gap, never shown as MFA enforced; sensitive reauthentication is not substituted with another user's password on the cashier screen.

## API mapping
All paths below are relative to authoritative `/api/v1`; browser adapter and existing machine token transport are explicitly separate.
- `POST /access/sessions` and `POST /access/sessions/refresh` remain machine/mobile token contracts, not SPA calls; `/access/me` is a `GET` returning user, branches, permissions, field capabilities and epoch.
- `POST /access/invitations`, `POST /access/invitations/accept` and `POST /access/users` support invitation/onboarding, not sensitive grant shortcuts.
- `POST /access/recovery-requests` → generic `202`; `POST /access/password-resets` consumes token/new password and revokes sessions.
- `POST /access/sessions/{id}/revoke` revokes a known session; `POST /access/users/{id}/disable` sends reason/required approval → disabled status/epoch.
- `POST /access/roles` creates proposed role/version/approval state; `PATCH /access/roles/{id}` sends permitted versioned edits.
- `POST /access/users/{id}/grants` sends role/scope/dates/reason/approval; `POST /access/grants/{id}/revoke` returns revoked time/epoch, preserving history.
- `POST /access/approvals` creates owner-validated intent; browser `POST /access/approvals/{id}/approve` sends `Step-Up-Id` and reason, while existing machine reauth-token semantics remain compatible; `/reject` sends reason.
- `GET /access/audit` supplies authorized subject/branches/dates/cursor history; the former offline-snapshot proposal is deferred outside this release.
- `GET /access/users/{id}/effective-access` uses the [preview contract](../../../features/user-access/README.md#effective-access-preview), requires `access.effective.read` and authorized inspection scope, and displays `asOf`, epochs and policy/registry versions. Sensitive provenance requires independent `access.sensitive.inspect`; hidden details never appear in client payloads or counts. No subject cookie/token is issued.

## Loading, failures and concurrency
- Do not render previously privileged navigation while bootstrap loads; show an accessible loading boundary, then explicit No assigned branches if authenticated scope is empty.
- Query keys include subject/session scope, authorization epoch, branch set and field capabilities; never prefetch restricted cost/payroll data and then hide it by role label.
- Authenticated management commands use `Idempotency-Key`, no automatic mutation retries, and stable body/target; draft role/user/grant edits use `If-Match` where endpoints exist.
- Public login/recovery/challenge actions use backend challenge single-use/rate-limit semantics, not fabricated tenant-scoped idempotency keys before identity verification.
- Register high-risk subject/approval revision through [operations](../../../contracts/operation-recovery.md), then submit with `Operation-Id` and registered `commandKey`. Unknown grant/disable/approval outcomes use authorized discovery, never blind repeat; sign-out/revoke uncertainty still clears local private views.
- `412` requires fresh permission-difference review; `DELEGATION_DENIED`, `SELF_APPROVAL` and `SENSITIVE_GRANT_REQUIRED` explain permitted next steps without offering bypass controls.
- 429 displays a respectful retry delay; 401 login remains generic, 404 hides subjects, and auth-service failure never treats a cached grant as permission to proceed.
- Refresh/reconnect only reloads authorization/read state; no automatic login retry, refresh-token reuse loop or replay of a denied financial action.
- Effective preview reloads after role/grant changes, scope changes, focus/reconnect and a bounded foreground refresh (30 seconds while visible); optional epoch notifications trigger immediate invalidation. Clear stale capabilities while refreshing or unavailable, discard all preview pages on `409 ACCESS_PREVIEW_STALE`, and show an explicit unavailable state on503. Server live checks, not polling, enforce revocation; preserve filters only, never treat prior ALLOW as command authority.

## Privacy, accessibility and mobile
- Security administration is not salary/finance read; metadata/audit summaries are redacted and no screen/log exposes passwords, factors, national IDs or private business payloads.
- WCAG 2.2 AA target: allow password-manager paste/autofill, accessible password reveal, keyboard grant matrix, focus-trapped/restored dialogs and text plus color status badges.
- Do not require memory puzzles or transcription-only barriers where an accessible alternative is available; MFA/reauthentication UI must support the actually contracted mechanism.
- Touch layouts replace dense matrices with grouped capabilities and explicit scope summaries; avoid swipe-to-approve/revoke and keep focused confirmation actions unobscured.
- Urdu RTL labels preserve display names while LTR-isolating login identifiers, branch/user/SKU references, permission codes, dates and decimal approval amounts.

## Contract completion and remaining boundaries
- [Business reads](../../../contracts/business-reads.md#user-access-and-shortcuts) defines paginated user/role/grant/session/approval and permission/delegation reads, histories and invitation delivery. [Backend additions](../../../features/user-access/README.md#review-contract-completion) define versioned user/pending-grant edits, invitation resend and approval cancellation.
- Browser login challenge and step-up are specified separately; factor enrollment/recovery administration, unlock/reactivate and employee-link governance remain dedicated sensitive workflows, never inferred from generic user PATCH.
- Durable command discovery now uses operations; push revocation transport is optional and not the security boundary. Server live epoch checks and context reload deny stale privileges even without push delivery. API/session deployment remains a launch verification gate.

## Shortcut preferences workspace
- Unified general settings links here without taking ownership of preset APIs. `settings.preferences.manage-own` permits only the authenticated user's allowed overrides; administrator presets require `access.shortcuts.manage` and delegated scope. Shortcut availability always intersects domain permissions and locks.
- `/app/preferences/shortcuts` is owned by access settings. Load `GET /preferences/shortcuts?branchId&tillId` for effective map, composite ETag, preset chain, action catalog, locks and disabled reasons; show system → branch → till → user provenance next to each binding.
- Administrator preset list/detail use `GET /shortcut-presets` and `GET /shortcut-presets/{id}`; create uses POST, edits/deactivation use versioned PATCH with reason and required approval. User save uses `PUT /preferences/shortcuts` with `baseEffectiveVersion`/override rows and `If-Match`; Reset uses DELETE with branch/till query and the same concurrency guard, returning inherited effective map.
- Preserve unsaved choices on412, reload changed preset/catalog, and require conflict review again.422 conflict identifies action/scope; reserved keys, unsupported actions and locked changes cannot be saved. Buttons and accelerators share action handlers/live authorization; no script, macro, arbitrary URL or direct Pay/refund/approval shortcut.
- Preview/test keyboard mapping before save and apply only at idle interaction boundary: no held key, scan, IME composition, blocking modal or unresolved payment. F9 opens review only; ignore repeat/scanner terminators, keep Enter/Tab focus behavior and Urdu input. Sign-out/context change clears prior user's map; bundled versioned safe preset remains fallback only until these APIs are implemented, not private browser-stored overrides.

## Unified settings navigation and field controls
- General-settings pages use `settings.read` for safe summary, `settings.business.manage` for allowed business fields, `settings.regional.manage` for authorized timezone/locale defaults and `settings.preferences.manage-own` for self-only preferences. Display PKR as fixed read-only currency, with no FX input or currency selector; personal display preferences never change accounting/business dates.
- Invoice content/numbering, tax/accounting/fiscal rules, print profiles and hardware tabs use the owning permissions in the matrix, not a generic settings-admin check. Deep links can open an independently authorized domain page without granting unrelated settings sections. Required statutory invoice fields cannot be hidden; historical receipts preserve captured facts and timezone semantics.
- Field capability metadata controls edit/read rendering, but forbidden values must already be omitted server-side. Do not preload salary, cost, bank, national-ID or secret values and hide them with CSS; deny protected filters, exports, previews and downloads too. System admin, finance and payroll are separate role examples, not an implicit owner role hierarchy.

## Acceptance scenarios
- Two role editors race and the stale ETag fails412; grant revocation removes an action from effective shortcut availability. Conflicting user/till F9, reserved Ctrl+P and direct-finalize action IDs fail validation; Reset restores inherited defaults, and the next cashier never inherits overrides.
- Cashier guessing another branch's URL/ID or export cannot read/write there; explicitly permitted organization views still enforce field masks and owner restrictions.
- Revoking a branch grant or disabling a user during an open detail/export clears the shell/cache and blocks subsequent server reads/writes; attribution remains intact.
- Self-approval, stale/forged/replayed intent or revoked approver fails; owner stock failure does not consume approval, and no approval overrides hard safety blocks.
- Alternate-account creation/role edit/employee linkage/recovery as security admin cannot produce salary access or impersonate a protected employee.
- Expired/reused invite/reset and rate-limited login show safe generic states without secrets; unsupported MFA and specified-but-unverified browser transport are not claimed implemented.
- Keyboard/password-manager/mobile/Urdu grant and approval flows preserve focus, scope and numeric intent; offline high-risk actions remain disabled with no queued replay.
- Effective preview changes after exception expiry/revocation, gives no impersonation, redacts sensitive grant provenance and clears stale results on refresh failure. A page reader cannot trigger an unauthorized action or retrieve a hidden field through an export or direct API call.
- Settings-only administrator can edit allowed business/regional fields but cannot change PKR, grant payroll, configure fiscal/tax/printing or read finance merely by opening unified settings. See the [general-settings frontend](../general-settings/README.md) and [backend authorization boundaries](../../../features/general-settings/README.md); these are proposed screens/contracts, not implementation evidence.