# Reporting dashboard — frontend design

> **Core-first delivery priority (8 December 2026):** C3 cash/sales, C4/C5 stock/party reconciliation, C6 operational reports; P1 rich dashboards. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md) · [Requirements](../../../../features/reporting-dashboard/README.md) · [Backend contract](../../../features/reporting-dashboard/README.md)

## Boundary and baseline
- Proposed read-only screens consume documented report contracts; reporting cannot finalize sales, settle accounts, change stock or repair journals.
- Inherit React/strict TypeScript/Vite SPA, React Router, TanStack Query, React Hook Form/Zod, MUI RTL and i18next; server decimal-string measures and definitions are authoritative.
- Phase 1 enables sales/tenders/returns then inventory/branch comparisons; GL and HR cards require enabled, reconciled upstream feeds and explicit field permissions.
- Use the proposed [browser cookie/CSRF contract](../../../contracts/browser-session.md); no localStorage tokens, offline command queue or automatic mutation retries, and no assertion of implemented transport.

## Routes and visual hierarchy
- `/app/b/:branchId/reports/dashboard` opens `BranchDashboard`; `/app/reports/dashboard` is explicitly authorized multi-branch comparison/consolidation, not an all-branches default.
- `/app/b/:branchId/reports/:reportType` and `/app/reports/:reportType` use `ReportExplorer` for scoped or consolidated detail with stable cursor pagination.
- `/app/reports/exports/:jobId` uses `ExportJobPanel`; job ownership/scope is authorized server-side even though the route is organization-level.
- `/app/reports/rebuilds/:jobId` is a restricted operational repair view, separate from ordinary reporting navigation and with no source-data edit control.
- `ReportFilterBar` contains branch-local business-date range, authorized branches/register, category/SKU, grouping and explicit Apply/Reset actions.
- `MetricCard` shows value/unit, source count, definition/denominator link, per-card completeness and permitted drill-through; never a green dashboard-wide Final badge over partial feeds.
- `FreshnessStrip` displays generated-at, per-feed watermark/lag, missing feeds, date semantics and snapshot/metric version; refresh replaces a view only after a complete response.
- `MetricDefinitionDrawer` explains included source states and denominator; `SourceDrillThrough` retains original business date and source links behind owner permission checks.
- Desktop prioritizes sales/net/tax, tender/refund, then stock/optional finance cards; mobile uses an ordered single-column card list with accessible tabular alternatives to charts.

## Metrics, filters and interpretation
- Filters use branch-local business dates from source snapshots; display timezone affects presentation only and cannot rebucket historical finalized receipts.
- Multi-branch date range means each branch's local business dates, with zone/cutoff semantics labeled rather than pretending all branches share server UTC boundaries.
- Gross excludes tax; net sales equals sale gross minus sale discount minus return gross plus returned discount; tax is sale tax minus returned tax.
- Returns contribute on their own effective date and link original receipts; later cash refund affects tender/refund measures, not a second revenue reduction.
- Completed sale count is one per sale, not per line/tender; credit collections are collection inflows, not new sales, and on-account amounts are not cash tender.
- Average basket is period net sales divided by eligible completed-sale count; zero denominator is N/A and a return-heavy period may legitimately be negative.
- Consolidated average uses summed net and summed count, never summed or averaged branch averages; display server result and its denominator.
- Stock cards distinguish physical, eligible, committed, available, projected and in-transit with units/freshness; use one owner snapshot per dimension rather than summing on-hand across days.
- Held carts do not reserve stock; online-order reservations are owner commitments. Reporting never derives available stock from generic order/hold counts.
- Margin uses inventory-owned finalized cost/return snapshots; missing or provisional cost prevents final profit, and complete queue consumption alone does not prove reconciliation.
- Supplier coverage, split demand, receipt/lot lineage, expiry/recall and quality views preserve owner definitions; restricted cost/customer evidence fields require their own permissions.
- Default documented bounds are 31 dashboard days and 366 export days, configurable with hard limits; invalid range/grouping never triggers an unbounded fallback query.

## Interaction and lifecycle
- Apply filters requests a fresh snapshot and resets cursor; preserve unsaved filter edits separately from the visible snapshot so exports cannot accidentally use different filters.
- Drill-through pins snapshot, metric and group; opening a source rechecks owner permission and does not grant customer/HR detail because a total was visible.
- Completeness states `UNAVAILABLE`, `PARTIAL`, `PROVISIONAL`, `COMPLETE` appear per metric with reasons; known complete empty periods show zero and N/A appropriately.
- Export confirms snapshot/query, allowed fields, CSV format, purpose and branch/date semantics; if both snapshot/query are supplied their canonical definitions must match.
- Export follows `QUEUED → RUNNING → READY | FAILED | CANCELLED → EXPIRED` as applicable; cancellation is explicit and Ready download still requires current scope.
- Rebuild follows `QUEUED → RUNNING → VERIFYING → PUBLISHED | FAILED`; current readers stay pinned to their generation instead of flickering to half-rebuilt totals.
- Reconciliation view itemizes tax, return-date, cutover, posting lag and unexplained differences; repairing one feed cannot mark unrelated missing sources complete.
- No financial or inventory action is available as an implicit dashboard correction; authorized repair requests specify feeds, branches, date bounds and reason only.

