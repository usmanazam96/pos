# Multi-branch operations — backend implementation design

> **Core-first delivery priority (8 December 2026):** Branch isolation from C1; E1 dispatch/in-transit/receipt transfers and consolidation. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../features/multi-branch/README.md) · [Shared architecture](../../architecture.md)

## Review contract completion

[Business reads](../../contracts/business-reads.md#multi-branch) defines proposed branch metadata/ETag, settings/resource/price timelines, closure review/blockers and paginated transfer/custody/history DTOs. Existing `/branches`, sale-context and transfer routes remain compatible; these are contracts, not implemented API claims. Owner reference selectors show only authorized labels/IDs/status, never copy bank balances or supplier costs into the branch registry.

- Add `PATCH /branches/{id}/settings/{settingId}` with `{value,effectiveFrom,effectiveTo?,reason}`, `If-Match` → `{settingId,version,supersedesId?}`. Used settings create effective-dated successor revisions, validating typed key/timezone/cutoff and nonoverlap; never rebucket historical business dates. Resource/price changes still delegate to owning modules.
- Add `POST /branches/{id}/closure-requests/{reviewId}/refresh` with `{expectedVersion}` → `{reviewId,version,checkedAt,blockingCount}` after a fresh owner-obligation snapshot. Add `PATCH /branches/{id}/closure-requests/{reviewId}/blockers/{blockerId}` with `{resolutionOwnerId,disposition,reason,approvalId?}`, `If-Match` → blocker/review versions. Assignment cannot close a drawer, settle a debt, remove transit or mark a source resolved; owner confirmation determines resolved status. Continued ownership needs independent approval and does not bypass non-waivable closure gates.
- Existing deactivate binds current review version/watermarks (additive `expectedReviewVersion`) and rechecks live obligations under branch gate. Stale refresh cannot force closure; inactive branches retain history and explicitly authorized existing-obligation resolution.
- Register `branch.close` against closure review/version and `transfer.approve`, `transfer.dispatch`, `transfer.receive`, `transfer.resolve` against the relevant transfer/exception revision under [operations](../../contracts/operation-recovery.md). Existing commands use `Operation-Id` as the durable operation identity and `Idempotency-Key: commandKey`; transfer dispatch/receipt rows store that ID, not a regenerated browser UUID. Bind exact selected dispatch/line/quantity payload on first command claim. Local custody/movement/result/outbox commit atomically; `/operations` and strong transfer child reads recover lost responses without new dispatch/receipt. Partial repeated receipt after confirmed success is a new reviewed current revision, not replay of the old intent.

Requirements alignment: branch isolation and closure preserve unresolved custody, with [pricing/promotions](../pricing-promotions/README.md) owning effective branch price calculation and [merchant onboarding](../merchant-onboarding/README.md) coordinating initial branch/till readiness. Acceptance: dispatch10, receive8 good/2 damaged, lose response, and reload operation plus receipt/exceptions: exactly8 usable and2 unresolved remain. Closing immediately blocks new work; a stale closure review cannot deactivate while those2 lack approved disposition, and assigning an owner alone cannot silently remove stock or debt.

## Ownership and components
- Runtime follows the shared architecture baseline for Java and Spring versions; Spring Boot modular monolith, PostgreSQL, Flyway; `com.pos.branch` owns branch registry/settings and `com.pos.transfer` owns inter-branch transfer workflow.
- Inventory alone owns stock, locations' stock semantics, reservations, in-transit custody and moving-weighted-average cost snapshots; transfers call inventory application interfaces, never update stock tables.
- Catalog/pricing owns central product/price/tax rules and branch override timelines; branch module supplies branch context and authorization, not a competing price engine.
- POS owns registers' selling context, phase-1 drawers/cash sessions and receipt numbering; accounting owns bank/GL mappings in phase 2, access owns branch grants.
- `branch.application.BranchService`, `BranchContextService`, `BranchLifecycleService` manage configuration; `transfer.application.TransferService`, `TransferExceptionService` orchestrate commands.
- `domain.Branch`, `BranchSettingTimeline`, `Transfer`, `TransferLine`, `CustodyException` enforce lifecycle; `infrastructure.jdbc` owns migrations, repositories and outbox adapters.
- Public interfaces: `BranchContextRead`, `BranchTransactionGate`, `TransferCommand`, `TransferRead`; use `InventoryReservation`, `InventoryTransfer` and pricing/POS interfaces for owner-controlled effects.
- Scope is one tenant/company in PKR; no franchise settlement, cross-company consolidation or currency conversion.

## Tables, branch keys and constraints
- Every record has UUID `id` and `tenant_id`, including transfer events, settings, jobs and audit; `(tenant_id,id)` uniqueness plus tenant-qualified FKs prevent cross-company endpoints.
- `branch(id,code,legal_name,display_name,address,province,zone_id,business_day_cutoff,tax_config_id,status,opened_at,closed_at,version)` is unique `(tenant_id,code)`.
- `branch_setting(id,branch_id,key,value_json,effective_from,effective_to,version,updated_by)` has nonoverlapping effective ranges per tenant/branch/key and typed key validation.
- Business-day cutoff is local time and zone is IANA identifier; preserve configuration versions used by transactions rather than recalculating old business dates.
- Owner-managed `inventory_location(id,tenant_id,branch_id,type,active)` distinguishes sales-floor, warehouse, quarantine and in-transit custody; transfer references are tenant/branch-qualified.
- Owner-managed `pos_register(id,tenant_id,branch_id,identifier,status)` is unique tenant/branch/identifier and pinned to an offline device context; branch APIs coordinate but do not dual-write it.
- `branch_resource_link(id,branch_id,resource_type,resource_id,status)` stores discoverable owner references to locations, registers, drawers and bank accounts, not their balances/configuration copies.
- Owner-managed `price_override(id,tenant_id,branch_id,sku_id,price_pkr,tax_rule_id,effective_from,effective_to,version)` excludes overlapping active tenant/branch/SKU ranges.
- Monetary totals use `NUMERIC(19,2)`, quantities `NUMERIC(20,6)`, unit prices/cost calculations `NUMERIC(24,8)`; API quantities are decimal strings plus explicit unit.
- `transfer(id,source_branch_id,source_location_id,destination_branch_id,destination_location_id,status,dispatch_closed,requested_by,requested_at,approved_at,completed_at,reference,version)` requires different branches.
- Both branch IDs are mandatory; transfer has no single nullable branch that could collapse dual-end authorization. Composite location references prove each belongs to the selected endpoint.
- `transfer_line(id,transfer_id,sku_id,unit,requested_qty,approved_qty,dispatched_qty,received_good_qty,resolved_loss_qty,resolved_quarantine_qty,version)` stores workflow totals backed by inventory movement references.
- Checks require requested/approved quantities > 0 when active, nonnegative cumulative totals and approved <= requested unless an explicit revised request is approved.
- Received good + resolved loss + resolved quarantine cannot exceed dispatched; unresolved transit = dispatched minus resolved custody, never inferred from requested quantity.
- `transfer_approval(id,transfer_id,side,requester_id,approver_id,approved_version,approval_id,approved_at)` is unique tenant/transfer/side/approved version.
- `transfer_dispatch(id,transfer_id,operation_id,dispatched_at,business_date,actor_id,payload_hash)` has unique `(tenant_id,operation_id)`.
- `transfer_dispatch_line(id,dispatch_id,transfer_line_id,lot_id,qty,source_movement_id,transit_movement_id,cost_snapshot_id)` preserves inventory-owned lot/cost provenance.
- `transfer_receipt(id,transfer_id,operation_id,received_at,business_date,actor_id,payload_hash)` and receipt lines reference dispatch/lot quantities, destination movement and discrepancy IDs.
- `transfer_exception(id,transfer_id,line_id,dispatch_line_id,kind,qty,state,reason,evidence_ref,requested_by,approved_by,resolution_movement_id)` distinguishes shortage, damage, excess and lost goods.
- `transfer_event(id,transfer_id,event_id,aggregate_version,actor_id,old_status,new_status,note,occurred_at)` is append-only and unique tenant/event ID.
- `branch_closure_review(id,branch_id,status,open_transfer_ids,open_session_ids,other_obligations,approved_by,version)` records blockers and assigned resolution owners.
- Index source transfers `(tenant_id,source_branch_id,status,requested_at)`, destination equivalents, transit exceptions `(tenant_id,state,transfer_id)` and settings by effective date.
- Command receipts, outbox, consumer inbox and audits carry tenant; unique command tenant/operation/key and inbox tenant/consumer/event prevent duplicate business effects.

## REST contracts
- Prefix `/api/v1`; tenant derives from verified authentication. Resource endpoints validate actual stored branch IDs rather than trusting branch headers or query parameters.
- Draft PATCH requires `If-Match`/`ETag` with 428 missing and 412 stale. Commands require `Idempotency-Key` unique tenant + operation + key, hashing target and normalized payload.
- Same key/hash returns stored result after current authorization; mismatch returns 409 `IDEMPOTENCY_CONFLICT`.
- `POST /branches` takes `{code,legalName,displayName,address,province,zoneId,businessDayCutoff,taxConfigId}` → 201 `{id,status:ACTIVE,version}`.
- `GET /branches` → authorized `{items:[id,code,displayName,status,zoneId]}`; `PATCH /branches/{id}` changes permitted draft/current metadata with `If-Match` and immutable code policy.
- `POST /branches/{id}/settings` takes `{key,value,effectiveFrom,effectiveTo?}` → 201 `{settingId,version}`; conflicting date ranges or invalid zone/cutoff are 409/422.
- `POST /branches/{id}/resource-links` takes `{resourceType,resourceId}` → 201 `{id}` after validating owner module branch/tenant identity; assignment does not grant user access.
- `POST /branches/{id}/price-overrides` takes `{skuId,unitPricePkr,taxRuleId,effectiveFrom,effectiveTo?,reason}` → 201 `{overrideId,version}` via pricing's interface.
- `GET /branches/{id}/sale-context?registerId=&businessAt=` → `{branchId,zoneId,businessDate,cutoff,settingsVersion,catalogVersion,taxVersion,registerStatus}`.
- `POST /transfers` takes `{sourceBranchId,sourceLocationId,destinationBranchId,destinationLocationId,lines:[skuId,qty,unit],reference?}` → 201 `{id,status:DRAFT,version}`.
- `PATCH /transfers/{id}` changes draft locations/lines with `If-Match`; `POST .../{id}/submit` takes `{reason?}` → `{status:REQUESTED,version}`.
- `POST /transfers/{id}/approve` takes `{side,expectedVersion,approvalId}` → `{status,approvedSides,reservationIds}`; reservation occurs only when required endpoint approvals are complete.
- `POST /transfers/{id}/reject` takes `{side,reason}` → `{status:REJECTED}`; `POST .../{id}/cancel` takes `{reason}` → cancellation/remainder release result subject to custody state.
- `POST /transfers/{id}/dispatches` takes `{lines:[transferLineId,lotId?,qty],dispatchedAt,closeDispatch}` → 201 `{dispatchId,status,remainingReservedQty,inTransitQty}`.
- `POST /transfers/{id}/receipts` takes `{dispatchId,receivedAt,lines:[dispatchLineId,goodQty,damagedQty,shortQty,evidenceRef?]}` → 201 `{receiptId,status,receivedGoodQty,unresolvedQty,exceptionIds}`.
- `POST /transfers/{id}/exceptions/{exceptionId}/resolve` takes `{resolution,qty,reason,approvalId,destinationLocationId?}` → `{state,resolutionMovementId,remainingQty}`.
- `GET /transfers/{id}` → scoped endpoints, line custody totals, dispatch/receipt history and exceptions; lot supplier costs are omitted without cost-read permission.
- `GET /transfers?sourceBranchId=&destinationBranchId=&status=&cursor=` → `{items,nextCursor}`; users may see assigned endpoint transfers but not unrelated branch activity.
- `POST /branches/{id}/closure-requests` takes `{reason,expectedVersion}` → 202 `{reviewId,status:CLOSING,blockers}`.
- `POST /branches/{id}/deactivate` takes `{reviewId,approvalId}` → `{status:INACTIVE,closedAt}` or 409 `UNRESOLVED_BRANCH_OBLIGATIONS`.
- Structured errors `{code,message,correlationId,fieldErrors?}` use 401/403 authorization, 404 hidden IDs, 409 lifecycle/version/reservation conflict, 422 inactive endpoint/insufficient eligible stock/excess receipt/regulatory block.

## Transfer state machine and atomic inventory work
- Lifecycle `DRAFT → REQUESTED → APPROVED → PARTIALLY_DISPATCHED | IN_TRANSIT → PARTIALLY_RECEIVED → COMPLETED`; derive status from cumulative custody rather than assuming one dispatch/receipt.
- RECEIPT while dispatch remains open is allowed: status may be PARTIALLY_RECEIVED while undispatched approved quantity stays reserved; `dispatch_closed` makes that distinction explicit.
- Before dispatch, requests may be rejected/cancelled and reservations released; after dispatch only undispatched remainder may be cancelled, never erase in-transit custody.
- Completion requires dispatch closed, reservations released/consumed and every dispatched unit received or resolved by approved loss/quarantine/return; missing units keep exceptions open.
- Approval checks both branches ACTIVE, endpoint authorizations and SKU/unit compatibility; one authorized dual-scope approver or separate endpoint approvers may satisfy policy, never self-approval where separation is required.
- Final required approval calls inventory reservation synchronously; reserve only eligible availability, so competing POS/transfer demand cannot reserve the same stock.
- Each command first takes the shared tenant safety gate, then branch lifecycle locks in UUID order and applicable procurement scopes, followed by transfer and inventory resource locks in shared architecture order; lifecycle transitions serialize against new stock movement admission.
- Dispatch rechecks reservation, lot quality/expiry/recall and available physical stock, consumes reservation, moves source on-hand to designated transit custody and records immutable inventory cost snapshot references.
- Receipt applies only referenced dispatch/lot balance, updates destination good stock and clears transit by the same quantity; cost/valuation treatment stays inventory-owned.
- Transfer rows, stock/reservation/custody movements, command receipt, audit and outbox commit in one DB transaction via inventory application interfaces; never `REQUIRES_NEW` or event-only stock mutation.
- A failure at either end rolls back all associated movements; stock ledger corrections are linked reversals/adjustments, not quantity edits to posted dispatch/receipt rows.
- For dispatch 10, receipt good 8/damaged 2 posts only 8 to usable destination stock and leaves 2 in disputed transit with a damage exception.
- Approved exception can record 2 as loss or receive 2 into quarantine using inventory policy; it never silently produces 10 eligible destination units or counts one quantity twice.
- Shortage stays in transit until found or approved loss; physical excess needs evidence and an approved source correction/linked extra dispatch before receipt can exceed original dispatch.
- No override bypasses expiry/recall/quarantine/regulatory restrictions. Recording physical quarantined custody is permitted only through inventory's dedicated non-saleable receipt path.
- Destination return of received/transit goods uses explicit inventory reversal/return movements with retained lot/cost provenance, not changing the original dispatched quantity.
- Dispatch/receipt retries use operation identity plus command key/hash; out-of-order offline receipt referencing unknown dispatch waits in review, never synthesizes stock.

## Branch lifecycle and price/time semantics
- Branch `ACTIVE → CLOSING → INACTIVE`; CLOSING immediately blocks new sale/transfer requests while permitting explicitly authorized resolution of existing obligations.
- Closure review covers open drawers, reservations, transfers, pending offline sync and unsettled obligations; unresolved items require documented resolution/continued ownership, not abandoned records.
- INACTIVE branch cannot create new sale/request; history and existing transfer exception resolution remain available through dedicated permission-checked endpoints.
- Branch rename changes display metadata only; source receipts preserve branch name/code/tax/price snapshots and their original business dates.
- Pricing resolves active central/default plus branch override and tax rule at sale instant, returns versions, and POS freezes them at finalization; later edits never recalculate historic receipts.
- Versioned offline snapshots are register/branch pinned; stale price/tax or closed-branch sync enters conflict workflow according to POS policy rather than silently rewriting a receipt.
- Business date derives from branch local instant minus configured day boundary; DST ambiguity requires explicit offset and stored instant/config version.
- Dispatch and receipt may fall on different branch-local dates; retain both instants/dates and do not force one server-UTC date onto the transfer.

## Events, permissions and recovery
- Same-transaction outbox envelope: `eventId,tenantId,branchId,aggregateId,aggregateVersion,occurredAt,schemaVersion,correlationId`; transfer payload includes both branch IDs and source/destination movement IDs.
- Envelope branch identifies acting endpoint; consumers must validate dual-end scope from payload instead of treating it as complete visibility authority.
- Emit `BranchCreated`, `BranchSettingsChanged`, `BranchClosing`, `BranchDeactivated`, `TransferApproved`, `TransferDispatched`, `TransferReceived`, `TransferExceptionResolved`; inbox dedupe uses tenant/consumer/event ID.
- Inventory publishes authoritative stock/cost snapshots; accounting consumes costed transfer facts once and posts paired inter-branch clearing that nets to zero, never transfer revenue/expense for ordinary movement.
- Reports distinguish source on-hand, transit and destination on-hand; snapshots must not count transit simultaneously at both endpoints.
- Central operator creates branches/global defaults; branch manager changes only local settings/approved transfers, access administrators separately assign grants, finance permissions govern bank links and valuation reads.
- Reads, searches, cache keys, exports and background work apply tenant plus endpoint/branch scopes; source staff may inspect linked destination receipt facts, not unrelated destination inventory/sales.
- Audit policy/version/actor/approver, quantity/unit, lot and evidence references; secure attachment downloads and redact supplier cost/PII from general branch views.
- Jobs detect aged transit, unreconciled exceptions, unconsumed reservations and stalled closure; never silently write off loss, release live dispatched custody or auto-approve transfers.
- Reconcile transfer totals to inventory movement references periodically; gap detection queues repair/replay under original operation IDs and marks reporting incomplete until resolved.

## Concrete implementation tests
- Branch A user tampers with B's resource IDs, cache keys, exports and register context; deny, while authorized dual-end staff can complete a transfer.
- Race POS sale with transfer approval for last stock, and dispatch with branch closure; at most available eligible quantity is reserved/moved with consistent branch gate ordering.
- Dispatch 10, receive 8 good/2 damaged, replay receipt, then resolve loss: destination good stays 8, transit eventually zero and approved loss exactly 2.
- Partial dispatch/receipt interleave, cancellation releases only undispatched reservation, and duplicate/offline out-of-order events never create stock.
- Reject same-branch endpoints, cross-tenant location, excess receipt without corrected dispatch and recalled/expired lot despite manager approval.
- Price/tax override at midnight/cutoff and branch rename preserve historical snapshots; source and destination dates may differ without duplicate consolidated totals.
- Closing branch blocks new work but retains history and authorized exceptions; accounting clearing nets zero and supplier-cost fields remain hidden from general transfer readers.
