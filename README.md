# POS-RND

11 December authoritative context: [reviewed branch jurisdiction/currency](docs/design/contracts/branch-context.md) now has immutable timezone-backed source capture, independent approval, review deadlines, withdrawal and fresh exact-match facts. Currency remains explicitly PKR/2 under the current ledger contract. Tax/compliance adapters and catalog activation remain fail-closed; context approval does not relink existing sources or confer trading authority. See implementation status for actual verification.



11 December compliance owner: [classification and independent review](docs/design/contracts/compliance-classification.md) now record explicit APPLICABLE/NOT_APPLICABLE decisions, review deadlines, immutable evidence, terminal withdrawal and advisory inspection. APPLICABLE still requires profile controls; both production tax/compliance readiness bindings deny. No catalog activation or trading authority is added. See implementation status for actual verification.



11 December applicability owner: [explicit product/branch tax assignments](docs/design/contracts/tax-assignments.md) now support immutable catalog/policy capture, independent approval, terminal withdrawal and live advisory inspection with atomic evidence/recovery. Both production readiness bindings still deny; full regulated profile controls and positive activation integration remain pending; authoritative branch context is now installed as linked above. Verification is recorded in implementation status.



11 December persisted owner: [generic tax policies](docs/design/contracts/tax-policies.md) now support immutable disabled/rate configuration, independent approval and terminal suspension with atomic evidence/original-key recovery. Explicit branch/product applicability is now installed as linked above; positive tax/compliance readiness bindings remain pending; configuration approval does not enable catalog trading. See current implementation status for actual verification.


11 December: protected activation-review snapshots and the [generic tax arithmetic foundation](docs/design/contracts/generic-tax-policy.md) are implemented. Explicit tax-disabled mode and distinct cash/card/online rates are supported in the domain model; source/independent approval/suspension are now provided by the persisted owner linked above, while applicability assignments and real readiness bindings remain pending. Activation stays gated.


Installed gated catalog lifecycle: [activation and active identifiers](docs/design/contracts/catalog-lifecycle.md) now provides atomic activation/reactivation/withdrawal, permanent reservation/publication/retirement and current identity resolution with immutable history. **Production activation remains blocked:** the real tax and compliance owners are not installed; both production bindings deny readiness. Positive transaction tests use test-only owner substitutes. This is not checkout, stock eligibility or C1 completion.


Installed operator integration: [opening-stock workspace](docs/design/contracts/opening-stock-workspace.md) at `/app/inventory` now exercises existing setup/source/review/post/read-back owners with permission gates, exact strings and original-key recovery. This is frontend integration, not a new backend stock or activation feature. Trading readiness remains pending.

Current C1 continuation: [approved opening-stock posting](docs/design/contracts/opening-stock-posting.md) adds immutable source-unique movements, exact balances, branch cost pools/events, catalog historical pins and an explicit cumulative opening ceiling. Quantity and valuation reads have separate permissions. Verification is recorded in implementation status; C1 still needs activation, identifier and trading-eligibility prerequisites; the opening operator workflow is now installed.

10 December increment: [opening source capture and independent review](docs/design/contracts/opening-stock-sources.md) adds immutable exact quantity/cost sources, independent review, scoped valuation reads and atomic command/evidence recovery. The formerly deferred source/review tests are now part of the posting verification batch; see current implementation status. Review is `APPROVED_PENDING_POSTING`; the separate posting command advances the source to `POSTED`. The opening operator workspace is now linked above. C1 remains incomplete.

Current app: authenticated catalog administration and draft pricing. See [completed and pending features](docs/implementation-status.md). POS checkout and purchasing remain pending. Opening stock posting is now installed as described above.

The first core backend increment now adds [branch timezone and inventory locations](docs/design/contracts/operational-branch-setup.md) with scoped permissions and atomic command/evidence recovery. The initial API prerequisites and posting continuation now have the operator integration linked above.

Development now follows the [core-first roadmap](docs/core-first-roadmap.md): core backend/business workflows and minimal usable screens first, optional enhancements next, polishing last. Next priority is operational catalog prerequisites and inventory/opening stock, followed by atomic cash checkout. [Project instructions](AGENTS.md) govern future continuation requests.

