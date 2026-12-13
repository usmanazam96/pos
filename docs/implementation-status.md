# Implementation review — 13 December 2026

## Latest increment - device profile and commissioning evidence owners (13 December)

Delivered three related backend capabilities: immutable device-bound fixed A4 browser/HID base-unit preset profiles with pinned environment/test window/evidence reference/digest and required attested checks; independent actor approval with original-command recovery; and terminal owner-independent withdrawal plus read-only expiry/device-status review. Added seven protected endpoints, four ungranted permission definitions, V52 scoped persistence and PostgreSQL V53 immutable/atomic evidence guards. Profile, event, audit, outbox and command receipt commit together. Existing devices, financial posting, source-pinned print jobs, live tax/compliance/catalog gates and original-command recovery are unchanged. See [bounded profile contract and OpenAPI](design/contracts/device-profile-reviews.md).

Verification: **all 1,206 backend regression tests passed**, no failures/errors/skips. The full PostgreSQL run completed **565 checks: 564 passed and one stale foundation assertion expected V51 instead of V53**. Corrected only that test expectation; **all nine foundation checks then passed**, and final Maven verify/package finished BUILD SUCCESS. All 565 PostgreSQL cases are therefore verified across these runs; the full-run log remains BUILD FAILURE and is not represented as a single clean full pass. Logs: `.tools/device-profile-complete-verify.log`, `.tools/device-profile-foundation-verify.log`. Feature-specific PostgreSQL results: **73 hardware/profile checks and 54 populated V51 upgrade checks passed**, including same/different-key approval concurrency, device withdrawal races, independent review, current grants/tenant/branch isolation, terminal withdrawal, immutable history, outbox failure/rollback and incomplete evidence rejection. V49/V51 populated upgrades preserved existing sale/receipt/job recovery, created no implicit profiles or grants and validated migration restart behavior. Deterministic expiry equality and strict request/route-registry checks passed. Initial unregistered-route and stale registry-fixture failures were corrected by registering all seven endpoints and updating the fixture; no security boundary was relaxed.

No frontend behavior changed; unchanged frontend tests/build were not rerun (last actual baseline: 462 tests/55 files plus TypeScript/production build). Affected UTF-8/whitespace, documentation links, seven OpenAPI/controller routes and schema references passed checks. Test evidence is explicitly synthetic and establishes no physical acceptance; no production grant, merchant data or device was created. Current batch: **completed and verified - one coherent backend milestone; 0 accumulated unverified changes**.

Next core C2: operator commissioning capture/independent review integration and exact runtime profile bindings, followed by actual scanner/printer/media acceptance before C3. These profiles record independently reviewed operator evidence for declared manual channels; they are not runtime environment attestation, trusted bridge pairing, physical delivery ACK or full commissioning. Existing manual UI remains explicitly uncommissioned. Urdu/custom/thermal media, persistent scanner-event handoff and new identifier issuance retain their own missing-owner gates. Full C2/pilot/production readiness remains unclaimed.

## Latest increment - bounded Edge device negatives and copy recovery (13 December)

Completed the fresh real-owner Edge copy checkpoint: operator-created COPY 1 on a replacement device, lost committed handoff acknowledgement, same-tab reload/identical-key recovery after session stop/tax suspension, explicit artifact GET retry, cancelled one-page COPY 1 preview and persisted disabled dialog action after reload/read-back. Original remains QUEUED/0 attempts on its withdrawn target; copy remains DELIVERY_UNCERTAIN/1 attempt. See [Edge evidence and bounded scope](design/contracts/hardware-edge-evidence-2026-12-13.md).

Verification: **5 controller checks plus 1 PostgreSQL/headed-harness reconciliation passed**, Maven verify/package BUILD SUCCESS in `.tools/hardware-edge-checkpoint-harness.log`. Result/evidence: `.tools/hardware-edge-resume-20261213-173716`. One invoice/stock issue/cost issue/cash movement/receipt; exactly two jobs; unchanged receipt/digest; stock 8, carrying value 80, drawer 336.00. Test-only harness extension; no production/backend/frontend/schema/grant behavior changed. Unchanged broad backend and frontend suites/build were not rerun; last actual baselines and caveats remain below. Acceptance backend/database exited and frontend was stopped. Current batch: **completed and verified; 0 accumulated unverified changes**.

The earlier interrupted Edge run retained actual wrong-register, duplicate-active-device, withdrawn-target and permanent-code refusals plus original-request reload recovery, but timed out before reconciliation: `.tools/hardware-edge-harness.log` is BUILD FAILURE, not a complete acceptance pass. A restart attempt failed while Docker was stopped (`.tools/hardware-edge-resume-harness.log`); the successful fresh checkpoint did not restore old keys/database or seed a copy. These scopes remain explicitly separate. Next core C2: device profile/commissioning owners and physical scanner/printer acceptance before C3; no paper output, USB scan, multilingual calibration or full C2/production readiness is claimed.

## Latest increment - headed manual receipt/recovery acceptance and explicit artifact retry fix (13 December)

Ran the real operator receipt workspace in headed Chrome against fresh disposable real-owner PostgreSQL/V51/HTTPS. Registered a declared device, recovered lost original-request and handoff acknowledgements after real same-tab reloads, stopped the session/suspended tax after handoff, explicitly retried frozen artifact GET, cancelled original/copy print previews without Save/paper output, verified the persisted original dialog marker across reload, and created/handed off an acknowledged COPY 1. Both jobs remain DELIVERY_UNCERTAIN. See [actual headed evidence](design/contracts/hardware-headed-evidence-2026-12-13.md).

Browser testing exposed one frontend defect: acknowledging successful command read-back changed the job query key and implicitly retried a failed artifact GET. Preserved the reviewed job revision across acknowledgement and added a regression requiring explicit GET retry. Rearmed the isolated artifact fault and observed the corrected explicit retry. No financial/backend gate or immutable source changed; added only the opt-in disposable hardware browser harness plus this focused operator fix.

Verification: **5 controller tests plus 1 headed-harness/reconciliation test passed**, with Maven verify/package successful. **All 462 frontend tests in 55 files passed**, with TypeScript/production build successful; focused correction: 6 workspace checks. Logs: `.tools/hardware-headed-harness.log`, `.tools/hardware-headed-ui-focused.log`, `.tools/hardware-headed-ui-tests.log`, `.tools/hardware-headed-ui-build.log`. Final real-owner assertions: one invoice/stock issue/cost issue/cash movement/receipt; stock 8, carrying value 80, drawer 336.00; identical frozen receipt/digest; one device and exactly original/COPY 1, each one uncertain handoff. Request/handoff recovery traces reused their original keys/path/revision/results. Actual UI observations and result are retained in `.tools/hardware-headed-20261213-124211`. No production grants/merchant/demo data changed. The disposable database, acceptance server and test tab were cleaned up; ports 8080/5173 released. Unchanged broad backend suites were not rerun; last actual baseline/shutdown caveat remain below. Affected UTF-8/source whitespace, tracked diff and documentation-link checks passed. Current batch: **completed and verified - one headed acceptance milestone and its focused correctness fix; 0 accumulated unverified changes**.

Next core C2: remaining Edge/manual-device negative acceptance, required device profile/commissioning owners and physical scanner/printer acceptance before C3. No physical paper/USB scanner, multilingual calibration, certified media profile, bridge dispatch or full C2/pilot/production readiness is claimed.

## Latest increment - operator manual receipt/device workspace (13 December)

Installed three related operator capabilities against existing backend owners: declared device registration/discovery/terminal withdrawal; explicit original/copy/handoff receipt jobs with separate tab-persisted original-command recovery and current resource read-back; and frozen, escaped, sandboxed manual A4 receipt rendering with explicit dialog invocation and a persisted possible-attempt marker. `/app/hardware` is linked from current access and from cash in a separate tab. Existing cash journal, financial posting and tax/compliance/catalog owners are unchanged. See [operator contract](design/contracts/hardware-manual-workspace.md).

Verification: **all 461 frontend tests in 55 files passed**, with TypeScript checks and production build successful. This includes 29 new transport/recovery/operator/rendering checks; the initial focused run passed 27 before two final regressions were added. Coverage includes saved identical key/body after reload, context/grant recovery refusal, fail-closed storage, malformed acknowledgements/source pins, strict exact strings, original/copy review, uncertain-copy consent, no automatic dialog on load/recovery and persisting/rechecking a possible-dialog marker before invocation. Logs: `.tools/hardware-ui-focused.log`, `.tools/hardware-ui-final-tests.log`, `.tools/hardware-ui-final-build.log`. Affected UTF-8/whitespace, tracked diff and documentation links passed. Mixed legacy App loading-text encoding and accidental doubled line endings were normalized without dropping text. No backend/schema/grant/production-data changes; unchanged backend suites were not rerun (last actual baseline: 1,194 regression and 499 PostgreSQL checks, with the shutdown caveat recorded below). Current batch: **completed and verified - three related operator capabilities; 0 accumulated unverified changes**. Physical browser/OS print output, media/font/Urdu calibration, commissioned hardware and full C2/pilot remain pending. Next core C2: real-owner headed manual receipt/journal recovery acceptance, then required device profiles/commissioning and physical scanner/printer acceptance before C3.

## Latest increment - scanner/manual receipt ownership and safe print jobs (12 December)

Delivered three related backend capabilities: declared register-bound scanner/browser receipt devices with permanent codes and terminal withdrawal; live owned-session base-unit scanner reads and explicit source-pinned original print jobs/discovery/protected frozen receipt envelopes; and durable uncertain handoff/original-command recovery with sequential explicitly acknowledged copy jobs. Added 13 authorized endpoints, seven ungranted permission definitions, common V50 ownership/evidence storage and PostgreSQL V51 integrity guards. Browser handoff never asserts physical output. No driver/bridge, rendering/printing UI, automatic receipt consumer or device commissioning is enabled. Tax/compliance/catalog and original sale gates/recovery remain intact. See [bounded contract](design/contracts/hardware-manual-jobs.md).

Final verification: **1,194 backend regression tests and all 499 PostgreSQL integration checks passed**, zero failures/errors/skips; Maven verify/package successful. PostgreSQL includes all 61 hardware transaction checks and 42 populated-upgrade checks, covering same/different-key concurrency, withdrawal versus handoff, sequential copies, rollback/outbox failure, tenant/branch/current-grant isolation, raw tamper/partial evidence rejection and V49-to-V51 migration with preserved existing sale/receipt/original-command recovery and no implicit hardware rows/grants. Log: `.tools/hardware-complete-verify.log`; actual XML results: backend/target/surefire-reports and backend/target/failsafe-reports. Earlier focused rerun passed 85 regression/API/migration/registry and 101 PostgreSQL checks. Initial stale migration counts/discovery fixtures, tender test expectation and missing hardware advice boundary were corrected before final success.

Verification caveat: after all tests completed, Surefire reported a 30-second forked-JVM shutdown timeout and terminated the fork; the dump shows Spring/Hikari pool shutdown waiting. Maven exited 0/BUILD SUCCESS and failsafe-summary records 499 completed, no failures/errors/skips, timeout=false. Test-harness pool/context cleanup remains a follow-up; this is not evidence of physical output or production commissioning. Unchanged frontend suites/build were not rerun (last actual baseline: 432 passing tests/build). UTF-8/whitespace, affected tracked diff, documentation links, all 13 OpenAPI/controller routes, DTO properties and local schema references passed validation. No production device, job, permission grant or merchant/demo data was created by acceptance tests. Current batch: **completed and verified - three related backend capabilities; 0 accumulated unverified changes**.

Next core C2: operator manual receipt/device integration and rendering with durable hardware original-command recovery, then required device profiles/bridge commissioning and physical hardware acceptance before C3. Persistent scan-event handoff and new active identifier issuance retain their own gates. Full C2/operator/production completion is not claimed.

## Latest increment - physical negative cases and Edge counter/receipt acceptance (12 December)

Ran the real headed React workspace in Edge 158.0.4370.61 on Windows 11 25H2 against fresh disposable real-owner PostgreSQL/HTTPS. Observed four negative groups: factor-one alternate-unit UPC refused with no item selection; a separately authenticated/granted operator could read but not use/prepare the owned session; withdrawn suitability showed UNKNOWN and preparation returned AVAILABILITY_UNKNOWN; independent APPLICABLE reclassification on another covered branch blocked both posting of an old prepared source and fresh identity lookup with COMPLIANCE_PROFILE_CONTROLS_REQUIRED. No negative attempt posted a sale. Restorations used new independent owner approvals/current candidate-bound decisions, not reactivation of withdrawn sources or client flags. See [actual Edge/negative evidence](design/contracts/edge-negative-evidence-2026-12-12.md).

Edge then completed the supported quantity 2 / received 300.00 / total 236.00 / change 64.00 journey using the same owned session/100.00 opening float. A committed posting acknowledgement was replaced with 503; the same original key/source survived real same-tab reload and recovered the same invoice after owner stop/tax suspension. The receipt GET fault left Sale posted visible and next sale unavailable; GET retry displayed the frozen receipt and matching digest. The completed local journal was acknowledged only after read-back, without another preparation/post/collection.

