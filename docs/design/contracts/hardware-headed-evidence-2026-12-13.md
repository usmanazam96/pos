# Headed manual receipt and recovery evidence - 13 December 2026

[Operator workspace](hardware-manual-workspace.md) · [Backend owner](hardware-manual-jobs.md) · [Status](../../implementation-status.md)

## Actual scope and environment

Ran the real React `/app/hardware` workspace in headed Google Chrome on Windows, observed through native accessibility and screenshots, including Chrome's generated print previews. The installed Chrome executable reports version **159.0.8154.58**. Local HTTPS Vite/defined-port backend used the existing local test certificate on loopback 5173/8080. Chrome reached the app without a certificate interstitial in this run; no trust/security setting was changed. No PDF was saved and no physical printer output was requested.

The opt-in HardwareBrowserAcceptanceHarness created a fresh disposable PostgreSQL 17.6 database migrated through V51 and a real-owner quantity 2/received 300.00 sale before browser access. Real generic explicit CASH tax, independently reviewed compliance/readiness/context, approved opening stock/suitability and an operator-owned cash session were prerequisites. Test-only synthetic credentials and fixture grants existed only in that disposable database. The demo/merchant database and production grants were untouched. Five hardware controller checks also ran through Maven.

## Observed headed workflow

1. Signed in through the actual browser password/CSRF flow and selected Receipt acceptance. Registered one declared RECEIPT_PRINTER/BROWSER_DIALOG on the sale's original register as HEADED-P1, with a reason/name/model; read back REGISTERED revision 0. Device discovery and receipt-source discovery used actual authorized HTTP APIs.
2. Source discovery showed notRequested. An explicit original request committed QUEUED revision 0; a test-only response filter replaced its successful acknowledgement with 503. The workspace showed outcome unknown and the saved original key, blocked new writes and did not render/print. A real same-tab reload retained the key; explicit original recovery returned the same job with zero handoff attempts. Current-state read-back was acknowledged without a handoff/dialog.
3. Explicit handoff committed DELIVERY_UNCERTAIN revision 1/attempt 1, then its acknowledgement was replaced with 503. Test owner services stopped the session and independently suspended tax after that commit. Another real same-tab reload retained the original handoff key. Replay recovered the same job under current historical receipt authorization despite stopped/suspended fresh trading owners. No new handoff/job/sale or dialog was created by recovery.
4. A one-shot protected artifact GET failure exposed Retry frozen artifact read. The initial run found that acknowledging the command changed the job query revision and implicitly retried that failed GET. Fixed the operator query identity to retain the reviewed revision through acknowledgement, added a regression proving one failed GET remains until explicit retry, and reran the affected/full frontend checks. The harness artifact fault was explicitly rearmed after that fix; observed the failed GET and then used the explicit GET-only retry. This correction was not a backend authority bypass or automatic resend of device work.
5. The frozen artifact displayed the original issuer/branch/register despite a later branch rename, exact quantity/base unit, net 200.00/tax 36.00/total 236.00 PKR, received 300.00/change 64.00, configured EXCLUSIVE 18% HALF_UP treatment, original invoice and matching digest. No current-master or live-tax substitution occurred.
6. Only the explicit Open print dialog once action opened Chrome's preview. It finished loading **one page**, with visible ORIGINAL, frozen facts, digest and job identity. Cancelled without Save or physical output. The app retained DELIVERY_UNCERTAIN and the local possible-attempt message; the dialog button became disabled. After real same-tab reload and reopening the original job by ID, no dialog opened and its button remained disabled.
7. Reopened receipt discovery, selected the original register's declared target and a reason. Request explicit numbered copy remained disabled until checking I acknowledge the original may already have printed. The command used reviewed original revision 1, produced COPY 1 with a distinct job and original-job link, and required current-state acknowledgement before its own handoff.
8. COPY 1's independent handoff produced DELIVERY_UNCERTAIN/attempt 1. Its protected renderer and explicit Chrome print preview showed COPY 1, the same invoice/digest/money, a distinct copy job and original-job link on one page. Cancelled without Save or physical output; its local dialog button became disabled. Both jobs remained uncertain; there was no success/failed-paper inference.

