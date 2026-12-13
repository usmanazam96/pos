# Controlled real-owner counter and receipt acceptance

[Workspace](cash-sale-workspace.md) · [Atomic posting](atomic-cash-sale.md) · [Status](../../implementation-status.md) · [Pilot gates](../pilot-acceptance.md)

## Automated boundary

`PostgreSqlCashCounterAcceptanceIT` runs the complete application filter/controller/owner stack using MockMvc and disposable PostgreSQL 17.6 migrated by Flyway. It performs real password login, CSRF bootstrap and business/branch context rotation; it does not inject an authenticated browser principal into counter requests. Setup uses the existing real-owner fixtures: independently reviewed branch context, explicit configured CASH policy/product assignments, explicit NOT_APPLICABLE compliance, declared two-branch readiness coverage and paired candidate decisions, active catalog/base barcode, approved opening stock, independently reviewed suitability, and explicit test-only permissions. No mocked readiness, implicit approval, production grant, new endpoint or gate bypass is installed.

The class also inherits the established real-owner cash-sale workflow checks. The verification command runs it together with PostgreSqlCashSaleIT, preserving the existing rollback/concurrency/source-isolation checks. All fixture mutations target only the Testcontainers database. The application/demo database and configured merchant data are not targets. This test has no production-enable switch.

| Controlled case | Required evidence |
| --- | --- |
| Counter journey | Authenticated register discovery/open/current session, active EAN resolution to exact base unit, location read, persisted preparation, confirmed posting, invoice and immutable receipt GET |
| Exact reconciliation | Quantity 2 at 100 plus configured 18 percent CASH tax gives gross 236.00, received 300.00/change 64.00; stock 10 becomes 8; carrying value 100 becomes 80; opening float 100 plus applied sale 236 gives drawer 336.00 |
| Unknown command result | Discard successful POST response, then recover using identical original key/preparation/revision/digest/reason after session stop and tax suspension; same invoice, one stock/cash issue and one receipt |
| Receipt failure/read-back | An unauthenticated follow-up GET fails without undoing the sale; authorized retry returns frozen receipt; subsequent merchant rename changes neither receipt nor digest |
| Fresh gates | Reclassification on any covered branch to APPLICABLE blocks both old-preparation posting and new preparation; no sale/stock/cash writes |
| Current security | Missing CSRF, another selected branch, another operator and revoked posting grant cannot borrow original-command recovery; no additional posting |

The discarded-response test models a lost acknowledgement at the HTTP caller boundary; it does not claim a real packet-loss proxy or physical-network fault. Existing frontend tests cover journal persistence, unknown outcomes and read-only receipt retry. This suite is in-process HTTP acceptance, not a real browser DOM, scanner, printer, fiscal certification, load test or pilot approval.

Latest automated verification (12 December): 45 controlled-counter/inherited workflow checks plus 51 PostgreSQL cash-sale checks and 4 controller checks passed, zero failures/errors/skips, with Maven verify/package successful. This result applies to the isolated in-process HTTP boundary above. See implementation status and `.tools/cash-counter-acceptance-verify.log` for evidence.

## Repeatable execution

From the repository root with Java 25, Maven and Docker available:

```powershell
$mockitoAgent = Join-Path $env:USERPROFILE '.m2\repository\org\mockito\mockito-core\5.23.0\mockito-core-5.23.0.jar'
mvn -pl backend verify '-Dtest=CashSaleControllerTest' '-Dit.test=PostgreSqlCashCounterAcceptanceIT,PostgreSqlCashSaleIT' "-DargLine=-javaagent:$mockitoAgent"
```

Use the installed project Java 25 toolchain as described by the repository setup if it is not already JAVA_HOME. Maven's Surefire/Failsafe reports under backend/target record individual cases and actual failure/skip counts. The implementation status records the latest actual run. A failed test is not permission to loosen a source, CSRF, membership, owner or compliance gate.

## Remaining physical/browser acceptance

Use a separately approved isolated environment and explicitly assigned operator/reviewer grants. Configure sources through their installed owners; never copy fixture SQL/grants into a merchant database. Record the operator, environment, browser/device versions, business/branch and source IDs, approval references, exact command identity and resulting invoice/digest. Do not record cookies, passwords or CSRF tokens in evidence.

