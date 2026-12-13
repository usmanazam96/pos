# Multi-branch operations — frontend design

> **Core-first delivery priority (8 December 2026):** Branch isolation from C1; E1 dispatch/in-transit/receipt transfers and consolidation. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md) · [Requirements](../../../../features/multi-branch/README.md) · [Backend contract](../../../features/multi-branch/README.md)

## Boundary and baseline
- Proposed screens consume documented branch/transfer contracts, not assumed deployed endpoints; branch owns registry/settings, inventory owns stock/custody/cost and pricing owns effective prices/tax.
- Inherit React/strict TypeScript/Vite SPA, React Router, TanStack Query, React Hook Form/Zod, MUI RTL and i18next; quantities/PKR use decimal strings and server-authoritative totals.
- One tenant operates multiple PKR branches; this design adds no cross-company consolidation, franchise settlement or currency conversion.
- Online-first only: no queued dispatch/receipt/financial commands or automatic mutation retries; use the proposed [browser cookie/CSRF contract](../../../contracts/browser-session.md), with no localStorage tokens or implemented-transport claim.

## Routes and screen composition
- `/app/branches` is the explicitly authorized registry; `BranchDirectory` shows code/name/status/zone and permitted Create/manage actions without implying organization access for ordinary users.
- `/app/branches/:branchId` contains `BranchProfileForm` and owner resource references; administrative scope is checked independently of possessing a branch transaction grant.
- `/app/b/:branchId/settings` uses effective-dated `BranchSettingsEditor`; `/app/b/:branchId/price-overrides` delegates SKU price/tax timeline editing through branch/pricing contracts.
- `/app/b/:branchId/transfers` filters inbound/outbound, endpoint and state with cursor pagination; `/app/b/:branchId/transfers/new` creates an explicit source/destination request.
- `/app/b/:branchId/transfers/:transferId` opens `TransferWorkspace` with both endpoint names, acting side, line custody totals, approved sides and immutable event timeline.
- `/app/b/:branchId/transfers/:transferId/dispatch` uses reserved line/lot picks and Close dispatch choice; `/receive` selects a specific dispatch and separates good/damaged/short quantities.
- `/app/b/:branchId/transfers/:transferId/exceptions/:exceptionId` uses `CustodyResolutionPanel` for evidence, quantity, approved loss/quarantine/other contracted resolution and remaining custody.
- `/app/branches/:branchId/closure` shows `ClosureReviewChecklist` for open drawers, reservations, transfers and unsettled obligations with resolution owners.
- `BranchContextSwitcher` displays authorized context, zone and business date; switching context cancels old queries and warns about unsaved forms but never moves an existing draft to another branch.
- Desktop shows source → transit → destination custody; mobile stacks explicitly named stages and acting-side actions rather than relying only on directional arrows.

## Forms, fields and quantities
- Branch fields include unique code, legal/display name, address/province, IANA zone, business-day cutoff and tax configuration; renaming changes metadata, not historical receipt snapshots.
- Setting form captures typed key/value and effective interval; invalid zones/cutoffs or overlapping timelines are blocking, not local browser defaults.
- Resource links identify inventory locations, registers/drawers or bank accounts owned by their modules; linking never creates balances or grants user access.
- Price override captures SKU, unit PKR price, tax rule, dates and reason; historical receipts retain source price/tax versions even after new overrides.
- Transfer header requires different active source/destination branches and matching locations; lines require SKU/unit and positive requested quantity, with explicit revised approval for excess demand.
- Per-line summary separates requested, approved, reserved remainder, dispatched, good received, resolved loss/quarantine and unresolved transit; never equate requested quantity with physical custody.
- Dispatch rows retain lot identity and inventory cost-snapshot references; ordinary operators see required tracking but not supplier costs without cost-read permission.
- Receipt selects dispatch-line provenance and good/damaged/short quantities with evidence; receiving more than dispatched requires approved source correction/linked extra dispatch, not a blanket override.
- Dispatch10/good8/damaged2 means eight usable destination units and two disputed transit units pending approved resolution; quarantine remains unavailable, not usable stock.
- Dispatch and receipt each retain their endpoint's local business date/instant; do not force one UTC date or today's branch configuration onto both events.

