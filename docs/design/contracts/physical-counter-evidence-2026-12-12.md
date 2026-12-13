# Physical Chrome counter and receipt evidence - 12 December 2026

[Acceptance contract](cash-counter-acceptance.md) · [Workspace](cash-sale-workspace.md) · [Status](../../implementation-status.md)

## Environment and boundary

Executed the actual React workspace in Google Chrome **159.0.8154.58 (Official Build, 64-bit)** on **Windows 11 25H2, build 26200.10185**, observed through native browser accessibility and screenshots. This was a headed local browser journey, not MockMvc, a mocked API or a headless DOM test. Keyboard/automation input simulated barcode entry; no USB scanner or paper printer was exercised.

The dedicated CashBrowserAcceptanceHarness ran the actual HTTPS Spring server on 127.0.0.1:8080, with Vite at https://localhost:5173 and disposable Testcontainers PostgreSQL 17.6 migrated through V49. The existing local certificate was reused; no certificate-warning bypass, browser-trust installation, production permission grant or merchant-data modification was performed. Chrome showed its existing local certificate state as Not secure; this is not production TLS acceptance. The local-demo database/account was not reused or expanded. Passwords/cookies/CSRF tokens are excluded from this evidence.

The harness used real independent approvals and explicitly scoped test grants: branch PKR/2 context, configured 18 percent CASH tax and product assignment, NOT_APPLICABLE compliance, two-branch readiness, active base-unit EAN, approved opening stock and independently reviewed suitability. APPLICABLE, missing owners and new identifier issuance retain their existing gates.

## Observed browser sequence

1. Signed in through the real sign-in form, chose an authorized workspace, and verified the branch UUID before a sale. The first selected coverage branch had no fixture register; no sale/session was created there. Signed out and selected the stocked branch.
2. Selected the configured register, explicitly entered opening float 100.00 and reason, opened its operator-owned session and continued from its acknowledged result.
3. Resolved EAN-13 4006381333931 through the live catalog owner to the expected base-unit variant; the variant input became locked. Selected source location resolved to SALE - Sale floor; reviewed availability showed physical/eligible/available 10.
4. Entered quantity 2 and received cash 300.00. Preparation displayed unit price 100, net 200.00, configured exclusive tax 36.00, total 236.00, HALF_UP and change 64.00. The earlier timestamped availability snapshot still displayed 10; it was not treated as a fresh stock assertion. The preparation was explicitly labelled not posted. Post remained disabled until the confirmation checkbox was selected.
5. Armed test-only one-shot response faults, then posted once. The application committed its normal guarded transaction; the test servlet filter replaced the successful acknowledgement with HTTP 503. Chrome displayed CONTROLLED_ACCEPTANCE_RESPONSE_LOST and Outcome unknown, retained the original key/source, and disabled new sale inputs.
6. Test owners stopped that cash session and suspended the tax policy **after** the sale committed. Reloaded the same Chrome tab, accepting its normal unsaved-operation reload confirmation. The restored page showed the identical original command key/source. Recovered that original command without making a new preparation or collecting cash again.
7. Recovery returned the original invoice. The first receipt GET was deliberately failed with HTTP 503. Chrome still displayed Sale posted and Do not collect payment or post again, offered Retry receipt read, and did not expose Start next sale before successful read-back.
8. Retried only the receipt GET. Chrome displayed the frozen issuer/item/base unit, exact totals/received/change, date/timezone and digest below. Returning to the receipt tab after checking browser version displayed the same receipt. After evidence capture and final reconciliation, Start next sale was used only to acknowledge/clear the completed test receipt journal; no new preparation or post was created.

| Evidence | Observed value |
| --- | --- |
| Test business | 69181071-ddc2-4192-b3a9-8edeae2e5e77 |
| Stocked branch | c7183227-0322-4a44-89ba-d23a49fa0f2a |
| Register | 7e194aa4-0722-4278-b6fd-e913a9a39349 |
| Session | d85c586a-64c2-43de-b3a8-aec15fffbe04 |
| Location | f6914687-9a3c-481e-b98a-ec4341e74f1c |
| Variant / SKU | 71ebd7bb-ec2f-4b77-acc6-3e1e3d023480 / VARIANT-ce2a8003 |
| Base unit | d4992134-8073-4824-b915-9ac8bc58ae7a / EA |
| Preparation | da4b9b9b-1b86-4303-b386-beea256cf753 |
| Original posting key | 9c45327d-ccc9-4b22-985d-75c3ce434de1 |
| Invoice | 815925d1-cc61-461f-8a67-3ac02bd7aa27 / CS-0000000001 |
| Receipt digest | 73707860025670002ba19a5f47e3596c42628650bcca42a16e2ab6d1c9cab1da |
| Receipt labels | Lifecycle merchant / Covered branch / Main till / Catalog item |
| Receipt time | 2026-12-12T15:56:57.790088Z; business date 2026-12-12; Asia/Karachi |

## Owner reconciliation and actual checks

After browser observations, signalled the harness to reconcile using the same backend owners/database. Assertions passed: exactly **one invoice, inventory sale issue, cost issue, cash sale movement and receipt**; remaining quantity **8**; carrying value **80**; drawer **336.00** (100.00 float plus 236.00 applied sale, not 300.00 received). Stored gross 236.00/change 64.00 and receipt digest matched Chrome read-back. The harness also required both response-fault evidence and stop/suspension completion before passing.

Maven verify/package succeeded: **4 controller checks plus 1 physical-browser harness/reconciliation test**, zero failures/errors/skips. This run did not repeat the unchanged 96 PostgreSQL or 432 frontend suites recorded in earlier milestones. A generic test-filter compilation error was corrected before the successful launch. Runtime evidence: `.tools/physical-counter-harness.log`, `.tools/physical-counter-20261212-204200/manifest.json`, `post-evidence.json`, `receipt-evidence.json`, `freeze.done`, `result.json`, and the matching Failsafe report. Only reference identifiers/digests and synthetic results are captured, not tokens or complete request bodies.

The harness finished normally and disposed its PostgreSQL test environment. The identity-checked acceptance frontend process was stopped. The known completed receipt journal was acknowledged through the UI so it does not block later local-demo sessions. Browser automation encountered resize/user-activity/stale-element interruptions; actions were reobserved and keyboard activation used. No blind sale retry was used.

## Remaining acceptance

This passes the bounded Chrome single-line/base-unit cash journey, unknown-command reload/recovery and immutable receipt retry against real owners. It does not establish all C2/pilot acceptance. Additional physical browser negative cases (alternate-unit/other-operator/withdrawn/APPLICABLE sources), a separate Edge run, required scanner event/device handling, paper printing/job recovery and production TLS/performance/pilot acceptance remain open. Their prior automated HTTP/domain tests remain evidence at their own boundary. Do not skip those gates or proceed to C3/production by treating this bounded pass as full C2 completion.