1. Open `/app/pos`, read current access, select the configured register and count an explicit opening float. Confirm another operator/STOPPED drawer cannot prepare sales.
2. Resolve the configured base-unit SKU/barcode, select SELLABLE stock, enter exact quantity/received cash and review server totals. Confirm alternate-unit and unresolved/blocked sources stay blocked. Preparation must not move stock or money.
3. Post once; record the invoice/reference and stored receipt. Compare frozen item/issuer, date/timezone, net/tax/gross, received/change and digest with the server read-back. Reconcile approved receipt remainders, stock/cost and applied drawer money through authorized owners.
4. With controlled fault tooling, lose the acknowledgement without deleting sessionStorage or changing payload/key. Reload the same tab and recover the original command. Do not collect cash again or create another preparation to resolve uncertainty. A receipt fetch/print failure must retry its read/job, never repost the sale.
5. Record actual scanner/printer behavior separately. Until the hardware/job owners and their acceptance exist, do not claim a print or persistent scanner-event handoff passed. Complete the remaining applicable C2/pilot gates before C3/production enablement.

## Headed browser harness and actual run

The [12 December physical Chrome evidence](physical-counter-evidence-2026-12-12.md) records the actual headed journey and reconciliation. CashBrowserAcceptanceHarness is test-only, excluded by its name from ordinary Test/IT discovery, and requires POS_BROWSER_ACCEPTANCE=isolated plus explicit `-Dit.test=CashBrowserAcceptanceHarness#holdForPhysicalBrowser`. Its Spring test configuration, fixtures and fault filter are absent from production packaging.

For another isolated run, reserve free loopback ports 8080/5173, provide POS_BROWSER_ACCEPTANCE_DIRECTORY as a new evidence directory, POS_BROWSER_ACCEPTANCE_PFX as the HTTPS PKCS12 URI, and POS_BROWSER_ACCEPTANCE_TLS_PASSWORD through the process environment. Use an approved local certificate; any browser certificate interstitial requires manual handling. Start the selected Maven test with the same Java/Mockito agent setup above, and start Vite with POS_DEV_TLS_PFX/POS_DEV_TLS_PASSWORD pointing to that certificate. Never start the merchant/demo launcher or copy grants into its database for this test.

After owner setup, manifest.json gives synthetic operator/source references. The fixture's public test-only credential is defined in its test source; it is not a merchant credential. The harness waits up to 45 minutes. File markers inside the fresh evidence directory arm one-shot `fault-post.once` (replace a committed 201 acknowledgement with 503), `fault-receipt.once` (replace one authorized stored receipt GET with 503), and `freeze.once` (stop the committed source's session and independently suspend tax, recording freeze.done). These are local file controls, not application endpoints, grants or domain bypasses. They never turn a rejected backend operation into success. After all UI observations, create finish to require exact stock/cost/cash/receipt reconciliation and record result.json; only then does the test pass and dispose its database. Closing/timing out without reconciliation is not a pass. Stop only the frontend process owned by that run, retaining evidence files.

## Remaining-negative mode and Edge evidence

The [Edge/physical negative evidence](edge-negative-evidence-2026-12-12.md) records actual execution and limits. In a **fresh** acceptance directory, POS_BROWSER_ACCEPTANCE_NEGATIVES=required adds the explicitly priced factor-one alternate unit/base UPC fixture and the independently granted second operator. negative-manifest.json supplies those test-only references. Before any successful posting, withdraw-stock.once invokes real terminal suitability withdrawal; restore-stock.once creates a new independently approved review. applicable.once independently replaces classification on the other declared branch with APPLICABLE; restore-compliance.once explicitly withdraws it, independently approves a new NOT_APPLICABLE source and issues CURRENT candidate-bound decisions. Each transition asserts zero invoices and writes its .done marker. Record actually observed browser negative results in negative-ui-observations.json, not a fabricated pass. Final reconciliation requires those control/observation files, the normal lost-ack/receipt fault evidence and exact one-sale conservation. These controls remain test-only; they are not public application endpoints or exceptions to trading gates.
