# Audit and security review — frontend design

> **Core-first delivery priority (8 December 2026):** Every core boundary and C6 operational evidence; continuous mandatory controls. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../../features/audit-security/README.md) · [Backend](../../../features/audit-security/README.md) · [Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md)

## Scope and screen map

Auditor route `/app/audit` and event route `/app/audit/events/:id` provide scoped immutable investigation. Account/role administration belongs to [user access](../user-access/README.md); shared authentication is governed by the browser-session adapter decision, not a second frontend token store.

| Screen | Fields and components | Interaction |
| --- | --- | --- |
| Search | Authorized branch, actor, action, target reference, bounded dates, outcome rows | Apply filters, cursor page, open event. |
| Event detail | Occurred/ingested times where exposed, actor/scope, action, outcome, safe delta, reason, correlation and approval references | Follow individually authorized source links. |
| Export request | Frozen filter summary, count if available, format, reason | Submit scoped export job and review status. |
| Holds | Scope/range, controlled reason reference, version and release evidence | List/open/place permitted holds; release with distinct grant, approved evidence and current ETag. |
| Integrity | Checked range, checked-at/verified-through, missing anchors, gaps and safe evidence | Inspect scoped verification; unknown or partial evidence is never globally verified. |

Use `AuditFilterBar`, `SafeChangeTable`, `CorrelationReference`, `AuditExportStatus`; do not render arbitrary JSON or server HTML as a convenient diff viewer. Unavailable protected fields remain absent, not concealed in CSS or a tooltip.

## API mapping

Under `/api/v1`, bind `GET /audit/events` to the list and `GET /audit/events/{id}` to immutable detail. Bind `POST /audit/exports` to a reviewed filter snapshot and `GET /audit/exports/{id}` to state, count, expiry and an authorized short-lived download. `POST /audit/holds` creates a hold with from/to/reasonRef.

[Platform reads](../../../contracts/platform-reads.md#audit-integrity-and-holds) now defines accepted design DTOs for `GET /audit/integrity`, `GET /audit/holds` and `GET /audit/holds/{id}`. `POST /audit/holds/{id}/releases {approvalRef,reason}` requires release permission, current ETag and operation headers. Render VERIFIED/DEGRADED/FAILED/UNKNOWN only for the returned range; no safe proof means UNKNOWN, not verified. These are design bindings, not runtime implementation claims. [Read models](../../../contracts/read-models.md) and [pilot acceptance](../../../pilot-acceptance.md) govern scope/freshness and acceptance evidence. Unsupported event filters must not be emulated by filtering one loaded page.

The backend's `/security/sessions` token endpoints are trusted server/native contracts, not browser APIs. Use the accepted [browser-session facade](../../../contracts/browser-session.md): `/api/v1/browser` csrf/login/context, step-up challenges/verify, logout/rotate/context-switch. The browser receives only an opaque same-origin `Secure`, `HttpOnly` cookie; access/refresh tokens remain server-only. Follow its CSRF/origin checks and one-use challenges; never persist tokens in browser storage or treat a selected tenant ID as verified context.

## Investigation workflow and privacy

1. Resolve current audit permission and scope; no data query before authorization context is established.
2. Apply bounded server filters and display timezone. New incoming events do not reshuffle a row currently under inspection; offer Refresh.
3. Open immutable safe detail, then authorize any referenced sale/user/approval independently. Audit access alone does not grant payroll/customer access.
4. Export exactly the reviewed scope with a reason and command key. Show pending/failed/expired distinctly; only server-authorized downloads are offered.
5. Place a hold with explicit authorized scope/current policy approval; release only after fresh detail and approval review. Release records evidence without deleting history or triggering immediate purge; no event edit/delete action is present.

Keep sensitive filter values out of URLs/history and analytics. Internal deep links may contain opaque record references but no names, raw customer identifiers or secrets. Do not include safe-change bodies in error reporting. Server data minimization remains mandatory even if the browser hides a column.

## States, concurrency and accessibility

Initial loading, no matching events, unavailable service and permission loss have distinct views. Revocation clears result/detail/export links immediately on awareness and denies subsequent access server-side. Changing scope resets cursor and cancels previous requests. A pending export after revocation is not a reusable file entitlement.

[Operation recovery](../../../contracts/operation-recovery.md) registers `POST /operations {operationType,sourceType,sourceId,sourceVersion,branchId}` before domain commands; send `Operation-Id`, `Idempotency-Key` and applicable ETag. Recover a lost hold/export/release through scoped `GET /operations`/`GET /operations/{id}` and its authorized receipt, even before a resource ID is known. PREPARED/RUNNING/SUCCEEDED/FAILED/RECONCILING/CANCELLED are recovery states, not integrity assertions; local receipt and change commit atomically, external uncertainty remains reconciling and is never retried with a new key. Authentication challenges are outside generic receipt replay. Errors contain safe codes/correlation only; stale hold approval requires fresh review.

Keyboard users can traverse table rows and safe-change fields without color coding. Screen readers hear old/new field labels and redaction descriptions, not unstructured punctuation. LTR-isolate IDs and timestamps in Urdu. Phones use a labeled key/value detail rather than an unreadable wide JSON pane.

## Acceptance scenarios

1. Search a sale correction, grant change and denied action; preserve actor, scope, reason and correlation without leaking protected values.
2. Foreign tenant/branch deep links do not reveal existence or cached event data.
3. Export reflects exact filters and loses download access after expiry/revocation.
4. Scripts in reason/product strings render as text; secrets never appear in UI telemetry or exported safe fields.
5. An auditor cannot mutate sales or grant roles by navigating from an event.
6. Keyboard/Urdu views retain readable safe diffs and date boundaries; missing integrity evidence is not labeled verified.
7. Hold list/detail survives reload, stale release fails and revoked release scope denies access; browser login/rotation/step-up exposes no token response or replayable credential receipt.