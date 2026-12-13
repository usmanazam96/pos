# Edge counter, receipt and physical negative evidence - 12 December 2026

[Acceptance](cash-counter-acceptance.md) · [Earlier Chrome evidence](physical-counter-evidence-2026-12-12.md) · [Status](../../implementation-status.md)

## Actual environment

Executed the real React workspace in headed **Microsoft Edge 158.0.4370.61 (Official build, 64-bit)** on **Windows 11 25H2, build 26200.10185**, observed through native browser accessibility/screenshots. The user manually passed Edge's local self-signed-certificate privacy interstitial; the assistant did not bypass it or alter browser trust. This is local acceptance, not production TLS certification. Password-save prompts for synthetic test users were declined.

A fresh disposable PostgreSQL 17.6 database, migrated through V49, served the actual HTTPS backend on loopback 8080 and existing HTTPS Vite on 5173. The demo/merchant database and its grants were untouched. Test-only real-owner fixtures configured the context, generic explicit CASH tax, applicability, independent NOT_APPLICABLE classification, two-branch candidate-bound readiness, approved opening stock and independently reviewed suitability. Test actors had explicit fixture grants. No production source/schema/frontend/grants were changed.

The opt-in harness added a second selling unit with **factor one but a different unit ID**, its own approved activation candidate/default price, and a draft UPC published only through the normal initial activation. New active identifier issuance remains gated. Negative controls operated actual owner services; source restoration created new independently approved facts and, for compliance, fresh CURRENT candidate-bound decisions. No withdrawal was reversed and no client flag granted authority.

## Physical negative cases observed in Edge

| Case | Actual observed result | Scope of evidence |
| --- | --- | --- |
| Factor-one alternate unit | UPC-A 012345678905 returned CASH_ALTERNATE_UNIT_UNSUPPORTED and No item selected | Live identifier/base-unit metadata reads succeeded; the client refused unsupported unit handoff and did not create a sale |
| Other operator | A separately authenticated, explicitly granted operator could read the existing OPEN drawer but Use owned session and Prepare cash sale were disabled | Actual browser ownership controls; no forged POST was sent in this case. Prior full-security HTTP checks separately cover backend ownership denial |
| Withdrawn suitability | Availability displayed UNKNOWN / ELIGIBILITY_REVIEW_REQUIRED; preparation returned AVAILABILITY_UNKNOWN | Real suitability withdrawal, no sale; restoration required a new independent approval |
| APPLICABLE after preparation | Confirmed posting of the previously valid preparation returned COMPLIANCE_PROFILE_CONTROLS_REQUIRED after independent reclassification on the other covered branch | Real POST refused despite historical preparation; no invoice/cash/stock issue |
| Fresh APPLICABLE lookup | Resolving the base EAN returned COMPLIANCE_PROFILE_CONTROLS_REQUIRED and No item selected | Live catalog/readiness owner refusal, no draft/old-proof fallback |

The harness asserted zero invoices before source restoration transitions. The final reconciliation required one invoice/issue/cash/receipt only, proving that negative attempts did not add a financial posting. Intermediate owner-control completion markers and actual UI observations are retained in the evidence directory.

## Supported Edge counter and original-command journey

1. Real sign-in/context selection chose Counter acceptance. Opened an owned session with explicit float 100.00 and reason. The second-operator test did not create another session/float; the original owner later reused the same OPEN session.
2. After negative tests, restored suitability through a new independent source, withdrew APPLICABLE explicitly, independently approved NOT_APPLICABLE, and issued fresh CURRENT candidate-bound decisions for all declared branches. Then resolved EAN-13 4006381333931 to the expected base variant/unit; reviewed availability showed AVAILABLE.
3. Prepared a fresh quantity 2/received 300.00 source. Edge showed unit price 100, net 200.00, tax 36.00, gross 236.00, exclusive configured 18 percent CASH tax/HALF_UP, and change 64.00. Post was disabled until explicit checkbox confirmation.
4. Posted once with the test-only acknowledgement fault armed. The normal transaction committed, and the response filter replaced its successful 201 acknowledgement with 503. Edge displayed CONTROLLED_ACCEPTANCE_RESPONSE_LOST and Outcome unknown, retained the original key/source and blocked new sale inputs. This models a lost acknowledgement, not actual packet-loss tooling.
5. Test owners stopped the session and suspended tax after commit. Reloaded the same Edge tab, accepted its normal unsaved-operation reload confirmation, and observed the identical original key/source. Recovered only the original command; it returned the original invoice despite changed fresh trading gates.
6. A one-shot receipt GET fault left Sale posted / Do not collect payment or post again visible, with Retry receipt read and no Start next sale. Retrying only GET displayed the frozen issuer/item/base-unit/date/timezone/totals/digest. Checking the Edge version in a separate tab and returning showed the same receipt/digest.
7. Used Start next sale only to acknowledge/clear the completed local test journal after read-back. No new preparation/post or collection followed. This leaves no old test journal blocking later demo sessions.