Extended only the opt-in test harness: explicit priced factor-one alternate unit published through initial activation; separate fixture operator credentials; actual owner withdrawal/new independent approval/APPLICABLE and restoration controls with zero-invoice stage assertions and retained physical observations. The user manually passed Edge's local certificate interstitial; the assistant did not bypass it or change trust. No production source/schema/frontend/permissions or merchant/demo data changed. Unposted local form fields required reselection after an access refresh; pending/posted original-command identity remained intact. Native offscreen/stale-coordinate interruptions were reobserved, not blind command retries.

Verification: **4 controller checks plus 1 physical-browser harness/reconciliation test passed**, zero failures/errors/skips; Maven verify/package successful. Final assertions: one invoice/stock issue/cost issue/cash movement/receipt, stock 8, carrying value 80, drawer 336.00, exact stored receipt gross/change/digest. Log: `.tools/edge-negative-harness.log`; runtime evidence: `.tools/edge-negative-20261212-210627`. Fixture argument/required-alternate-price setup issues were corrected before the successful run; no owner gate was weakened. Earlier 96 PostgreSQL and 432 frontend/build checks remain unchanged, not rerun here. The isolated database was disposed and only the identity-checked acceptance frontend stopped. Affected UTF-8, source whitespace, documentation links and tracked diff checks passed. Current batch: **completed and verified - named physical negative groups and bounded Edge acceptance; 0 accumulated unverified changes**.

Next core C2: required scanner/receipt device ownership, job retry and commissioned hardware acceptance before C3; no USB scanner/paper printer, production TLS/performance/restore or pilot acceptance is claimed. Existing APPLICABLE/new-identifier/tracking/missing-owner gates remain intact. Physical negative groups and bounded Chrome/Edge counter/receipt recovery are now evidenced; this does not complete all C2/production gates.

## Previous increment - physical Chrome counter/receipt acceptance (12 December)

Executed the actual React workspace in headed Chrome 159.0.8154.58 on Windows 11 25H2 against an isolated HTTPS server and disposable real-owner PostgreSQL environment. Signed in/selected branch, opened an owned session with float 100.00, resolved its active EAN-13 base unit, inspected reviewed stock 10, and prepared quantity 2/received 300.00. Server review showed net 200.00, configured tax 36.00, total 236.00/change 64.00. Posting was disabled until explicit confirmation.

A test-only servlet filter withheld the successful posting acknowledgement after commit. Chrome retained the original key/source, blocked another sale and restored the same journal after a real same-tab reload. Test owners then had the session STOPPED and tax suspended; original-command recovery still returned the original invoice. A one-shot receipt GET failure left Sale posted visible and next sale unavailable. Retrying only GET displayed CS-0000000001 and its frozen issuer/item/EA quantity/date/timezone/totals/digest. No new preparation, changed key, second collection or duplicate posting was used. See [physical browser evidence](design/contracts/physical-counter-evidence-2026-12-12.md) for actual IDs, browser observations and remaining scope.

Added an explicitly selected/environment-gated test-only browser harness with fresh evidence directory, disposable PostgreSQL, real HTTPS server, one-shot response faults and owner stop/suspension controls. It is absent from production packaging and normal test discovery; no production source/schema/grants/frontend changed. The demo account/database was not modified or broadened. Existing browser local-certificate state was reused without bypassing an interstitial or changing trust/security settings. Temporary acceptance frontend and database were stopped/disposed after verification, and the known completed receipt journal was acknowledged through the UI; reference evidence remains under .tools/physical-counter-20261212-204200.

Verification: **4 controller checks plus 1 physical-browser harness/reconciliation test passed**, zero failures/errors/skips; Maven verify/package succeeded. Owner assertions prove one invoice/stock issue/cost issue/cash movement/receipt, stock remainder 8, carrying value 80, applied drawer 336.00 and exact immutable receipt read-back. Log: `.tools/physical-counter-harness.log`; result and fault evidence in the run directory. Earlier 96 PostgreSQL and 432 frontend/build baselines remain unchanged, not rerun here. A test-filter generic type compile error was corrected before the successful run. Current batch: **completed and verified - bounded physical Chrome acceptance; 0 accumulated unverified changes**.

Full C2/pilot/production completion remains unclaimed. Next: remaining physical browser negative cases and Edge coverage, required scanner/receipt device owners and device/job recovery acceptance before C3; no USB scanner or paper printer was tested. Do not replace missing device/compliance/identifier owners with client flags or count synthetic browser input as commissioned hardware.

## Previous increment - controlled real-owner counter/receipt acceptance (12 December)

Added a disposable PostgreSQL full-security-stack counter acceptance suite using real owner fixtures and actual HTTP password login, CSRF and context selection. It exercises register opening/current ownership, live base barcode resolution, exact preparation/posting, immutable invoice/receipt read-back and stock/cost/drawer reconciliation. Lost acknowledgement recovery reuses the original key/source/revision/digest/reason after stop/tax suspension. Receipt read failure and later merchant rename leave the original posted facts/digest unchanged. Fresh APPLICABLE gates and current CSRF/branch/operator/post-grant restrictions remain enforced. Test-only fixture permissions/approvals do not enable production or touch merchant data. See [acceptance scope and controlled checklist](design/contracts/cash-counter-acceptance.md).

Verification on 12 December: **4 affected controller checks and all 96 PostgreSQL checks passed**, zero failures/errors/skips, with Maven verify/package successful. PostgreSQL breakdown: controlled counter acceptance 45 (four new full-security-stack scenarios plus 41 inherited real-owner checks), existing cash-sale transaction suite 51. Disposable databases migrated through V49; the existing suite rechecked rollback, same/different-key concurrency, stock/cost/cash integrity and isolation. Final log: `.tools/cash-counter-acceptance-verify.log`; individual evidence is in backend/target/surefire-reports and backend/target/failsafe-reports. New test/source UTF-8, whitespace and affected documentation links/diff checks passed. Docker was started locally after an initial unavailable-engine run; the test helper compilation collision was corrected before this successful run. No production source/schema/frontend changes; unchanged frontend suites/build were not rerun (last frontend baseline remains 432 passing tests/build). Current batch: **completed and verified - one controlled acceptance milestone; 0 accumulated unverified changes**. This is real-owner in-process HTTP acceptance, not actual browser/scanner/printer or pilot certification. Remaining C2 physical/browser/device gates stay pending before C3.


## Previous increment - active item lookup and reviewed stock handoff (12 December)

Delivered three related operator capabilities at `/app/pos` against installed backend owners: exact active SKU/EAN-13/UPC-A lookup with preserved barcode strings and explicit base-unit/revision validation; authorized SELLABLE location selection retaining the explicit-ID workflow; and source-scoped reviewed availability with unknown/zero distinction and exact quantities/status/reasons/timestamps. Repeated scanner Enter/lookups replace selection without adding quantity or executing financial commands. Late lookup results, changed metadata, expired identities and alternate units (including factor-one alternate units) are rejected. Prepared product/variant/base-unit drift from the current selected identity blocks posting in the review. Existing source-safe preparation/posting and original-command/receipt recovery remain intact.

This is frontend integration of existing live catalog/inventory reads, not a new backend stock/identity owner or persistent scan-event handoff. Tax/compliance/catalog/context/stock gates are unchanged; APPLICABLE and new unreviewed active identifier publication remain blocked. No backend source, schema, permission grants or production data changed. See [workspace contract](design/contracts/cash-sale-workspace.md). A workspace editing encoding issue was corrected; the touched status document's mixed legacy encoding was normalized to UTF-8 without dropping text.

Verification: **32 focused frontend checks passed** for new identity/availability transport and the operator/recovery workspace. Final full frontend suite passed **432 tests in 51 files**, with TypeScript checks and production build successful. Logs: `.tools/cash-identity-focused.log`, `.tools/cash-identity-final-tests.log`, `.tools/cash-identity-final-build.log`. Affected UTF-8, source whitespace, tracked diff and workspace contract link checks passed. Unchanged backend/PostgreSQL suites were not rerun for this frontend-only integration. Current batch: **completed and verified - three related operator capabilities; 0 accumulated unverified changes**. Next C2: controlled real-owner counter/receipt browser exercise and applicable scanner/receipt/device acceptance; persistent event handoff and reviewed new identifier issuance still require their owner workflows. Full C2/pilot/production completion is not claimed; complete C2 acceptance before C3.


## Previous increment - minimal operator CASH workspace (12 December)



Installed `/app/pos` and current-access navigation, integrating three related capabilities against existing backend owners: (1) configured register discovery, owned OPEN session selection and explicit opening float, (2) single-line/base-unit preparation with exact server totals, confirmation and pinned-digest posting, and (3) saved original-command recovery plus immutable receipt read-back. Missing session is distinct from a read outage; STOPPED remains unsettled. Existing tax/compliance/catalog/context/remaining-stock gates remain authoritative. The bounded workspace uses explicit variant/location IDs; scanning and pack conversion are not implemented. See [workspace contract](design/contracts/cash-sale-workspace.md).



The tab-scoped journal is persisted before unsafe fetches and retains the original operation/source/key/revision/body through reload, access refresh, context changes and unknown outcomes. It stores no tokens or receipt documents. A changed user/business/branch cannot replace or replay it. Recovery uses fresh CSRF/current grants and never switches to a new key; later forbidden/conflict responses cannot erase an earlier unknown result. Committed invoice references remain posted despite failed receipt reads; only receipt GET is retried, and next sale waits for successful read-back. Invalid/unavailable journal storage fails closed. Closing/clearing the tab can lose this local identity; universal server discovery is still pending.



Verification on 12 December: **25 focused transport/recovery/workspace tests passed; final full frontend suite passed all 414 tests in 49 files; TypeScript checks and production build passed**. Final logs: `.tools/cash-workspace-final-tests.log` and `.tools/cash-workspace-final-build.log`. New source/contract UTF-8, whitespace, local documentation links and affected tracked diff checks passed. No backend source/schema changed; unchanged backend/PostgreSQL suites were not rerun. Current batch: **completed and verified — three related operator capabilities; 0 accumulated unverified changes**. Full C2/operator/production completion is not claimed. Next: remaining C2 operational identity/scan-to-base-unit and counter/receipt acceptance before C3; no pricing polish or gate bypass.



## Latest increment — atomic cash-sale posting (11 December)



Implemented the supported single-line/base-unit CASH transaction: immutable branch-numbered invoice; cumulative receipt-level stock issue retaining approved remainders; exact branch MWA cost issue; applied cash movement; frozen business/branch/register/item receipt and digest; coupled audit/outbox/original result. Typed immutable sale facts extend the same inventory/cash owners through net ledger views; original opening facts, historical pins and cumulative opening ceilings remain intact. Live tax/compliance/catalog/context/session/eligibility gates remain required and APPLICABLE stays blocked. See [contract](design/contracts/atomic-cash-sale.md) and [OpenAPI](design/contracts/atomic-cash-sale.openapi.json).



One prepared source can post once across keys. Same original key/revision/payload recovers the same invoice after live posting-grant/branch/ownership checks, without fresh trading decisions or duplicate numbering/stock/cost/cash. Fresh posts revalidate the exact preparation through real owners and source-validated mandatory inventory ports. Repeated sales consume only the reviewed receipt remainder, including full depletion and cost residual conservation; new unreviewed inbound stays excluded. Historical invoice/receipt reads do not rebuild values or display names from live masters and disclose no inventory cost.



Verification on 11 December: initial **68 regression +45 PostgreSQL cash-sale checks passed**; expanded **74 regression +50 PostgreSQL posting/upgrade checks passed**. The full backend regression phase then passed **1,136 tests**. Its 349-check PostgreSQL phase found one old V44 fixture copying the new coverage_count column into its historical schema; that fixture now projects the old schema correctly. The final numeric guard review also replaced intermediate PostgreSQL division with exact quotient/remainder arithmetic for tax/cost guards, including the existing opening-cost average guard, and added wide-value BigDecimal comparisons across supported rounding modes. After those changes, **15 affected regression/API/migration tests and 102 affected PostgreSQL checks passed**, zero failures/errors/skips, with Maven verify/package successful. This was an affected rerun, not a second full regression run. Logs: `.tools/cash-sale-focused-verify.log`, `.tools/cash-sale-final-focused-verify.log`, `.tools/cash-sale-complete-verify.log` (successful full regression phase, then corrected legacy fixture failure), `.tools/cash-sale-final-verify.log` (successful final verification).



Final PostgreSQL breakdown: cash posting 51, real populated V47 preparation upgrade/posting/recovery 1, operational eligibility/migration 28, opening posting 22. Coverage includes real scoped tax/compliance/context bindings; explicit disabled and inclusive CASH totals; current price/quantity/short-cash gates; same-key and different-key source races; independent preparations for final stock; stop/post serialization; original recovery after stop/suspension/withdrawal; branch/access isolation; receipt privacy and frozen issuer names; source/counter/receipt immutability; raw partial invoice and stale-tax rejection; outer and injected outbox rollback after stock/cost/cash/receipt writes; exact cumulative receipt allocation, re-review after consumption, MWA residual/full depletion and unchanged opening ceilings; and migration without implicit sale/grant enablement. Other existing suites passed in the broad run; the corrected fixture and changed numerical guards were reverified in the final affected run.



