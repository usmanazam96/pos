# Online store integration — backend design

> **Core-first delivery priority (8 December 2026):** E2 after core owners, reservations, settlement and external-retry gates. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

## Scope, baseline and activation prerequisites
- Proposed backend design for [requirements](../../../features/online-store-integration/README.md), aligned with [shared architecture](../../architecture.md).
- Runtime follows the shared architecture baseline for Java and Spring versions; Spring Boot modular monolith, PostgreSQL and Flyway; external storefronts are channels, not stock, payment or accounting authorities.
- Online-first operation only; provider APIs, fees, capture/refund rules, delivery partners and signed-webhook contracts require verified provider configuration.
- FBR/regulated-trading applicability and authorization gates apply regardless of release phase; channel activation must not bypass a blocked business/branch.
- Inventory owns stock, reservations, MWA and available-to-sell queries; batch owns safety/lot/provenance; supplier offers and expected receipts are not sellable inventory.
- POS owns sales/tenders/cash sessions, credit AR and purchase AP; GL is Phase 2 asynchronous source-event accounting with reconciled balances.
- Money is `numeric(19,2)`, quantities `numeric(20,6)`, intermediate unit prices `numeric(24,8)`; use decimal strings over JSON and approved final rounding rules.

## Channel orchestration and shared owner interfaces
- Channel commerce owns channel-specific order orchestration and its order aggregate; [sales-order fulfillment](../sales-order-fulfillment/README.md) owns retail counter orders. Neither orchestration owner delegates its aggregate to the other. Both use identical inventory reservation and POS payment/sale owner interfaces.
- The `channel_order`, line, shipment and transition shapes below remain channel-owned orchestration records; reservation links reference inventory-owned records, not a channel reservation ledger. Inventory alone reserves/consumes/releases; POS alone posts sales, tenders, prepayments and refunds. Each source order is admitted and processed by exactly one orchestration owner; cross-workspace references cannot create another order, reservation, shipment, operation or posting for that same source.
- [Payment settlement](../payment-settlement/README.md) provides settlement reconciliation, [pricing/promotions](../pricing-promotions/README.md) approved commercial snapshots, [merchant onboarding](../merchant-onboarding/README.md) readiness, and [warranty/repairs](../warranty-repairs/README.md) after-sales links to original sale lines. None creates another commerce financial ledger or bypasses fiscal activation.

## Java components and owner interfaces
- `commerce.api.ChannelController`, `ChannelOrderController` and `WebhookController` expose configuration, fulfillment commands and authenticated ingress.
- `ChannelAdapter` encapsulates verified catalog/order/payment/settlement capabilities, signature checks, remote version semantics and rate limits.
- `CatalogPublisher` reads authorized SKU/price/tax eligibility through catalog ports and availability through inventory; it owns only channel mapping/sync state.
- `OrderAdmissionService` validates mapping, totals, branch and policy, then calls inventory's atomic reservation interface in the same transaction as order acceptance.
- `OrderLifecycleService` delegates fulfill/return/reversal/tender operations to POS and stock allocation/consume/release to inventory through module interfaces.
- `PaymentCoordinator` orchestrates provider attempts outside DB locks; `PosPaymentPort` owns verified captures, unallocated tenders and allocations, not an online-store payment ledger.
- `OrderReconciler` compares remote/local orders and settlements; `PublicationWorker` sends committed channel changes from outbox with ordered version handling.
- `DeliveryContactService` encrypts minimally required address/phone data and exposes it only to assigned fulfillment roles/approved provider adapters.
- Required owner ports include `InventoryAvailabilityQuery`, `InventoryReservationService`, `BatchEligibilityPort`, `PosSalePostingPort`, `PosReturnPort` and `CreditPostingPort`.