| Reference | Actual value |
| --- | --- |
| Business | cae57701-7081-4393-adca-a6dd882a4614 |
| Stocked branch | cfe476a1-7133-491e-b1a9-6fec08a0fd96 |
| Register | bf134a96-b066-4396-a412-44300a90c315 |
| Owner | 4add09a6-57f4-40f3-bd3c-3925b46c4699 |
| Other operator | 0a9c5dc9-6ea3-431a-9442-f6255a076558 |
| Location | d053f6d8-35fb-40cf-829a-70148917150b |
| Variant / SKU | fc76dd1d-6be0-4f29-bf76-9656acd7b15a / VARIANT-ec166621 |
| Base unit / alternate unit | f22650c2-13f5-4bdb-bafa-43cb80265bcf / 65eef9a3-8fbd-4111-8df7-f1503e617194 |
| Final preparation | 1879f4e5-6f23-4291-a5b5-3f115d93e051 |
| Original posting key | 1416a02a-2eea-4e7b-9117-567161d9d876 |
| Invoice | afe2dc55-5fda-448f-954e-7c0ab7ad02fe / CS-0000000001 |
| Receipt digest | 75fea143cbdf3d0767d4ad35a178b0110b10978ce4613ca3427fca24a81c2fcf |
| Receipt time | 2026-12-12T16:23:32.973164Z; business date 2026-12-12; Asia/Karachi |

## Reconciliation, execution and cleanup

Final owner/database assertions passed: exactly **one invoice, inventory sale issue, cost issue, cash sale movement and immutable receipt**; stock **8**; carrying value **80**; drawer **336.00** (100.00 float + applied 236.00, not received 300.00). Stored gross/change and digest matched the Edge read-back. Required negative control completion/observation files were present. Maven verify/package passed **4 controller checks plus 1 physical-browser harness/reconciliation test**, zero failures/errors/skips. These are separate from the manually observed negative groups, not an invented count of automated browser cases.

Evidence: `.tools/edge-negative-harness.log`, `.tools/edge-negative-20261212-210627/manifest.json`, `negative-manifest.json`, `negative-ui-observations.json`, withdrawal/restoration/applicability completion markers, `post-evidence.json`, `receipt-evidence.json`, `freeze.done`, `result.json`, and the matching Failsafe report. No cookies/CSRF tokens or complete request bodies were captured. A fixture method-argument error was corrected, and the real ACTIVE_DEFAULT_PRICE_REQUIRED gate initially refused the alternate unit until its explicit price was installed through the owner. Neither gate was loosened.

The selected harness finished normally and disposed its database. Only its identity-checked frontend process was stopped. Existing backend 96-check and frontend 432-check/build baselines were not rerun for this test-only increment. UTF-8/whitespace/documentation checks are recorded in status.

## Limits and continuation

This closes the named physical alternate-unit, other-operator, withdrawn-stock and APPLICABLE groups plus the bounded Edge cash/receipt/recovery journey. Together with earlier Chrome evidence, it does not imply every browser/security scenario or full C2/pilot acceptance. Native automation encountered offscreen/stale-coordinate issues and access refresh cleared unposted local fields; controls/sources were reobserved/reselected. A known pending/posted command remained intact throughout reload and recovery. Ordinary unposted draft continuity is a later usability limitation, not a reason to weaken access refresh.

USB scanner hardware/event ownership, paper printing/job retry, device commissioning, production TLS/performance/restore/pilot gates and unsupported business flows remain open. Finish required C2 device owners/acceptance before C3; APPLICABLE without full profile controls and missing owners remain blocked.