Three new verified-browser operations match their OpenAPI routes; DTO/label/issuer fields, schema references, affected documentation links, UTF-8 and source/migration whitespace checks passed. Two permissions are registered without grants: pos.cash.sales.post and inventory.sale.issue. No frontend source changed; its unchanged suites/build were not rerun. No operator POS workspace, alternate-unit/multi-line/electronic/credit/return flow, settlement, fiscal/hardware or production acceptance is claimed.



Current batch: **completed and verified — one substantial atomic cash-sale backend milestone**. Next batch: **0 accumulated unverified changes**. Next core C2: minimal operator cash-sale workspace with source-safe preparation/posting, original-key unknown-outcome recovery and immutable receipt read-back; finish remaining C2 acceptance before C3 returns/cash control. STOPPED remains unsettled until a real count/variance/closing owner exists. APPLICABLE, unsupported tracking and missing owners remain blocked. Full C2/operator/production completion is not claimed.



## Previous increment — cash ownership and atomic-sale prerequisites (11 December)



Implemented three related backend capabilities: (1) immutable branch cash registers and operator-owned PKR/2 sessions with one opening-float movement and owner/supervisor stop controls, (2) receipt-level eligibility manifests retaining prior approved coverage while later inbound stays excluded, and (3) persisted single-line/base-unit CASH sale preparation with authoritative catalog price, live tax/compliance/context and reviewed receipt allocation pins. Ten ungranted POS permissions and ten strict verified-browser routes are included. See [contract](design/contracts/cash-sale-prerequisites.md).



Preparation records exact line extension, configured CASH-only tax/rounding/net/gross/change, session/context and stock/approval/source revisions, a server digest and bounded expiry. It changes neither stock nor sale cash, does not reserve, and revalidates through real owners. APPLICABLE remains blocked. A stopped drawer is unsettled, not closed or reconciled; no new session can reuse it until settlement exists. This is an atomic-sale prerequisite milestone, not an installed checkout/invoice/cost-issue/receipt transaction.



Verification on 11 December: initial **78 affected regression checks +36 PostgreSQL cash/owner checks passed**. After final transport and single-instant context coverage, **83 affected regression checks and the populated V45→V47 PostgreSQL upgrade passed**. Final full backend verification passed **1,091 regression tests and all 299 disposable PostgreSQL checks**, zero failures/errors/skips, with Maven verify/package successful. Log: `.tools/cash-prerequisites-complete-verify.log`; focused logs: `.tools/cash-prerequisites-focused-verify.log`, `.tools/cash-prerequisites-upgrade-verify.log`.



PostgreSQL breakdown: cash ownership/preparation 36, populated cash/receipt prerequisite upgrade 1, operational eligibility 28, catalog lifecycle 24, search 10, workspace 36, scoped readiness 21, compliance 19, opening posting 22, source/review 14, operational setup 13, local recovery 3, outbox 12, foundation 9, context 17, tax assignments 19 and policy 15. New coverage includes exact opening float and one unsettled drawer, same/different-key opening races, own/supervisor stop and cross-owner/branch/revoked access, real CASH tax/net/gross/change, quantity/short-cash rejection, nonposting/no-reservation reads/preparations, stale pool/session/legal gates, original recovery, receipt-level unreviewed-inbound exclusion, prepare/stop races, immutable/deferred complete cash evidence, outer/injected outbox rollback and a real guarded legacy source/approval followed by migration with approved 10 of physical 13 preserved. Existing tenant isolation and original owner suites remain passing.



Ten OpenAPI operations match installed routes; DTO/owner snapshot fields, schema references, browser headers, affected documentation links, UTF-8 and whitespace checks passed. No frontend source changed; its unchanged suites/build were not rerun. No invoice, sale stock/cost issue, sale cash movement, settlement, new operator UI or production/C2 completion is claimed.



Current batch: **completed and verified — 3 related backend capabilities**. Next batch: **0 accumulated unverified changes**. Preserve source guards, exact strings, owner-independent stops/withdrawals, original-command recovery and unreviewed-receipt exclusion. Next C2: actual atomic invoice + cumulative remaining-receipt/stock/cost issue + sale cash movement + immutable receipt, with fresh checks and source-unique original recovery. A preparation is nonposting/nonreserving and cannot serve as financial authority. STOPPED remains unsettled until a real closing/count/variance owner exists. APPLICABLE and unsupported tracking stay blocked; C2/production completion is not claimed.



## Previous increment — authoritative operational eligibility/availability (11 December)



Implemented inventory-owned immutable stock-suitability capture, independent approval/withdrawal and quantity-only availability for the installed opening-only untracked ledger. Reviews bind the exact reconciled pool/balance/movement watermark, quantity, base unit and active catalog revision/digest. Live tax/compliance/catalog/context gates still apply to capture, approval and every availability/use check. A review cannot override APPLICABLE compliance, unsupported tracking or a failed owner. Six ungranted inventory permissions and six strict selected-branch API routes are included.



The read-only snapshot and internal locked write guard share one eligibility calculation. Missing/unreviewed/stale stock is UNKNOWN with nullable availability; quarantine stock is BLOCKED and remains physically owned. Readiness business failures propagate their original owner conflicts; unavailable dependencies do not become zero. No costs, stock mutation, reservations, incoming/planning quantities, online authority or checkout are introduced. See [contract](design/contracts/operational-eligibility.md).



Verification on 11 December: focused **53 regression/API/registry/portable migration checks and 27 PostgreSQL checks passed**. The full backend regression phase then passed **1,056 tests**. Its PostgreSQL phase caught a duplicate index declaration introduced in V44; that declaration was removed because the existing V30 pool index already covers the query. After that migration-only correction, **11 portable migration tests and all 262 disposable PostgreSQL checks passed**, zero failures/errors/skips, with Maven verify/package successful. This final run repeats migration/integration checks, not the unchanged 1,056-test regression phase. Logs: `.tools/operational-eligibility-focused-verify.log`, `.tools/operational-eligibility-complete-verify.log` (successful regression phase, then corrected duplicate-index failure), `.tools/operational-eligibility-final-verify.log` (successful final verification).



PostgreSQL breakdown: operational eligibility 28, catalog lifecycle 24, search 10, workspace 36, scoped readiness 21, compliance 19, opening posting 22, source/review 14, operational setup 13, local recovery 3, outbox 12, foundation 9, context 17, tax assignments 19 and policy 15. New operational tests exercise real two-branch tax/compliance/context bindings; independent stock review; null unknown versus blocked quarantine; exact precision/sufficiency and mandatory write guard; new-stock invalidation; live APPLICABLE/suspended-owner denial; original recovery after safety withdrawal; selected-branch/access isolation; stale approval; outer and injected outbox rollback; same-key/concurrent competing approvals; write-guard versus withdrawal; immutable/deferred evidence and raw SQL tax-suspension rejection; populated V44→V45 upgrade without grants/readiness/approval enablement. Existing tenant isolation and transaction suites remain passing.



Six OpenAPI operations match the installed routes; schema references/DTO field coverage, browser headers, affected documentation links, UTF-8 and whitespace checks passed. No frontend source changed; its unchanged suites/build were not rerun. No eligibility operator UI, sale deduction, reservations, planning, tracked release or production acceptance is claimed.



Current batch: **completed and verified — one substantial operational eligibility/availability backend milestone**. Next batch: **0 accumulated unverified changes**. Continue core cash-session/atomic-sale prerequisites after applicable C1 acceptance. C2 must extend the opening-only ledger and remaining-receipt eligibility model atomically before enabling sales; retain suitability for approved remaining receipts rather than requiring reapproval after every sale, and keep new/unreviewed inbound blocked. Never retain zero commitments after enabling reservation/order writes. New identifier future-candidate issuance and full APPLICABLE profile controls remain gated. C1/production completion is not claimed. Earlier entries describe historical boundaries.



## Previous increment — scoped live tax/compliance readiness (11 December)



Implemented explicit independently reviewed product branch coverage, atomic paired candidate-bound decision issuance, and real tax/compliance consumption with live source/context revalidation. Every covered branch must qualify; APPLICABLE remains blocked until full profile controls exist. ACTIVATE/REACTIVATE/CURRENT decisions support identity readiness only. New identifier publication has no supported future-candidate issuance flow and fails closed; operational eligibility/availability, C2 checkout and production acceptance remain pending. See [contract](design/contracts/catalog-readiness.md) and [OpenAPI](design/contracts/catalog-readiness.openapi.json).



V42/V43 add scoped immutable coverage/events/decisions/pins/bundles, six ungranted permissions, atomic reference evidence/recovery and PostgreSQL overlap/source/pair/integrity guards. No approvals, grants, defaults or positive decisions are seeded. Source APIs retain selected-branch ownership; readiness requires organization permission and membership of every explicit covered branch. Reads do not issue approvals. Original recovery remains historical and authorization checked.



Verification on 11 December: the full backend regression phase passed **1,030 tests**. The broad PostgreSQL run exposed an inherited foundation test still expecting migration version 12; its expectation is now 43. After the final source-locking/concurrency change, **166 affected backend tests and all 234 disposable PostgreSQL checks passed**, zero failures/errors/skips, with Maven verify/package successful. This final run is an affected regression rerun, not a second full 1,030-test run. PostgreSQL breakdown: catalog lifecycle 24, search 10, workspace 36, scoped readiness 21, compliance 19, opening posting 22, source/review 14, operational setup 13, command recovery 3, outbox 12, foundation 9, branch context 17, tax assignments 19 and policy 15. Logs: `.tools/scoped-readiness-complete-verify.log` (successful full regression phase, then the corrected foundation expectation failure), `.tools/scoped-readiness-final-verify.log` (successful final verification).



Real-owner readiness coverage includes two-branch activation/resolution without read side effects; missing/independent coverage and decisions; explicit disabled tax; APPLICABLE pair rollback and direct SQL denial; context/source replacement, withdrawal, suspension and fingerprint drift; membership/grant/selected-branch/tenant isolation; original recovery after source/coverage withdrawal; revision-bound reactivation; unsupported new identifier publication reservation rollback; outer rollback; concurrent same/different key issuance, overlapping review and source-withdrawal serialization; immutable/deferred complete pairs and populated V42→V43 upgrade preservation without grants/decisions. Write consumers hold coverage and owner source rows until transaction completion; repeatable-read resolution remains read-only.



Nine OpenAPI operations match the controller routes; schema references/DTO fields, browser header names/security, affected documentation links, UTF-8 and whitespace checks passed. No frontend source changed; its unchanged 389-test/build baseline was not rerun. No operator readiness UI, cash sale, regulated profile controls or production acceptance is claimed.



Current batch: **completed and verified — one substantial scoped readiness backend milestone**. Next batch: **0 accumulated unverified changes**. Next C1: authoritative operational eligibility/availability before C2 atomic cash sale. New active identifier publication still needs its reviewed future-candidate workflow; APPLICABLE remains blocked until full profile controls exist. C1 remains incomplete. Earlier entries below describe historical boundaries and are superseded by this scoped binding contract where they say both production adapters always deny.



## Previous increment - authoritative branch jurisdiction/currency context (11 December)



A substantial backend settings-owner transaction milestone now records immutable selected-branch context proposals with explicit jurisdiction, PKR currency/two-place precision, finite effective/review periods, authority/evidence references and a server-captured existing timezone owner id/version/value. Independent approval rejects creator self-review, expired/overdue sources, changed region snapshots and overlapping approved branch periods. Terminal separately authorized withdrawal, original-result recovery, bounded source/history reads and authoritative fresh current facts complete the workflow. See [branch context contract](design/contracts/branch-context.md) and [OpenAPI](design/contracts/branch-context.openapi.json).



The currency choice follows the approved [single-currency settings baseline](features/general-settings/README.md): explicit PKR/2 only, no default, foreign currency, FX, relabeling or changes to existing quantity/unit-cost/carrying-value precision. Jurisdiction remains an explicit normalized exact label, never inferred from currency/timezone/locale. Initial timezone retains its existing immutable BranchRegionPolicy owner; source/approval/current capture validate the same id/version/timezone. Missing, future-only, withdrawn, expired, overdue or ambiguous current context fails closed. Internal capture/exact matching require an owner transaction and authorized branch-purpose callers; returned scope is BRANCH_CONTEXT_FACTS_ONLY, not a permit or validity lease.



V40 portable/V41 PostgreSQL migrations preserve V1–V39. They add scoped immutable context source/events, a scoped existing-region reference key, explicit currency/period/review constraints, four ungranted configuration permissions, three reference-only branch audit/outbox event types, approved-range exclusion, independent review/actor/region checks and deferred complete source/event/evidence/receipt guards. Seven strict verified-browser routes exercise the backend. There is no context UI, default context, inferred legal jurisdiction or automatic grant.



**Tax, compliance and catalog activation gates remain unchanged.** Both production readiness bindings still deny. Existing tax assignments/classifications/receipts and stock/cost/catalog facts are untouched; no historical source is silently linked to a new context. Explicit current-context matching, branch coverage and source decision pins must be consumed by separately implemented scoped readiness adapters. APPLICABLE classifications remain profile-required; reviewed NOT_APPLICABLE does not waive tax/catalog/operational gates. Qualified legal/profile and production release gates remain in force; C1 remains incomplete.