## Tables, keys and tenant constraints
- Every record has UUID `tenant_id`; branch-scoped orders, mappings, shipments and exceptions have `branch_id`, with composite tenant/branch FKs and predicates.
- `channel_account(id, tenant_id, provider, external_account_ref, credential_secret_ref, webhook_key_ref, state, fulfillment_policy, payment_policy, version)`; unique tenant/provider/account.
- `channel_mapping(id, tenant_id, branch_id, account_id, external_product_id, external_variant_id, sku_id, catalog_version, price_list_id, tax_policy_ref, stock_buffer, active, version)`.
- Unique tenant/account/branch/external variant; normalize missing variant to a nonnull canonical product key; multiple branches require explicit routing, never first-match routing.
- `channel_event(id, tenant_id, account_id, external_event_id, external_order_id, provider_version, payload_digest, encrypted_payload_ref, received_at, state, safe_error)`.
- Unique `(tenant_id,account_id,external_event_id)`; same external ID with different digest is quarantined, not treated as an innocent duplicate.
- `channel_order(id, tenant_id, branch_id, account_id, external_order_id, channel_state, erp_state, payment_state, currency, total, contact_ref, accepted_at, expires_at, version)`.
- Unique `(tenant_id,account_id,external_order_id)`; keep separate provider/order/payment states rather than overloading one status field.
- `channel_order_line(id, tenant_id, branch_id, order_id, external_line_id, sku_id, mapping_version, qty, unit_price, discount, tax, shipping_allocated, line_total)`.
- Unique tenant/order/external line; check positive ordered quantities and immutable accepted commercial snapshot, with later adjustments as linked amendments.
- `channel_reservation_link(id, tenant_id, branch_id, order_line_id, reservation_id, reserved_qty, consumed_qty, released_qty, version)` references inventory-owned records, not a stock ledger.
- `channel_shipment(id, tenant_id, branch_id, order_id, shipment_key, state, sale_id, provider_reference, version)`; unique tenant/order/shipment key.
- `channel_shipment_line(id, tenant_id, branch_id, shipment_id, order_line_id, qty, sale_line_id)` supports split shipments and original-line return linkage.
- `channel_payment_attempt(id, tenant_id, order_id, operation, operation_key, amount, state, provider_reference, pos_tender_ref, request_digest, next_check_at, version)`.
- Unique tenant/account/operation key with `account_id` included in attempts; safe reference uniqueness follows verified provider scope, never PAN or full payment credentials.
- `channel_transition(id, tenant_id, branch_id, order_id, from_state, to_state, source_event_id, actor_id, reason, occurred_at)` is append-only transition history.
- `channel_publication(id, tenant_id, branch_id, account_id, aggregate_id, aggregate_version, payload_digest, state, next_attempt_at)`; unique tenant/account/aggregate/version.
- `channel_reconciliation(id, tenant_id, branch_id, account_id, interval_from, interval_to, watermark, state, report_ref)` and `channel_exception` retain unmatched/uncertain cases.
- Index orders `(tenant_id,branch_id,erp_state,accepted_at,id)`, ingress `(tenant_id,state,received_at)`, and attempts/publications `(tenant_id,state,next_check_at)`/`next_attempt_at`.

