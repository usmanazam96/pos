# Advisory analytics — frontend design

> **Core-first delivery priority (8 December 2026):** E2 after reliable audited operational history; no prerequisite for core posting. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../../features/ai-analytics/README.md) · [Backend](../../../features/ai-analytics/README.md) · [Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md)

## Scope and routes

Phase 3 advisory workspace: `/app/b/:branchId/analytics` for Forecasts and Anomalies; `/app/analytics/models` for separately authorized analyst training/evaluation/deployment. No prediction automatically changes stock, creates a PO, captures a payment or changes prices.

## Screen specification

| Screen | Required presentation | User action |
| --- | --- | --- |
| Forecast list | SKU, base unit, horizon, forecast quantity, interval where available, confidence, model version, data-as-of and expiry | Filter/page, open provenance, optionally hand off to reviewed planning. |
| Forecast detail | Dataset window, source watermarks, model/calendar versions, baseline and candidate metrics | Inspect evidence; no claim that fulfilled sales equals unconstrained demand. |
| Anomaly review | Source reference, reason codes, score, freshness and review state | Open authorized source, mark confirmed/dismissed/uncertain with reason. |
| Run configuration | Policy, authorized branches, through date, model type and seed | Start a reproducible run, never train with hidden global scope. |
| Run/evaluation | State, checksums, baseline/candidate metrics, coverage, quality gate, safe failure | Review before separate model approval and deployment. |
| Deployment | Purpose, branch, approved model/version, prior compatible model | Explicitly deploy or rollback with permission and reason. |

Components: `ForecastTable`, `UncertaintyBand`, `ProvenancePanel`, `MetricComparison`, `AnomalyReview`, `ModelRunStatus`. Always offer a labeled data table for charts. Don't plot missing metrics as zero or render unknown confidence as a precise percentage.

## API mapping

Under `/api/v1`: forecasts and provenance use `GET /analytics/forecasts` and `/{id}/provenance`; anomalies read via `GET /analytics/anomalies` and review via `POST /analytics/anomalies/{id}/feedback`. Model runs create/read via `/analytics/model-runs`; approvals use `/analytics/models/{id}/approvals`; deployments create and rollback via `/analytics/deployments`; policy updates use `PATCH /analytics/policies/{id}`.

[Platform reads](../../../contracts/platform-reads.md#analytics-registry-runs-and-advisory-planning-handoff) defines accepted list/detail `GET /analytics/policies`, `/analytics/models`, `/analytics/deployments` and their `/{id}` routes; `GET /analytics/model-runs` discovers jobs and `GET /analytics/forecasts/{id}` supplies fresh detail/version. Bind policy fields/ETag, model lineage/evaluation digest/metrics/approvals and deployment history without exposing training artifacts. These close design gaps, not runtime implementation claims. Use [read models](../../../contracts/read-models.md) and [pilot acceptance](../../../pilot-acceptance.md) for coverage and acceptance evidence.

“Create advisory planning draft” opens explicit review of forecast/version, supplier, location, needed-by, selected quantity/unit, freshness and reason. `POST /analytics/forecasts/{id}/planning-handoffs {supplierId,locationId,neededBy,selectedQuantity,reason,expectedForecastVersion}` requires ETag, operation headers and both forecast-read/plan-create permission; it returns `{handoffId,draftPlanId,draftRevision,state:DRAFT,advisoryOnly:true,warnings,operationId}`. List/detail `GET /analytics/planning-handoffs` and `/{id}` recovers provenance and the draft link. Expired/incomplete/ineligible evidence blocks creation. This is **advisory draft only**, delegated to [supplier planning](../supplier-order-planning/README.md); normal calculation, review and conversion remain mandatory. No demand, reservation, PO, transmission or payment is created by handoff, and no prediction activates [pricing/promotions](../pricing-promotions/README.md).

Authentication/step-up follows [browser session](../../../contracts/browser-session.md): opaque same-origin `Secure`, `HttpOnly` cookie, tokens server-only. No analytics-specific token storage.

## Workflow, state and validation

Show INSUFFICIENT_HISTORY, DATA_INCOMPLETE, low confidence, expired prediction and unavailable service differently from no matching forecast. Policies validate positive window lengths and supported calendar/model choices locally, but the server decides quality, leakage, compatibility and deployment readiness.

Metrics include named definitions and evaluation period. MAE/WAPE and anomaly precision/false-positive burden are compared to their baseline where returned; zero-demand or insufficient-label metrics show not applicable with explanation. No “accurate AI” label based merely on a completed run.

Approval is bound to evaluation digest/version. Deploy is a separate permitted command; a changed dataset/evaluation requires re-review. [Operation recovery](../../../contracts/operation-recovery.md) durably registers `POST /operations {operationType,sourceType,sourceId,sourceVersion,branchId}` before mutation, then sends `Operation-Id` and `Idempotency-Key`. Recover missing run/deployment/draft IDs through scoped `GET /operations`/`GET /operations/{id}` and receipt references. PREPARED/RUNNING/SUCCEEDED/FAILED/RECONCILING/CANCELLED are recovery states, not model quality; receipt/local result commits atomically and external uncertainty stays reconciling without a new-key retry. Do not replay training/deployment automatically on reconnect. Poll active jobs boundedly; navigating away does not cancel a job.

Feedback is advisory review, not sale reversal or fraud conviction. Managers can inspect only authorized branch predictions and safe source details; analyst training access does not imply customer/salary access. No raw private data or prompt dumps in telemetry; external model calls happen only through separately approved backend adapters.

## Responsive and accessibility behavior

Phone view emphasizes expiry, unit, range and reason before charts. Wide evaluation tables scroll inside a named region; textual summaries and keyboard-accessible details provide equivalent information. Use uncertainty shading plus labels, not red/green alone. Urdu labels preserve model IDs, SKU and decimal precision.

## Acceptance scenarios

1. Cold-start, delayed reporting and expired predictions are explicitly suppressed/labeled rather than rendered as certain zero demand.
2. Baseline/candidate comparisons preserve metric definitions and zero-demand handling.
3. Training permission cannot bypass deployment approval; stale digest prevents activation.
4. Feedback never changes financial/stock state; an explicit authorized handoff creates one advisory planning draft with forecast provenance, never demand, reservation, PO or payment. Stale/expired evidence blocks it; calculation/review/conversion remains separate.
5. Revoked branch scope removes forecasts, provenance and linked source access.
6. Run timeout/reload recovers persisted status without a duplicate job; charts and tables convey identical values in Urdu and English.
7. Registry/policy/deployment reloads retain current versions and evaluation evidence; lost handoff response discovers the same draft, and revoked planning scope cannot open it.