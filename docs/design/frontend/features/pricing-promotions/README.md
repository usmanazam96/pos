# Pricing and promotions — frontend design

> **Core-first delivery priority (8 December 2026):** C1/C2 base pricing and required basic discount/tax snapshots; E1 advanced campaigns; P1 screen refinements. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Schedule/basket navigation](../../../contracts/pricing-schedule-basket-links.md) now appends inspected variant/unit references as new lines and opens independently authorized captured-price details from saved previews. Two features are implemented in the current batch; automated verification is deferred.

Latest rule-browser verification on 8 December: all 359 frontend tests across 41 files and the production build pass for priority/group controls and variant-scope inspection/filtering. Earlier pending/baseline notes below are superseded. Browser/device acceptance remains separate.

[Rule variant-scope tools](../../../contracts/pricing-rule-variant-scope.md) add paged read-only reference inspection and UUID configuration filtering. These additions complete the current four-feature browser batch; verification is tracked in implementation status.

[Rule organization controls](../../../contracts/pricing-rule-organization.md) now support local numeric priority ordering and stacking-group presence/text review, preserving draft forms and selected record bindings. Two features are implemented in the current batch; tests/build remain deferred.

Latest schedule-batch verification on 8 December: all 355 frontend tests across 41 files and the production build pass for exact-price/reference checks, chronology and timestamp filtering. Earlier pending/baseline notes below are superseded. Browser/device acceptance remains separate.

[Schedule chronology](../../../contracts/price-schedule-chronology.md) now adds start-date ordering and timestamp containment within the returned window. Offset/fraction-aware comparison preserves half-open boundaries. These additions complete the current four-feature schedule batch; verification is tracked in implementation status.

[Schedule price/reference validation](../../../contracts/price-schedule-input-validation.md) now identifies malformed create-form values with associated errors and focus while preserving inputs. Two features are implemented in the current batch; tests/build remain deferred.

Latest rule-editor verification on 8 December: all 348 frontend tests across 39 files and the production build pass for copy/reset, numeric validation and variant scope validation. Earlier pending/baseline notes below are superseded. Browser/device acceptance remains separate.

[Rule numeric/scope validation](../../../contracts/pricing-rule-validation.md) now blocks malformed local create/revise input with field-associated errors and focus, preserving correction text. These additions complete the current four-feature rule-editor batch; verification is tracked in implementation status.

[Rule copy/reset](../../../contracts/pricing-rule-copy-reset.md) adds saved-value templates for new disabled drafts and a clear-create action. Both confirm dirty replacement, preserve focus and lock during unresolved commands. Two features are implemented in the new batch; verification is deferred.

Latest history-batch verification on 8 December: all 341 frontend tests across 38 files and the production build pass for search, chosen baselines, ordering and adjacent review. Earlier pending/baseline notes below are superseded. Browser/device acceptance remains separate.

The [returned-history ordering and review controls](../../../contracts/pricing-rule-history-order.md) add numeric chronology and adjacent filtered-match stepping, with cross-page list updates and focus. This completes the current four-feature history batch; verification is tracked in implementation status.

[Rule-history search and chosen-baseline review](../../../contracts/pricing-rule-history-navigation.md) now operate on verified returned revisions without changing editors or issuing lookups. Two features are implemented in the current batch; automated verification remains deferred.

Latest snapshot-review verification on 8 December covers all 337 frontend tests across full/corrected-focused runs and a passing production build. Earlier pending/baseline notes below are superseded; see implementation status for the duplicate-expiry correction. Browser/device acceptance remains separate.

[Snapshot context](../../../contracts/pricing-snapshot-context.md) adds advisory device-clock expiry and captured source identity/version review to both saved-result paths. These two features complete the current four-feature review batch; checks are tracked in implementation status.

The shared saved-preview viewer now offers [line search/paging and captured rule-revision review](../../../contracts/pricing-snapshot-review.md), using stored facts only. Two features are implemented in the current batch; tests/build remain deferred.

[Basket removal recovery](../../../contracts/pricing-basket-removal.md) now supports one-level undo and conservative empty-line cleanup. Exact values and stable IDs are retained; later edits to surviving lines remain intact. This completes the current four-feature validation/ordering/removal batch.

[Basket line ordering](../../../contracts/pricing-basket-order.md) now supports adjacent up/down moves with stable IDs, exact text and focus following the moved line. Unknown commands lock the controls. Feature two of the current batch awaits verification.

[Inline basket validation](../../../contracts/pricing-basket-validation.md) now associates errors with source/variant/unit/quantity inputs and blocks malformed requests without clearing values. Feature one of the new batch awaits automated verification.

Latest batch verification on 8 December: all 326 frontend tests and the production build pass for inspected-value copying, interval review and UTC/local selection. Earlier pending/baseline notes below are superseded. Browser/device acceptance remains separate.

The create editor now offers [explicit UTC or browser-local interpretation](../../../contracts/price-schedule-timezone.md). Mode changes update UTC review and dirty state; captured requests remain fixed during recovery. This completes the current three-feature batch; verification is tracked in implementation status.

