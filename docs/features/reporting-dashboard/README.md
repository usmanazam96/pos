# Reporting dashboard

> **Core-first delivery priority (8 December 2026):** C3 cash/sales, C4/C5 stock/party reconciliation, C6 operational reports; P1 rich dashboards. See the [approved execution roadmap](../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

## Scope and workflows

Deliver a read-only operational dashboard for a generic Pakistan POS in PKR, starting with daily sales/tenders/returns, then inventory and branch comparison, then accounting and HR aggregates where upstream modules exist. Do not invent metrics from unavailable modules. Users choose business-date range, authorized branches, register and optional category/product filters; dashboard cards drill into permission-checked source records. CSV exports use the same filters, definitions and security as the screen. Display last-refresh time and source completeness; a stale or partial view must never masquerade as final financials.

## Entities and fields

- `ReportQuery`: reportType, businessDateFrom/To, branchIds, timezone, registerId, product/category filters, groupBy, requesterId; `ReportSnapshot`: sourceWatermark, generatedAt, branchId, businessDate, metricVersion, completenessStatus, sourceCount; `ExportJob`: id, requesterId, reportType, filters, permissionScopeHash, status, createdAt/expiresAt, resultUri, failureReason.
- Core measures: gross sales (pre-discount, excluding tax), discounts, net sales (after discount, before tax, net of returns), tax collected, refunds, tender totals by method, transaction count, average basket (net sales / eligible completed sales), cash expected/variance and top SKUs. Optional measures: stock on hand/in transit/low-stock, expense totals, payable/receivable aging, payroll total and approved attendance counts. Each measure includes PKR/unit, source statuses and denominator definitions in the UI/API metadata.

## Business rules and permissions

- Stock reporting uses [shared availability definitions](../availability-replenishment/README.md): physical, eligible, committed, available and projected quantities are distinct and show branch/unit/freshness. Add [supplier coverage and split-demand](../supplier-sourcing/README.md) views and [batch/receipt traceability](../batch-traceability/README.md), expiry/recall and quality-segment reports. Phase 1 margin uses inventory cost snapshots; missing/provisional costs prevent a final profit claim. Full GL/HR reports stay unavailable until their upstream modules and reconciliation are enabled. Supplier cost and customer evidence exports require their own permissions.
- Count finalized sales once by stable source ID; exclude draft/voided documents. Returns count as negative sales and tax on their effective business date, with drill-through to original receipt; refunds appear in the tender/refund view, not as another revenue reversal. Keep gross/discount/tax/return components available for audit. Do not sum individual branch averages to produce a consolidated average.
- Use each branch's configured timezone and business-day cutoff; group by branch-local business date, not server UTC. For cross-branch day comparisons label date semantics clearly. Monetary calculations use decimal PKR to two places; calculate ratios from underlying totals before display rounding. Rebuild projections deterministically after replay and expose source watermark/lag.
- User-access scopes apply to every query, drill-through, cached result and export download. Managers see assigned branch operations, accounting roles see finance measures only for granted branches, HR/payroll aggregates require explicit HR permission, and employee-level salary is never part of general dashboards. Export jobs recheck permissions at download time; signed URLs expire and audit export access.

## Edge cases and integrations

- Handle no sales (zero totals, undefined average shown as N/A), delayed offline sync, duplicated events, backdated return, mid-period tax/price changes, partial tender/refund, branch transfer stock, closed branch and empty/partial upstream module. Mark financial cards provisional until all sources reconcile; distinguish zero from missing data. Pagination and bounded date ranges prevent unbounded exports.
- Consume finalized POS sales/returns/payments, stock snapshots/transfers, posted accounting entries and approved HR aggregates using versioned event IDs or consistent source queries. Reconcile dashboard sales totals with POS close and accounting revenue after explicitly documented timing/tax differences; failures are visible with retry and backfill tooling, not silent gaps.

## Review contract alignment

- [Backend completion](../../design/features/reporting-dashboard/README.md#review-contract-completion) and [business reads](../../design/contracts/business-reads.md#reporting-dashboard) define report-type/filter/grouping/field catalogs and concrete sales/tender/stock/sourcing/lot/finance/HR schemas. Rows, cards and exports pin metric/schema version, snapshot, generation and source watermarks; freshness can mark old results superseded but cannot silently change them.
- Unknown, unavailable, cost-incomplete and privacy-suppressed data differ from complete zero. Suppression applies to complementary totals, drill-through and CSV; downloads reauthorize current grants. [Pricing/promotions](../pricing-promotions/README.md), [fulfillment](../sales-order-fulfillment/README.md) and [settlement](../payment-settlement/README.md) supply distinct captured facts, not duplicate revenue.

## Acceptance criteria

- Freeze net720/tax72, then ingest a late return/rebuild: pinned page/export totals remain stable with a superseded freshness label until explicit new query. A revoked payroll grant blocks the old snapshot and ready CSV, including aggregate subtraction/drill-through paths.

- For a period containing a mixed-tender sale, partial return and retry of both events, gross/discount/net/tax and tender/refund cards match unique finalized documents and drill through correctly.
- A branch manager cannot include or download another branch's data by changing filters, cached keys or export URL; an authorized organization viewer sees correct consolidated totals and weighted average basket.
- A sale near midnight appears on the correct configured branch business date; delayed sync updates the watermark and provisional indicator without duplicating totals.
- Empty periods show zero and N/A appropriately; unavailable HR/accounting feeds show unavailable, not zero; screen and CSV totals agree for identical filters and metric version.