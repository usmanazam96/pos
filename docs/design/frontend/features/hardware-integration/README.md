# Hardware integration frontend design

> **Core-first delivery priority (8 December 2026):** C2 minimum scan/receipt path, C6 commissioning; P1 extra layouts/convenience. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../../features/hardware-integration/README.md) · [Backend](../../../features/hardware-integration/README.md)
[Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md)

## Boundary and baseline
- Use React + strict TypeScript + Vite SPA, React Router, TanStack Query, React Hook Form + Zod, MUI RTL and i18next.
- Browser controls authorized operator workflows; vendor SDKs, signed command execution and device transports live in the restricted local bridge, not POS business components.
- APIs below start `/api/v1`; branch/till/device bindings require server authorization and tenant derives only from verified user/bridge identity.
- Operator auth follows the documented [browser-session contract](../../../contracts/browser-session.md) for same-origin HttpOnly Secure cookies and CSRF; no localStorage tokens or bridge private keys in browser.
- Quantities/weights/receipt amounts remain decimal strings; server validation and committed receipt snapshots own calculations, never float-based browser totals.
- Online-first only: bridge disconnection does not permit offline sales or queued payments. Durable print jobs are delivery work, not offline financial posting.
- Payment-terminal support requires separately approved integration; no generic browser USB/Bluetooth or Web Serial capability is promised.

## Screens, routes and layout
- `/app/b/:branchId/hardware` shows authorized till filter and device cards with capability, state, lastSeenAt and last probe.
- `/app/b/:branchId/hardware/devices/new` registers device; `/app/b/:branchId/hardware/devices/:deviceId` shows binding/settings and test controls.
- `/app/b/:branchId/hardware/print-jobs/:jobId` shows sale/receipt version, delivery state, attempts, safe error and copy/reprint action.
- `/app/b/:branchId/hardware/diagnostics` embeds permitted scanner test and scale validation workflows; live sample acquisition is gated below.
- Till workspace uses `DeviceHealthStrip`, `ReceiptDeliveryPanel` and `DrawerActionDialog`, without making device status the sale success indicator.
- Components: `DeviceBindingForm`, `CapabilityCard`, `ProbeResult`, `ScaleReadingReview`, `PrintJobTimeline`, `UncertainDeliveryDialog`.
- Desktop device table groups by till/capability; mobile uses labelled cards, safe status text and touch-sized Test/Reprint controls.
- Device health and ERP connection are separate indicators: degraded printer does not necessarily mean server offline or sale unposted.

## Registration and testing fields
- Register with branchId, tillId, bridgeId, capability, model, transport, settingsRef and shared flag; never accept transport passwords in general notes.
- Explain nonshared device restriction and active till/capability uniqueness; selecting shared requires explicit administration permission/policy.
- Edit settingsRef, adapterVersion, shared and status using current ETag; sensitive addresses/settings stay masked and referenced, not echoed.
- Show model/transport/capability compatibility before submit where metadata is available; server `UNSUPPORTED_ADAPTER` remains authoritative.
- Connectivity/print/scan tests show requested probe ID/command ID, pending status and safe result; test print must be clearly labelled nonfinancial.
- A queued probe is not connectivity success; lastSeenAt/lastProbe remains timestamped and can become DEGRADED/DISCONNECTED.
- Pairing/certificate setup remains a gated administrator workflow pending public challenge/issuance contracts; no client-generated trusted bridge identity.

