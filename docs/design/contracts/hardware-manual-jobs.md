# Register-owned scanner and manual receipt jobs

[Hardware requirements](../../features/hardware-integration/README.md) · [Hardware design](../features/hardware-integration/README.md) · [Printing design](../features/hardware-integration/printing.md) · [Atomic CASH receipt](atomic-cash-sale.md) · [OpenAPI](hardware-manual-jobs.openapi.json) · [Status](../../implementation-status.md)

The [operator manual workspace](hardware-manual-workspace.md) now integrates these owners and provides a bounded manual A4 renderer; the backend descriptions below retain their original ownership scope.

## Installed backend boundary

Hardware owns declared register-bound SCANNER/HID_KEYBOARD and RECEIPT_PRINTER/BROWSER_DIALOG devices, terminal withdrawal, persisted original/copy receipt jobs and durable possibly-delivered browser handoff. This is a backend owner increment. Registration has scope DECLARED_MANUAL_CHANNEL_ONLY: it is neither physical attestation nor commissioning, OS printer selection, bridge pairing, or proof that paper emerged. Unsupported transports/settings/driver commands cannot be submitted. No physical I/O occurs inside these database transactions.

The browser-dialog target is a declared logical target; a future operator-controlled dialog cannot prove which OS printer the user chose. The artifact is a protected structured receipt envelope, not rendered PDF/ESC/POS bytes or a commissioned media layout. templateVersion 1 pins that installed envelope contract; profile/media/font calibration, a receipt-rendering/operator workspace and the paired restricted bridge remain separate delivery work. No browser window.print invocation, driver, worker, bridge acknowledgement or physical success claim is installed here.

Existing manual SKU/barcode workflows remain available. With an owned registered scanner route, hardware checks its exact selected branch/register binding, actual operator's OPEN cash session, sales.prepare and the live catalog/tax/compliance/context/untracked-base-unit owners. APPLICABLE stays blocked. An alternate unit is rejected even at factor one. POST scan-resolution returns advisory DECLARED_SCANNER_BASE_IDENTITY_ONLY facts; it persists no raw scans and creates no preparation, line, reservation, stock, cost or cash movement. It is not a persistent scan-event claim or a transactional scan-to-POS handoff. Client-entered text is not physical-device evidence.

## Device ownership and lifecycle

POST devices accepts only registerId, kind, code, name, model and reason. Transport is determined by the supported kind. POS validates the authoritative register; current context supplies tenant/branch. One registered device per branch/register/kind is allowed, with permanent branch code uniqueness. Registered historical rows retain the original register, kind, model/transport, actor/time/reason. Withdrawal moves version 0 REGISTERED to version 1 WITHDRAWN, releases the active binding and is terminal; configuration changes require a new explicit device. Withdrawal does not depend on usable trading readiness and cannot rewrite historical jobs. No sharing, implicit reroute or restoration of a withdrawn row is supported.

Device creation, withdrawal, print request, handoff and copy use the existing LocalCommandExecutor tenant mutex/original-command receipt with operation, actor, selected branch, source ID/version and canonical payload hash. Same original identity recovers its original reference after fresh current authorization; changed input/source/revision conflicts. Recovery does not re-register/re-handoff or recheck a now-withdrawn target as if it were a fresh operation. Return values describe the recorded command result; GET the resource for current state. In particular, replaying original creation can still return version 0 REGISTERED/QUEUED after the current resource has withdrawn/advanced; this cannot reactivate or reset it.

## Immutable receipt source and original identity

POS implements a mandatory source port that independently authorizes committed historical invoice/receipt reads. Hardware never reconstructs names/tax/totals from current masters, writes POS financial tables, or calls sale posting during print recovery. Each job pins invoice ID, existing receipt revision **0**, stored receipt digest, original register, declared target, actor/time/reason, channel BROWSER_DIALOG and envelope templateVersion 1. Receipt revision 0 follows the installed immutable CASH source, rather than the proposed future printing design's positive revision convention.

There is exactly one original job per tenant/invoice/receipt revision (copyNumber 0). A new key cannot create another original; it returns ORIGINAL_PRINT_JOB_EXISTS and the caller should discover the existing source jobs. Replaying the original key returns its original reference. Requests require explicit target device matching the receipt's original register; client totals, receipt JSON, digests, success/skip flags, branch/tenant selectors and target overrides are not accepted. Limits are 100 device history records per register and 100 jobs per invoice/revision (original plus copies 1-99).

Creation is an explicit separately authorized post-sale request in this increment. Discovery authorizes the source before returning notRequested or jobs. There is no fabricated pending state, automatic ReceiptRequested consumer, or requirement for sale posting to return a hardware job ID. A failed hardware request cannot undo a previously committed sale. No device is installed or permission granted automatically on migration.

## Handoff, safe retry and copies