Verification: initial affected checks passed **48 backend tests and 16 PostgreSQL context tests**. After adding direct-write currency/foreign-region protection coverage, the full run passed **1,011 backend regression tests and 179 disposable PostgreSQL checks**, zero failures/errors/skips, with verify/package successful. PostgreSQL: context 17, compliance 19, tax assignment 19, tax policy 15, catalog lifecycle 24, catalog workspace 36, opening posting 22, source/review 14 and operational setup 13. After enforcing MANDATORY transactions on both internal capture and exact-matching entries, final affected verification passed **20 backend owner/API tests and 17 PostgreSQL context tests**, zero failures/errors/skips, with final Maven verify/package successful. This was an affected rerun, not a second full backend run. Logs: `.tools/branch-context-complete-verify.log`, `.tools/branch-context-final-verify.log`. No frontend source changed; unchanged frontend suites/build were not rerun. Seven OpenAPI operations match the controller; schema references/DTO field coverage, affected documentation links, UTF-8 and whitespace checks passed.



Current batch: **completed and verified - one substantial authoritative branch-context milestone with mandatory transaction/concurrency/isolation/migration gates**. Next batch: **0 accumulated unverified changes**. Next C1: explicitly scoped real tax/compliance readiness bindings with declared branch coverage, exact current context/assignment/classification matching and complete candidate-bound decisions. Keep APPLICABLE products blocked until reviewed profile controls exist; preserve operational eligibility and production gates before C2.



## Previous increment - compliance classification and independent review (11 December)



A substantial backend decision milestone now records explicit product/selected-branch APPLICABLE or NOT_APPLICABLE classifications with immutable source facts, authority/evidence references, finite effective periods and required next-review deadlines. A different live authorized user approves the original source revision after catalog recapture; overlapping branch/product decisions are rejected across applicability/jurisdiction labels. Terminal withdrawal, original-result recovery, bounded scoped source/history reads and current advisory inspection complete the workflow. See [classification contract](design/contracts/compliance-classification.md) and [OpenAPI](design/contracts/compliance-classification.openapi.json).



The dedicated catalog-owned classification capture supports incomplete and tracked configurations, so regulated products can be identified before readiness; it does not require tax assignments, default prices or a successful activation gate. Bounded product-wide owner queries capture taxonomy, variant, unit, mapping, tracking and permanent identifier facts without per-variant database query fan-out. Missing tracking is captured as missing, never inferred as NONE. Semantic/taxonomy drift invalidates review/use, including master changes without a product revision change. Neither source capture nor classification changes tax, stock, identifier or catalog lifecycle state.



NOT_APPLICABLE requires explicit independent review, authority/evidence and a live review deadline; missing, future-only, expired, overdue, withdrawn or stale decisions never become ordinary goods. APPLICABLE inspection always reports PROFILE_REQUIRED. Restriction removal requires a fresh independently reviewed source; the withdrawal/replacement gap is unresolved/blocked. Withdrawal does not require usable current catalog facts or an unexpired review. Original APPROVED receipts remain historical results and cannot authorize current use.



V38 portable/V39 PostgreSQL migrations preserve V1–V37, add four ungranted branch configuration permissions and three reference-only audit/outbox events, scoped immutable sources/events, exact applicability/code/deadline checks, overlap exclusion, independent review/actor/revision validation and deferred complete source/event/evidence/receipt guards. Seven strict verified-browser routes exercise the backend; no caller-supplied tenant/branch/reviewer/skip/profile-satisfied flags are accepted. No classification/operator UI or protected subject evidence collection is added.



**Tax and catalog activation gates remain unchanged.** Both installed production readiness bindings still deny. Classification approval records applicability review, not legal qualification, completed regulated controls, an activation proof or sale authorization. Qualified local review, authoritative branch context, scoped real owner bindings and applicable profile/license/evidence/entitlement controls remain separate gates. APPLICABLE products remain blocked until their full controls exist; ordinary reviewed NOT_APPLICABLE decisions do not waive tax, catalog or operational eligibility checks. C1 remains incomplete.



Verification on 11 December: initial focused **50 backend tests and 19 PostgreSQL classification tests passed**. After adding the overdue-approval boundary case, the final full run passed **991 backend regression tests and 162 disposable PostgreSQL checks**, zero failures/errors/skips, with Maven verify/package successful. PostgreSQL: classification 19, tax assignment 19, tax policy 15, catalog lifecycle 24, catalog workspace 36, opening posting 22, source/review 14, operational setup 13. Coverage includes real independent review/permissions and unchanged default-owner denial, tracked/unready capture, restriction removal, drift, half-open review/end boundaries, overdue approval denial, historical recovery, all-stage/outer rollback, concurrent approval/overlap, tenant/branch/epoch/grant isolation and populated V38→V39 preservation without implicit approval/grants. Logs: `.tools/compliance-classification-required.log`, `.tools/compliance-classification-complete-verify.log`. Seven OpenAPI operations match the installed controller; all schema references/DTO field coverage, affected documentation links, UTF-8 and whitespace checks passed. No frontend source changed; unchanged frontend suites/build were not rerun.



Current batch: **completed and verified - one substantial backend compliance classification milestone with mandatory transaction/concurrency/isolation/migration gates**. Next batch: **0 accumulated unverified changes**. Next C1: authoritative branch context and explicitly scoped real tax/compliance readiness bindings using live approved assignments/classifications. Keep APPLICABLE products blocked pending their full reviewed profile controls, and retain all operational eligibility and production gates before C2.



## Previous increment - explicit product/branch tax applicability (11 December)



A substantial backend applicability transaction milestone now links one product and the verified selected branch to one approved immutable tax policy. Immutable proposals capture reviewed product/policy revisions, effective periods, evidence and a catalog-owned fingerprint; independent approval rechecks all owner facts and rejects overlapping approved branch/product periods even across different policy scope/currency/jurisdiction labels. Terminal separately authorized withdrawal remains available after policy suspension or catalog invalidation. Bounded source/history reads and current fail-closed advisory inspection complete the owner workflow. See [assignment contract](design/contracts/tax-assignments.md) and [OpenAPI](design/contracts/tax-assignments.openapi.json).



The fingerprint adds category/ancestor/manufacturer/brand owner facts to the existing configured catalog candidate, catching taxonomy changes that do not advance the product revision. Current default prices must exist and their inclusive/exclusive basis must match the referenced policy. Future/missing/expired/withdrawn/stale assignments and suspended policies do not fall back to zero/another branch/policy. DISABLED policy applicability still requires explicit independent review. Source and original-result recovery preserve exact IDs/revisions/digests/periods. Assignment commands change only tax applicability and its evidence; stock/cost/identifier/catalog states retain their existing owners.



V36 portable/V37 PostgreSQL migrations preserve V1–V35, register four ungranted selected-branch configuration permissions and three reference-only audit/outbox events, and add scoped immutable sources/events, overlap exclusion, actor/revision/source validation and deferred complete transaction evidence/receipt guards. Seven strict verified-browser routes exercise the backend; tenant/branch/actor are never payload selectors. There is no assignment UI or automatic grant.



**Compliance and catalog activation gates remain intact.** Both production readiness bindings still deny; current inspection is explicitly TAX_APPLICABILITY_INSPECTION_ONLY, not a tax quote, legal qualification, activation proof or checkout authority. Policy jurisdiction/currency labels are selected via explicit pair review, not inferred branch legal/currency configuration. Authoritative branch context, compliance classification/review and scoped positive readiness bindings remain pending before operational eligibility/availability and C2. C1 is not complete.



Verification: initial affected owner checks passed 41 regression and 18 PostgreSQL tests. After taxonomy-fingerprint strengthening and transport coverage, the full backend run passed **968 regression tests and 143 disposable PostgreSQL checks**, zero failures/errors/skips, with verify/package successful. PostgreSQL: assignment 19, policy 15, catalog lifecycle 24, catalog workspace 36, opening posting 22, source/review 14, operational setup 13. After finalizing the unambiguous inspection route and invalid-path coverage, **21 affected API/registry tests passed** with final Maven verify/package successful; integration suites were deliberately not repeated for the routing-only change. This was an affected rerun, not a second full backend run. Logs: `.tools/tax-assignments-complete-verify.log`, `.tools/tax-assignments-final-api.log`. Seven OpenAPI operations match controller routes; schema references/DTO field coverage, affected documentation links, UTF-8 and whitespace checks passed. No frontend source changed; unchanged frontend suites/build were not rerun.



Current batch: **completed and verified - one substantial backend applicability milestone with mandatory transaction/concurrency/isolation/migration gates**. Next batch: **0 accumulated unverified changes**. Next: separate compliance applicability/classification review, authoritative branch context and explicitly scoped real readiness bindings that consume live assignments; no activation from an advisory inspection or old receipt.



## Previous increment - persisted generic tax policy owner (11 December)



Three related backend capabilities are installed: (1) immutable tenant-owned tax policy source capture with explicit DISABLED or all CASH/CARD/ONLINE exact percentage rates, (2) independent approval with expiry and normalized exact-scope half-open overlap checks, (3) terminal suspension with immutable history and original approval/create receipt recovery. Dedicated ungranted organization configuration permissions, six strict browser API routes, bounded scoped reads, source revisions and atomic source/event/audit/outbox/receipt evidence are included. See [owner contract](design/contracts/tax-policies.md) and [OpenAPI](design/contracts/tax-policies.openapi.json).



V34 portable/V35 PostgreSQL migrations preserve V1–V33. PostgreSQL adds immutable source/event protections, approved-period exclusion, independent reviewer/source checks and deferred complete evidence/recovery guards. No user/demo grants, rates, approvals or product classifications are seeded. Disabled policies still require independent approval; missing policy/rate is never disabled/zero. Suspension remains available without a fresh approval or current effective period. This is approved configuration storage, not legal certification or step-up-protected trading publication. Existing access rules for high-risk/restricted permissions are unchanged.



**No positive catalog tax/compliance binding is installed.** Product/branch applicability assignments, compliance NOT_APPLICABLE/profile review and candidate-bound positive owner decisions remain pending. An APPROVED source or old receipt does not establish current tax applicability or authorize checkout; future consumers must recheck effective dates/suspension, currency and verified payment. No tax configuration UI, progressive/mixed-tender rules, invoice tax snapshots, external event delivery or production readiness is claimed. C1 remains incomplete.



Verification on 11 December: full backend regression **949 passed** and required affected disposable PostgreSQL checks **123 passed**, zero failures/errors/skips, with Maven verify/package successful. PostgreSQL breakdown: tax 14, catalog lifecycle 24, catalog workspace 36, opening posting 22, opening source/review 14 and operational setup 13. After the final SQL canonical-scope enforcement and direct-write regression, **44 affected backend tests and 15 PostgreSQL tax-owner tests passed**, with final verify/package successful. This was an affected rerun, not a second full 950-test run. Logs: `.tools/tax-policies-complete-verify.log`, `.tools/tax-policies-final-verify.log`. Six API operations, OpenAPI references/DTO field coverage, affected local documentation links, UTF-8 and whitespace checks passed. No frontend source changed; its unchanged suites/build were not rerun. Operator UI and production acceptance remain unverified.



Current batch: **completed and verified - 3 related backend capabilities with mandatory transaction/isolation/concurrency/migration gates**. Next batch: **0 accumulated unverified changes**. Next C1: product/branch tax applicability assignments with complete candidate-bound readiness decisions, separate compliance classification/review and authoritative eligibility/availability before C2 atomic cash sale. Keep the production readiness gates closed until their actual owners pass.



## Previous increment - activation-review preparation and generic tax foundation (11 December)



User direction: keep configuration generic across countries/jurisdictions; allow explicit tax-disabled configuration and payment-method-specific lower rates. No legal rates or compliance classifications are inferred. This increment prepares the next owner milestone; **it does not install persisted approved tax/compliance configuration or enable production activation**.



The new protected `GET /api/v1/catalog/products/{id}/activation-candidate` returns a complete repeatable-read candidate for DRAFT/INACTIVE products: current parent/variant/unit/tracking/identifier facts, exact current default prices, proposed next revision, as-of/price expiry and canonical digest. It requires both existing live organization catalog.manage and barcode.manage grants. No selectors/defaults are accepted and no readiness owner, approval, receipt or lifecycle event is created. The same candidate builder now drives activation/revalidation, preventing a second inconsistent fingerprint implementation. Activation still recomputes and validates both owner proofs; the snapshot/digest is not approval or a reserved future revision. Existing availability/stock/checkout boundaries are unchanged.



The immutable `com.pos.tax.domain.TaxPolicy` implements explicit DISABLED versus CONFIGURED modes, exact per-tender CASH/CARD/ONLINE percentage rates, INCLUSIVE/EXCLUSIVE line arithmetic, explicit currency precision and supported rounding. Missing tender rates, mixed/absent tender, malformed/lossy amounts and contradictory disabled/rate configurations are rejected. No rate or currency default is seeded. This is a tested domain foundation, **not a stored policy owner, public tax API, payment verifier, invoice tax snapshot or positive Catalog TaxOwner**. Progressive bands, mixed-tender handling, policy persistence/authorization/approval/applicability and compliance NOT_APPLICABLE decisions remain pending. See the [generic tax boundary](design/contracts/generic-tax-policy.md) and updated [lifecycle contract/OpenAPI](design/contracts/catalog-lifecycle.md).