## API mapping
Every path below is relative to authoritative `/api/v1`; these are documented contracts, not assertions of deployment.
- `GET /reports/definitions` returns permission-filtered metric code/version/unit/formula/source/denominator/feed availability metadata.
- `POST /reports/queries` sends report type, date bounds, branches, register/SKU/category/group/timezone/version/cursor/limit → snapshot, cards, rows, totals and completeness evidence.
- `GET /reports/snapshots/{id}` reloads the same authorized snapshot or returns expired/forbidden; do not replace expired output with unlabeled newly calculated totals.
- `POST /reports/drill-through` sends snapshot/metric/group/cursor → authorized source records and next cursor.
- `POST /reports/exports` sends snapshot or query, CSV fields/purpose → queued job/expiry; it is a command, unlike the read-only report query POST.
- `GET /reports/exports/{id}` returns progress/row count/failure/download path; `GET /reports/exports/{id}/download` uses current authorization rather than a permanent blob URL.
- `POST /reports/exports/{id}/cancel` requests cancellation; stop polling after terminal status and keep cancellation outcome explicit.
- `GET /reports/reconciliations` sends authorized branches/dates → finance-scoped differences and evidence.
- `POST /reports/rebuilds` creates bounded repair job; `GET /reports/rebuilds/{id}` returns progress/redacted errors and target generation.

## Query state, concurrency and errors
- TanStack Query keys include authenticated scope/epoch, field mask, sorted branches, canonical filters, metric version, snapshot/generation and cursor; never share privileged result caches with ordinary managers.
- Classify query/drill-through POST as read-only retrieval; no `If-Match` is needed for reads, and no browser metric-edit API is assumed.
- Export/cancel/rebuild commands carry `Idempotency-Key` and never auto-retry; any future contracted draft definition edits would require `If-Match` and a new published metric version.
- Register export snapshot or rebuild-request revision via [operations](../../../contracts/operation-recovery.md) before dispatch; submit with `Operation-Id` and registered `commandKey`. Unknown creation rediscovers the job even without its response ID; do not mint a new job/key or blindly replay.
- Cancel stale filter requests and discard late responses from old scope; do not retain previous branch cards as placeholders while new unauthorized context loads.
- Initial skeletons differ from complete empty results; partial refresh failure can retain only the same authorized snapshot with a visible stale/error notice and its original timestamp.
- 400 invalid cursor resets pagination through explicit user action; 422 explains unsupported measure/range/grouping; 429 respects server delay without repeated export creation.
- 410 snapshot/export expiry offers a new explicitly requested query/export, 409 Not ready remains pending, and 403/revocation clears cached data and download affordances.
- Poll job status only while relevant, pause when hidden/offline and refresh on reconnect; historical late events change watermarks/superseded status without optimistic metric arithmetic.

## Permissions, privacy and inclusive design
- Branch managers receive operations; finance metrics, supplier costs, customer evidence and HR/payroll aggregates each require explicit scope/field grants.
- Employee-level pay never appears in general dashboard drill-through; payroll aggregates require approved granularity and configured small-group suppression, not only hiding names.
- Shell/menu prefetch must exclude restricted cost/payroll responses entirely; no sensitive data in logs, hidden chart series, print views or persisted query caches.
- Export generation and download recheck current grants; display row/size-limit failures, never silent truncation, and require Unicode-safe/formula-neutralized server CSV output.
- WCAG 2.2 AA target: chart data tables, meaningful headings/units, keyboard drill-through/filter controls, announced refresh status and text plus color for completeness.
- Mobile cards preserve denominators and warnings; chart pan/hover is not the only way to discover a value and sticky filters must not cover focused controls.
- Urdu RTL layout/localized definitions retain isolated LTR SKU, account/document references, date ranges, signed decimal values and PKR; CSV preserves Unicode content.

## Contract completion and remaining boundaries
- [Business reads](../../../contracts/business-reads.md#reporting-dashboard) defines `GET /reports/catalog`, concrete row schemas, filter/groupBy/export allowlists, runtime bounds, per-card freshness and suppression. Renderer chooses the returned row schema version, never guesses a shape from metric names.
- Snapshots now include opaque `generation`, expiry and supersession; `GET /reports/snapshots/{id}/freshness` reports newer availability without changing pinned rows. Clear cursor on an explicit new query, not during old CSV generation.
- Drill-through uses snapshot/metric/group; optional signed token binds those fields but grants no access. `sourceLink` is a structured installed internal route, never arbitrary URL. Suppressed values and complementary totals cannot be reconstructed through drill-through/export.
- [Backend additions](../../../features/reporting-dashboard/README.md#review-contract-completion) preserve existing query/export routes. Poll documented freshness/job reads; push transport and definition/configuration writes are not introduced. Deployment and upstream reconciliation remain verification gates.

## Acceptance scenarios
- After net720/tax72 snapshot, ingest a late return and rebuild: old pages/CSV retain their generation and totals, freshness marks superseded, and only explicit refresh selects the new snapshot. Revoked payroll access blocks stored snapshots and ready exports.
- Sale gross1000/discount100/tax90 and return gross200/discount20/tax18 show net720/tax72; refund198 changes tender only, and replay does not duplicate totals.
- Branch nets100/900 with counts1/3 consolidate to average250; empty complete range shows zero/N/A, disabled HR shows Unavailable and missing costs prevent final profit.
- Midnight/cutoff and delayed return remain on source business dates; refreshed watermark changes without duplicate documents or rebucketing by browser timezone.
- Screen/CSV pinned to one snapshot agree on totals, definitions, dates and source count through a concurrent rebuild; formula-like text is safely exported as data.
- Forged branch filters/cursor, revoked export and payroll drill-through by an ordinary manager fail; no sensitive residual series remain in browser caches.
- Dispatch10/receipt8/damage2 does not double-count stock/transit; keyboard/mobile/Urdu charts and completeness explanations remain available as readable tables.