## Transfer and branch workflows
- Transfer follows `DRAFT → REQUESTED → APPROVED → PARTIALLY_DISPATCHED | IN_TRANSIT → PARTIALLY_RECEIVED → COMPLETED`, using returned custody state rather than a fixed one-delivery wizard.
- Required endpoint approvals may come from one authorized dual-scope approver or separate approvers; configured self-approval prohibition still applies.
- Final required approval reserves eligible stock atomically; a draft/request alone has not reserved stock, and concurrent POS/transfer demand may reject the final approval.
- Dispatch consumes reserved source stock into transit; receipt adds only good accepted referenced stock and clears that custody, never records a sale or expense.
- Partial receipt is possible while dispatch remains open; show `dispatch_closed` and undispatched reserved remainder separately from received state.
- Cancel before dispatch releases permitted reservation; after dispatch cancellation releases only undispatched remainder and cannot erase transit or posted movements.
- Completion requires dispatch closed and every dispatched quantity received/resolved with reservations consumed/released; shortages remain visible until found or approved resolution.
- Recall, expiry, quarantine and regulatory safety blocks are never overridden by manager approval; only dedicated non-saleable custody paths may receive quarantined goods.
- Branch follows `ACTIVE → CLOSING → INACTIVE`; Closing immediately blocks new sale/transfer requests but permits explicitly authorized resolution of existing obligations.
- Closure reviews pending legacy/offline sources where backend integrations have them, but this SPA never queues new work offline; inactive history and assigned exception resolution remain accessible.

## API mapping
Every path below is relative to authoritative `/api/v1`; submitted endpoint IDs remain server-validated resource context.
- `GET /branches` returns authorized summary items; `POST /branches` creates registry entry and `PATCH /branches/{id}` changes permitted metadata with ETag/version guard.
- `POST /branches/{id}/settings`, `/resource-links` and `/price-overrides` create typed timeline, owner reference or pricing-owned override respectively.
- `GET /branches/{id}/sale-context` with register/business instant → branch/date/cutoff and settings/catalog/tax/register versions, not an unrestricted register-switch operation.
- `POST /transfers` creates source/destination/line draft; `PATCH /transfers/{id}` edits draft locations/lines; `POST /transfers/{id}/submit` requests review.
- `POST /transfers/{id}/approve` sends side/version/approval → approved sides/reservation IDs; `/reject` and `/cancel` return state/permitted remainder release.
- `POST /transfers/{id}/dispatches` sends selected line/lot/qty, dispatch instant and closeDispatch → dispatch/status/reserved remainder/transit totals.
- `POST /transfers/{id}/receipts` sends dispatch/instant and good/damaged/short evidence → receipt/status/unresolved quantities/exception IDs.
- `POST /transfers/{id}/exceptions/{exceptionId}/resolve` sends resolution/qty/reason/approval/optional destination location → movement/state/remainder.
- `GET /transfers` sends authorized endpoint/status/cursor filters; `GET /transfers/{id}` returns scoped custody/history/exceptions without unauthorized cost fields.
- `POST /branches/{id}/closure-requests` sends reason/version → review/CLOSING/blockers; `POST /branches/{id}/deactivate` sends review/approval → inactive or unresolved-obligations error.