Verification on 11 December: **44 affected backend tests and 24 disposable PostgreSQL lifecycle tests passed**, zero failures/errors/skips, with final Maven verify/package successful. Shared H2/PostgreSQL tests cover exact activation-preimage agreement, owner-independent preparation, live manage authorization, unknown-product hiding and state restrictions alongside existing transaction/rollback/concurrency/isolation guards. Tax tests cover tender-specific/zero/disabled modes, inclusive/exclusive reconciliation, rounding and invalid/missing configuration. The first invocation failed before PostgreSQL tests because Docker Desktop was stopped; Docker was started and the affected verify rerun succeeded. OpenAPI local/external schema references, affected documentation links, UTF-8 and whitespace checks passed. Log: `.tools/tax-candidate-required-verify.log`. No frontend source or migrations changed; unchanged frontend suites were not rerun. Prior full-suite baselines remain recorded below.



Current batch: **verified and closed: 1 owner-review prerequisite plus related tax-domain groundwork**. Next batch: **0 accumulated unverified changes**. Do not count a complete tax/compliance business capability or mark C1 complete. Next: persisted generic versioned tax/compliance owners with dedicated grants, independent approvals, explicit applicability/assignments and suspension, then readiness bindings and authoritative operational eligibility/availability before C2.



## Previous increment - gated catalog activation and active identifiers (10 December)



Two related backend capabilities are implemented: (1) atomic product/variant activation, reactivation, deactivation and terminal discontinuation; (2) permanent canonical identifier reservation, active publication, retirement, immutable half-open history, administrative inspection and current identity-only resolution. See the [lifecycle contract](design/contracts/catalog-lifecycle.md) and [OpenAPI](design/contracts/catalog-lifecycle.openapi.json). V31-V33 preserve released migrations and existing draft records. Parent revision checks, live org grants, original-key recovery, audit/outbox/receipt evidence, rollback and PostgreSQL deferred/immutability/exclusion guards cover the complete transaction. Active metadata cannot accidentally be rewritten to DRAFT. Exact captured conversion factors and tenant isolation remain intact.



**Production activation remains blocked.** The two real tax/compliance owners are absent; installed production bindings deny readiness separately. There is no client approval flag, permissive environment setting, zero-price exemption or inferred legal classification. Positive workflow tests inject test-only owner substitutes. Future authoritative decisions must bind tenant/product, target revision, complete canonical configuration digest and validity period. Active resolution rechecks current configuration, explicit default retail prices and both owners. Withdrawal, retirement and historical inspection remain available independently of owner readiness. No stock eligibility, checkout authorization or activation UI is claimed; C1 remains incomplete.



Administrative barcode reads now distinguish DRAFT, ACTIVE, INACTIVE and RETIRED. Existing frontend decoders preserve active/inactive inspection as read-only in the draft editor. A real PostgreSQL regression also corrected the preexisting nullable default-price overlap parameter while retaining separate branch/default scopes.



Verification: full backend regression **929 passed**, required disposable PostgreSQL checks **107 passed** (lifecycle 22, catalog 36, opening posting 22, opening source 14, operational setup 13), with Maven verify/package successful. Following the final inactive-assignment projection and contract compatibility changes, **181 affected regression tests and 58 PostgreSQL tests passed**, with final Maven verify/package successful. This was an affected rerun, not a second full backend run. Frontend **389 tests across 46 files passed**; final TypeScript/Vite production build passed. No browser/device or production acceptance is claimed. Logs: `.tools/catalog-lifecycle-complete-verify.log`, `.tools/catalog-lifecycle-final-compatibility.log`, `.tools/catalog-lifecycle-frontend-final-tests.log`, `.tools/catalog-lifecycle-frontend-build.log`.



Current batch: **completed and verified - 2 substantial backend capabilities with mandatory transaction/migration gates**. Next batch: **0 unverified changes**. Lifecycle OpenAPI local references, affected documentation links, UTF-8 and whitespace checks passed.



Next: approved real tax/compliance owner persistence and bindings, then authoritative operational eligibility/availability and remaining C1 gates before C2 cash sale. Keep the opening owner/operator workflow and original-command recovery intact.



## Previous increment - opening-stock operator workflow (10 December)



The [operator workspace](design/contracts/opening-stock-workspace.md) at `/app/inventory` now integrates the already verified C1 backends. Three related operator workflows are delivered: (1) explicit timezone/location/opening-ceiling setup and authorized read-back, (2) exact opening-source capture with evidence and confirmation, (3) independently loaded review/approval/posting plus scoped balance/valuation/movement inspection. This is frontend integration of existing business capabilities, **not a new backend posting or activation feature**. No schema, backend rule, permission or automatic grant changed.



Live session/access and a selected branch gate the route. UUID/decimal/lifecycle/scope response validation, RHF/Zod inputs, separate cost gates, no implicit defaults, original reviewed revisions and exact strings are retained. A single unknown command holds its original payload/key/revision in memory across access refresh/offline disposal; all new commands are blocked until it resolves. Authorization loss refreshes live access, scoped private reads are disposed, stale/failed/offline records hide and late old-scope responses are ignored. Normal inventory entry uses document navigation and unresolved commands warn on unload. This remains memory-only recovery, not durable Operation-Id discovery; reload/session/process disposal remains an explicit limit.



Current batch: **completed and verified - 3 operator workflow changes**. Next batch: **0 unverified changes**.



Verification on 10 December: all **386 frontend tests across 46 files passed in the full run**, including 25 new inventory transport/schema/recovery/route/workspace cases. After final captured-audit-field and navigation changes, **11 focused workflow/route tests** and then **54 inventory/shared-navigation/access tests** passed; a second full run was not performed. Final production TypeScript/Vite build passed with the inventory route split into a lazy chunk. Logs: `.tools/inventory-ui-full-tests.log`, `.tools/inventory-ui-final-focused.log`, `.tools/inventory-ui-navigation-tests.log`, `.tools/inventory-ui-final-build.log`. Static link/UTF-8/whitespace checks passed. Backend code is unchanged, so backend suites were not rerun; the previous 907-regression-phase/63-affected/85-PostgreSQL result below remains the actual backend baseline. Browser/device acceptance and full Urdu/RTL remain unverified.



The chosen increment completes usability of the installed opening owner without making a draft item tradable. Next C1 work remains operational catalog activation, active identifier lifecycle and authoritative eligibility/availability, including applicable tax/compliance owner prerequisites. Do not replace those gates with a frontend activation flag or further standalone convenience controls. C1, C2 cash sale and production acceptance remain incomplete.



## Previous backend increment - approved opening-stock posting (10 December)



[Opening posting](design/contracts/opening-stock-posting.md) and its [OpenAPI](design/contracts/opening-stock-posting.openapi.json) now install the backend transaction from independently reviewed sources to immutable source-unique movements and cost events, exact location/variant balances and branch/variant carrying quantity/value. Catalog-owned historical pins, original-key recovery, scoped reads, separately gated valuation, an explicit immutable cumulative branch opening ceiling, live permissions and atomic posting/audit/outbox/receipt evidence are implemented. V29 portable/V30 PostgreSQL migrations preserve V1-V28. The original independent approver must post; all posting grants and the configured ceiling are checked live. No default ceiling or automatic user/demo grants are installed.



**Verified backend-only posting milestone; C1 remains incomplete.** Supported openings are positive base-unit untracked, non-expiry, fixed-weight stock with explicit nonnegative PKR cost, in sellable/quarantine locations. Quantity/carrying values remain exact; the eight-place average has an explicit residual and is never fed back as rounded carrying value. Transit/lot/serial/expiry/variable-weight paths fail closed. Movement business date uses actual posting instant in the captured branch timezone. No sale eligibility, catalog activation, operator UI, GL or production acceptance is claimed.



Previous backend batch: **completed and verified - 3 capabilities** (the two inherited source/review capabilities plus the substantial opening posting transaction and its required policy/read prerequisites). Next batch: **0 unverified capabilities**.



Verification actually executed on 10 December:



- Full backend regression phase: **907 tests passed**, zero failures/errors/skips in `.tools/opening-final-verify.log`. That verify invocation subsequently exposed stale catalog migration assertions and isolated-schema fixture problems; those were corrected without weakening application permissions or editing released migrations.

- Final affected verification: **63 tests passed**, zero failures/errors/skips, after adding the exact fractional-quantity case. Includes source/review, posting, decimal invariants, API transport/errors, migration and endpoint registry tests. This was a focused rerun, not a new full 908-test run.

- Required PostgreSQL checks: **85 tests passed**, zero failures/errors/skips: posting **22**, source/review **14**, operational setup **13**, catalog owner **36**. Disposable PostgreSQL 17.6 databases/containers were used, never the persistent demo DB. Final backend packaging and Maven verify passed. Log: `.tools/opening-required-verify.log`.

- Coverage includes original-result replay after posting, stale capture/ETag, self/wrong reviewer, cumulative limits under competing documents, same/different-key races, two-location shared cost races, exact fractional quantities and residuals, zero cost, overflow, lost grants/epoch/branch membership, tenant/branch hiding, immutable facts/catalog semantics, injected cost/outbox/outer-owner failures, deferred commit projection rollback and original-key retry. Populated V26/V28 and older catalog upgrades preserve source/approval/catalog evidence without inventing openings, policies or grants.

- The previously deferred source fixtures needed an explicit organization-scoped catalog role. Upgrade fixtures now use separate disposable databases so their own pg_trgm extension and tables are selected. Catalog PostgreSQL head/count assertions were advanced from V24 to V30 while retaining data-preservation checks. No checks were disabled or removed.

- Three source/review plus six policy/posting/read OpenAPI operations have valid local references; 263 local documentation links plus UTF-8/new-source/tracked-diff whitespace checks passed. Frontend source is unchanged, so its suites/build were not rerun. Browser/device and release acceptance remain separate.



Executed final command (with the installed Java 25 runtime and explicit Mockito agent): `mvn -pl backend verify -Dtest=OpeningSourceWorkflowTest,OpeningPostingWorkflowTest,OpeningStockControllerTest,OpeningPostingControllerTest,StockAmountsTest,DatabaseMigrationTest,InstalledEndpointRegistryTest -Dit.test=PostgreSqlOpeningSourceIT,PostgreSqlOpeningPostingIT,PostgreSqlOperationalSetupIT,PostgreSqlCatalogWorkspaceIT -DargLine=-javaagent:<local Mockito 5.23.0 jar>`.



Next C1 work: operational catalog activation/sale-readiness and active identifier prerequisites, authoritative eligibility/availability and enough operator UI for setup/source/review/post/read-back. Keep stock ownership in the installed ledger. Full Operation-Id registration/discovery, broader tracked postings, reversal/correction workflows, event dispatch, reconciliation/production gates and later C2 cash-sale owners remain pending. Do not return to pricing polish or call C1 complete from this backend increment alone.



## Previous increment - opening source capture and review (now verified)



Added two related backend capabilities under [C1](core-first-roadmap.md): [immutable opening-stock sources and independent review](design/contracts/opening-stock-sources.md), with three strict browser API routes and [OpenAPI](design/contracts/opening-stock-sources.openapi.json). Exact base quantities and explicit PKR total costs, evidence/reasons, catalog-owner revision capture, branch-owner timezone/business date, independent approver, stale-capture/revision rejection, live permissions, separately protected valuation detail and original-key command recovery are present in source. V27/V28 add scoped persistence and PostgreSQL integrity guards; both commands commit their source/review plus audit/outbox/receipt atomically. New grants are not assigned automatically.



**Historical scope of the prior increment; its verification is now completed above.** Review status is `APPROVED_PENDING_POSTING`; no stock movement, balance, cost event, MWA, catalog activation or operator UI is delivered. Next is the immutable opening posting transaction using these sources, historical catalog pinning, quantity/value projections and mandatory transaction/PostgreSQL gates. Full durable Operation-Id recovery, approval limits and event delivery remain pending.



Previous batch before posting: **2 accumulated capabilities were pending verification** (source capture and independent review). Nine shared workflow scenarios, four MVC scenarios and five PostgreSQL-specific scenarios were added; the shared scenarios run against H2 and PostgreSQL. Existing setup test identity scaffolding is shared without removing its eight scenarios. Migration count/version assertions and endpoint registry coverage were extended for V27 and three routes. **No automated tests, migrations or production package/build were run this increment**, following the 3–4 capability cadence. `mvn -pl backend test-compile -DskipTests` passed after correcting a test import; static checks passed: three OpenAPI operations with all local references resolving, 220 local documentation links resolving, tracked diff whitespace and newly added source whitespace checks. Compile success is not runtime verification. Prior successful tests remain the 9 December baseline only.



The posting milestone above has now closed this batch and verified both inherited capabilities. No frontend code changed.



## Current delivery priority — core first



The user approved a sequencing reset on 8 December: **core backend/business workflows first, optional enhancements afterward, polishing last**. The [core-first roadmap](core-first-roadmap.md) maps all 33 feature areas and defines completion gates. It supersedes earlier pricing-screen continuation recommendations and historical feature notes below. Root [AGENTS.md](../AGENTS.md) makes the policy persistent for future assistants.



