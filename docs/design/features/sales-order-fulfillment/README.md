# Sales orders and fulfillment — backend design

> **Core-first delivery priority (8 December 2026):** E1 after POS/inventory/AR/AP owners and reservation/eligibility gates. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../features/sales-order-fulfillment/README.md) · [Frontend](../../frontend/features/sales-order-fulfillment/README.md) · [Architecture](../../architecture.md)

## Ownership and components
- Optional Phase-2 retail feature owns counter-order orchestration: `CounterOrderService` handles acceptance/amendment, `FulfillmentService` source workflow and `OrderQueryService` reads.
- Existing POS `QuoteService` owns quote identity/snapshots; accepted orders reference them instead of implementing competing quote endpoints/storage.
- Commerce retains channel-specific orchestration; both orchestrators reuse inventory/POS owner interfaces and reject commands for the wrong source owner. Never copy channel order/payment state into retail counter orders.
- [Owner handoffs](../../contracts/owner-handoffs.md) specifies counter cash advances, allocation and refunds; these are specified contracts, not implemented endpoints, and activation requires tested owner integration.
- POS owns invoice/tender/refund/cash/verified advance guards; credit AR, purchase AP, inventory reservations/stock/MWA and batch safety remain unchanged.
- Phase-2 GL consumes immutable source events asynchronously; order amounts/funding projections are not independently writable financial balances.

## Records and arithmetic
- All rows have tenant-aware keys and branch scope; monetary totals `NUMERIC(19,2)`, quantities `NUMERIC(20,6)`, price/intermediates `NUMERIC(24,8)`.
- `sales_order(id,tenant_id,branch_id,number,source_kind,quote_id,quote_revision,customer_id,state,promise_at,version)` permits only `COUNTER` source ownership.
- `sales_order_revision(order_id,revision,commercial_hash,terms,delivery_ref,accepted_at,accepted_by)` captures immutable accepted commercial terms.
- `sales_order_line(id,order_id,revision,variant_id,unit_id,factor,base_qty,price,discount,tax,shipping_share)` preserves source pricing allocation.
- `sales_order_line_guard(line_id,fulfilled_qty,cancelled_qty,version)` enforces fulfilled plus cancelled not exceeding accepted quantity.
- `sales_order_reservation_link(line_id,reservation_id,deadline,policy_ref)` references inventory records; no second reservation balance is written here.
- `sales_order_funding_link(order_id,funding_type,funding_id,source_operation)` references POS typed `CASH_ADVANCE` or `PROVIDER_CAPTURE` funding without duplicating available/refundable balances.
- `sales_fulfillment(id,order_id,fulfillment_key,invoice_id,state,delivery_ref,version)` is unique by tenant/order/key and invoice.
- `sales_fulfillment_line(fulfillment_id,order_line_id,base_qty,invoice_line_id,allocation_rank)` fixes partial quantity and financial residual provenance.
- `sales_order_cancellation(id,order_id,lines,reason,reservation_release_refs,pos_refund_ref?,state)` separates physical cancellation from monetary outcome.
- `sales_order_transition` and `sales_handover` store actor/reason/time/evidence/operation; index tenant/branch/state/promiseAt/ID and original quote/customer.
- Identical quote acceptance is unique by tenant/quote/revision; changed acceptance payload conflicts instead of creating another obligation.
- Owner boundaries also register unique `(tenant,sourceOwner,sourceOrderId,sourceLineId,fulfillmentKey)`; quote admission is consumed once and cannot leave an independently postable cart for the same acceptance.

## Read surface
- All paths use `/api/v1`, verified session tenant and authorized branch scope; [browser session](../../contracts/browser-session.md) governs browser transport.
- [Read models](../../contracts/read-models.md) require cursor bounds, field capabilities, `asOf`, source version and projection freshness.
- Every collection/history DTO sketch extends `Page<T> = {items:T[],nextCursor:string|null,asOf:timestamp,sourceWatermark?:string,completeness:COMPLETE|LAGGING|PARTIAL}`; abbreviated examples cannot omit these fields on the wire. Collections accept `cursor`/`limit` (50 default, 200 maximum), stable ID-tiebroken sorting and `400 CURSOR_INVALID`.
- Detail DTOs extend shared `Detail<T>` with `id,version,state,allowedActions` and matching `ETag`; capabilities are additional metadata. Async status reads extend the shared job schema with `operationId` as a reference, not an Operation response field.
- `GET /sales-orders?branchId=&state=&customerId=&dueBefore=&cursor=` -> `{items:[id,number,state,total,fundingState,promiseAt,version],nextCursor,asOf}`.
- `GET /sales-orders/{id}` -> `{order,revision,lines:[ordered,fulfilled,cancelled,reserved,backordered],funding,fulfillments,cancellations,capabilities,version}` with `ETag`.
- `GET /sales-orders/{id}/history?cursor=` -> `{items:[action,actorId,reason,occurredAt,operationId,sourceRefs],nextCursor}`.
- `GET /sales-orders/{id}/fulfillments?cursor=` and `GET /sales-orders/{id}/fulfillments/{fulfillmentId}` return invoice/line/allocation/handover references and status.
- `GET /sales-orders/{id}/funding` delegates POS -> `{advances:[id,fundingType,sourceOrderRef,verifiedAmount,allocatedAmount,refundReserved,refundedAmount,state,version],availableAmount,state,asOf}`; owner discovery/detail are `GET /pos/advances?sourceOwner=&sourceOrderId=&cursor=` and `GET /pos/advances/{id}` under shared read conventions.
- `GET /sales-orders/{id}/cancellations?cursor=` returns released reservation and POS refund references, separate status and remaining obligations.
- POS quote list/detail/history are owner read contracts; do not invent a counter-order quote store to fill a missing owner read implementation.

