# Reporting dashboard — backend implementation design

> **Core-first delivery priority (8 December 2026):** C3 cash/sales, C4/C5 stock/party reconciliation, C6 operational reports; P1 rich dashboards. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../features/reporting-dashboard/README.md) · [Shared architecture](../../architecture.md)

## Review contract completion

[Business reads](../../contracts/business-reads.md#reporting-dashboard) defines the proposed report catalog, allowed filters/groupings/columns/export fields, concrete per-report rows, snapshot directory/freshness and export discovery. Existing `POST /reports/queries`, `POST /reports/drill-through`, snapshot GET and export routes remain compatible; no assertion of deployed endpoints. Additive `rowSchemaVersion,generation,expiresAt,superseded,suppression` makes paging and caches explicit without replacing existing fields.

- `GET /reports/catalog` returns permission-filtered `ReportSchema` entries and actual bounded date/row/byte limits. Sales, tenders, inventory, supplier coverage/demand, lot quality, AR/AP, account balances and HR aggregates use the explicit registry schemas; report type/grouping/field combinations outside that catalog fail422. Optional feeds stay unavailable until enabled and reconciled.
- Each query freezes source watermarks, metric version and opaque generation. `GET /reports/snapshots/{id}/freshness` compares original versus latest available watermarks and marks supersession; it does not mutate old row values. Pages/CSV use the original snapshot until expiry. Complete-zero, unavailable, missing-cost and privacy-suppressed values are distinct, with per-card reasons and null for unknown/suppressed values.
- Existing drill-through fields remain authoritative; optional token binds snapshot/metric/group/epoch but grants nothing. `sourceLink` is a structured allowlisted internal route name/params, never arbitrary URL/JavaScript. Source owner permission and field mask are rechecked, including when a report total was visible.
- Export validates requested field catalog, purpose and exact snapshot/query match; suppress small groups and complementary totals before rows, drill-through and CSV so subtraction cannot recover hidden pay. Reauthorization at worker start/chunks/publication/download prevents a completed job leaking revoked branches.
- For lost creation IDs, register `reporting.export` against frozen snapshot/version and `reporting.rebuild` against a durable repair request. Add `POST /reports/rebuild-requests {feeds,branchIds,from,to,reason}` → `{id,version,state:DRAFT}` and `GET /reports/rebuild-requests/{id}` → versioned request/result refs; existing rebuild command accepts additive `requestId,expectedVersion`. Query-based export first creates the existing query snapshot, then registers; old direct-query export remains compatible for existing integrations. Follow [operations](../../contracts/operation-recovery.md), `Operation-Id` and registered `commandKey` as `Idempotency-Key`; private object publication/job result is durable, never inferred from a browser download callback.

Requirements alignment: read-only metrics retain owner semantics. [Pricing/promotions](../pricing-promotions/README.md) contributes captured discounts, [sales order fulfillment](../sales-order-fulfillment/README.md) contributes finalized fulfillment facts rather than held-cart sales, and [payment settlement](../payment-settlement/README.md) contributes clearing/fee facts rather than duplicate revenue. Acceptance: freeze net720/tax72 from the documented sale/return example, then ingest a late return and rebuild; old snapshot pages/export still agree, freshness says superseded, and an explicit new query changes the total. Revoking payroll permission blocks both saved-snapshot rows and an already-ready export.

## Ownership and Java components
- Runtime follows the shared architecture baseline for Java and Spring versions; Spring Boot modular monolith, PostgreSQL and Flyway; package/module `com.pos.reporting` owns read-only projections, metric definitions, queries and exports.
- POS, inventory, credit, purchasing, accounting and HR remain authoritative; reporting cannot finalize sales, allocate balances, recost stock or correct journals.
- `api.DashboardController`, `ReportController`, `ExportController` call `application.ReportQueryService`, `MetricDefinitionService`, `ProjectionService`, `ExportService`, `ReconciliationService`, `ProjectionRebuildService`.
- `domain.ReportQuery`, `MetricDefinition`, `Completeness`, `SourceWatermark` define meaning; `infrastructure.jdbc` owns projections and `infrastructure.storage` owns private export objects.
- Query adapters call published source application read interfaces for drill-through or consistent cutoff reads; never cross-module table writes or ad hoc salary joins.
- Phase 1 enables sales/tenders/returns, then inventory/branch comparisons. Accounting and HR measures remain UNAVAILABLE until their modules, feeds and required reconciliation are enabled.
- Supplier coverage/split demand, batch/receipt traceability, quality segments and expiry/recall reports consume owner-module definitions without inventing operational state.

## Persistence and indexes
- UUID IDs and `tenant_id` on every projection/job/checkpoint/audit; tenant-qualified FKs and `(tenant_id,id)` uniqueness prevent cross-tenant fact attribution.
- Branch facts require `branch_id`; consolidated jobs explicitly store allowed branch IDs and never use null branch as unrestricted scope.
- Money `NUMERIC(19,2)`, quantities `NUMERIC(20,6)`, unit prices/costs/ratios before display rounding `NUMERIC(24,8)`; sums use decimal arithmetic and overflow checks.
- `report_metric(id,code,version,unit,formula,source_statuses,required_permission,denominator_rule,required_feeds,enabled)` has unique tenant/code/version and immutable published versions.
- `sales_fact(id,source_document_id,source_line_id,kind,source_version,branch_id,register_id,business_date,occurred_at,sku_id,category_id,gross_pkr,discount_pkr,tax_pkr,qty,cost_pkr,cost_status,original_sale_id)` stores finalized line contributions.
- Unique `(tenant_id,source_document_id,source_line_id,kind)` prevents duplicate sale/return contributions; append-only versions or atomic replacement preserve deterministic correction handling.
- `sale_document_fact(id,source_document_id,branch_id,business_date,kind,eligible_sale_count,source_version)` counts one eligible sale regardless of line/tender count.
- `tender_fact(id,source_payment_id,source_document_id,branch_id,register_id,business_date,method,direction,amount_pkr,source_version)` is unique tenant/source payment/posting kind.
- `inventory_snapshot_fact(id,branch_id,location_id,sku_id,lot_id,quality_state,business_date,as_of,physical_qty,eligible_qty,committed_qty,available_qty,projected_qty,in_transit_qty,unit,source_version)` preserves owner-provided definitions.
- Snapshot identity includes source snapshot/location/SKU/lot/quality; timestamps/versions identify replacement, so stock is never summed across historical snapshots.
- `daily_sales_projection(id,branch_id,business_date,register_key,dimension_key,metric_version,gross_pkr,discount_pkr,return_gross_pkr,return_discount_pkr,net_pkr,tax_pkr,sale_count,source_count,generation)` is unique on full group key.
- Nonnull dimension sentinel keys represent ALL explicitly; do not rely on SQL null uniqueness to prevent duplicated aggregate rows.
- `financial_projection(id,branch_id,business_date,source_type,source_id,account_id,amount_pkr,generation)` reflects posted accounting/AR/AP facts without creating a second operational balance ledger.
- `hr_aggregate_fact(id,branch_id,period_start,period_end,metric_code,value,source_version)` contains only approved/locked authorized aggregate values; no national ID, bank details or employee-level salary.
- `projection_checkpoint(id,feed,partition_key,last_sequence,last_event_id,source_watermark,processed_at,gap_state,generation)` is unique tenant/feed/partition/generation.
- `report_snapshot(id,query_hash,branch_scope_hash,metric_version,generation,source_watermarks,generated_at,completeness,source_count,reconciliation_status)` identifies reproducible screen/export results.
- `export_job(id,requester_id,report_type,filters_json,field_mask,permission_scope_hash,authorization_epoch,metric_version,snapshot_id,status,created_at,expires_at,object_ref,failure_code,version)` persists bounded work.
- `report_reconciliation(id,branch_id,business_date,metric_version,pos_total_pkr,report_total_pkr,gl_total_pkr,timing_difference_pkr,tax_difference_pkr,cost_status,status,evidence_refs)` records explicit variances.
- `projection_rebuild(id,requested_by,feed_scope,from_date,to_date,target_generation,status,source_watermarks,last_cursor,error_code)` supports resumable shadow rebuilds.
- Index facts `(tenant_id,branch_id,business_date,source_document_id)`, inventory `(tenant_id,branch_id,sku_id,as_of)`, jobs `(tenant_id,status,created_at)` and exports by requester/expiry.
- Inbox unique `(tenant_id,consumer,event_id,generation)` supports isolated rebuild dedupe; unique source fact keys still protect against semantically duplicate events with different IDs.

## Metric definitions and date semantics
- Gross sales = finalized sale-line quantity × captured pre-discount unit price, excluding tax, summed using source rounded line amounts; drafts/voided documents contribute nothing.
- `saleDiscountPkr` and `returnDiscountPkr` are separate positive components; net discount = sale discount − returned discount.
- `returnGrossPkr` is positive pre-discount returned value, so net sales = sale gross − sale discount − return gross + return discount.
- Tax collected = finalized sale tax − return tax; source snapshot rates/jurisdiction are retained, not recalculated using current tax rules.
- Return contributes on its own effective branch business date and links original receipt; a later cash refund changes tender/refund measures, never reduces revenue a second time.
- Tender totals group signed accepted payment/refund facts by method; credit collection cash is collection inflow, not another sale, and on-account invoice amount is not cash tender.
- Transaction count = unique finalized sale documents eligible for basket metric in selected dates; returns, payments, draft/voided and standalone collections are excluded.
- Average basket = period net sales / eligible sale count, computed from totals; zero denominator yields null/N/A, even when period includes returns from earlier sales.
- Label average as period net-sales-per-completed-sale: it may be negative when historic returns dominate. Consolidation divides summed net by summed counts, never sums branch averages.
- Cash expected/counted/variance comes from POS session/movement ownership; show session status and business date, not an estimate reconstructed from sales alone.
- Top SKUs use net units/net sales with explicit ranking measure; category membership is source snapshot category unless query requests a separately labeled current-category view.
- Inventory physical, eligible, committed, available and projected are distinct inventory-supplied quantities by branch/unit/freshness; no reporting-side availability formula substitutes for inventory rules.
- Point-in-time inventory selects latest complete owner snapshot at/before cutoff per stock dimension; on-hand excludes separately represented transit and cannot be added across days.
- Lot/quality/expiry/recall views retain batch and receipt lineage. Supplier coverage and split demand retain authorized cost/evidence fields and owner source IDs.
- Phase-1 margin = net sales minus finalized inventory cost snapshots with linked return cost reversals; any provisional/missing cost marks margin provisional or unavailable, never zero-cost final profit.
- Full GL results require enabled accounting and reconciled source completeness; HR aggregates require approved/locked source states and explicit HR/payroll permissions.
- Business dates are source-assigned using branch zone/cutoff at event time. Query timezone controls display only; it must not rebucket finalized receipts using current server UTC.
- Multi-branch date comparison means each selected branch's local business-date range; response labels that semantics and includes zone/cutoff versions where needed.
- No events with a confirmed complete source interval means zero; unknown feed, unresolved gap or disabled module means partial/missing/unavailable, not zero.

## REST request/response contracts
- Prefix `/api/v1`; tenant is derived from verified authentication. Branch filters are intersected only for server-selected defaults; explicitly requested unauthorized branches return 403, not silent partial results.
- `GET /reports/definitions` → `{items:[code,version,unit,formula,sourceStatuses,denominatorRule,requiredFeeds,availability]}` filtered by measure permissions.
- `POST /reports/queries` takes `{reportType,businessDateFrom,businessDateTo,branchIds,registerId?,skuIds?,categoryIds?,groupBy,timezone?,metricVersion?,cursor?,limit?}`.
- Query response 200 `{snapshotId,rows,cards,totals,definitions,metricVersion,generatedAt,sourceWatermarks,lagSeconds,completeness,missingFeeds,sourceCount,dateSemantics,nextCursor}`.
- Each card includes `{code,value,unit,denominator?,status,sourceCount,drillThroughToken?}`; money/quantity are decimal strings and undefined ratios are null, not formatted fake zeros.
- `GET /reports/snapshots/{id}` returns the same permitted snapshot contract or 410 expired; current permission loss returns 403/404, not cached data.
- `POST /reports/drill-through` takes `{snapshotId,metricCode,groupKey,cursor?}` → `{sourceRecords:[sourceType,sourceId,businessDate,amountPkr,sourceLink],nextCursor}` with owner-module permission checks.
- `POST /reports/exports` takes `{snapshotId?,query?,format:CSV,fields,purpose}` → 202 `{jobId,status:QUEUED,expiresAt}`; canonical query hash must match when snapshot and query coexist.
- `GET /reports/exports/{id}` → `{status,createdAt,expiresAt,rowCount?,failureCode?,downloadPath?}`; never exposes an object-store URL granting unrevocable bearer access.
- `GET /reports/exports/{id}/download` authorizes current scope/fields and streams file or issues a one-use gateway token; 410 expired, 409 not ready, 403 revoked.
- `POST /reports/exports/{id}/cancel` takes `{reason?}` → `{status:CANCELLED}`; worker checks cancellation between chunks and before publishing.
- `GET /reports/reconciliations?branchIds=&from=&to=` → `{items:[businessDate,posTotalPkr,reportTotalPkr,glTotalPkr,differences,status,evidenceRefs],nextCursor}` for finance-authorized scope.
- `POST /reports/rebuilds` takes `{feeds,branchIds,from,to,reason}` → 202 `{jobId,targetGeneration,status}`; `GET /reports/rebuilds/{id}` returns progress/errors without source private payloads.
- Export/cancel/rebuild commands use `Idempotency-Key` unique tenant + operation + key with request hash; mismatched retry is 409 `IDEMPOTENCY_CONFLICT`.
- Read-only queries need no `If-Match`; editable draft metric definitions, if administered through APIs, require versioned `If-Match` and cannot change a published metric version in place.
- Errors `{code,message,correlationId,fieldErrors?}` use 400 invalid filters/cursor, 401/403 auth, 404 hidden source, 422 unsupported measure/range/grouping and 429 concurrency/rate limits.
- Default date bound is 31 days for dashboard and 366 for authorized export, configurable with hard limits; cursor binds tenant/filter/scope/metric/generation and stable sort keys.

## Projection transactions, ordering and recovery
- Operational source transactions own sale/stock/reservation/AR and receipt/stock writes in one DB transaction via application interfaces; reporting is never in their critical path and never `REQUIRES_NEW` inside them.
- Source outbox envelope is `eventId,tenantId,branchId,aggregateId,aggregateVersion,occurredAt,schemaVersion,correlationId`; versioned payload carries effective business date and stable economic/source IDs.
- Consume finalized POS sale/return/payment, inventory stock/transfer/cost, purchasing sourcing/AP, credit AR/collection, accounting posted journal and approved HR aggregate events.
- Consumer transaction inserts inbox, validates schema/scope/source identity, applies fact delta plus aggregate delta and advances checkpoint atomically; crash before commit leaves all unapplied.
- Aggregate versions and unique source keys reject duplicate/stale contributions. Out-of-order dependent return/cost facts wait or fetch authoritative source state, not assume missing originals have zero value.
- Feed ordering uses source partition sequence/watermark, not UUID or occurredAt; gaps block completeness for affected partitions until backfill/reconciliation resolves them.
- Reversals create signed compensating facts linked to original source; valid superseding snapshots subtract old contribution and add new atomically, with history retained for reproducibility.
- Delayed offline sale/return updates its effective historical date projection; advance receipt/processing watermark separately and mark affected cached snapshots superseded, not silently final.
- Completeness states `UNAVAILABLE`, `PARTIAL`, `PROVISIONAL`, `COMPLETE`; compute per metric/feed/scope, not one misleading dashboard-wide green flag.
- Financial COMPLETE additionally requires source reconciliation/cost completeness at declared watermarks; event queue caught up alone is insufficient evidence.
- Query uses repeatable-read projection snapshot and pinned generation/metric version; return per-feed watermarks rather than implying atomic consistency across asynchronous modules.
- Reconciliation compares POS closes/document sums to report facts and GL revenue with separately itemized tax, return-date, cutover and posting-lag differences; unexplained drift remains visible.
- Rebuild state `QUEUED → RUNNING → VERIFYING → PUBLISHED | FAILED`; backfill into shadow generation using stable source cutoff plus replay tail, validate totals/gaps, then atomically switch generation pointer.
- Readers/exports pinned to old generation continue consistently until retention expiry; rebuild does not truncate live projections or reset production inbox.
- Dead-letter schema/conflicting-source events retain redacted diagnostic/source IDs; authorized replay uses original identity and does not manufacture new sales.

## Export, permission and privacy lifecycle
- Export `QUEUED → RUNNING → READY | FAILED | CANCELLED`, then `EXPIRED`; checkpoint source cursor, snapshot and row count so restart resumes or deterministically regenerates one private object.
- Screen and CSV share query planner/metric definitions/snapshot. CSV metadata includes filters, branch-date semantics, PKR/unit, metric version, watermarks, completeness and generation time.
- Stream bounded chunks, neutralize spreadsheet formula injection in user-controlled cells, encode Unicode consistently and enforce row/size limits with explicit failure rather than silent truncation.
- Cache key includes tenant, permitted branch set, field mask, authorization epoch, report/filter/metric version and projection generation; cached result still requires live authorization.
- Branch managers see operations only; finance metrics require scoped finance-read, supplier costs/evidence have separate permissions, and HR aggregate access never follows from generic dashboard access.
- Salary aggregates require explicit payroll permission, approved aggregation granularity and configured small-group suppression; general dashboard drill-through never reveals employee-level pay.
- Customer evidence/contact exports require customer-specific sensitive/export grants; source drill-through independently authorizes AR/supplier/HR details, even if the card was visible.
- Jobs execute under restricted service identities plus requester's current scope; loss of any requested permission fails/cancels export rather than quietly widening or relabeling it.
- Recheck permissions at download gateway; short-lived signed tokens are necessary but insufficient for revocation, and object references remain private.
- Audit query/export/download/repair actor, scope hash, metric version, purpose and outcome without salary/contact values; expiry jobs remove only generated objects under retention policy.

## Concrete implementation tests
- Sale gross 1,000, discount 100, tax 90; partial return gross 200, discount 20, tax 18 yields net 720 and tax 72. Refund 198 affects tender/refund only; retry all events without changing totals.
- One mixed-tender three-line sale counts once; consolidate branch nets 100/900 with counts 1/3 to average 250, not the sum/mean of branch averages.
- Empty complete period returns zero/N/A; disabled HR, missing inventory cost and event gap return unavailable/provisional/partial respectively, never fake zero profit.
- Midnight/cutoff, DST and delayed offline return land on source business dates; backfill updates historical projection and watermark without duplicate source facts.
- Transfer dispatch 10/receipt 8 plus damage must reconcile on-hand/transit/quality without double-counting; inventory totals select one snapshot per stock dimension.
- Crash consumer between inbox/fact/checkpoint, deliver versions out of order and rebuild while export runs; assert deterministic single contribution and generation-consistent output.
- Screen and CSV from same snapshot match totals, dates, metric version and source counts; test Unicode and spreadsheet-formula cells plus pagination with concurrent ingestion.
- Forge branch filters/cursor/cache keys/export token, revoke requester during export and attempt payroll drill-through as manager: deny every unauthorized field/path.
- Reconciliation exposes tax/timing/cutover differences and unresolved GL/cost gaps; repairing one source does not falsely mark unrelated incomplete feeds final.
