# Warranty and repairs — frontend design

> **Core-first delivery priority (8 December 2026):** E1 after core owners and selected custody/WIP/claim gates. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../../features/warranty-repairs/README.md) · [Backend](../../../features/warranty-repairs/README.md) · [Interaction patterns](../../interaction-patterns.md)

## Scope and presentation
- Optional Phase-2 service desk for merchants with approved custody/repair processes; hidden when the feature is disabled, not a generic-retail prerequisite.
- Shared React/strict TypeScript, Router, query/form and English/Urdu RTL patterns apply; all financial and quantity state uses decimal strings.
- Repair manages job/custody/consent only; POS billing/refund, inventory parts/MWA, purchase AP and credit AR are linked owner workflows.
- Never display customer-owned devices as sellable inventory or include them in a stock/value badge.
- Warranty start/end and policy are captured server facts; browser dates cannot decide entitlement or alter original sold serial identity.
- The documented screens/contracts are design targets; unavailable owner ports disable activation rather than enable a local workaround.
- [Owner handoffs](../../../contracts/owner-handoffs.md) specifies POS pre-issued-part billing; it is specified, not implemented, and activation requires tested owner integration without a second stock issue.

## Routes and components
- `/app/b/:branchId/repairs` shows jobs filtered by state, assignee, due date and serial, with separate overdue-custody/consent/parts counts.
- `/app/b/:branchId/repairs/new` offers original-sale lookup or external-proof intake; label unverified warranty explicitly.
- `/app/b/:branchId/repairs/:jobId` contains Summary, Custody, Diagnosis, Estimates, Work, Billing and History tabs.
- `/app/b/:branchId/repairs/:jobId/estimates/:revision` presents immutable line details and consent evidence for the selected revision.
- `/app/b/:branchId/repairs/:jobId/handover` runs item/accessory/recipient confirmation independently from printing.
- `/app/b/:branchId/repairs/claims` lists supplier claims; `/:claimId` shows supplier decisions, custody references and linked purchase credit/receipt.
- `CustodyBanner` always names current custodian/location and unreturned accessories, including while supplier decisions are pending.
- `EntitlementPanel` separates confirmed, excluded and needs-review coverage; never use a generic green Warranty label for uncertain claims.
- `RepairTimeline` shows actor/time/reason, estimate revision, movement/invoice/claim links and recoverable operation reference.

## Intake and evidence
- Capture customer/contact reference, sale line, model, serial, fault, condition, accessories and promised inspection time with required-field guidance.
- Scanner input has a labeled manual alternative; preserve serial/IMEI leading zeros and do not automatically merge duplicate-looking items.
- Read back model/serial/condition before intake confirmation and explain that the receipt records custody, not a stock purchase.
- Evidence controls use protected references, allowed type/size messaging and accessible descriptions; no photos/contact details in telemetry or persistent draft caches.
- Show warranty policy snapshot and missing proof from the entitlement query; an exception requires authorized reason/evidence, not a client checkbox.
- A printable custody receipt appears only after confirmed intake; printing failure offers reprint of the same receipt, never Repeat intake.
- Branch/custody-location mismatch is a blocking field error; selecting a sellable inventory location is not an intake shortcut.

## Estimates, consent and technician work
- `EstimateEditor` separates merchant parts, customer-supplied parts, labor/service, diagnostics, tax, covered amount and customer payable.
- Label quantity/unit, customer price and authorized cost separately; technician-only responses do not cache hidden cost columns.
- Display validity, scope, target completion and replaced-parts disposition with the server-calculated maximum customer amount.
- Consent panel shows exact estimate revision/hash and amount; capture decision, evidence reference and acknowledgement time.
- Changed scope/amount marks previous consent stale and disables Start/Issue until the server confirms new approval.
- Decline flow shows only previously authorized diagnostic fee and custody-return obligations; it does not submit a full repair invoice.
- Work panel displays reserved, issued, unused-returned and installed quantities by owner movement reference, not editable stock balances.
- Part issue selects lot/serial where required and shows safety errors; a manager cannot dismiss hard recall/expiry blocks.
- Serial replacement records removed/installed references and owner resolution link; original sale serial remains read-only.
- Completion requires test results and disposition of unused/replaced property; technician completion does not mean paid or handed over.

## Billing, claims and handover
- Final bill preview shows approved customer amount, POS source references and already-issued part allocations so invoice posting cannot reissue stock.
- Authorized cost views distinguish repair WIP, billed COGS and covered-service expense; billed parts return through POS, never through unused-parts return. Preparation supplies a persisted POS cart/review revision for billing recovery; no browser `skipStock` override exists.
- POS owns tender/shift/credit/refund screens; repair receives returned invoice/financial disposition and does not maintain a local paid balance.
- Covered work displays No customer charge with source cost/coverage references, not an invented zero-cash receipt.
- Supplier claim view distinguishes requested credit, accepted remedy and purchase-posted credit; only the last affects AP.
- Supplier shipment/return updates custody with acknowledgement; replacement receipt follows its owner workflow and does not auto-add a customer device to stock.
- Handover confirms recipient, serials, accessory checklist and acknowledgement, and warns about unresolved payment/claim obligations.
- Close displays server-required conditions; an uncollected item remains in custody even when the estimate was declined or cancelled.
- Cancel shows required part disposition, fee/refund and item return; never present Delete job after effects exist.