## Data, loading and concurrency
- Keys include authenticated epoch/field capabilities, acting branch, authorized endpoint scope, resource/version and filters; viewing a linked destination receipt does not grant unrelated destination data.
- Draft writes use `If-Match`; commands carry stable `Idempotency-Key`, and dispatch/receipt intent retains operation/source identity rather than regenerating it on timeout.
- Register transfer/source version using [operations](../../../contracts/operation-recovery.md) before dispatch/receipt; send `Operation-Id` and registered `commandKey`. Unknown outcome discovers the durable operation and strong movement/history result, never blindly repeats or creates a new key.
- No optimistic custody/reservation/cost updates or automatic mutation retries; after success invalidate linked transfer/context views and owner stock summaries without locally inventing stock.
- `412` preserves draft input for comparison; changed approved version invalidates endpoint approvals and requires review instead of silently applying stale line edits.
- Reservation conflict/insufficient eligible stock refreshes quantities; excess receipt, inactive endpoint and safety errors keep confirmation blocked with row-level reasons and correlation ID.
- Initial transfer skeleton, no transfers in scope, empty approved quantity, disputed transit and unavailable stock query are separate states; a failed stock read never means zero or safe-to-dispatch.
- Scope/branch changes cancel old requests and clear restricted caches; 403/404 hides inaccessible IDs, including attempts to replace a location with another branch's ID.
- `UNRESOLVED_BRANCH_OBLIGATIONS` keeps closure evidence visible and assigned; do not abandon transfers, silently write off losses or mark branch inactive optimistically.

## Permissions and inclusive interaction
- Central operator manages registry/defaults; branch managers act within local settings/transfer authority; access grants and bank/cost/valuation permissions remain separate.
- Both stored endpoints determine transfer authority; ordinary source staff may inspect linked destination receipt facts only, not destination sales or full inventory.
- Shell/cache/export data omit unauthorized supplier cost, payroll and private evidence entirely; protected attachment/download contracts must recheck current access.
- WCAG 2.2 AA target: keyboard endpoint/lot selection, labeled source/transit/destination quantities, focused conflict summary and textual status alongside color.
- Touch receiving uses one dispatch-line card at a time with unit/provenance and cumulative totals; no drag-only movement metaphor or swipe-to-confirm irreversible dispatch.
- Urdu RTL mirrors panels but preserves semantic source/destination labels; LTR-isolate SKU, serial/lot references, branch codes, dates and decimal quantities/PKR.

## Contract completion and remaining boundaries
- [Business reads](../../../contracts/business-reads.md#multi-branch) supplies branch detail/ETags, settings/resource/price histories, closure review/blockers and transfer line/dispatch/receipt/exception/history pagination. Owner-linked selectors do not grant unrelated branch/bank/cost reads.
- [Backend additions](../../../features/multi-branch/README.md#review-contract-completion) define versioned settings, closure refresh/resolution-owner assignment and `Operation-Id` as persisted dispatch/receipt identity. A closure owner assignment is not source resolution; server rechecks current blockers on deactivate.
- Serial selection/safety evidence, attachments, dispatch correction/return and allowed resolution enums remain inventory-owner contracts; no generic stock mutation or Force close is implied.
- Timezone change-impact preview and offline migration tooling remain separate; effective setting revisions preserve historical dates. Implementation still must prove both-end authorization and atomic custody effects.

## Acceptance scenarios
- Reload closure review and a lost receive8/damage2 response using operation discovery: paginated history shows one receipt and2 unresolved. Stale closure version and mere resolution-owner assignment cannot deactivate or remove disputed custody.
- Branch A user alters branch/location/transfer/export context for B: server denies unauthorized scope and no old cached B data appears; authorized endpoint staff see only linked facts.
- Dispatch10, receive8 good/2 damaged and replay receipt: good remains8, disputed transit2 until approved loss/quarantine, then custody resolves once without creating ten eligible units.
- Partial dispatch/receipt interleave and cancel remainder: only undispatched reservation releases, and received/transit provenance is immutable.
- Competing POS sale/final approval for last stock cannot overreserve; recalled/expired lot remains blocked despite manager approval and unknown outcome never triggers duplicate dispatch.
- Closing branch blocks new work, retains unresolved transfers/history and refuses deactivation without the required review; renaming or price override never rewrites historical receipts.
- Source/destination midnight boundaries retain separate correct dates; accounting inter-branch clearing nets to zero without transfer revenue or duplicate stock.
- Keyboard/touch/Urdu receipt and exception review retain unit/provenance meaning, while restricted cost fields stay absent from responses and caches.