## Command DTOs
- `POST /sales-orders` `{branchId,quoteId,quoteRevision,customerId,promiseAt,fulfillmentMode,deliveryRef?,termsRef}` -> `201 {orderId,state:DRAFT,version}`.
- `PATCH /sales-orders/{id}` `{promiseAt?,deliveryRef?,notes?}` -> `{version}` for unaccepted permitted fields; accepted commercial changes use amendments.
- `POST /sales-orders/{id}/accept` `{quoteRevision,commercialHash,reservationPolicy,depositPolicyRef,acceptanceEvidenceRef}` -> `{state,reservationRefs,unreservedLines,version}`.
- `POST /sales-orders/{id}/amendments` `{basedOnRevision,remainingLineChanges,termsChanges?,customerConsentRef,reason,approvalId?}` -> `{revision,reservationChanges,version}`.
- `POST /sales-orders/{id}/reservation-extensions` `{reservationIds,newDeadline,reason,approvalId}` -> `{deadlines,version}` through inventory policy checks.
- `POST /sales-orders/{id}/deposits` `{method,amount,currency:PKR,registerId?,shiftId?,receivedCash?,providerAttemptId?,approvalId?}` -> `{posAdvanceId?,paymentAttemptId?,state,version}`.
- `POST /sales-orders/{id}/prepare-fulfillment` `{lines:[orderLineId,quantity,unitId],fundingAllocations,requestedTenders,onAccountAmount?}` -> `{planHash,expiresAt,totals,requiredActions}` without issue/reservation guarantee.
- `POST /sales-orders/{id}/fulfillments` `{fulfillmentKey,planHash,lines:[orderLineId,quantity,unitId,reservationId?,lotId?,serialIds?],registerId,shiftId,tenders,advanceAllocations,onAccountAmount?,complianceRecordId?}` -> `201 {fulfillmentId,invoiceId,movementIds,state,version}`.
- `POST /sales-orders/{id}/fulfillments/{fulfillmentId}/handovers` `{recipientRef,deliveryReference?,ackRef,occurredAt}` -> `{handoverId,state,version}`; cannot retroactively move stock.
- `POST /sales-orders/{id}/cancellations` `{lines:[orderLineId,quantity,unitId],reason,refundPlan,approvalId?}` -> `{cancellationId,releasedReservationRefs,refundAttemptId?,state,version}`.
- `POST /sales-orders/{id}/refund-requests` `{cancellationId,amount,fundingRef:{fundingType,fundingId},registerId?,shiftId?,reason,approvalId?}` -> `202 {refundAttemptId,state}` through POS reserved-refund guards; cash refund requires an authorized open shift, electronic refund uses outbox/reconciliation.
- `POST /sales-orders/{id}/close` `{reason}` -> `{state:CLOSED,version}` only with resolved goods/funding obligations.
- Existing `POST /pos/invoices/{id}/returns` owns fulfilled returns; order stores the resulting link and never creates a parallel refund command for sold quantities.

