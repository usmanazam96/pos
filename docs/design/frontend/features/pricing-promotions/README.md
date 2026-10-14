# Pricing and promotions — frontend design

[Requirements](../../../../features/pricing-promotions/README.md) · [Backend](../../../features/pricing-promotions/README.md) · [Interaction patterns](../../interaction-patterns.md)

## Scope and ownership
- Proposed optional Phase-2 screens; show core catalog schedules without requiring merchants to enable advanced promotions.
- Use shared React/strict TypeScript, Router, TanStack Query, form validation, MUI RTL and i18next patterns without prescribing unverified versions.
- Catalog owns editable price schedules; link to its authorized editor rather than creating a second price editor with independent persistence.
- POS owns final payable, checkout, tenders and refunds; this UI displays server evaluations and never calculates authoritative discount/tax totals.
- Inventory owns availability/reservations/MWA and batch safety; a green promotion badge never certifies stock or trading eligibility.
- Customer tier comes from authorized profile reads; credit AR, purchase AP and asynchronous Phase-2 GL remain outside this screen's write surface.
- PKR amounts and quantities stay decimal strings in form/query state; isolate LTR identifiers in English/Urdu layouts.

## Routes and workspaces
- `/app/b/:branchId/pricing` lists effective catalog schedules and campaigns with scope, interval, status and next action.
- `/app/b/:branchId/pricing/promotions/new` opens a draft editor; the server operation source UUID survives registration and command recovery.
- `/app/b/:branchId/pricing/promotions/:promotionId` displays revision, approval, rule summary, simulator and immutable history tabs.
- `/app/b/:branchId/pricing/promotions/:promotionId/revisions/:revision` is read-only when approved/used; Amend creates a new revision.
- `/app/b/:branchId/pricing/promotions/:promotionId/coupons` requires coupon administration; cashier lookup cannot list codes or customer assignments.
- `/app/b/:branchId/pricing/promotions/:promotionId/redemptions` requires audit permission and links to authorized POS source invoices/returns.
- POS basket embeds a `PricingExplanationPanel`; no separate route duplicates checkout or refund orchestration.
- Branch navigation invalidates draft eligibility, cancels obsolete reads and warns before abandoning unsaved edits.

## Rule editor and schedule views
- `ScheduleTable` shows branch/default, tier, selling unit, conversion basis, PKR price, tax-inclusive flag and effective interval from catalog.
- Display branch timezone next to local date/time inputs and show normalized server instants before approval.
- `RuleScopeForm` accepts included/excluded variants, branches and customer tiers; exclusions are visibly dominant.
- `QuantityBreakEditor` labels all-units versus graduated mode and exposes threshold precision/unit rather than assuming integer quantities.
- `BundleEditor` captures required quantities, substitute groups, repeatability and component reuse policy with readable summaries.
- `BenefitEditor` distinguishes percentage, fixed PKR and configured/bundle price; label caps and reject empty/negative values locally.
- `StackingPanel` displays group, exclusive flag, priority and basis; show deterministic tie-breaking explanation from server simulation.
- `CouponPolicyForm` captures validity, per-customer/total limits and identity requirement; secret raw codes are not copied to telemetry.
- Cost-based warnings render only when returned under cost permission; use a generic approval-needed message for cashiers.
- Submission presents the exact revision hash and changes; modifying the draft invalidates any displayed approval.

## Preview, approval and POS integration
- Simulator accepts representative variant/unit/quantity lines and an optional authorized customer/coupon; it never reserves coupon usage or stock.
- Show candidate rules, accepted/rejected reasons, qualifying quantities, line allocations and tax/net amounts from the evaluation DTO.
- Mark preview expiry and basket hash visibly; a stale preview is not a guaranteed quote or promised redemption.
- Reviewer compares captured revision to active revision, records reason and sees independent-approval restrictions before approval.
- Publish confirms branches and effective interval; suspension confirmation explains that historical sales/returns are unchanged.
- POS displays tier/price origin, each applied benefit, excluded lines and a changed-payable confirmation after re-evaluation.
- Removing a coupon or changing unit/customer invalidates the checkout hash; no optimistic payable is presented as final.
- Return screen displays captured bundle allocation, already-returned quantity and remaining net entitlement from POS, not today's promotion.
- Partial bundle return copy explains that kept items are not repriced; a full-return coupon reinstatement appears only if the server permits it.