QUEUED/version 0 means no handoff intent has committed, attemptCount 0 and handoffId null. An explicitly authorized handoff with original If-Match 0 atomically records a unique handoff/event ID, attemptCount 1, version 1 and DELIVERY_UNCERTAIN **before** the protected artifact becomes available. Missing/withdrawn/wrong-register targets fail without advancing a queued job. No physical I/O is done by this command. The state remains uncertain even when artifact read succeeds; browser dialogs cannot supply trustworthy spooler/device ACK evidence.

A known pre-handoff refusal leaves QUEUED and can be corrected/retried under ordinary current authorization; the job's target remains pinned. If the handoff response is lost, retain and replay the identical original key/source/revision/reason. A different key cannot start that job again. There is no reset-to-queued, retry counter loop or automatic resend of possibly printed work. GET job/artifact/history is read-only and never opens a dialog or sends bytes. A client must not automatically call print on GET, page reload or command recovery.

An explicit copy command targets the **original** job and its reviewed current If-Match version. If DELIVERY_UNCERTAIN, acknowledgeUncertainDelivery must be the JSON boolean true, not a coerced number/string. Copy requests allocate sequential copy numbers under the tenant/source serialization and link to the original. They retain uncertainAcknowledged and observedOriginalVersion evidence. New copies have their own QUEUED state/handoff identity and protected artifact copyLabel COPY n; the renderer/operator must preserve that visible label. ORIGINAL is used only for copy 0. Copies do not create another original invoice or financial issue.

For a withdrawn queued target, an explicit copy can choose a newly registered compatible target on the same original register. The old job is not silently retargeted, and its terminally withdrawn device can never hand it off. Historical artifact/recovery reads after an already committed handoff remain source-permission protected but do not require fresh tax/catalog readiness or a still-active target. Fresh scanner/trading requests continue through live owners; historical receipt access never enables sales.

## Authorization and routes

Seven permissions are registered without grants: hardware.devices.read/manage, hardware.scanner.use, hardware.print.read/request/handoff/copy. Additional POS register/receipt/session and catalog/readiness permissions are required through the owning ports. Scanner use requires actual session ownership even with sessions.read_all; receipt access retains the explicit historical owner/read_all policy. Every request requires the verified selected browser context; unsafe operations require existing Origin/CSRF. Mutations require Idempotency-Key and strong original If-Match where listed. Query selectors are rejected, responses are no-store/Vary Cookie, and errors use sanitized codes.

| Method/path under /api/v1/hardware | Authority / original source |
| --- | --- |
| POST /devices | devices.manage + POS register read; no If-Match; source register revision 0 |
| GET /devices/{id}, /devices/{id}/history | devices.read; current selected branch |
| GET /registers/{id}/devices | devices.read + authoritative POS register read |
| POST /devices/{id}/withdraw | devices.manage; original device If-Match 0 |
| POST /devices/{id}/scan-resolution | scanner.use + actual OPEN session/catalog owners; authorized read, no command key |
| POST /receipts/{id}/print-jobs | print.request + source receipt read; source If-Match 0 |
| GET /receipts/{id}/print-jobs | print.read + source receipt read |
| GET /print-jobs/{id}, /print-jobs/{id}/history | print.read + source receipt read |
| POST /print-jobs/{id}/handoff | print.handoff + source receipt read; original job If-Match 0 |
| POST /print-jobs/{id}/copies | print.copy + source receipt read; reviewed original If-Match 0 or 1 |
| GET /print-jobs/{id}/artifact | print.read + source receipt read; committed handoff required |

Device history exposes only registration/withdrawal events, not receipt job IDs to a device-only reader. Job history is protected through its receipt owner. Artifacts contain the immutable POS receipt, original/copy metadata and BROWSER_HANDOFF_ONLY_NOT_PHYSICAL_OUTPUT; they disclose no inventory cost or arbitrary device secrets.

## Persistence and completion gates

V50 adds hardware-owned devices, jobs, immutable event history, unique active bindings/original-copy identity, and seven ungranted permissions. Each mutation couples its owner rows, one reference-only HARDWARE_CHANGED audit/outbox fact and original result in the same transaction. V51 PostgreSQL guards source/register/device compatibility, unchanged identities, terminal withdrawal, uncertain state, sequential copies/acknowledgement, append-only history and mandatory audit/outbox/original-command completeness. Original cash invoice/receipt/stock/cost/cash rules and opening ceilings are unchanged.

Required verification includes real-owner scanner/print integration, wrong-unit/APPLICABLE/owner/tenant/branch/current-grant rejection, immutable receipt/read-back, safe same-key recovery after stop/suspension/withdrawal, copy consent/versioning, rollback/outbox failure, concurrent original/copy/handoff commands, raw tamper/partial source rejection, and populated V49-to-V51 migration without implicit jobs/grants. Actual results and batch state are in implementation status. Physical scanner/printer, dialog/renderer, bridge pairing/commissioning, signed dispatch/local deduplication, automatic receipt consumption and full C2/pilot release are not claimed by this backend increment.