Native automation encountered offscreen elements, dropdown focus and reload-modal cache changes. Controls were reobserved and brought into view with keyboard/find/scroll before retrying input. There was no blind command-key replacement. Normal reload confirmations were accepted for this controlled recovery test. Unposted register/invoice/form selections required reselection after reload; durable command identities and the possible-dialog marker survived as specified.

## Reconciliation and references

Final real-owner/database assertions passed: one invoice, inventory sale issue, cost issue, cash sale movement and immutable receipt; remaining stock **8**, carrying value **80**, drawer **336.00**. The immutable receipt equals the pre-browser frozen source. Exactly one declared device and two source-pinned jobs remain, copy numbers 0/1, each uncertain with exactly one handoff attempt. COPY 1 records uncertain acknowledgement and observed original version 1. Captured successful request/handoff traces assert that both lost-response recoveries reused their original key/path/If-Match/result exactly.

| Reference | Value |
| --- | --- |
| Invoice | 4630aed0-0182-44f8-bbc6-f451bec80e64 / CS-0000000001 |
| Register | 75fd3ade-c064-4150-b801-ae001aa6ccd8 |
| Device | 3302d664-2908-4541-b2c4-8243c84e2421 |
| Original job | 3e57e58a-3b9a-46b4-a2c1-754c8b3132cc |
| Copy job | bd7dff0f-8c51-473e-9592-db146c079486 |
| Original request key | 9fdf91a5-cf6c-4a05-845d-64909306f076 |
| Original handoff key | 1269803c-b833-4dc6-b437-7215c09f70ad |
| Receipt digest | b1943d152c6504c85d88f02d6443a338149d7221b187dad0b6f0b254ccbad85e |

Maven verify/package passed **5 controller tests plus 1 opt-in headed harness/reconciliation test**, zero failures/errors/skips. These are automated test counts, not a fabricated count of native browser actions. The focused UI correction passed 6 workspace tests; the final full frontend suite passed **462 tests in 55 files**, with TypeScript and production build successful. Unchanged broad backend suites were not rerun; their last actual 1,194 regression/499 PostgreSQL baseline and shutdown caveat remain in status.

Evidence: `.tools/hardware-headed-harness.log`, `.tools/hardware-headed-ui-focused.log`, `.tools/hardware-headed-ui-tests.log`, `.tools/hardware-headed-ui-build.log`, and `.tools/hardware-headed-20261213-124211/` containing manifest, reference-only request/handoff/artifact traces/evidence, freeze completion, artifact-rearm note, actual UI observations, finish and result. Native screenshots/previews were inspected in the tool session; no screenshot files or PDF exports were fabricated. Evidence files contain no cookies/CSRF tokens or complete command/receipt bodies. The normal harness exit disposed its database; the selected acceptance frontend and test tab were stopped/closed, with both loopback ports released. Docker itself was left available.

## Limits and next core work

This is bounded real-owner **Chrome manual-dialog/recovery acceptance**, not physical scanner/paper output, Edge hardware acceptance, media/font/Urdu commissioning, trusted bridge delivery, signed dispatch, fiscal certification or full C2/pilot/production readiness. Browser defaults included headers/footers; settings were not changed. The acceptance confirms the frozen sample renders in Chrome preview, not that every driver/layout is correct. Paper size/actual scale/headers/footer selection, physical measurement and multilingual/long-document cases still require device acceptance. Dialog cancellation never establishes that paper did or did not emerge.

Next C2: remaining Edge/manual-device negative acceptance, then required device profile/commissioning owners and physical scanner/printer acceptance before C3. Existing APPLICABLE/full-profile, new identifier issuance, tracking and missing-owner gates remain intact.