## API mapping and read completeness
- Paths use `/api/v1`; complete DTOs and validation are in the backend design, not inferred from screen labels.
- All collection/history summaries extend shared `Page<T> = {items:T[],nextCursor:string|null,asOf:timestamp,sourceWatermark?:string,completeness:COMPLETE|LAGGING|PARTIAL}`; render lagging/partial data distinctly from empty success. Use bounded `cursor`/`limit` and restart the first page on `CURSOR_INVALID`; schedule entries are page items, not an alternate envelope.
- Detail reads include shared `id,version,state,allowedActions` and matching `ETag`; feature capabilities are additive. Job reads follow the shared job schema, including its `operationId` reference; this does not change the Operation response schema.
- `GET /pricing/promotions` sends branch/status/effectiveAt/cursor and receives items, nextCursor and asOf; use a distinct empty-success view.
- `GET /pricing/promotions/{id}` supplies rule/revision/version/capabilities; `/history` supplies paged actor/action/reason/operation references.
- `GET /pricing/schedules` supplies catalog entry IDs, version, price/unit/tier/interval; route edits to product management.
- `GET /pricing/promotions/{id}/redemptions` supplies invoice, benefit and reversal references with masked fields.
- `GET /pricing/promotions/{id}/coupons` supplies paged masked codes/limits/usage/state only to coupon administrators; a cashier cannot enumerate customer assignments.
- `POST /pricing/promotions` and `PATCH /pricing/promotions/{id}` send scope/rule/validity; use returned revision/version/approvalInvalidated.
- `POST /pricing/promotions/{id}/revisions` sends basedOnRevision/changes/reason; never overwrite an approved revision in browser state.
- `/submit`, `/approve`, `/publish`, `/suspend` and `/resume` command suffixes use `POST` with revision/hash/approval/reason as applicable.
- `POST /pricing/promotions/{id}/coupons` sends code/customer/limits; keep returned masked code and coupon ID only in list caches.
- `POST /pricing/evaluations` sends branch/cart/version/customer/lines/coupons and receives explanation/allocation/totals; `GET /pricing/evaluations/{id}` reloads it.
- POS prepare/post uses its existing endpoints and binds returned pricing versions; frontend does not call a separate redemption write.

## Session, recovery and concurrency
- Follow [browser session](../../../contracts/browser-session.md): same-origin authenticated session/CSRF, no bearer tokens in localStorage, and capability-scoped caches.
- Follow [read models](../../../contracts/read-models.md); query keys include authorization epoch, branch, filters, resource and revision, not only campaign ID.
- Register `POST /api/v1/operations` with a stable registration `Idempotency-Key` and `{operationType,sourceType,sourceId,sourceVersion,branchId?}`; consume the shared `Operation` response, whose identity field is `id`, not `operationId`. Recover uncertain registration by source/action discovery or the same registration key.
- Only allowlisted draft/resource creation may use stable client source UUID/version zero, with server create-permission/scope checks and registered UUID uniqueness; registration has no business side effects. Publication, POS redemption and financial posts bind actual persisted owner drafts/reviews and current revisions.
- Send `Operation-Id: Operation.id` and `Idempotency-Key: Operation.commandKey` on the exact domain command, plus applicable `If-Match`; do not invent a domain key or reuse the registration key as the command key.
- Restore with scoped `GET /api/v1/operations?branchId=&sourceType=&sourceId=&cursor=` (`Page<Operation>`) and `GET /api/v1/operations/{id}`; see [operation recovery](../../../contracts/operation-recovery.md). Preserve `version`, `result?{resourceType,resourceId,resourceVersion}`, `safeErrorCode?`, `nextCheckAt?` and `allowedActions[]`; result fetches reauthorize separately.
- Render `PREPARED/RUNNING/SUCCEEDED/FAILED/RECONCILING/CANCELLED` separately from rule state; registration is not publication or redemption.
- Follow shared transitions and immutable terminal results: `FAILED` means owner-proven absence of a successful effect needing reconciliation, not a timeout; cancel applies only to unclaimed `PREPARED`, never a business reversal.
- A lost response disables new submission until authoritative recovery; never generate a new key for an unknown command or enable automatic mutation retries.
- Replay only the identical keyed intent when allowed by recovery; `RECONCILING` offers status refresh/escalation, not another charge or redemption.
- `412 VERSION_CONFLICT` keeps the local draft for comparison, fetches current revision and requires explicit review; never silently merge stacking rules.
- Successful commands invalidate list/detail/history/evaluations and affected POS previews, without optimistic financial or usage-cap changes.

## Errors, permissions and accessibility
- Parse shared problem envelope `{type,status,code,title,correlationId,fieldErrors}`, not a local `message`/`retryable` schema; operation state and authoritative recovery determine safe replay.
- `PRICE_CHANGED`, `COUPON_EXHAUSTED`, `PROMOTION_SUSPENDED` and `APPROVAL_STALE` explain required re-evaluation and focus the affected panel.
- `INVALID_THRESHOLD`, `INVALID_STACKING`, `INVALID_UNIT` and `UNKNOWN_COUPON` map to labeled fields without exposing private customer information.
- `401/403` clears restricted caches and stops writes; `404` avoids leaking scope; `503` retains recovery references and does not imply failure.
- Separate view/draft/approve/publish/suspend/audit/coupon/export controls; server capabilities drive actions but are not substitutes for backend authorization.
- Target WCAG 2.2 AA: keyboard-editable rule rows, named add/remove buttons, focusable error summary and text labels beyond color.
- Dialogs restore focus to the triggering row; live evaluation changes announce totals once without repeatedly interrupting screen readers.
- Small screens stack scope/benefit panels and preserve visible unit/threshold context; no drag-only priority controls.
- Urdu labels are translated while SKU/coupon/PKR strings remain directionally isolated; dates display timezone explicitly.
- Offline mode blocks publication/redemption; do not cache coupon/customer details in persistent browser storage.

## Verification and limits
- UI contract tests cover list/detail/history pagination, read-only revisions, masked costs and capability revocation on open screens.
- Workflow tests cover schedule boundary, mixed-unit break, bundle tie explanation, stale approval and exact frozen partial-return display.
- Recovery tests simulate lost publication/post responses, reload, changed-body conflict and concurrent final coupon use without duplicate commands.
- Keyboard/RTL/mobile checks cover threshold editing, conflict comparison, dialogs, error focus and non-color status distinction.
- Activation requires [pilot acceptance](../../../pilot-acceptance.md); mock previews alone do not certify POS atomic redemption or provider recovery.