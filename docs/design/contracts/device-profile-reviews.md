# Device profile and commissioning evidence reviews

[Hardware requirements](../../features/hardware-integration/README.md) · [Manual jobs](hardware-manual-jobs.md) · [Printing design](../features/hardware-integration/printing.md) · [OpenAPI](device-profile-reviews.openapi.json) · [Status](../../implementation-status.md)

## Installed owner boundary

Hardware now persists immutable device-bound profile/test evidence, independent approval, terminal withdrawal and read-only current review. This bounded backend owner does not commission a physical installation by itself. No actual hardware test is run by a command; every submitted test is explicitly an operator attestation requiring independent review. An evidence reference is an opaque external record identifier, not an uploaded artifact or a URL to fetch. Its SHA-256 digest pins the reviewer-supplied evidence identity; the server does not certify the contents, signature, truth or physical provenance of that external record. Do not submit receipt contents, credentials, personal data or device secrets.

A new profile revision is a new immutable profile ID. It binds the existing device ID (and therefore immutable tenant/branch/register/model/transport), exact supported preset, environment description, test timestamp/deadline, evidence reference/digest, complete passed-check set, creator/time/reason. Environment must identify tested OS, browser, driver and font versions, physical model/connection and media configuration; for HID it must identify keyboard/scanner firmware/symbology/suffix configuration. Changing any component requires new evidence and review; there is no arbitrary settings/driver command payload, edit, clone-to-active or silent replacement. Up to 100 profiles per device, bounded history/read discovery. No default or active binding is inferred from list order.

## Fixed supported presets

`BROWSER_A4_RECEIPT_V1` describes only the installed English manual receipt/template 1: A4 portrait, 100% actual size, 15 mm CSS page margins with existing system-ui/sans-serif body layout, one physical copy, browser headers/footers off. Browser/driver settings cannot be forced or independently observed by this backend. Required attested checks are FULL_RECEIPT_READABLE, TOTALS_AND_COPY_LABEL and PAPER_ALIGNMENT, from an actual calibration/receipt output with readable entire source, totals and visible copy role. This does not establish Urdu/font calibration, thermal/label/custom media or generic printer compatibility.

`HID_BASE_UNIT_V1` describes the existing declared HID/base-unit identity path. Required attested checks are BASE_BARCODE_EXACT, UNKNOWN_CODE_REFUSED and ALTERNATE_UNIT_REFUSED using the installed scanner route and actual configured scanner. It establishes no persistent device-event provenance, cart/preparation handoff, alternate-unit sale or change to catalog/tax/compliance gates. Existing owner APIs remain the authority at use time.

Fixed preset semantics must never be redefined in place; changed renderer/template/configuration requires a new preset identifier and new review. Only the exact preset-specific check set is accepted; arbitrary success flags are rejected. Tests use synthetic fixture evidence and do not count as physical acceptance.

## State and recovery

Creation requires hardware.profiles.manage and a REGISTERED compatible device. DRAFT/version 0 has no approval. testedAt must not be future, validUntil must be later than capture and current creation time; instants use microsecond precision to preserve PostgreSQL round trips and command identity. Complete evidence is immutable. Approval requires hardware.profiles.approve, a different actual actor from the creator, exact If-Match 0, an active compatible device and an unexpired deadline. APPROVED/version 1 records independently reviewed operator evidence only. A reviewer cannot approve their own submission even if granted both actions.

Withdrawal requires hardware.profiles.withdraw and reviewed current version. DRAFT/0 or APPROVED/1 can move to terminal WITHDRAWN/1 or /2. It does not require fresh catalog/tax/compliance readiness, a live device or an unexpired test. No reactivation or expiry extension exists. Multiple approved historical profiles can coexist; no binding selects one implicitly.

GET review checks current device status, profile state and `asOf < validUntil` (equality is expired), returning DEVICE_WITHDRAWN, PROFILE_DRAFT, PROFILE_WITHDRAWN, PROFILE_EXPIRED or REVIEWED_OPERATOR_EVIDENCE. Scope is always DECLARED_CHANNEL_REVIEW_ONLY_NOT_DEVICE_ACK. Approval is not trusted bridge pairing, physical output acknowledgement, runtime environment detection, source-document access, trading authority or production readiness. A new actor/OS/device/configuration change cannot be detected by this evidence read alone. A future exact runtime binding/attestation owner must consume appropriate live environment facts before claiming commissioned operation.

Mutations join LocalCommandExecutor tenant serialization and atomically persist profile, event, audit, outbox and original-command result. POST creation uses the existing device/revision 0 source; approve/withdraw use profile/exact reviewed version. Canonical check order makes JSON set order immaterial. Same original key/source/body/actor/branch recovers the recorded reference after current permission checks, even after expiry, device withdrawal or profile withdrawal. It cannot reset current state; GET detail/review separately. Changed payload/key identity conflicts. A lost acknowledgement must recover the same original command, never generate a replacement submission or approval.

## Routes and authorization

All paths start `/api/v1/hardware`. Verified selected browser context, current branch-scoped permissions, Origin/CSRF for unsafe requests, no query parameters, no-store/Vary Cookie and strict request allowlists apply. No new permissions are granted on migration. Profile administration does not authorize source receipts, device mutation, printing, scanner use or other financial owners.

| Method/path | Permission | Source/precondition |
| --- | --- | --- |
| POST /device-profiles | hardware.profiles.manage | Idempotency-Key; device revision 0 |
| GET /devices/{id}/profiles | hardware.profiles.read | Exact scoped device |
| GET /device-profiles/{id} | hardware.profiles.read | ETag current version |
| GET /device-profiles/{id}/history | hardware.profiles.read | Immutable event chain |
| GET /device-profiles/{id}/review | hardware.profiles.read | Current read-only evidence review |
| POST /device-profiles/{id}/approve | hardware.profiles.approve | Idempotency-Key + strong If-Match; independent actor |
| POST /device-profiles/{id}/withdraw | hardware.profiles.withdraw | Idempotency-Key + strong If-Match |

V52 adds scoped foreign keys, exact checks/state constraints and four ungranted permission definitions. PostgreSQL V53 prevents profile/evidence mutation, delete/truncate, incompatible/inactive initial targets, invalid transitions, self-review events and incomplete atomic evidence chains. Hardware audit accepts either existing device/job events or the new scoped profile events. Existing V50/V51 data/job state and command identity are unchanged; migration creates no profile, approval, binding, device or grant.

## Remaining core work

The current manual workspace intentionally retains its uncommissioned wording and behavior. This backend increment supplies reviewable evidence owners, not an operator commissioning UI, source-pinned runtime profile binding, trusted bridge, calibration generator, media compatibility certification or physical acceptance. Next integrate operator capture/review and exact runtime profile bindings without changing historical jobs/recovery, then run real scanner/printer acceptance. No paper or scanner test is fabricated by the fixture suite.