Next development milestone remains **C1 inventory/opening stock**. The first backend prerequisite increment is installed: initial owner-backed branch timezone and branch-owned inventory locations, with strict scoped API, immutable configuration and atomic evidence/recovery. Source capture, independent review and opening movement/balance/cost posting are now verified above. C1 is not complete: operational activation/identifier/eligibility prerequisites remain pending; the opening operator workspace is now installed above. Subsequent order stays C2 cash sale, C3 returns/cash, C4 purchasing/AP, C5 customer credit/AR and C6 release readiness. Pricing polish remains deferred and mandatory safety/production gates remain unchanged.



The 8 December priority reset changed documentation only. The 9 December increment adds backend runtime behavior and verifies the two inherited frontend navigation changes. Those changes are no longer pending. Existing frontend work is preserved; no new pricing polish was added.



Planning verification: all **33 feature areas** appear in the roadmap matrix; all **99 requirement/backend/frontend feature READMEs** contain one linked priority notice; all **35 local roadmap links** resolve. Static whitespace checks passed. Application tests/build were not run for this documentation-only update. Detailed specifications and existing work were preserved.



## Current verification batch — user-requested cadence



On 8 December the user requested automated tests after 3–4 feature changes, or earlier only when explicitly asked. Start verification when the batch reaches three features; do not exceed four without checking the accumulated changes. Run checks appropriate to the affected modules rather than repeating unchanged suites after every small edit.



Current batch: **completed and verified — 4 capabilities** (two inherited frontend changes and two backend setup foundations). Next batch: **0 changes**.



3. [Initial branch timezone](design/contracts/operational-branch-setup.md): create/read settings-owner records with live regional permission, exact available IANA zone and no default/edit workflow.



4. [Inventory location ownership](design/contracts/operational-branch-setup.md): region prerequisite, scoped create/list/detail, unique uppercase codes/types, bounded branch list, local idempotent recovery and atomic setup/audit/outbox/receipt evidence. V25 portable/V26 PostgreSQL migrations add ownership/immutability guards. Five routes and [OpenAPI](design/contracts/operational-branch-setup.openapi.json) are installed, with no automatic user/demo grants.



Verification on 9 December: **872 backend regression tests and 13 PostgreSQL operational-setup integration tests passed**, zero skips/failures/errors in the final Maven verify run; backend packaging passed. Coverage includes live permissions/epoch/membership on replay, branch/tenant hiding, conflicting keys/codes, rollback and original-key retry after an outbox failure, same/different-key races, immutable records, actor/FK constraints and populated V24 migration. Endpoint registry expectations and latest H2 migration counts/version assertions were updated for the five routes and V25 rather than weakened.



Frontend: the full run covered **361 tests across 41 files**, with 360 passing and the inherited captured-price test failing because its new inspector lacked a QueryClient provider in that fixture. The fixture was corrected, and all **seven preview-breakdown tests passed** in a focused rerun. Thus all 361 tests passed across full/corrected-focused runs; a second full run was not performed. Production TypeScript/Vite build passed. Static whitespace and contract checks passed. Logs are in ignored `.tools/c1-*.log`. PostgreSQL tests used disposable containers, not the persistent demo DB. Browser/device and production acceptance remain separate.



1. [Inspected schedule to basket](design/contracts/pricing-schedule-basket-links.md): append only variant/unit references with a fresh line ID/quantity 1, preserving existing inputs and resolving prices later.



2. [Captured price inspection](design/contracts/pricing-schedule-basket-links.md): explicit independent authorized schedule read from shared saved-preview details without replacing snapshot facts.



These inherited frontend features are now verified as described above. Historical results below describe prior batches and do not supersede the current backend/verification boundaries.



### Previous completed rule-browser batch



Rule-browser verification on 8 December: all **359 frontend tests across 41 files passed in the full run**, including all nine rule-browser tests. Production TypeScript/Vite build and static whitespace checks passed. Coverage includes numeric priority/tie ordering, correct revise binding, combined group controls, paged reference inspection/reset, empty-list semantics, case-insensitive variant scope, exclusion precedence, invalid UUID/reset and no extra reads. No backend source changed, so backend tests were not rerun. Browser/device acceptance remains separate. Earlier pending/running notes below are superseded.



3. [Variant-scope inspection](design/contracts/pricing-rule-variant-scope.md): read-only included/excluded references with counts, twenty-row pages and empty-list semantics.



4. [Variant-reference scope filter](design/contracts/pricing-rule-variant-scope.md): UUID validation, inclusion/exclusion matching and explicit non-eligibility notice. Verified in the completed batch.



1. [Rule priority ordering](design/contracts/pricing-rule-organization.md): highest/lowest numeric order, stable ties and default-order reset without configuration writes.



2. [Stacking-group review](design/contracts/pricing-rule-organization.md): group presence and literal text filters combined with existing local controls.



Regression tests added but not run. Tests, type-checking and build remain deferred until 3–4 accumulated changes or an explicit request. Previous full 355-test/build verification does not verify these additions.



### Previous completed schedule batch



Schedule-batch verification on 8 December: all **355 frontend tests across 41 files passed in the full run**, including all 33 pricing workspace and 12 schedule-browser tests. Production TypeScript/Vite build and static whitespace checks passed. Coverage includes exact zero-price transport, UUID correction/trimming, local no-command validation, instant-based ordering, offset equivalence, fractional-second boundaries, half-open/open-ended intervals, invalid timestamp/reset and no additional reads. No backend source changed, so backend tests were not rerun. Browser/device acceptance remains separate. Earlier pending/running notes below are superseded.



3. [Schedule chronology](design/contracts/price-schedule-chronology.md): local start-instant ordering, stable ties and no extra reads.



4. [Contains-timestamp filter](design/contracts/price-schedule-chronology.md): offset-aware half-open interval filtering with fractional precision, invalid-input errors and reset. Verified in the completed batch.



1. [Schedule price validation](design/contracts/price-schedule-input-validation.md): bounded nonnegative plain decimals, exact zero support, field errors and no rounding.



2. [Schedule reference validation](design/contracts/price-schedule-input-validation.md): trimmed variant/unit UUID checks, field-associated errors and first-invalid focus without lookups.



Regression tests added but not run. Tests, type-checking and build remain deferred until 3–4 accumulated features or explicit request. Previous 348-test/build verification does not verify these additions.



### Previous completed rule-editor batch



Rule-editor verification on 8 December: all **348 frontend tests across 39 files passed in the full run**, including all 31 pricing workspace tests and three rule-validator tests. Production TypeScript/Vite build and static whitespace checks passed. Coverage includes disabled draft copying, dirty/reset behavior, exact numeric precision/bounds, UUID list sizes/duplicates/conflicts, field focus, no-command invalid submissions and corrected exact decimal transport. No backend source changed, so backend tests were not rerun. Browser/device acceptance remains separate. Earlier pending/running notes below are superseded.



3. [Rule numeric validation](design/contracts/pricing-rule-validation.md): exact discount/percentage/minimum precision and bounded priority checks before commands.



4. [Variant scope validation](design/contracts/pricing-rule-validation.md): UUID formatting, 500-entry bounds, duplicates/overlap rejection and field-associated errors. Verified in the completed batch.



1. [Copy saved rule to a new draft](design/contracts/pricing-rule-copy-reset.md): exact fields with simulation disabled, dirty confirmation, no reused source identity/revision and explicit create save.



2. [Clear create-rule form](design/contracts/pricing-rule-copy-reset.md): dirty/clean reset behavior, restored defaults, copy-notice removal and focus without requests.



Regression tests added but not executed. Tests, type-checking and build remain deferred until 3–4 accumulated changes or an explicit request. Previous full 341-test/build verification does not verify these additions.



### Previous completed history batch



History-batch verification on 8 December: all **341 frontend tests across 38 files passed in the full run**, including all eight rule-history tests, and the production TypeScript/Vite build passed. Coverage includes search/exact-number matching, predecessor lookup through filters, explicit earlier baselines, numeric returned-window ordering, cross-page match navigation, missing predecessor handling, baseline/filter reset, focus and no extra reads. Static whitespace checks passed. No backend source changed, so backend tests were not rerun. Browser/device acceptance remains separate. Earlier pending/running notes below are superseded.



3. [Returned history ordering](design/contracts/pricing-rule-history-order.md): numeric oldest/newest order within the bounded returned window, with page/comparison reset.



4. [Adjacent match review](design/contracts/pricing-rule-history-order.md): cross-page previous/next review, stable comparison semantics, default baseline reset and focus. Verified in the completed batch.



1. [Rule-history search](design/contracts/pricing-rule-history-navigation.md): local name/exact-revision filtering, counts, reset and independent predecessor availability.



2. [Chosen-baseline comparison](design/contracts/pricing-rule-history-navigation.md): any earlier returned revision, exact recorded values and explicit span comparison notice; immediate predecessor remains default.



Regression tests added but not run. Tests, type-checking and build remain deferred until 3–4 accumulated features or an explicit request. Prior 337-test full/corrected-focused verification does not verify these additions.



### Previous completed snapshot-review batch



Snapshot-review verification on 8 December: the full run covered **337 frontend tests across 38 files**, with 336 passing and one integration failure caused by duplicated expiry text in the old lookup header and new shared panel. The duplicate header display was removed without weakening the assertion; all **15 affected preview/lookup/context tests passed** in the focused rerun. All 337 tests have therefore passed across the full run and corrected focused rerun; a second full run was not performed. The production TypeScript/Vite build was rerun after the source correction and passed. Static whitespace checks passed. No backend source changed, so backend tests were not rerun. Browser/device acceptance remains separate. Earlier pending/running notes below are superseded.



3. [Device-clock preview expiry](design/contracts/pricing-snapshot-context.md): stored expiry, boundary updates, unassessed clock conditions and explicit advisory limitations.



4. [Captured source review](design/contracts/pricing-snapshot-context.md): expandable stored source/type/version/basis/branch with no current-source lookups. Verified in the completed batch.



1. [Recorded line search/paging](design/contracts/pricing-snapshot-review.md): local variant/line ID search, twenty-row pages, expanded-detail reset and explicit all-lines total scope.



2. [Captured rule-revision review](design/contracts/pricing-snapshot-review.md): expandable stored-reference viewer, revision fidelity, ID search and twenty-row paging without current-rule reads.



Regression tests added but not executed. Tests, type-checking and build are deferred until 3–4 accumulated feature changes or an explicit user request. The prior 332-test full/corrected-focused verification does not verify these additions.



### Previous completed basket batch



The user requested 2–3 related features per continuation; this preference and the 3–4 feature verification cadence are now persisted in [AGENTS.md](../AGENTS.md). This turn adds two related capabilities: undo the latest line/group removal and conservative bulk empty-line cleanup. They complete the current batch of four with validation and reordering.



Verification on 8 December: the full frontend run covered **332 tests across 37 files**, with 331 passing and one new test failing because its no-request assertion incorrectly counted the normal initial rule read. That assertion was corrected to require only that expected GET, and all **27 pricing workspace tests passed** in the focused rerun. Thus all 332 tests have passed across the full run and corrected focused rerun; a second full run was not performed. Production TypeScript/Vite build and static whitespace checks passed. No backend source changed, so backend tests were not rerun. Browser/device acceptance remains separate. Earlier pending notes below are superseded.



1. [Inline basket validation](design/contracts/pricing-basket-validation.md): source/variant/unit UUID checks, exact positive decimal limits, field-associated errors and first-invalid focus before command creation. Regression tests added/updated but not run. Tests, type-checking and production build deferred until feature three or an explicit request. Previous baseline: 326 frontend tests and production build; it does not verify this addition.



2. [Basket line ordering](design/contracts/pricing-basket-order.md): up/down controls, stable IDs/exact values, focus following moved lines and original-order command recovery. Regression test added but not run. Tests, type-checking and build remain deferred until feature three or an earlier explicit request.



### Previous completed schedule batch



Verification on 8 December: all **326 frontend tests across 36 files** and the production TypeScript/Vite build passed. This verifies inspected-value copying, calendar/range validation with UTC review, and explicit browser-local/UTC interpretation together. Coverage includes dirty replacement cancellation, exact decimals/flags, blank copied dates, command/foreign-branch guards, invalid/equal/reversed periods, UTC conversion and captured-body recovery. Static whitespace checks passed. No backend source changed, so backend tests were not rerun. Browser/device acceptance remains separate. Earlier pending/running notes below are superseded by this result.



3. [Explicit schedule timezone](design/contracts/price-schedule-timezone.md): browser-local/UTC date interpretation, UTC preview, dirty-state tracking and captured-instant recovery. Verified in the completed batch.



1. [New schedule from inspected values](design/contracts/price-schedule-copy.md): verified detail values populate the create form, dates stay blank, dirty replacement is confirmed, and command/read-only/branch guards apply. Regression tests added but not run. Tests, type-checking and build deferred until feature three or explicit request. Previous baseline: 318 frontend tests and production build; it does not verify this addition.



2. [Schedule interval validation and UTC review](design/contracts/price-schedule-period.md): browser timezone display, UTC conversion, invalid calendar/equal/reversed bound rejection and field-associated errors before command creation. Regression tests added but not run. Tests, type-checking and production build remain deferred until feature three or an explicit request.