## REST administration, ingestion and reads
- Accepted [platform reads](../../contracts/platform-reads.md#commerce-accounts-mappings-publications-and-refunds) defines list/detail `GET /channels`, `/channels/{id}`, `/channels/{id}/mappings` and `/channels/{id}/mappings/{mappingId}`, with safe account/configuration DTOs and current ETags. Explicit mapping edits use `PATCH /channels/{id}/mappings/{mappingId}`; accepted order snapshots remain immutable.
- Publication list/detail uses `GET /channels/{id}/publications` and `/{jobId}`; refund list/detail uses `GET /channel-orders/{id}/refund-requests` and `/{attemptId}`. `GET /channels/{id}/reconciliations` discovers recovery runs. Responses expose operation ID, current state, verified progress, safe failures and unresolved outcome, not secrets or a second funds balance.
- Browser access follows [browser session](../../contracts/browser-session.md). Human/service commands follow [operation recovery](../../contracts/operation-recovery.md): durable `POST /operations`, then `Operation-Id` and `Idempotency-Key`; scoped `GET /operations`/`GET /operations/{id}` recovers receipts even without a returned job/attempt ID. Authenticated provider ingress retains its external-event identity protocol.
- Commit local receipt with owner-domain mutation/audit/outbox; publication/refund/capture uncertainty remains `RECONCILING` until verified. Reuse original operation/attempt/shipment keys; never retry an unknown provider outcome with a new key. Calls to shared inventory/POS owner interfaces preserve source/operation identity; retail counter-order orchestration must not reprocess the same channel source.
- [Read models](../../contracts/read-models.md) and [pilot acceptance](../../pilot-acceptance.md) govern coverage, reloads, revoked scope, concurrent fulfillment and response-loss evidence. These additions close design gaps, not deployed API functionality.
- All paths start `/api/v1`; authenticated user/account binding determines tenant, never an inbound order's tenant field. Errors use the shared architecture envelope `{type,status,code,title,correlationId,fieldErrors}`.
- Commands require `Idempotency-Key` with unique `(tenant_id,operation,key)` and canonical request hash; changed content is `409 IDEMPOTENCY_CONFLICT`.
- Existing-resource edits/actions require `If-Match`; missing/stale ETag is `428 PRECONDITION_REQUIRED`/`412 VERSION_CONFLICT`; foreign resource IDs are `404`.
- `POST /channels`: `{provider,externalAccountRef,credentialSecretRef,webhookKeyRef,branchIds,policies}` → `201 {accountId,state,missingActivationChecks,version}`.
- `PATCH /channels/{id}`: `{credentialSecretRef,policies,state}` → `{accountId,state,version}`; `409 REGULATORY_GATE_BLOCKED|PAYMENT_POLICY_UNVERIFIED`.
- `POST /channels/{id}/mappings`: `{externalProductId,externalVariantId,branchId,skuId,priceListId,taxPolicyRef,stockBuffer}` → `{mappingId,version}`; edits use `PATCH` plus ETag.
- `POST /channels/{id}/publications`: `{branchId,skuIds?,reason}` → `202 {jobId,state}`; prices/public catalog data only, no private customer/supplier data.
- `POST /channels/{id}/webhooks` verifies configured signature/authentication over raw bytes, timestamp/skew and replay identity before parsing adapter fields → `202 {ingressId,state:RECEIVED}`.
- Webhook transport acknowledgement is not order acceptance; adapter later sends the committed accept/reject outcome, or uses a verified synchronous contract where required.
- External webhooks map verified account/event identity into tenant-scoped idempotency; no unverified client key can collapse distinct provider orders.
- `POST /channel-orders`: `{accountId,externalOrderId,branchId,lines:[externalLineId,variantId,qty,unitPrice,discount,tax],shipping,total,currency,contact,paymentReference}` → `{orderId,state,reservationRefs,version}`.
- Direct order submission is limited to approved service accounts; `422 UNKNOWN_SKU|TOTAL_MISMATCH|UNSUPPORTED_CURRENCY`, `409 STOCK_UNAVAILABLE|STALE_MAPPING|DUPLICATE_ORDER_CONFLICT`.
- `GET /channel-orders?branchId=&state=&cursor=` → `{items:[orderId,externalOrderId,erpState,paymentState,total,version],nextCursor}` with bounded page size.
- `GET /channel-orders/{id}` → `{lines,reservations,shipments,safePaymentReferences,transitions,actionRequired,version}`; delivery contact is separately permission-filtered.
- `POST /channel-orders/{id}/shipments`: `{shipmentKey,lines:[orderLineId,qty],deliveryReference}` → `{shipmentId,saleId,state,version}`; `409 LOT_INELIGIBLE|PAYMENT_UNRESOLVED|STATE_CONFLICT`.
- `POST /channel-orders/{id}/cancellations`: `{lines:[orderLineId,qty],reason}` → `{state,releasedQty,refundState,version}`; shipped quantities require returns, not cancellation.
- `POST /channel-orders/{id}/returns`: `{shipmentId,lines:[saleLineId,qty],reason,approvalRef}` → `{returnId,state,refundState,version}` via normal POS return rules.
- `POST /channel-orders/{id}/refund-requests`: `{returnId?,amount,reason,approvalRef}` → `202 {attemptId,state}`; `409 REFUND_LIMIT_EXCEEDED|PAYMENT_UNRESOLVED`.
- `POST /channels/{id}/reconciliations`: `{branchId,from,to}` → `202 {runId,state}`; `GET /channels/{id}/reconciliations/{runId}` returns differences, watermark and unresolved cases.

## Atomic admission, reservations and fulfillment
- Ingress transaction persists authenticated event/digest first; processing transaction records consumer inbox, validates order snapshot and commits acceptance/rejection once.
- Load current mapping/price/tax policy, verify currency and exact line/discount/shipping totals; stale prices follow an explicit reject/review policy, never silent repricing.
- Acquire safety/branch and applicable policy/credit gates before order identity and inventory scope/reservation locks, following the shared architecture. Reserve across all lines atomically; insufficient eligible stock rolls back partial reservations.
- Persist accepted order, reservation links, transition, audit, idempotency outcome and outbox in the same DB transaction as reservation changes.
- Inventory queries batch eligibility while allocating lots; expiry, recalls and provenance restrictions cannot be bypassed by channel buffer or oversell settings.
- Available-to-sell is inventory's shared query result; publish `max(0,availableQty-buffer)` in permitted units without subtracting reservations a second time.
- POS held carts are not reserved, while accepted channel orders are; concurrent POS checkout and channel reserve contend on the same inventory-controlled allocation boundary.
- Default oversell policy rejects shortage; any approved backorder policy must record explicit unreserved obligation separately, never a negative/fictitious reservation.
- Order states: `RECEIVED → REJECTED|AWAITING_PAYMENT|CONFIRMED → PARTIALLY_FULFILLED → FULFILLED`; explicit `ON_HOLD`, `CANCEL_PENDING`, `CANCELLED`, `EXPIRED` and return states preserve obligations.
- Unpaid reservation expiry uses approved deadline/version and releases once atomically; paid or fulfillment-started orders cannot silently expire into released customer obligations.
- Recall/expiry of a reserved lot puts fulfillment on hold; inventory reallocates eligible stock atomically if possible, otherwise retain customer obligation for explicit resolution.
- Fulfillment rechecks current lot safety, remaining line quantities and authoritative payment/credit eligibility while locking the order and reservation records.
- One transaction invokes POS sale/tender allocation, inventory consume and credit posting where approved, then shipment/transition/audit/outbox; no `REQUIRES_NEW` in core posting.
- A unique shipment operation key maps to one posted sale; split shipments post only their allocated quantities, tax/shipping shares and tenders, with deterministic final rounding remainder.
- Cancellation releases only unconsumed quantities once; concurrent shipment/cancellation serialize on order/line versions, so cancelled-but-shipped is a visible exception, not erased history.
- Posted sales stay immutable; partial returns link original sale lines and invoke owner-approved stock disposition, tender refund/credit and reversal rules without deleting originals.

## Payments, outbound events and reconciliation
- A webhook payment label is a claim until signature/provenance and verified provider result establish it; order ingestion alone never marks paid.
- Payment states include `NOT_PAID`, `AUTHORIZED`, `CAPTURE_PENDING`, `CAPTURED`, `RECONCILING`, `FAILED`, `REFUND_PENDING`, `PARTIALLY_REFUNDED`, `REFUNDED` independently of order state.
- Persist operation key/hash/amount before provider call, release locks, perform I/O, then atomically save verified outcome and invoke POS tender intake through its owner port.
- Captured-before-shipment funds use the [POS channel prepayment contract](../pos/README.md): POS owns capture, advance and invoice-allocation/refund guards. Activation requires that contract implemented/tested plus approved provider and financial policy; channel state never becomes a parallel funding ledger.
- Timeout after possible capture/refund becomes `RECONCILING`; lookup by stable verified provider reference before retry, never infer failure and capture/refund again with a new key.
- Allocate confirmed captures to shipment sales once; sum of allocated tenders/refunds cannot exceed verified provider funds, and channel fees cannot silently reduce sale gross amounts.
- Cancellation after capture releases eligible stock but remains refund-pending until verified refund; unknown payment/fulfillment outcomes require operator review, not silent completion.
- Outbox envelope: `eventId,tenantId,branchId,aggregateId,aggregateVersion,occurredAt,schemaVersion,correlationId`; consumer inbox unique `(tenant_id,event_id,consumer)`.
- Publish `ChannelOrderAccepted`, `ChannelOrderRejected`, `ChannelOrderStateChanged` and publication requests only after source transactions commit; receipt requests come from POS, never webhook arrival.
- Provider updates use stable operation IDs and absolute/versioned snapshots; ignore stale source versions, serialize account/SKU delivery where provider lacks conditional versions, and reconcile residual drift.
- Out-of-order remote events use verified sequence/version or query current remote state; timestamp alone cannot let an old cancellation undo a shipped order.
- Daily reconciliation compares order lines/states, reservation obligations, sales, captures/refunds and settlement totals/fees; reporting includes source completeness watermark and unresolved counts.

## Security, jobs and operational recovery
- Channel admins manage mappings/secret references, fulfillment staff operate assigned branches, and refunds follow existing ERP approval/step-up rules; all transitions are audited.
- Encrypt contacts/raw webhook artifacts, minimize retention, mask logs and never store PAN/CVV; signing keys rotate with bounded overlap and authenticated account binding.
- Workers use short leases/`SKIP LOCKED`, bounded backoff/jitter, provider rate-limit handling and dead-letter review; no provider I/O while domain DB locks are held.
- Public catalog and availability publication may lag; local atomic admission remains authoritative and rejects oversold remote orders rather than inventing stock.
- Phase 1 encrypted backups/isolated restore preserve orders, reservations, provenance and payment identities together; fence outbound/payment workers until external outcomes reconcile.
- Monitor reservation age, on-hold obligations, payment uncertainty, webhook backlog, publication lag and unmatched settlements; never clear exceptions merely because a job retried.

## Concrete backend verification
- Concurrent duplicate webhooks and direct command retries yield one order/reservation; same ID or idempotency key with altered content yields a visible conflict.
- Race POS sale, two channel orders and reservation expiry against the last eligible units; assert no oversell, double release or consumed expired reservation.
- Force rollback between reserve/order/outbox and between consume/sale/credit; each core transaction leaves either all effects or none, with no partial shipment.
- Recall/expire a reserved lot before fulfillment; assert block/reallocation, preserved customer obligation and no sale from ineligible stock.
- Simulate capture success plus lost response, refund timeout and duplicate callbacks; assert `RECONCILING`, one verified POS tender/refund and no second provider charge.
- Exercise split shipments, last-cent shipping allocation, partial returns, cancellation/shipment race and unpaid expiry; all line/tender/reservation totals reconcile.
- Send unknown variants, stale prices, corrupt totals, wrong signatures, replayed events and cross-tenant account IDs; assert explicit rejection without data leakage.
- Delay/reorder outbound stock updates and remote cancellations; adapter reconciliation restores correct absolute quantity/state without reversing posted history.
- Restore an isolated backup with pending payment/print/outbound events; fencing prevents side effects and reconciliation preserves original operation identities.
- These are proposed backend acceptance tests; this documentation-only change runs no provider calls, tests or builds.