## API and server state
- All domain paths are under `/api/v1`; `GET /repairs/jobs` returns paged state/custodian/due/version/asOf; `GET /repairs/jobs/{id}` returns complete permitted tabs and `ETag`.
- Every collection/history summary extends shared `Page<T> = {items:T[],nextCursor:string|null,asOf:timestamp,sourceWatermark?:string,completeness:COMPLETE|LAGGING|PARTIAL}`; paged custody events are `items` with current-custodian metadata. Use bounded `cursor`/`limit`, restart on `CURSOR_INVALID`, and distinguish lagging/partial data from empty success.
- Detail DTOs include shared `id,version,state,allowedActions` and matching `ETag`; capabilities are additional metadata. Async status reads extend the shared job schema, including its `operationId` reference, not an Operation identity alias.
- Detail/history/custody/estimate reads use `/jobs/{id}/history`, `/custody`, `/estimates/{revision}` and return paged events or immutable estimate DTOs.
- `GET /repairs/warranty-entitlements` sends saleLineId/serial/claimAt; `GET /repairs/claims` and `/{id}/history` support full claim reload/audit.
- `POST /repairs/jobs` sends intake DTO; `PATCH /repairs/jobs/{id}` changes only permitted assignment/fault/promise fields.
- `POST /repairs/jobs/{id}/assessments`, `/estimates`, `/consents` and `/start` send diagnosis/evidence, line scope, exact consent revision and consentId as applicable.
- `/parts/reserve`, `/parts/issue`, `/parts/returns` use `POST` with approved scope and source quantities; consume returned reservation/movement/cost references.
- `/serial-replacements`, `/custody-transfers` and `/complete` use `POST` with lineage, acknowledged parties/items or test/disposition fields respectively.
- `POST /repairs/jobs/{id}/prepare-billing` sends estimate/register/shift/tender plan and returns POS cart/checkoutHash/expiry/totals; changed estimate or funding requires fresh preparation.
- `/billing`, `/handover`, `/close`, `/cancel` use `POST` and render returned invoice/custody/remaining-obligation state, not assumed success.
- `POST /repairs/jobs/{id}/claims` and `POST /repairs/claims/{id}/decisions` carry source/remedy/evidence and purchase owner references.
- `POST /repairs/claims/{id}/send` carries an existing custody transfer, evidence and approved supplier destination; show outbox submission progress from claim detail/history, not immediate Sent on click.
- Follow [read models](../../../contracts/read-models.md); keys include authorization epoch/branch/job/revision, and history pagination does not reorder custody events by client time.

## Recovery, errors and authorization
- [Browser session](../../../contracts/browser-session.md) supplies authenticated cookie/CSRF behavior; never store credentials or evidence payloads in localStorage.
- Register `POST /api/v1/operations` with a stable registration `Idempotency-Key` and `{operationType,sourceType,sourceId,sourceVersion,branchId?}`; consume shared `Operation` with identity field `id`, not `operationId`. Uncertain registration uses source/action discovery or the same registration key.
- Stable source UUID/version zero is only for allowlisted draft/resource creation, with server create-permission/scope checks and registered UUID uniqueness. Registration has no business side effects, including custody intake; parts issue, billing/refunds and other financial posts bind actual persisted owner drafts/reviews and current revisions.
- Bind `Operation-Id: Operation.id`, `Idempotency-Key: Operation.commandKey` and applicable `If-Match` under [operation recovery](../../../contracts/operation-recovery.md); the registration key is not the domain command key.
- Reload scoped `GET /api/v1/operations?branchId=&sourceType=&sourceId=&cursor=` (`Page<Operation>`) and `GET /api/v1/operations/{id}` before further work. Preserve `version`, `result?{resourceType,resourceId,resourceVersion}`, `safeErrorCode?`, `nextCheckAt?`, `allowedActions[]`; separately authorize owner result fetches.
- Show `PREPARED/RUNNING/SUCCEEDED/FAILED/RECONCILING/CANCELLED` independently from job/claim states; no fresh key or automatic mutation retry for an unknown bill/issue/handover.
- Follow shared transitions and immutable terminal results: `FAILED` requires owner-proven absence of a successful effect needing reconciliation, never a timeout; cancelling unclaimed `PREPARED` is not cancellation of a repair or financial effect.
- `RECONCILING` offers status refresh/escalation; external payment/supplier outcomes use owner outbox reconciliation, not manual mark-paid.
- `412 VERSION_CONFLICT` preserves unsent notes for comparison, reloads estimate/custody, and requires explicit reapproval; never merge consent silently.
- `CONSENT_STALE`, `CUSTODY_CONFLICT`, `PART_ALREADY_BILLED`, `PART_RETURN_LIMIT` and `FINANCIAL_UNRESOLVED` link to the exact blocking panel.
- `SERIAL_REQUIRED`, `ESTIMATE_LIMIT`, `UNSAFE_PART`, `EVIDENCE_REQUIRED` map to rows; `401/403/404` clear inaccessible cached data without exposing foreign references.
- Parse shared problem envelope `{type,status,code,title,correlationId,fieldErrors}`, not a local `message`/`retryable` schema; binding/active-source conflicts go to authoritative recovery.
- Separate intake/technician/estimator/consent/parts/handover/claims/audit capabilities and cost/export/exception approval; backend remains authoritative.

## Accessibility, tests and limits
- Target WCAG 2.2 AA with keyboard tabs/line editing, focusable error summary, text state badges and accessible photo/evidence alternatives.
- Announce custody and consent changes without stealing focus; dialog completion returns focus to the job action that opened it.
- On small screens retain serial/customer/custody header while stacking work rows; Urdu labels isolate LTR serial/PKR/timestamp values.
- Test intake never affects stock badges, estimate change invalidates consent, serial replacement retains history and billing displays pre-issued parts once.
- Test lost intake/issue/billing/handover response plus reload recovers a single result and reprint does not repeat intake.
- Test supplier credit remains pending until owner posting, cross-branch denial, technician cost masking and revoked evidence access.
- Offline writes are blocked; [pilot acceptance](../../../pilot-acceptance.md) requires real custody/parts/POS integration evidence before merchant activation.