### Previous completed schedule batch



Schedule batch verification on 8 December: all **318 frontend tests across 35 files** and the production TypeScript/Vite build passed. Coverage includes returned-window filtering/paging, independent detail preservation, exact dirty-state/reversion, confirmed-write/failed-read separation, definite rejection, original-body/key recovery and confirmed/declined form reset. Static whitespace checks passed. No backend source changed, so backend tests were not rerun. Browser/device acceptance remains separate. Earlier deferred/running statements below are superseded by this result.



3. [Clear schedule form](design/contracts/price-schedule-reset.md): dirty confirmation, exact-input preservation on decline, empty defaults and Variant ID focus on clear. Stored schedules/browser state remain intact; unresolved commands block reset. Verified in the completed schedule batch.



1. [Returned schedule filters and paging](design/contracts/price-schedule-filtering.md): local schedule/unit ID, branch/default and stored tax-flag filters, matching counts and 20-row pages. Independent detail remains open when local filters hide its row. Regression tests added but not executed; tests, type-checking and build deferred until feature three or an earlier explicit request. Last completed baseline: 312 frontend tests and production build; that result does not verify this feature.



2. [Unsaved schedule protection](design/contracts/price-schedule-unsaved.md): exact field tracking, header/unload departure protection, command-time field locks, duplicate-submit guards and confirmed-save baselines separate from list reads. Regression tests added/updated but not run. Tests, type-checking and build remain deferred until feature three or an earlier explicit request.



### Previous immediate verification



[Unsaved simulation protection](design/contracts/pricing-basket-unsaved.md) tracks exact basket/source/time edits, protects header navigation and browser unload, and labels saved results after basket changes. Confirmed-save recovery advances the captured baseline; read recovery does not. Immediate verification on 8 December: **312 frontend tests across 35 files passed**, including all 17 pricing workspace tests, and the production TypeScript/Vite build passed. Static whitespace checks passed. No backend source changed, so backend tests were not rerun. Browser/device acceptance remains separate.



### Previous simulator batch



Simulator batch verification on 8 December: all **311 frontend tests across 35 files** and the production TypeScript/Vite build passed. This covers line duplication, explicit evaluation time and confirmed new-basket reset, including exact copied values, distinct identities, focus, timestamp validation/normalization and same-body/key recovery. No backend source changed, so backend tests were not rerun. Browser/device acceptance remains separate. Deferred/running notes below describe earlier stages and are superseded by this result.



Feature 3: [Start new basket](design/contracts/pricing-new-basket.md) confirms local reset, creates fresh identities, restores default time/quantity and focuses the new empty line. Saved snapshots remain available; unresolved commands block reset. Verified in the completed simulator batch.



1. [Advisory basket line duplication](design/contracts/pricing-basket-duplication.md): exact input copying, fresh line identities, adjacent placement/focus and unresolved-command basket locking. Regression tests added but not executed. Tests, type-checking and build remain deferred until feature three, or an earlier explicit request. The previous 306-test baseline does not verify this addition.



Feature 2 of the current batch: [evaluation time selection](design/contracts/pricing-evaluation-time.md) adds default submission-time or explicit timezone-aware instants, captures the instant for retries and displays stored evaluation time in saved previews. Tests added but not executed; build/type-checking deferred until feature three. Time-based price selection does not replay historical rules.



### Previous completed batch



Batch verification on 8 December: all **306 frontend tests across 35 files** and the production TypeScript/Vite build passed. The pricing workspace's 11 tests also passed after adding unresolved-command field-lock and duplicate-submit assertions. This verifies rule history review, searchable rule browsing and unsaved-editor protection together. No backend source changed in this batch, so backend tests were not rerun. Browser/device acceptance remains separate. Per-feature pending statements below describe the original deferral and are superseded by this batch result.



1. Detailed pricing-rule revision history review: scoped history reads, exact predecessor comparison, matching-field filtering and local window paging. Regression tests added/updated but not executed. Tests, type-checking and production build were deliberately not run this turn.



2. Searchable pricing-rule browser: local name/ID, simulation-status and discount-type filters, 20-row paging and explicit scoped refresh. Duplicate identities and oversized response windows are rejected. Editor state remains independent. Regression tests added but not executed; tests, type-checking and build remain deferred until the next feature completes the three-feature batch. See [rule browser](design/contracts/pricing-rule-browser.md).



Last completed baseline before this batch: 294 frontend tests across 33 files and the production build passed. That historical result does not verify the new feature. See [rule history review](design/contracts/pricing-rule-history-review.md).



3. [Pricing-rule editor protection](design/contracts/pricing-rule-editor.md): dirty replacement/cancellation confirmation, original-revision preservation, browser unload guard, unresolved-command field locking and clean reset after confirmed save. The accumulated frontend suite and production build are now being checked.



| Area | Present in code | Still needed |



| --- | --- | --- |



| Identity and authorization | Browser sessions, workspace selection, current-access reads, server policy checks and installed-endpoint allowlist | Broader staff/role administration and production session/deployment acceptance |



| Shared persistence | PostgreSQL/Flyway migrations, local command idempotency, transactional audit and outbox foundations | Owner integrations for future business transactions and deployment/restore acceptance |



| Catalog | Master data with name/status editing, bilingual draft products, variants with supplied descriptive details, unit mappings, pack hierarchies, conversion previews, tracking policies, bounded draft search/history, barcode checker and persistent draft barcode assignments and maintained search aliases | Activation, active barcode lifecycle/resolution, broader POS/STOCK search, tax-classification writes and imports |



| Pricing | Append-only retail schedules, revisioned draft discount rules, saved advisory evaluations and frontend workspace | Publication/approval, customer tiers, coupons/bundles, POS revalidation and consumption |



| Recovery | Encryption, signed manifests, archives and recovery validation/control foundations | Complete managed backup/restore workflow and operational acceptance |



| Retail operations | Requirements/designs | POS carts/checkout/returns, stock ledger, purchasing/receipts, customers, credit and operational cash/accounting |



| Other planned modules | Requirements/designs | Onboarding/import, reports, hardware, settings, branch transfers, HR, integrations and later-phase modules |



## Features delivered from this review



Detailed pricing-rule revision review now displays recorded field comparisons without changing current draft-editor state. Revision zero and missing predecessors are distinguished, falsy/empty values are preserved, and scoped reads hide stale facts during loading, errors and offline state. **Verification pending: feature 1 of the current batch.**



Recorded pricing previews now show line quantities, unit prices, gross amounts, discounts and subtotals, with expanded captured price/mapping revisions, tax flags/end times and paged rule allocation references. The same viewer is used after creation and in saved-snapshot lookup; it performs no arithmetic or reference lookups. Recovery reads hide stale facts on failure/offline state, and scope changes clear previews/cancel late reads without recreating a simulation. See [preview breakdown](design/contracts/pricing-preview-breakdown.md).



Preview-breakdown verification: all 294 frontend tests across 33 files and the production TypeScript/Vite build pass. Coverage includes exact decimal/falsy metadata display, captured references, bounded allocation paging/reset, missing capture handling, response identity/line bounds/duplicate rejection, offline and branch guards, failed-read retry without a second POST, and recovery cancellation/preview clearing during branch switches. No backend code, API, migration or grant changed; backend tests were not rerun for this frontend-only feature. Browser/device acceptance remains separate from mocked tests.