## Run the local demo on Windows

Prerequisites: Docker Desktop running with Linux containers, PowerShell 7 (`pwsh`), Node.js 24, Maven and Java 25. The launcher automatically uses the existing ignored `.tools/java25` JDK when present; otherwise set `JAVA_HOME` to your Java 25 JDK.

From the project folder:

```powershell
pwsh -File .\scripts\start-local-demo.ps1
```

The launcher builds the backend, installs frontend dependencies if missing, starts a dedicated PostgreSQL 17.6 database, runs Flyway, provisions a local demo login and starts both services. The frontend uses the TypeScript Vite configuration explicitly, so old generated configuration files cannot override HTTPS settings.

Open **[https://localhost:5173/app/sign-in](https://localhost:5173/app/sign-in)**. Accept the self-signed certificate warning for this localhost demo. Use the username and generated password printed by the launcher. Choose **Demo Shop**, optionally **Main Branch**, and open **Catalog**.

To display the saved login again:

```powershell
$demo = Get-Content .\.tools\local-demo\settings.json -Raw | ConvertFrom-Json
$demo.username
$demo.password
```

The demo account has the installed catalog, unit, history, barcode and draft-pricing capabilities. It is created only in the launcher's dedicated database, outside production migrations. No default account or permission bypass is added to the application.

## Try the latest feature

1. Open **Catalog → Master data** and choose **Manufacturers**.
2. Create a manufacturer with a code, legal name and display name; select it from the list.
3. In **Edit manufacturer names**, change a name, enter a **Name change reason**, and click **Save master names**.
4. Open its history, then choose **Review changes** to inspect the recorded before/after values, reason, timestamp and actor reference. Codes, status and linked products are preserved. Product history has the same review controls.
5. Choose **Brands** to create/select a brand and use **Edit brand name**.

The draft-product workspace also supports bilingual names, variants, unit/tracking setup, maintained search aliases and literal case-sensitive manufacturer part-number search. Enter a full part number or prefix in **Find draft products**, then explicitly open the desired matched variant. In **Variant setup**, open a variant and choose **Open descriptive details** to edit its manufacturer part number, supplied origin and storage notes with a reason. For **Pack hierarchy**, first save the units and direct factors (for example PACK=6 and CARTON=72 pieces), then open the hierarchy and enter CARTON → PACK count 12 and PACK → base-piece count 6. Save with a reason. It does not activate products or post unpacking/stock movements.

## Stop and restart

```powershell
pwsh -File .\scripts\stop-local-demo.ps1
pwsh -File .\scripts\start-local-demo.ps1
```

Stopping retains demo data and credentials. If the backend is already built and unchanged, start with `-SkipBuild` for a faster restart. The launcher runs a copy of the backend jar under `.tools/local-demo`, so subsequent Maven builds can replace their output on Windows. Running processes are tracked by PID and start time, so the stop script does not terminate a reused unrelated PID.

Local resources: UI `https://localhost:5173`, backend `https://127.0.0.1:8080`, PostgreSQL `127.0.0.1:55432`, container `pos-rnd-local-demo`, named data volume `pos-rnd-local-demo-data`. Services bind to loopback. Logs, generated certificate, credentials and process metadata live under ignored `.tools/local-demo/`. The launcher rejects occupied app ports and does not delete databases or volumes. Keep the settings file with its saved database; removing only credentials does not reset persisted database passwords.

If startup fails, inspect `build.log`, `backend.log`, `backend-error.log`, `frontend-error.log` or `seed.log` in that folder. Stop a partially started demo before rerunning. Docker must be available; missing Java 25 or occupied ports are reported explicitly.

## Automated checks

```powershell
npm --prefix frontend test
npm --prefix frontend run build
```

With Java 25 selected:

```powershell
mvn -pl backend test
mvn -pl backend verify -Dit.test=PostgreSqlCatalogWorkspaceIT
```

The second command also needs Docker and runs disposable PostgreSQL catalog integration tests. Backend regression tests are independent of the persistent demo database. Browser interaction testing is separate from automated component/API checks.
# pos
