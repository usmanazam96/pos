# Owner mobile workspace — frontend design

> **Core-first delivery priority (8 December 2026):** E1 after operational owners; reuse scoped core APIs. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../../features/owner-mobile-app/README.md) · [Backend](../../../features/owner-mobile-app/README.md) · [Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md)

## Scope and navigation

Phase 2 responsive owner workspace within the React application; no separate mobile ledger or checkout. Use `/app/b/:branchId/owner` with Overview, Cash, Stock alerts and Approvals tabs. Organization switching obtains a newly verified context. A native app or push-enabled installable shell requires a separate platform decision; responsive web does not imply native push support.

## Screens and components

| Screen | Composition and fields | Primary interaction |
| --- | --- | --- |
| Overview | Branch/date selector, net sales, gross/discount/returns breakdown, data-as-of and missing-source banner | Open the card's authorized drill-down, preserving interval and definition. |
| Sales | Cursor-paged cards with reference, status, posted time and exact PKR totals | Open immutable sale detail; do not edit from summary. |
| Cash | Till/session cards with opening, in, out, expected, counted and variance | Review session, never treat expected drawer cash as bank/GL cash. |
| Stock alerts | SKU, base quantity/unit, shortage or safety reason, as-of time | Open authorized stock/lot detail; no direct stock edit. |
| Approval inbox | Capability, target, branch, expiry and reviewed version | Review fresh details before Approve or Reject. |
| Preferences | Default authorized branch, locale, timezone | Save versioned preference and refresh scoped content. |

Use `OwnerCard`, `CoverageBanner`, `ApprovalReview` and the shared decimal/date components. Bottom navigation fits small phones; longer approval details are a full page, not a tiny modal. Hide cards for unavailable modules/permissions rather than showing invented zero totals.

## Data/API binding

All paths below are under `/api/v1`; browser route parameters request authorized scope only.

These are accepted design bindings, not implemented runtime claims. [Platform reads](../../../contracts/platform-reads.md#owner-mobile-reads) defines preferences/device DTOs; [read models](../../../contracts/read-models.md) governs coverage and pagination; [pilot acceptance](../../../pilot-acceptance.md) supplies the sign-off evidence gate.

[Browser session](../../../contracts/browser-session.md) is authoritative: use `/api/v1/browser` csrf/login/context, step-up challenges/verify, logout/rotate/context-switch. Only the opaque same-origin `Secure`, `HttpOnly` cookie is browser-held; tokens stay server-only. Clear old scoped queries on verified context switch; `/owner/context` is an owner-specific extension, not an authentication route.

- `GET /owner/context` supplies owner capabilities, authorized branches and server time; general staff bootstrap uses the separate shared browser-session contract.
- `GET /owner/dashboard`, `/owner/sales`, `/owner/cash`, `/owner/stock-alerts` use branch and bounded date/cursor filters; cards display returned coverage/watermarks.
- `GET /owner/approvals` and `/owner/approvals/{id}` load pending and fresh detail with version/ETag.
- `POST /owner/approvals/{id}/decisions` sends decision, reason and targetVersion with `If-Match`, `Operation-Id` and `Idempotency-Key`; display the domain decision, not a locally toggled badge.
- `GET /owner/preferences` loads the editable DTO/ETag before `PATCH /owner/preferences`. Optional `GET /owner/devices` and `/owner/devices/{id}` show safe enrollment/revocation state; device commands remain gated on platform registration and notification support.

## State, recovery and privacy

Approval states are provided by the capability owner. A notification, cached summary or list entry is never approval authority. Fetch detail before review; label expired/unsupported capabilities with no action. Step-up happens through the browser-session adapter. Changes during mobile review produce `412`/domain conflict and require a fresh review rather than automatic retry.

After confirmed approval, show the authoritative decision reference immediately while marking lagging dashboard cards as updating. [Operation recovery](../../../contracts/operation-recovery.md) requires `POST /operations {operationType,sourceType,sourceId,sourceVersion,branchId}` before the domain command; send its `Operation-Id` plus the original `Idempotency-Key`. Recover response loss/reload through current-scope `GET /operations` and `GET /operations/{id}`, then the authorized domain receipt—even if no decision ID was received. Show `PREPARED/RUNNING/SUCCEEDED/FAILED/RECONCILING/CANCELLED` separately from approval state; local receipt and decision commit atomically, external uncertainty remains reconciling, and no new key is used for an unknown retry. No offline approvals or persistent financial snapshots in the initial web design.

Read failures keep only session-permitted stale in-memory cards, explicitly timestamped. Empty alerts means none reported at that watermark, not proof of no risk when coverage is incomplete. Revocation/logout clears private content and query caches. Push previews, if later enabled, carry minimal hints and reopen an authorized route; no salaries or financial totals on lock screens.

## Accessibility and responsive rules

- Use text headings and values rather than chart-only dashboards; provide accessible tables for trends.
- Keep touch targets large and Approve/Reject separated; confirmation names target, version and branch.
- English/Urdu locale switching preserves date interval and values; LTR-isolate references and decimal strings.
- Announce successful decisions once; background refresh does not move focus or reorder a currently reviewed approval.

## Acceptance scenarios

1. Sales card and drill-down reconcile for a branch day crossing UTC midnight, including refunds and discounts.
2. Delayed reports show stale/partial coverage; cash is not mislabeled as a bank balance.
3. Desktop decides while mobile reviews: mobile cannot overwrite or duplicate the decision.
4. Duplicate tap and lost response recover one decision with the same command identity.
5. Revoked branch/device cannot reopen a deep link or download protected detail; cached content clears on awareness.
6. Phone-width, keyboard, screen-reader and Urdu views expose the same actions and safe information.
7. Preferences/device detail reloads retain ETags and masked fields; browser bootstrap exposes no access/refresh tokens, and context switch cannot reuse another business's operation results.