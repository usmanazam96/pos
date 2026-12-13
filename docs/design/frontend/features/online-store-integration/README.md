# Online channel operations — frontend design

> **Core-first delivery priority (8 December 2026):** E2 after core owners, reservations, settlement and external-retry gates. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../../features/online-store-integration/README.md) · [Backend](../../../features/online-store-integration/README.md) · [Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md)

## Scope and routes

Phase 3 operator console for external storefronts, not a customer-facing ecommerce site. Channel configuration lives at `/app/channels`; branch order queues at `/app/b/:branchId/channel-orders`; order detail at `/:id`. Activation requires tested shared reservations, POS prepayment ownership, provider payment rules and applicable regulatory gates.

Channel commerce remains the channel-specific order orchestration workspace; [sales-order fulfillment](../sales-order-fulfillment/README.md) handles retail counter orders, not channel aggregates. Both use identical inventory reservation and POS payment/sale owner interfaces. Cross-workspace navigation references the existing source and its owning workflow; it must never admit or process the same source twice or create another stock/payment ledger. [Payment settlement](../payment-settlement/README.md) handles settlement review; [pricing/promotions](../pricing-promotions/README.md), [merchant onboarding](../merchant-onboarding/README.md) and [warranty/repairs](../warranty-repairs/README.md) provide commercial, readiness and original-sale after-sales links without new financial balances.

## Screens and fields

| Screen | Content | Main action |
| --- | --- | --- |
| Account setup | Provider/account reference, secret references, branches, policies, missing activation checks | Save inactive setup, activate only through approved checks. |
| Mapping editor | External product/variant, ERP SKU/base unit, branch, price list, tax policy and stock buffer | Review mapping/version; publishing is a separate job. |
| Order queue | External/ERP references, ERP state, payment state, exact total, action required | Filter/paginate; select one order for fresh review. |
| Order detail | Lines and remaining quantities, reservations, shipments, source sales, safe payment refs and transition history | Ship, cancel, return or request refund through allowed domain command. |
| Shipment review | Selected unshipped lines/quantities, delivery reference, eligibility and payment status | Explicitly confirm once; no browser-computed availability guarantee. |
| Reconciliation | Branch/interval, source watermark, order/stock/payment/settlement differences | Start run, inspect unresolved cases without editing balances. |

Components: `ChannelMappingTable`, `OrderStatePair`, `ReservationPanel`, `ShipmentForm`, `RefundReview`, `ChannelReconciliation`. ERP/order/payment/publication states remain independent; a webhook acknowledgement never marks an order paid.

## Accepted design API bindings

Under `/api/v1`, account create/update uses `POST /channels` and `PATCH /channels/{id}`; mappings use `/channels/{id}/mappings` with documented versioned edits; publication uses `/channels/{id}/publications`. Orders list/detail use `GET /channel-orders` and `/{id}`. Shipment, cancellation, return and refund commands use the order's `/shipments`, `/cancellations`, `/returns` and `/refund-requests` subroutes. Reconciliation create/read uses `/channels/{id}/reconciliations` and `/{runId}`.

The operator UI does not invoke webhook routes or direct service-account `POST /channel-orders` as a manual import shortcut. [Platform reads](../../../contracts/platform-reads.md#commerce-accounts-mappings-publications-and-refunds) defines list/detail `GET /channels`, `/channels/{id}`, `/channels/{id}/mappings` and `/channels/{id}/mappings/{mappingId}`; edit mappings at `PATCH /channels/{id}/mappings/{mappingId}` with current ETag. List/detail `GET /channels/{id}/publications` and `/{jobId}`, `GET /channel-orders/{id}/refund-requests` and `/{attemptId}`, and reconciliation lists restore job/attempt state after reload. Show source versions, verified progress, next-check time and safe unresolved outcome separately from order/payment state. These are design bindings, not deployed endpoint claims; no browser-to-provider secret or signature code substitutes for backend adapters.

Use [browser session](../../../contracts/browser-session.md) with opaque same-origin `Secure`, `HttpOnly` cookie and server-only tokens. [Read models](../../../contracts/read-models.md) and [pilot acceptance](../../../pilot-acceptance.md) govern bounded discovery, freshness and recovery evidence.

## Fulfillment workflow

1. Load a fresh order/version and display separate authoritative payment and reservation status.
2. Choose permitted remaining line quantities for split shipment; show base/unit context and server tracking requirements.
3. Confirm shipment with stable shipmentKey, command key and version; server validates eligible stock, consumes reservation and posts its linked sale atomically.
4. On success show shipment/sale references; print through POS receipt/hardware flows, never create another sale because printing failed.
5. Cancel only unshipped remainder. Stock release and refund completion are separate outcomes; captured funds remain refund-pending until confirmed.
6. Shipped quantities use original sale-line return rules and explicit refund approvals. Display remaining refundable amount from server, not local subtraction across stale attempts.

Reserved inventory is not a second physical stock balance. Recalled/expired reserved lots block shipment and require eligible reallocation or customer resolution; a visual “reserved” badge is not safety permission. POS holds remain unreserved and are not imported as channel orders.

## Concurrency, errors and privacy

[Operation recovery](../../../contracts/operation-recovery.md) registers `POST /operations {operationType,sourceType,sourceId,sourceVersion,branchId}` before a command with `Operation-Id`, `Idempotency-Key` and `If-Match`; retain the same shipmentKey. Scoped `GET /operations`/`GET /operations/{id}` discovers the receipt/job/attempt even if its ID was never received. PREPARED/RUNNING/SUCCEEDED/FAILED/RECONCILING/CANCELLED are recovery states, not payment/order state. Local receipt and owner postings commit atomically; unknown capture/refund/publication remains RECONCILING, disables conflicting actions and never permits a new-key retry. Cancel-versus-ship conflicts reload the current channel order and require review; invoking shared inventory/POS interfaces preserves operation identity and must not route the source through retail counter-order processing again.

Unknown SKU, stale mapping, stock unavailability, mismatched totals and blocked regulatory gates each get an actionable safe message. A channel outage is not an empty queue or zero orders. Display publication lag and source completeness independently of fetch time. Backdated/out-of-order provider events are interpreted by the backend, never by browser timestamp sorting as authority.

Fulfillment staff access only assigned branches and permitted contact details; channel admin permissions do not imply refund authority. Contacts remain masked until required for an authorized task; no contact payloads or provider secrets in URL/storage/telemetry. Exports/downloads reauthorize their exact scope.

## Accessibility and acceptance

Phone detail stacks payment, order and reservation status as separately labeled sections; large shipment grids use accessible tables with explicit unit labels. Keyboard users can review line quantities without selecting an entire order accidentally. Urdu layout isolates external IDs, SKU and PKR values; safety and pending-refund status never rely only on color.

1. Split shipment then partial cancellation preserves remaining quantities, source sales and independent refund state.
2. Recall after reservation blocks shipment and cannot be overridden from the console.
3. Timeout after capture/refund or shipment recovers the original operation instead of creating duplicate effects.
4. Simultaneous cancellation/shipment yields an explicit conflict and fresh review.
5. Publishing lag and unknown provider outcome remain visible; webhook receipt alone never shows paid.
6. Unauthorized contact/refund/mapping reads are denied and branch switching cannot display the prior branch's orders.
7. Account/mapping and publication/refund detail reloads preserve ETags and operation identity; channel and retail counter-order workflows use identical inventory/POS interfaces but process each source under only one orchestration owner. Cross-workspace links resolve existing owner records rather than creating duplicate orders, reservations, shipments or sales.