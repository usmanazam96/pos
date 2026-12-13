# Hardware integration — backend design

Installed bounded owner: [device profile and independent commissioning-evidence review](../../contracts/device-profile-reviews.md). This records operator evidence for fixed manual presets; runtime bindings, operator commissioning UI and physical acceptance remain separate. See status for actual verification.

> **Core-first delivery priority (8 December 2026):** C2 minimum scan/receipt path, C6 commissioning; P1 extra layouts/convenience. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

## Status and architectural fit
- Proposed implementation; [requirements](../../../features/hardware-integration/README.md) and [shared architecture](../../architecture.md) govern scope.
- Runtime follows the shared architecture baseline for Java and Spring versions; Spring Boot modular monolith; PostgreSQL persistence and Flyway migrations in the hardware module.
- Online-first checkout; a disconnected bridge is not permission to post offline sales. Payment terminals require a separately approved adapter.
- POS owns committed sales, tenders and cash sessions; hardware owns device delivery only and never writes stock, payments or sale status.
- Monetary values remain `numeric(19,2)`, quantities `numeric(20,6)`, intermediate unit prices `numeric(24,8)`; JSON decimals are strings.
- [Printer/media profiles and rendering](printing.md) extend this design with thermal, office, dot-matrix and label printing, custom paper sizes, versioned templates, calibration, PDF fallback and explicit contract additions. Receipt job identity and financial isolation remain unchanged.