[Schedule interval review](../../../contracts/price-schedule-period.md) shows browser timezone and UTC instants and rejects invalid calendar/equal/reversed ranges before submission. Field-associated errors preserve all other inputs. Feature two of the current batch awaits verification.

[New schedule from inspected values](../../../contracts/price-schedule-copy.md) now pre-fills the authorized create editor from verified detail, preserving exact price/flags and requiring new dates. Dirty replacement and command/branch guards apply. Feature one of the new batch awaits verification.

Latest schedule-batch verification on 8 December: all 318 frontend tests and the production build pass for returned-window filtering/paging, unsaved schedule protection and form reset. Earlier pending/baseline notes below are superseded. Browser/device acceptance remains separate.

The [clear schedule form action](../../../contracts/price-schedule-reset.md) confirms dirty reset, restores empty defaults and focuses Variant ID while preserving saved records and browsing state. It completes the current three-feature schedule batch; verification is tracked in implementation status.

[Unsaved schedule protection](../../../contracts/price-schedule-unsaved.md) adds exact field tracking, header/unload guards and command-time input locks for catalog managers. Confirmed writes preserve values and advance their captured baseline independently of list refresh. Feature two of the current batch awaits automated verification.

The schedule browser now supports [returned-window filters and paging](../../../contracts/price-schedule-filtering.md), preserving independently loaded detail and editor state. Feature one of the new batch is implemented; automated verification is deferred.

Latest verification on 8 December: unsaved basket protection passes all 312 frontend tests and the production build, superseding earlier baseline counts below. Browser/device acceptance remains separate.

[Unsaved basket protection](../../../contracts/pricing-basket-unsaved.md) tracks exact source/line/time inputs, protects explicit workspace header navigation and supported browser unload, and labels saved amounts when inputs differ. Unknown commands block header departure. Test/build verification was requested immediately for this addition.

Simulator batch verification: all 311 frontend tests and the production build pass on 8 December for duplication, evaluation-time selection and new-basket reset. Earlier deferred verification notes below are superseded. Browser/device acceptance remains separate.

The [new basket action](../../../contracts/pricing-new-basket.md) confirms clearing local simulator inputs and creates fresh source/line identities. Saved snapshots remain available by ID, and unresolved commands prevent reset. This completes the current three-feature simulator batch; verification results are tracked in implementation status.

The [evaluation time selector](../../../contracts/pricing-evaluation-time.md) defaults to submission time or accepts an explicit ISO timestamp with timezone. Retries retain the captured instant; saved previews display their stored evaluation time. Current simulation rules still apply. Verification is deferred at feature two of the current batch.

The [basket editor](../../../contracts/pricing-basket-duplication.md) duplicates line inputs with new identities and keyboard focus, bounded at 100 lines. Simulation inputs lock during unresolved commands. Verification is pending feature three of the new batch.

The [rule browser](../../../contracts/pricing-rule-browser.md) supports local name/ID, status/type filtering and returned-window paging. The [rule editor](../../../contracts/pricing-rule-editor.md) protects dirty revision switching/cancellation, retains the original concurrency baseline and locks unresolved command fields. The three-feature batch, including detailed history review, passes 306 frontend tests and the production build on 8 December; earlier queued-verification notes below are superseded.

Detailed [rule revision review](../../../contracts/pricing-rule-history-review.md) now compares a selected revision with its exact stored predecessor, with typed empty/falsy displays, matching-field filtering and 20-row local pages of the bounded owner window. Reads are scoped/cancellable and never alter the rule editor. Verification is queued for the user-requested batch of 3–4 features.

Installed [preview line breakdown](../../../contracts/pricing-preview-breakdown.md) now renders recorded quantities/amounts in both newly created and reopened simulations. One line at a time exposes captured price/mapping revisions, tax flags and rule allocations (20 per page). It makes no reference lookups or calculations. Failed/offline recovery hides prior facts; branch/epoch changes clear current preview state and cancel stale recovery reads.

The installed schedule browser validates variant input, reads the existing bounded catalog list with cancellation/scope binding, and opens an independent inspector from each row. It hides stale rows on loading/failure/offline state and separates confirmed price-write status from subsequent list-read failures. A read retry never repeats an accepted write. See [browser behavior](../../../contracts/price-schedule-inspector.md#variant-schedule-browser).

Installed [stored schedule inspection](../../../contracts/price-schedule-inspector.md) accepts a known price-schedule UUID and displays exact stored price/unit/scope/tax flag/dates/revision through the existing owner read. Catalog-only readers can enter the core schedule workspace without promotion capabilities; promotion controls retain their independent grants. The new inspector is scoped/cancellable, hides old results on failure/offline/input changes and performs no writes or effective-price resolution.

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

Installed subset: the pricing workspace can reopen a saved retail simulation by a known snapshot UUID through the existing evaluation GET endpoint. Live `pricing.read` and an active branch gate this control; no simulation-create permission is needed for this read. The view shows captured totals, digest, creation and expiry, clears previous amounts on lookup changes/errors, and cancels replaced/unmounted reads. Query identity includes user, business, branch and authorization epoch; data remains in memory. This does not implement operation discovery after a lost response or promotion redemption.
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