## Admission, fulfillment and cancellation
- States are `DRAFT/AWAITING_DEPOSIT/CONFIRMED/PARTIALLY_FULFILLED/FULFILLED/ON_HOLD/CANCEL_PENDING_REFUND/CANCELLED/EXPIRED/CLOSED`; keep funding and handover states separate.
- Acceptance locks safety/branch/credit policy gates, order/quote guards, then inventory cost/pool/reservations in shared order; full failure rolls back all reservations.
- Explicit backorders store unreserved obligations; approved partial reservation policy never fabricates negative inventory or supplier availability.
- Accepted prices/tax/discount/shipping are frozen; approved remaining-line amendments revalidate and update reservations while preserving fulfilled revisions.
- `PosOrderAdvancePort` extends existing verified capture/advance contract to counter cash deposits with open shift, source uniqueness and refund/allocation caps.
- Its `recordCashAdvance` and `allocateAdvances`/`reserveAdvanceRefund` contracts are defined in owner handoffs: cash returns advance/applied/change/cash-movement/version references without invoice/revenue/stock/AR; electronic funding reuses verified `pos_capture`. Allocation entries carry `{fundingType,fundingId,amount}` under the typed owner guard, and unknown refunds retain their reservation.
- External capture runs outside DB locks using stable POS attempt; verified funding reference is attached once and admission state is recalculated atomically.
- Fulfillment locks remaining-line and POS payment guards before inventory, revalidates plan/consent/compliance/safety, and consumes its own reservation only once.
- One transaction posts POS invoice, advance/tender/cash/AR, inventory issue/MWA/reservation consume, fulfillment/audit/outbox and final operation response; no `REQUIRES_NEW`.
- Allocate captured order amounts cumulatively over source quantities; deterministic final residual prevents split invoices changing full-order net/tax/shipping.
- Cancellation shares line/payment/reservation guards, releases only unfulfilled commitment and reserves the refundable unallocated advance entitlement in the same transaction.
- Provider refund delivery is an outbox saga; physical cancellation may commit while refund remains pending/reconciling, never falsely mark refunded.
- Expiry worker uses version/deadline and shared guard; paid/started orders go to review, while unpaid untouched commitments release once.
- No event handler reposts stock, invoice or funding after source commit; online orders reject counter commands with explicit source-owner conflict.

## Recovery, errors and authorization
- [Operation recovery](../../contracts/operation-recovery.md): `POST /operations` with a stable registration `Idempotency-Key` and `{operationType,sourceType,sourceId,sourceVersion,branchId?}` -> `201 Operation`; uncertain registration reuses its original key or source/action discovery.
- `Operation` uses `id,operationType,sourceType,sourceId,sourceVersion,branchId?,state,commandKey,createdAt,updatedAt,version,result?{resourceType,resourceId,resourceVersion},safeErrorCode?,nextCheckAt?,allowedActions[]`; no `operationId` response field. Bind domain `Operation-Id: Operation.id`, `Idempotency-Key: Operation.commandKey` and applicable `If-Match`.
- Stable client source UUID/version zero is only for allowlisted draft/resource creation, with create-permission/scope checks and registered UUID uniqueness. Registration has no business side effects; acceptance, deposits, fulfillment, refunds and other financial posts require actual persisted owner drafts/reviews with current revisions, not synthetic version-zero sources.
- Scoped authoritative `GET /operations?branchId=&sourceType=&sourceId=&cursor=` returns shared `Page<Operation>`; `GET /operations/{id}` returns `Operation`, and result reads reauthorize separately.
- States follow `PREPARED -> RUNNING -> SUCCEEDED|FAILED|RECONCILING`, `RECONCILING -> SUCCEEDED|FAILED`, `PREPARED -> CANCELLED`; terminal results are immutable. `FAILED` requires owner-proven absence of a successful effect needing reconciliation, never a timeout.
- Source writes and final operation result share a transaction; unknown provider outcomes remain `RECONCILING` via outbox, never resubmitted with a new key.
- Shared problem envelope `{type,status,code,title,correlationId,fieldErrors}` includes `401/403`, inaccessible `404`, `428 PRECONDITION_REQUIRED`, `412 VERSION_CONFLICT`, `409 IDEMPOTENCY_PAYLOAD_MISMATCH|OPERATION_BINDING_MISMATCH|SOURCE_OPERATION_ACTIVE`; no separate `message`/`retryable` envelope.
- `409 QUOTE_EXPIRED|PRICE_CHANGED|STOCK_UNAVAILABLE|ORDER_REMAINDER_CHANGED|FUNDING_UNRESOLVED|REFUND_LIMIT|SOURCE_OWNER_CONFLICT|SHIFT_CLOSED` requires review of authoritative owner state.
- `422 INVALID_UNIT|UNSAFE_LOT|DEPOSIT_POLICY|COMPLIANCE_BLOCKED|CONSENT_REQUIRED`; `503 DEPENDENCY_UNAVAILABLE` leaves uncertain operation recovery mandatory.
- Enforce scoped order actions and separate POS payment/refund/credit rights; cost, contact, evidence and exports are independent capabilities with audit redaction.
- Publish `CounterOrderAccepted`, `CounterOrderAmended`, `OrderFulfillmentPosted`, `OrderCancelled` via same-transaction outbox; notifications/GL are deduplicated consumers only.

## Verification and limits
- Test accept-versus-last-POS-sale, duplicate quote acceptance, paid-expiry review and unsafe reserved lot with PostgreSQL owner transaction boundaries.
- Test deposit PKR 1,000 allocated 600/400 concurrently with refund, cancellation-versus-fulfillment and exact split monetary residuals.
- Test lost fulfillment response produces one sale/stock issue, provider timeout remains reconciling, and partial return retains original price/tax allocation.
- Test counter/channel source rejection, branch isolation, contact/cost masking, revoked approvals and restore/reload operation recovery.
- Activation requires owner ports, complete quote reads and [pilot acceptance](../../pilot-acceptance.md); delivery optimization, subscriptions and cross-currency funding remain excluded.