## Java ownership and ports
- [Counter reads](../../contracts/counter-reads.md#hardware-integration) specifies device detail/history, probe/command polling and print-job discovery projections. [Printing](printing.md#concrete-http-contracts) specifies profiles/bindings, versioned writes, preview/test activation, source lookup and protected artifacts. These are documented additions, not implemented APIs.
- [Operation recovery](../../contracts/operation-recovery.md) registers durable intent and scoped outcomes; commands send `Operation-Id` plus `Idempotency-Key`, with atomic local results and external execution reconciliation, never blind new-key dispatch.
- [Scale proof](../../contracts/counter-reads.md#scale-proof) binds measured quantity/unit/gross/tare/stability/device time to draft cart/line revision and expiry; POS validates and consumes once. Basic scanner diagnostics do not replace the [barcode-to-POS handoff](../../contracts/counter-reads.md#scan-to-cart-handoff).
- [Merchant onboarding](../merchant-onboarding/README.md) coordinates device/profile calibration and safe fallback readiness; [payment settlement](../payment-settlement/README.md) remains separate from printer acknowledgments or drawer outcome.
- `hardware.api.DeviceController`, `ReceiptJobController` and `BridgeController` expose registration, operator commands and bridge polling.
- `hardware.application.DeviceRegistry` validates branch/till bindings and adapter capability compatibility.
- `ReceiptDispatcher` consumes committed receipt requests; `CommandService` issues signed commands and records acknowledgements.
- `DeviceAdapter` implementations execute in the local bridge, not the ERP JVM; vendor SDKs never enter POS business code.
- `BridgeSigner` delegates to managed signing keys; `BridgeSessionVerifier` validates mutual TLS identity and assigned device scope.
- `CatalogScanPort.resolve(branchId, symbology, normalizedCode)` returns zero, one or multiple active SKU matches, never an arbitrary first match.
- `CommittedReceiptPort.snapshot(saleId, receiptVersion)` returns immutable totals, tax lines and display data from POS.
- `CashDrawerPolicyPort.authorize(cashSessionId, reason, approvalId)` delegates cash-session and exceptional-open decisions to POS/security.
- `ScaleReadingValidator` checks product unit/precision, calibration validity, capture time and maximum reading age before POS accepts a quantity.

## Persistence and tenant constraints
- Every table carries UUID `tenant_id`; branch-scoped records also carry `branch_id`, with tenant-qualified foreign keys and repository predicates.
- `hw_bridge(id, tenant_id, branch_id, certificate_thumbprint, status, last_seen_at, version)`; unique `(tenant_id, certificate_thumbprint)`.
- `hw_device(id, tenant_id, branch_id, bridge_id, capability, model, transport, adapter_version, settings_ref, status, last_seen_at, version)`.
- `hw_device_binding(id, tenant_id, branch_id, device_id, till_id, capability, shared, active)`; unique active `(tenant_id, till_id, capability)`.
- A partial unique `(tenant_id, device_id)` for active nonshared bindings prevents accidental reuse; registry locks the device when changing sharing policy.
- `hw_probe(id, tenant_id, branch_id, device_id, type, checked_at, result, error_code, latency_ms)`; index `(tenant_id, device_id, checked_at DESC)`.
- `hw_print_job(id, tenant_id, branch_id, device_id, sale_id, receipt_version, copy_number, state, attempt_count, next_attempt_at, version)`.
- Unique `(tenant_id, sale_id, receipt_version, copy_number)` makes the original job `copy_number=0`; reprints allocate higher numbers under a sale/receipt lock.
- `hw_command(id, tenant_id, branch_id, device_id, job_id, type, payload_digest, expires_at, nonce, state, lease_until, acknowledged_at)`.
- Unique `(tenant_id, device_id, nonce)`; index `(tenant_id, state, next_attempt_at)` on jobs and `(tenant_id, device_id, state)` on commands.
- `hw_attempt(id, tenant_id, branch_id, command_id, attempt_number, started_at, ended_at, result, safe_error)`; unique command/attempt within tenant.
- Composite references include branch for branch-bound devices/jobs; check constraints enforce positive receipt versions and nonnegative attempt counts.
- Retain raw scans briefly in restricted encrypted diagnostics, not normal audit logs; store masked digest/normalization outcome for long-lived troubleshooting.

## REST contracts
- All paths start `/api/v1`; verified user or bridge identity supplies tenant, never a body/header tenant selector. Operator branch/till scope is checked on every call.
- Edits require `If-Match` with the returned version/ETag; all command POSTs require `Idempotency-Key`, persisted by unique `(tenant_id, operation, key)` and request hash.
- Same key/hash returns the recorded response; changed hash returns `409 IDEMPOTENCY_CONFLICT`; edits return `428` without a precondition or `412 VERSION_CONFLICT` when stale.
- `POST /hardware/devices`: `{branchId,tillId,bridgeId,capability,model,transport,settingsRef,shared}` → `201 {deviceId,status,version}`.
- `PATCH /hardware/devices/{id}`: `{settingsRef,adapterVersion,shared,status}` → `200 {deviceId,version}`; `409 TILL_ALREADY_BOUND`, `422 UNSUPPORTED_ADAPTER`.
- `POST /hardware/devices/{id}/tests`: `{type:CONNECTIVITY|PRINT|SCAN}` → `202 {probeId,commandId,state}`; `409 DEVICE_DISABLED`.
- `GET /hardware/devices?branchId=&tillId=` → `{items:[deviceId,capability,status,lastSeenAt,lastProbe],nextCursor}`.
- `POST /hardware/scans/resolve`: `{branchId,tillId,symbology,rawCode}` → `{matches:[skuId,unit],normalizedCode}`; zero/multiple matches return `422 UNKNOWN_BARCODE`/`409 AMBIGUOUS_BARCODE` with authorized choices only.
- `POST /hardware/scale-readings/validate`: `{deviceId,skuId,variantId,quantity,unit,gross,tare,stable,deviceTime,capturedAt,commandId,signature,cartId,cartVersion,lineId,lineRevision}` → bound proof `{readingId,quantity,unit,gross,tare,stable,deviceTime,cartId,cartVersion,lineId,lineRevision,expiresAt}`; full validation/reuse rules in counter reads; `422 STALE_READING|INVALID_UNIT|CALIBRATION_REQUIRED|UNSTABLE_READING`.
- `GET /hardware/print-jobs/{id}` → `{saleId,receiptVersion,state,attemptCount,lastError,version}`; no card credentials in receipt data.
- `POST /hardware/print-jobs/{id}/reprints`: `{reason,targetDeviceId,acknowledgeUncertainDelivery,observedOriginalJobVersion}` plus `If-Match` → `202 {jobId,copyNumber,state}`; uncertain original requires `acknowledgeUncertainDelivery:true`; optional versioned profile/template selection follows printing.md.
- `POST /hardware/drawer-opens`: `{deviceId,cashSessionId,reason,approvalId}` → `202 {commandId,state}`; `403 DRAWER_OPEN_NOT_AUTHORIZED`.
- `GET /hardware/bridge/commands?cursor=` → signed `{commandId,deviceId,type,payload,payloadDigest,expiresAt,nonce,keyId,signature}` items leased only to that bridge.
- `POST /hardware/bridge/commands/{id}/acknowledgements`: `{nonce,payloadDigest,result,deviceTime,errorCode}` → `{commandId,state}`; authenticated bridge acknowledgements are idempotent by command/result identity.
- Error bodies use `{code,message,correlationId,details}`; unknown or cross-tenant IDs yield `404`, invalid credentials `401`, unauthorized known actions `403`.

## Receipt and device workflows
- POS commits sale, tender, inventory consume and any credit entries through owner module interfaces in one DB transaction; hardware neither joins a retry with new sale posting nor uses `REQUIRES_NEW`.
- POS inserts a receipt-request outbox event in that transaction. Hardware inbox + original print job commit atomically on consumption.
- Original job creation is asynchronous: sale commit/response never requires a hardware `jobId`. `GET /hardware/document-print-jobs?branchId=&sourceType=POS_INVOICE&sourceId=&sourceRevision=&copyNumber=0` authorizes the source and returns `pending`, `notRequested` or `jobs`; these discovery states are distinct from delivery state and never invite sale reposting.
- Original receipt state: `QUEUED → LEASED → SENT → ACKNOWLEDGED`; known safe failures move to `RETRY_WAIT`, definitive faults to `FAILED`.
- Disconnect before dispatch returns a lease to `QUEUED`; disconnect after possible dispatch moves to `DELIVERY_UNCERTAIN`, not automatically back to queued.
- Bridge persists command identity before execution and records outcomes locally; repeated polls/acks return its saved result without re-executing a known completed command.
- Expired or incorrectly signed commands are rejected before device access; pending server jobs receive newly signed command envelopes only when safe to retry.
- Physical print execution and acknowledgement cannot be made atomic; crash after print may remain uncertain even with local deduplication.
- A supervised retry of uncertain delivery creates a copy-marked reprint linked to the original, not another original job; receipt totals never recalculate from current catalog prices.
- Paper-out before execution is safely retryable; partial print or cutter failure after output is uncertain and requires explicit operator handling.
- Automatic drawer opens require an approved committed cash-sale event tied to an active authorized till; exceptional opens need a supervisor approval reference.
- Drawer timeout is `EXECUTION_UNCERTAIN`; never automatically replay a possibly executed drawer-open command.
- Test prints are labelled test-only and cannot reference financial posting commands. Scanner input never directly creates sale lines without normal POS validation.
- Scale values use decimal arithmetic; reject negative, stale, unsupported-unit and excessive-precision readings, and reject zero where product policy requires positive quantity.
- A bridge restart reports saved command outcomes before claiming new work; health becomes `DEGRADED`/`DISCONNECTED` based on heartbeat age.

## Events and cross-module contracts
- Outbox envelopes contain `eventId, tenantId, branchId, aggregateId, aggregateVersion, occurredAt, schemaVersion, correlationId`; inbox uniqueness is `(tenant_id,event_id,consumer)`.
- Consume `ReceiptRequested`/approved cash-drawer requests; do not infer authorization from any generic sale event lacking POS cash policy context.
- Publish `ReceiptDeliveryChanged` and `DeviceHealthChanged` in the job/device transaction; notifications may surface failure but cannot change job outcome.
- Late events use aggregate versions and fetch immutable missing receipt versions through POS; accepted fiscal references come only from the gated fiscal module.
- Availability comes from inventory queries; batch safety, lots and provenance remain with batch, and hardware has no availability ledger.
- GL is Phase 2, consuming source events asynchronously; no printer failure or reprint generates a second financial event.

## Security, recovery and operations
- Bridge runs as a restricted OS account with allowlisted device ports, adapter binaries and outbound ERP destination; no arbitrary shell/file/network commands in payloads.
- Pairing needs a short-lived single-use admin challenge, branch binding and certificate issuance; revoke bridge credentials and queued commands on unpairing.
- Command signatures cover tenant, branch, device, command ID, payload digest, expiry and nonce; tolerate only configured bounded clock skew.
- Store transport credentials by secret reference; redact addresses, pairing secrets, raw customer receipt details and signature material from logs.
- Audit registrations, setting changes, probes, each print/reprint, drawer decision and execution attempt with actor/device/session correlation.
- Worker claims use short `FOR UPDATE SKIP LOCKED` transactions; perform bridge/network I/O outside DB locks, then compare-and-set completion.
- Safe retries use exponential backoff with jitter and a configured maximum attempt/age; dead-letter failures remain inspectable and replayable with authorization.
- Monitor queue age, uncertain jobs, certificate expiry, adapter crashes, paper-out and heartbeat lag separately from checkout success rate.
- Durable server jobs participate in Phase 1 encrypted backup and isolated restore; after recovery, reconcile bridge history before redispatching possibly executed commands.

## Concrete backend verification
- PostgreSQL integration: duplicate `ReceiptRequested` events and concurrent consumers create exactly one original print job and one inbox marker.
- Transaction test: forced sale rollback leaves no receipt outbox event; bridge outage after commit leaves one sale/tender/stock movement unchanged.
- Crash matrix: before send, after device output and before ACK, after ACK and before server commit; assert safe retry versus `DELIVERY_UNCERTAIN` and no automatic uncertain replay.
- Bridge protocol test: altered payload digest, expired signature, wrong branch certificate and replayed nonce cannot execute a device operation.
- Receipt test: reprint after catalog/tax changes uses committed receipt totals and copy marker; duplicate acknowledgement has no financial side effects.
- Authorization tests: cashier device configuration denied, cross-store polling hidden, exceptional drawer open denied without valid supervisor approval.
- Catalog/scale tests: unknown/ambiguous barcode, preserved leading zeros, stale reading, negative quantity, calibration drift and invalid unit have explicit outcomes.
- Concurrency test: two administrators bind a nonshared device to different tills; one succeeds and one receives a conflict without partial assignments.
- Recovery test: restart worker/bridge with pending leases and lost ACKs; job identity survives and uncertain commands are not silently re-executed.
- These are proposed implementation tests; documentation work does not execute hardware, backend tests or builds.