## Printer sizes and profile editor
- Follow the [shared printing specification](../../../features/hardware-integration/printing.md) for thermal 58/80 mm, office A4/A5/Letter/Legal, dot-matrix/custom forms, label rolls/sheets and PDF fallback. No claim that every model supports every medium or language.
- Add `/app/b/:branchId/hardware/print-profiles` with device/media selection, dimensions/margins, orientation/DPI, template and Urdu rendering, label/form offsets, binding defaults, Preview, Test and Activate.
- Preview uses the frozen source/template/profile and shows printable boundaries, clipping errors and pagination. Activation records a successful calibration against the target device/driver; financial data and mandatory disclosures are never cropped to fit.
- Cashiers see their configured size/device and may choose only authorized compatible alternatives. Browser output remains dialog-based; silent direct output requires the trusted bridge. Neither dialog closure nor spool acceptance proves paper delivery.
- Profile/capability/binding GETs, versioned writes, preview/test/activation and extended job DTOs are documented in the [concrete printing contracts](../../../features/hardware-integration/printing.md#concrete-http-contracts); documentation is not an implementation claim.

## Checkout delivery and device interactions
- Original receipt job is created from committed POS receipt request, not a browser Print button that posts another sale.
- Delivery panel links immutable sale ID/receipt version and reports QUEUED, LEASED, SENT, ACKNOWLEDGED, RETRY_WAIT, FAILED or DELIVERY_UNCERTAIN.
- ACKNOWLEDGED means device delivery result, not payment authorization; invoice success remains independently confirmed by POS.
- Paper-out before execution may be safely retryable; partial output/cutter failure/lost acknowledgement must be treated as uncertain where reported.
- Reprint confirmation includes reason, authorized targetDeviceId and explicit uncertain-original acknowledgement when necessary; resulting copyNumber labels a copy.
- Never auto-reprint an uncertain job on page refresh or bridge reconnect; reconcile existing outcome/physical output first.
- Reprints use committed receipt quantities/tax/labels, never current catalog amounts or browser recomputation.
- Scanner test/basic resolver displays normalized identity and authorized choices; unknown/ambiguous code cannot mutate a sale line automatically.
- Rich GS1/weight scan behavior must use barcode owner contract; basic hardware matches are not sufficient proof of lot safety or pack pricing.
- Scale review displays quantity/unit/capture timestamp, device/calibration state and freshness; validate signature/command reference server-side.
- Reject stale, negative, unsupported-unit or excessive-precision reading; manual weight is a separate permitted POS action, not a fabricated device reading.
- Drawer exception captures device, active cashSessionId, reason and supervisor approvalRef; no generic “Open” control for unauthorized cashier.
- Drawer EXECUTION_UNCERTAIN remains unresolved and cannot auto-replay; approved cash-sale auto-open is a server event, not duplicated browser action.

## API mapping
| UI action | Existing backend contract |
| --- | --- |
| List / register / edit | `GET /hardware/devices?branchId=&tillId=`; `POST /hardware/devices`; `PATCH /hardware/devices/{id}` |
| Device test | `POST /hardware/devices/{id}/tests` with CONNECTIVITY/PRINT/SCAN type |
| Basic scan diagnostic | `POST /hardware/scans/resolve` with branch/till/symbology/rawCode |
| Validate scale sample | `POST /hardware/scale-readings/validate` with device/variant/sku/net/unit/gross/tare/stability/device time/command/signature and draft cart/line revisions under the bound proof contract |
| Observe receipt / request copy | `GET /hardware/print-jobs/{id}`; `POST /hardware/print-jobs/{id}/reprints` with `If-Match` |
| Exceptional drawer request | `POST /hardware/drawer-opens` with cash session/reason/approval |
- `/hardware/bridge/commands` polling and `/hardware/bridge/commands/{id}/acknowledgements` are authenticated bridge-only APIs, never SPA substitutes for user commands.
- The browser must not acknowledge device output, sign commands, issue arbitrary shell/network instructions or reuse bridge credentials.

## Loading, errors and concurrency
- Query keys include session permission scope, branch/till, device or job ID; clear caches on logout/rebinding/scope changes.
- Device list loads labelled skeletons; known no devices offers admin setup or cashier fallback, while fetch failure shows unavailable health rather than “none”.
- Poll known print-job GET with bounded intervals while active; stop on terminal result, permission loss or panel exit and refetch on return.
- Commands use stable `Idempotency-Key`; edits and reprints require ETag/`If-Match`; no automatic browser mutation retries.
- Timeout reconciles the existing job/command before any new key; explicit identical replay retains payload/key, never means device action is safe to repeat.
- `428` requests fresh precondition; `412 VERSION_CONFLICT` needs reload/review; `409 IDEMPOTENCY_CONFLICT` cannot be fixed by silently rotating key.
- `TILL_ALREADY_BOUND` refreshes binding choices; `DEVICE_DISABLED` and `UNSUPPORTED_ADAPTER` leave configuration unchanged with corrective guidance.
- `STALE_READING`, `INVALID_UNIT` and `CALIBRATION_REQUIRED` reject the scale sample without changing cart quantity or pretending zero weight.
- Backend hardware error envelope uses code/message/correlationId/details, unlike other modules' fieldErrors/retryable; normalize safe display without assuming identical shape.
- Server/bridge bounded safe retry differs from forbidden automatic frontend mutation retry; uncertain print/drawer execution never enters blind retry.
- Bridge outage after committed sale leaves one invoice/payment/movement and durable delivery status; offer permitted digital receipt/manual lookup through owner contracts.

## Permissions, privacy and accessibility
- Store admins configure/test assigned hardware; cashiers use assigned devices/request permitted copies; supervisors authorize exceptional drawer opens.
- Server rejects cross-store device use and invalid till bindings; frontend cannot broaden branch scope by changing route or device ID.
- Keep transport secrets, certificate/signature material and raw receipt/customer content out of logs/analytics/localStorage; safe diagnostics use permitted outcome metadata.
- Safety remains owner enforced: a successful scan/scale reading cannot override expiry, recall, quarantine or regulatory checkout restrictions.
- WCAG 2.2 AA target: text+icon health states, labelled test buttons, keyboard dialogs, visible focus and restrained live announcements of meaningful status changes.
- Urdu RTL applies to labels/help while device IDs, SKU, numeric readings, copy numbers and references stay LTR-isolated.
- Mobile supports full status/error reading and touch reprint confirmation; paper/scale faults never rely only on sounds or red/green lights.
- Scanner focus must be explicit and avoid intercepting admin passwords, tender entry or compliance fields; tested raw-input handling is a release gate.

## Documented contracts and remaining release gates
- [Counter reads](../../../contracts/counter-reads.md#hardware-integration) supplies device detail/history, probe/command polling and job list/detail DTOs; settings references remain admin-only. [Printing](../../../features/hardware-integration/printing.md#concrete-http-contracts) supplies capability/profile/binding/preview/test/artifact schemas. These are documented, not implemented endpoints. Bridge pairing/unpairing and live adapter acquisition remain release gates.
- `GET /hardware/document-print-jobs` discovers authorized `sourceType/sourceId/sourceRevision/copyNumber`. Show `pending` while committed source request awaits async job creation, `notRequested` only when the owner confirms no request, and `jobs` with actual delivery states. Sale confirmation never requires a job ID and never becomes failure because printing is pending.
- Reprint sends `acknowledgeUncertainDelivery:true` when required, plus `observedOriginalJobVersion`, reason, target and If-Match. The confirmation warns of possible duplicate paper; acknowledgment is not proof of original output. Successful retry returns the same copy job, not another sale or drawer pulse.
- [Scale proof](../../../contracts/counter-reads.md#scale-proof) binds quantity/unit/tare/stability/device time/expiry to draft line/revision; server validates and atomically consumes it. Never fabricate a bridge signature or reuse proof for another measured mutation; manual input is separate.
- Counter register reads return server-owned till/cash-session mappings; IDs are not assumed equal. Barcode logical printer reads identify device/profile and hardware alone dispatches the frozen label revision.
- [Operation recovery](../../../contracts/operation-recovery.md) creates durable intent and scopes list/detail; commands retain `Operation-Id` plus `Idempotency-Key`, commit local results atomically and reconcile uncertain external execution without a blind new key. [Merchant onboarding](../merchant-onboarding/README.md) coordinates commissioning; [payment settlement](../payment-settlement/README.md) does not use print ACK as payment proof.

## Acceptance scenarios
- Two admins bind a nonshared printer to different tills: one gets conflict, and a cashier cannot configure or cross-branch use it.
- Sale commits while bridge disconnects: invoice/stock/payment stay confirmed, receipt job remains durable, reconnect never reposts sale.
- Lost print acknowledgement becomes DELIVERY_UNCERTAIN; supervised acknowledged reprint is copy-marked and retains original receipt amounts after catalog changes.
- Drawer timeout never auto-opens again; scale drift/stale/invalid units leave cart unchanged with an actionable manual fallback only if permitted.
- Urdu keyboard/touch diagnostics show explicit offline/degraded/unknown states, and duplicate bridge acknowledgement creates no new financial operation.