The price-schedule browser now opens stored records directly from scoped variant lists, with fresh detail reads and keyboard focus. UUID/variant/branch/window checks, cancellation and stale-row hiding replace the older unscoped list state. Confirmed schedule writes show their record IDs and refresh lists through a separate read; read failures cannot replay an accepted write, while unknown writes retain original-command recovery. Existing editor inputs are preserved. See [schedule browsing](design/contracts/price-schedule-inspector.md#variant-schedule-browser).



Schedule-browser verification: all 288 frontend tests across 32 files and the production TypeScript/Vite build pass. Coverage includes explicit list/detail reads, fresh inspector data and focus, invalid variants, variant/branch/window response binding, cancelled late replies, offline/error hiding, read-only retries and confirmed-write/failed-read separation without duplicate POSTs or changed editor inputs. The offline fixture now restores the query engine's online state between tests. No backend code, API, migration or grant changed; backend tests were not rerun for this UI-only workflow. Real browser/device acceptance remains separate from mocked integration tests.



Stored price-schedule inspection now opens a known schedule UUID and displays exact stored amount, unit, branch/default scope, tax-inclusive flag, dates and revision through the existing catalog owner read. Catalog-only readers/managers can enter the core schedule workspace without promotion grants; promotion controls stay separately gated. Inspection binds response identity, preserves decimal strings, hides stale data and performs no effective-price resolution or writes. See [price inspector](design/contracts/price-schedule-inspector.md).



Price-inspector verification: all 279 frontend tests across 31 files and the production TypeScript/Vite build pass. Coverage includes catalog-only navigation/access, independent promotion gates, default/branch scope, open/finite intervals, false/true flags, exact decimal display, UUID validation/identity binding including case, numeric/malformed response rejection, late-response cancellation, offline hiding and explicit retry. No backend code, migration, API or grant changed, and backend tests were not rerun for this frontend-only feature. Real browser/device acceptance remains separate from mocked tests.



Draft barcode assignment now offers an on-demand saved-unit picker, using the existing bounded base/mapping setup read. Managers choose by unit code and direct factor; inactive rows are disabled. Selection changes only the unit ID, marks it dirty and restores input focus, preserving barcode text, reason and the assignment editor's original write ETag even if setup reads are newer. The server still revalidates/captures the actual factor on assignment. See [saved unit choices](design/contracts/catalog-draft-barcodes.md#saved-unit-picker).



Saved-unit picker verification: all 271 frontend tests across 30 files and the production TypeScript/Vite build pass. Coverage includes lazy reads, active/inactive choices, product binding, cancellation and late-result hiding, offline/pending-command visibility, failed-refresh retry, entered-field preservation, keyboard focus after selection and retained write ETag 1 despite setup revision 9. No backend code, API, migration or grant changed; backend tests were not rerun for this UI-only feature. Browser/device acceptance remains separate from mocked integration tests.



Exact unit-to-unit conversion now previews quantities between two saved mappings of one variant through the shared base, with current active-unit/tracking validation and both precision/whole-pack policies. Nonterminating or forbidden fractional results are rejected without rounding. The read-only Variant setup calculator uses bounded saved-mapping selectors, server decimal strings and independent preview state; it preserves mapping/tracking editors and their write ETags. See [unit conversion](design/contracts/catalog-unit-conversion.md).



Conversion verification: 859 backend regression tests pass across the full run and corrected focused test reruns; 46 PostgreSQL catalog tests (36 workspace, 10 search) pass. All 264 frontend tests across 29 files pass, as do backend packaging and the production TypeScript/Vite build. Coverage includes exact carton/pack math, nonterminating fractions, whole-pack restrictions, tenant isolation, inactive units, live permissions, closed queries, no changed evidence/product versions, decimal-string transport, substituted destinations, explicit retries, cancellation and hiding unverified/offline results. An unchanged history UI test initially timed out under concurrent load; the complete rerun with two workers passed without weakening its assertions or timeout.



The preserved local demo was restarted with the updated application. A real HTTPS read using the existing carton/pack mappings converted 2 cartons to 24 packs (144 base units), returned the current product revision, rejected an inexact reverse conversion and left that revision unchanged. No catalog writes were issued. This is API smoke coverage, not browser/device acceptance, physical unpacking or stock posting.



Administrative barcode lookup now opens the resolved variant's current setup directly, including for read-only operators and retired-code inspection. Independent destination reads supply current configuration/revisions; lookup snapshots are not reused as write authority. The action confirms discarding unsaved assignment/retirement edits, preserves them when cancelled, and blocks navigation during active/unknown commands. This frontend-only workflow adds no API, migration, grant, scan event or stock effect. See [lookup navigation](design/contracts/catalog-draft-barcodes.md#open-variant-setup-from-a-lookup).



Lookup-navigation verification: all 258 frontend tests across 28 files and the production TypeScript/Vite build pass. New coverage includes draft/retired destinations, read-only access, independent current reads instead of lookup revision 99, destination keyboard focus, assignment/retirement cancellation and discard, unknown-command blocking and retained original request preconditions, plus hiding navigation when the lookup becomes unverified/offline. No backend code changed or backend tests rerun for this UI-only feature. Browser/device acceptance remains separate from mocked component integration tests.



EAN-13/UPC-A check-digit calculation now completes supplied data digits through a stateless catalog-read/CSRF-protected endpoint and a separate barcode workspace form. It preserves leading zeros, reuses the validation checksum routine, and creates no allocated identifier, assignment, reservation or business evidence. Input/result handling is scoped, cancellable and hidden while loading, offline or failed. See [check-digit calculation](design/contracts/barcode-check-digit.md).



Calculator verification: all 856 backend regression tests, 45 PostgreSQL catalog tests (35 workspace, 10 search), and 250 frontend tests pass; backend packaging and the production TypeScript/Vite build pass. Coverage includes known GS1 examples, zero-prefix preservation, malformed/complete/non-string input, unsupported formats, live read permission, no business evidence, Origin/CSRF, closed query/body, result-input binding, cancellation, explicit retry and offline/error hiding. Docker was initially stopped; after starting it the PostgreSQL suites passed without changing or skipping their assertions.



The preserved local demo was restarted with the updated application. Real HTTPS sign-in and UPC/EAN calculation passed, including canonical identities, agreement with existing syntax validation, no-store/no-ETag responses and whitespace rejection. No catalog writes were issued by the smoke script. This is API smoke coverage, not real-browser/device acceptance or proof of licensed barcode allocation.



Unit display-name corrections now use the shared master editor and a name-only PATCH command requiring both live catalog/unit manage permissions, reason, reviewed unit ETag and original replay key. V24 adds an optional name with code fallback for existing/new units. Name and code searches preserve literal escaping and tenant scope. Unit code, dimension, precision, fractional policy, status, mappings and product revisions are preserved. See [unit names](design/contracts/catalog-master-names.md#unit-display-names).



Unit-name verification: 839 backend regression tests, 45 PostgreSQL catalog integration tests (35 workspace and 10 search), and all 242 frontend tests pass. Backend packaging and the production TypeScript/Vite build pass. PostgreSQL coverage includes V24 upgrades over populated schemas, null-name preservation, name/status revision races, duplicate command replay, tenant isolation, literal search and the display-name database constraint. Shared name HTTP/evidence tests now cover units, including strict input/preconditions and rollback on failed outbox evidence.



The local HTTPS demo was restarted with its existing database/login preserved and V24 applied. A dedicated `DEMO-NAME-20261206` unit passed real sign-in, correction to `Demo single piece`, original-key replay without a second version advance, unchanged unit semantics, display-name search and authorized history read. This is API smoke coverage through the frontend proxy; real browser/device and production acceptance remain separate.



Guided variant setup review now summarizes the four saved-configuration statuses, filters unfinished/unassessed checks and explains next steps. Verified unit/tracking sections are reachable through keyboard-focus navigation without altering dirty values or reviewed write revisions. Trading readiness remains explicitly unassessed and activation unavailable. This frontend-only addition reuses the existing setup-review API; see [setup review](design/contracts/catalog-workspace.md#variant-setup-review).



Guided-review verification: the full 237-test frontend suite and production TypeScript/Vite build passed. A subsequent focused nine-test variant workspace run also passed after adding a read-only navigation case (238 tests now defined overall). Coverage includes filtered outcomes, retained unassessed readiness, missing navigation targets, failure/offline hiding, keyboard focus, unsaved values and independent write revisions. No backend changes were made or backend tests rerun for this frontend-only feature; real browser/device acceptance remains pending.



Detailed recorded-change review now expands before/after values for product and master-data history with readable field labels, exact source timestamps, revision range, recorded reason and pseudonymous actor reference. It uses existing authorized pages without extra lookups/writes and protects dirty product forms, cache visibility, retries, pagination and scope disposal. See [history review](design/contracts/catalog-history-review.md).



Draft catalog discovery now finds saved manufacturer part numbers by literal case-sensitive exact or prefix matching. Duplicate part numbers return separate variants; existing SKU priority and name/alias search remain intact. Query-bound cursors preserve significant part case and spelling. See [part-number search](design/contracts/catalog-part-number-search.md).



Draft pack hierarchies now describe carton/pack/piece relationships from existing unit mappings. Counts must agree exactly with direct factors; duplicates, cycles, incompatible factor edits, historical relationship changes and variable-weight combinations are rejected. Read/edit uses an on-demand panel, required reason, parent ETag and atomic evidence. This does not post or unpack stock. See [pack hierarchy](design/contracts/catalog-pack-hierarchy.md).



Variant descriptive details now store manufacturer part numbers, supplied origin and multiline storage notes with explicit clearing, parent revision checks, immutable-request retries and atomic evidence. The on-demand reader/editor keeps its baseline separate from mapping/tracking forms, confirms manual variant switching/reload when dirty, and discards late responses after scope loss. See [variant details](design/contracts/catalog-variant-details.md).



Product create/edit now offers manufacturer-compatible brand selection, including unlinked brands. With no manufacturer, only unlinked brands appear. The opened picker diagnoses current mismatches and preserves existing IDs and edit baselines; changing manufacturer cancels/reset its bounded reads and cursor. See [compatible brands](design/contracts/catalog-compatible-brands.md).



Manufacturer legal/display names and brand names now support reasoned corrections with master revision checks, original-result retries and atomic evidence. Codes, status and product relationships remain preserved. The editor protects unsaved values through background refreshes and confirms replacing them on reload or master navigation. See [master name corrections](design/contracts/catalog-master-names.md).



Maintained product search aliases now support English, Urdu and Roman Urdu through a bounded full-list editor and tenant-scoped exact/prefix discovery. Changes require a reason, parent ETag and idempotency key, with atomic history/audit/outbox/receipt evidence. See the [alias contract](design/contracts/catalog-search-aliases.md).



Alias verification: 802 backend regression tests, 36 PostgreSQL 17.6 catalog/search integration tests and 185 frontend tests pass, with a successful production frontend build. PostgreSQL coverage includes populated upgrades, alias matching/pagination/tenant isolation, replacement races and existing catalog constraints. Earlier Docker-blocked attempts are historical; this does not establish production, full-system integration or representative-load acceptance.



Master data now supports status-only activation/deactivation for manufacturers, brands, categories and units with reason, master ETag, command recovery and atomic history/audit/outbox/receipt evidence. Unit status requires both manage grants. Only the selected master changes; identities, conversions, related statuses and product lifecycle are preserved. This lets managers address inactive references reported by setup review without introducing trading authority. See [master status changes](design/contracts/catalog-workspace.md#master-status-changes).



Variant setup review now reports missing configuration and current reference/unit/conversion/tracking problems through a scoped read-only endpoint and an explicitly opened Variant setup panel. It reuses existing domain rules and preserves editor input/ETags. Trading readiness remains NOT_ASSESSED and activationAvailable remains false; this is not a complete activation prerequisite list. Tax, compliance, pricing, barcode safety/lifecycle, inventory and first-use guards remain owner boundaries. See the [setup review contract](design/contracts/catalog-workspace.md#variant-setup-review).



Administrative barcode lookup now finds the assigned product/variant/unit by an exact EAN-13/UPC-A code without requiring a variant UUID. Equivalent representations share one canonical lookup, and retired assignments remain visible with a reserved-code warning. The scoped read requires catalog and barcode read grants, returns no price/stock data and does not enable scanner workflow resolution. See the [lookup contract](design/contracts/catalog-draft-barcodes.md#administrative-lookup-by-code).



The Barcode checker tab supports server-authorized EAN-13/UPC-A validation and [persistent draft assignments](design/contracts/catalog-draft-barcodes.md). Draft codes reserve canonical identities within a business, capture a base/explicit-unit factor, advance the parent revision and commit history/audit/outbox/receipts atomically. Separate barcode read/manage grants are required; none are seeded. Immediate draft retirement now preserves original assignments/reservations and appends atomic retirement/history/audit/outbox/receipt evidence. Activation, active-period lifecycle, code reuse and scanner resolution remain outstanding. The [stateless checker](design/contracts/catalog-workspace.md#barcode-syntax-validation) itself still creates no business records.



The pricing workspace now supports opening an existing saved simulation by UUID, including after page reload. It requires live pricing-read access and an active branch, uses the existing server-authorized evaluation read endpoint, and shows captured amounts, digest and expiry. It neither recalculates historical prices nor creates another simulation. Reads use scoped, cancellable in-memory queries; no snapshot is saved to browser storage.



This closes a small recovery usability gap in the existing pricing slice. Discovery of a command whose response was lost remains a separate operation-recovery boundary; entering a known snapshot ID does not solve unknown-result discovery.



## Recommended implementation order



Follow the authoritative [core-first roadmap](core-first-roadmap.md), including the all-feature matrix and milestone acceptance criteria:



1. C1: operational catalog prerequisites, inventory/location ownership, approved opening movements and authoritative balance reads.



2. C2: complete cash sale with atomic sale/stock/cash evidence, recovery and minimum counter/receipt UI.



3. C3: original-sale-linked returns, refunds, stock disposition and drawer/day reconciliation.



4. C4: supplier procurement, partial goods receipts, costing, supplier returns and operational AP.



5. C5: customers, authorized credit sales, AR collections/allocations and statements.



6. C6: usable owner-backed settings/staff administration, reconciled imports, baseline operational reporting, hardware, backup/restore and cutover/pilot acceptance. Implement prerequisite policies/security during earlier milestones.



7. E1/E2: selected optional business/external/data extensions after core owners work; P1: final polish after applicable workflows pass.



One substantial backend posting milestone may replace an artificial 2–3 feature count. Its required transaction/rollback/concurrency/tenant/PostgreSQL checks must pass before completion. Core correctness and essential usability are not polish; advanced promotion publication and new pricing-screen convenience work must not displace core posting. Tax, regulated trading and provider integrations retain their verified-input gates.



## Verification scope



- The preceding part-number slice passed Java 25 `mvn -pl backend verify -Dit.test=PostgreSqlCatalogSearchIT,PostgreSqlCatalogWorkspaceIT`: 837 regression tests and 43 PostgreSQL 17.6 catalog/search integration tests, zero failures/errors/skips, with backend packaging successful. History review changes only frontend rendering/read visibility and reuses those server contracts; backend tests are not rerun for this slice.



- `npm --prefix frontend test`: 234 tests pass across 27 files. `npm --prefix frontend run build` also passes.



- Pack coverage includes exact/redundant paths, self/multi-node cycles, duplicate/unknown references, positive integer/count bounds, implicit base units, clearing, identity preservation, historical restrictions, both live grants/replay, foreign owners, full evidence rollback, strict HTTP/contracts and incompatible factor/variable-weight changes. PostgreSQL races hierarchy against factor changes and concurrent identical-key delivery, and verifies tenant FKs.



- Descriptive-detail coverage includes leading-zero/case/Unicode preservation, multiline CRLF normalization, explicit clearing, unchanged identity, missing/non-string/overlong/control input, current parent versions, variant-bound original-result replay, revoked permissions, foreign-business IDs, rollback of initial saves and replacements, and strict HTTP/schema contracts.



- PostgreSQL coverage includes competing detail/unit writes, concurrent same-key delivery, tenant foreign keys, existing catalog behavior and populated upgrades through V23.



- UI coverage includes pack unit selectors, explicit counts/reasons and clearing, graph rows retained through background reads/unknown retries, stale/confirmed reload, read-only presentation without unit-manage, wrong-parent rejection and dirty pack navigation. Descriptive-detail coverage includes on-demand loading, separate reviewed ETags, lost-response retry after background reads, stale edits and confirmed reload, accepted-write/read-failure distinction, read-only display, wrong-parent response rejection, explicit clearing, late-response disposal and confirmation before manually opening another variant. Existing mapping/tracking tests wait for their parent-dependent edit forms before interacting.



- PostgreSQL search coverage now includes 10 tests for names/aliases/parts, exact SKU priority, literal wildcard and Unicode behavior, metadata clearing/updates, duplicate pagination, classification filters, cursor case binding, tenant isolation and query settings. The workspace suite adds a populated V22-to-V23 index upgrade that preserves existing descriptive rows/revisions/evidence.



Frontend component tests use mocked transports. The local HTTPS demo is additionally rebuilt/restarted with its database and login preserved, and its real sign-in/API flow is checked separately; this is not full browser/device or production acceptance. Other PostgreSQL suites, representative-load benchmarks, isolated restore, external owners and deployment acceptance remain separate gates.



V21 adds tenant-qualified variant descriptive storage and V22 adds bounded current pack edges. Neither adds backfill/default data or permission grants. Parent product revisions remain the write authority. Prior migrations are unchanged. The ignored `.tools/java25` JDK leaves the default Java 21 installation unchanged.



The updated HTTPS demo passed real sign-in, graph save/read with carton=12 packs and pack=6 pieces, and rejection of a conflicting factor edit without advancing the parent revision. Existing account and descriptive example data were preserved. This is an API smoke check through the frontend proxy, not browser interaction acceptance.



PostgreSQL V23 adds only the tenant/C-collated manufacturer part-number lookup index. Portable H2 migrations remain at V22. The new search is read-only and adds no grants, history, audit/outbox or command receipts. Frontend transport rejects part-number root rows, and UI tests confirm that query edits preserve spelling and do not auto-select results.



The updated HTTPS demo passed sign-in and read-only exact/prefix discovery of the existing `000123-aB` sample, including case-sensitive behavior and retention of the same variant. Its detail text and pack hierarchy were preserved. This is a live API check through the frontend proxy, not full browser acceptance.



History-review verification adds 14 frontend tests covering before/after fidelity (including false/zero/null/empty/leading-zero values), structured/Unicode/HTML-safe values, unknown field labels, expansion/paging, empty/create events, read-only references, failure/cursor recovery, offline/permission hiding, old-scope reply disposal and dirty-form/ETag preservation. There is no schema change or newly granted access.



The running HTTPS demo also passed sign-in and an authorized history read showing six existing sample events, including descriptive and pack before/after records, revisions, reasons, timestamps and pseudonymous actor references. No catalog writes were issued. The development frontend serves the updated review controls without a backend restart; browser interaction acceptance remains separate.
