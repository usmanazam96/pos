# AI analytics — backend design

> **Core-first delivery priority (8 December 2026):** E2 after reliable audited operational history; no prerequisite for core posting. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

## Scope and architecture
- Proposed advisory analytics implementation; [requirements](../../../features/ai-analytics/README.md) and [shared architecture](../../architecture.md) define scope.
- Runtime follows the shared architecture baseline for Java and Spring versions; Spring Boot modular monolith, PostgreSQL and Flyway; scheduled analytics workers use read-only reporting ports and separate resource budgets.
- Predictions cannot automatically post inventory, change prices, authorize payments, set tax or create approved purchasing obligations.
- Begin with explainable demand/trend baselines and deterministic anomaly rules; a more complex model must demonstrate measured improvement, not merely produce output.
- Online-first managers review current ERP facts before acting; stale forecasts do not authorize offline transactions or bypass regulated-trading gates.
- Canonical money uses `numeric(19,2)`, quantity `numeric(20,6)` and intermediate unit price `numeric(24,8)`; JSON exposes exact decimal strings for operational values.

## Java modules and read contracts
- `analytics.api.ForecastController`, `AnomalyController`, `ModelRunController` and `AnalyticsPolicyController` expose scoped results and analyst operations.
- `DatasetExtractor` reads versioned reporting snapshots; `DatasetValidator` verifies tenant/branch coverage, event-time boundaries and feature schema.
- `FeatureBuilder` constructs branch-local daily SKU demand, stockout indicators, promotion features and approved calendar features using documented availability time.
- `ForecastBaseline` implements last-observation and seasonal-naive candidates with cold-start fallback; `ForecastModel` is a pluggable, versioned pure inference/training port.
- `EvaluationService` computes baseline/candidate metrics on identical time holdouts; `ModelRegistry` records artifacts, approvals and active deployment per scope.
- `ForecastGenerator` produces expiring advisory quantities and calibrated uncertainty where supportable; `AnomalyScorer` emits interpretable reason codes and source references.
- `DriftMonitor` compares input/output/error distributions by branch/category and requests rollback through `ModelDeploymentService`.
- `ReportingDatasetPort` supplies posted sales/returns, void exclusions, availability observations and source completeness watermark; no raw OLTP table scans from model code.
- Inventory owns reservations, stock, MWA and availability; batch owns lot safety/provenance. Analytics can read their approved reporting facts but cannot maintain another availability ledger.
- POS owns sales/tenders/cash, credit AR and purchase AP; any recommendation-to-action uses the existing owner workflow with fresh authorization and user confirmation.

## Persistence and versioning
- Every record includes UUID `tenant_id`; branch-level results and deployments include `branch_id`, enforced through composite references and query predicates.
- `analytics_policy(id, tenant_id, branch_id, horizon_days, training_days, holdout_days, min_history_days, thresholds_json, calendar_version, enabled, version)`.
- Unique active tenant/branch/purpose policy; parameters and thresholds are frozen into runs before evaluation, never tuned after seeing the test outcome.
- `analytics_dataset(id, tenant_id, scope_digest, from_at, through_at, extraction_watermark, feature_schema_version, artifact_ref, checksum, row_count, state)`.
- `analytics_dataset_source(id, tenant_id, dataset_id, source_name, source_watermark, coverage_digest, missing_ranges)`; unique tenant/dataset/source.
- `analytics_run(id, tenant_id, policy_id, dataset_id, model_type, seed, code_digest, config_digest, state, started_at, finished_at, lease_until, safe_error, version)`.
- `analytics_model(id, tenant_id, run_id, model_version, artifact_ref, artifact_checksum, feature_schema_version, baseline_ref, state, approved_by, approved_at)`.
- Unique `(tenant_id,model_version)` and immutable model artifacts; model/config hashes identify exact binaries and dependencies, not just a mutable human-readable name.
- `analytics_metric(id, tenant_id, run_id, branch_id, category_id, cohort, metric_name, value, denominator, sample_count, evaluation_from, evaluation_to)`.
- Finite statistical metric values may use `double precision`; zero denominators are explicit nullable results with reason codes, never infinity or fabricated zero error.
- `analytics_deployment(id, tenant_id, branch_id, purpose, model_id, previous_model_id, activated_at, state, version)`; unique tenant/branch/purpose active pointer.
- `analytics_forecast(id, tenant_id, branch_id, sku_id, model_id, run_id, horizon_from, horizon_to, quantity, lower_quantity, upper_quantity, confidence_label, data_as_of, expires_at)`.
- Forecast quantities use `numeric(20,6)` with product unit; unique tenant/run/branch/SKU/horizon and checks `0 <= lower <= quantity <= upper` where intervals exist.
- `analytics_anomaly(id, tenant_id, branch_id, source_type, source_id, source_version, model_id, score, reason_codes, state, data_as_of, expires_at, version)`.
- `analytics_feedback(id, tenant_id, anomaly_id, reviewer_id, label, reason, reviewed_at, version)`; unique tenant/anomaly/reviewer, preserving revision audit history.
- Index forecasts `(tenant_id,branch_id,sku_id,expires_at)`, anomalies `(tenant_id,branch_id,state,score DESC,id)` and jobs `(tenant_id,state,lease_until)`.
- Dataset/artifact stores encrypt scoped objects; signed immutable manifests capture lineage and approved feature columns, excluding customer/payment payloads.

## REST contracts
- Accepted [platform reads](../../contracts/platform-reads.md#analytics-registry-runs-and-advisory-planning-handoff) adds list/detail `GET /analytics/policies`, `/analytics/models`, `/analytics/deployments` and their `/{id}` routes; `GET /analytics/model-runs` discovers jobs, and `GET /analytics/forecasts/{id}` supplies a versioned forecast DTO. Registry records expose evaluation digest, metrics, lineage and approval references, not raw datasets.
- `POST /analytics/forecasts/{id}/planning-handoffs {supplierId,locationId,neededBy,selectedQuantity,reason,expectedForecastVersion}` with ETag/operation headers delegates to [supplier planning](../supplier-order-planning/README.md) to create **an advisory draft only**. Return `{handoffId,draftPlanId,draftRevision,state:DRAFT,advisoryOnly:true,warnings,operationId}`; list/detail `GET /analytics/planning-handoffs` and `/{id}` recover provenance and the draft reference.
- Require both forecast-read and plan-create scope, current version, unexpired eligible forecast and authorized supplier/location/SKU/unit; reject incomplete/expired/ineligible evidence. Preserve source/model version, freshness and selected quantity/reason in planning-owned draft provenance. Commit handoff reference, draft and operation receipt atomically; do not create a second planning store.
- Normal fresh plan calculation/review/conversion remains mandatory: no automatic demand, allocation, reservation, PO, transmission or payment. Predictions cannot activate [pricing/promotions](../pricing-promotions/README.md); a model deployment is not permission to mutate commercial policy.
- Browser authentication follows [browser session](../../contracts/browser-session.md). [Operation recovery](../../contracts/operation-recovery.md) requires durable `POST /operations`, `Operation-Id` plus `Idempotency-Key`, and scoped `GET /operations`/`GET /operations/{id}`. Recover original jobs/drafts/receipts after response loss; external uncertainty remains `RECONCILING`, not a new-key retry.
- [Read models](../../contracts/read-models.md) and [pilot acceptance](../../pilot-acceptance.md) require registry reload, stale approval/forecast rejection, advisory-only handoff and lost-response evidence. These DTOs are accepted design, not runtime implementation or measured model quality.
- All paths use `/api/v1`; tenant is identity-derived and requested branches must be authorized; errors use the shared architecture envelope `{type,status,code,title,correlationId,fieldErrors}`.
- Command POSTs require `Idempotency-Key`; tenant/operation/key uniqueness stores request hash and response, with `409 IDEMPOTENCY_CONFLICT` on changed content.
- Existing-resource edits/activation decisions require `If-Match`; missing/stale versions give `428 PRECONDITION_REQUIRED`/`412 VERSION_CONFLICT`.
- `GET /analytics/forecasts?branchId=&skuId=&horizonFrom=&cursor=` → `{items:[forecastId,quantity,unit,interval,confidence,modelVersion,dataAsOf,expiresAt,reasonCodes],coverage,nextCursor}`.
- `GET /analytics/forecasts/{id}/provenance` → `{datasetWindow,featureSchema,calendarVersion,modelVersion,baselineMetrics,candidateMetrics,sourceWatermarks}` within authorized scope.
- `GET /analytics/anomalies?branchId=&state=&cursor=` → `{items:[anomalyId,sourceType,sourceId,reasonCodes,score,state,dataAsOf,version],nextCursor,coverage}`.
- `POST /analytics/anomalies/{id}/feedback`: `{label:CONFIRMED|DISMISSED|UNCERTAIN,reason}` plus ETag → `{feedbackId,state,version}`; no financial mutation.
- `POST /analytics/model-runs`: `{policyId,branchIds,throughDate,modelType,seed}` → `202 {runId,state}`; `422 INSUFFICIENT_HISTORY|INVALID_WINDOW`, `409 DATA_INCOMPLETE`.
- `GET /analytics/model-runs/{id}` → `{state,datasetChecksum,metrics,baselineMetrics,qualityGate,sourceWatermarks,safeError,version}`.
- `POST /analytics/models/{id}/approvals`: `{evaluationDigest,reason}` plus ETag → `{approvalId,modelId,state,version}`; `409 QUALITY_GATE_FAILED|EVALUATION_STALE`. Deployment references this exact approval, not an inferred approved flag.
- `POST /analytics/deployments`: `{branchId,purpose,modelId,approvalId}` → `{deploymentId,state,version}`; require a deployment-specific capability distinct from read access.
- `POST /analytics/deployments/{id}/rollbacks`: `{reason,targetModelId?}` plus ETag → `{deploymentId,modelVersion,version}`; target must be approved and schema-compatible.
- `PATCH /analytics/policies/{id}`: `{horizonDays,trainingDays,holdoutDays,minHistoryDays,thresholds,calendarVersion,enabled}` → `{policyId,version}`; changes affect new runs only.
- `403` denies training/activation outside analyst scope, `404` hides foreign tenant/branch artifacts, and `409 MODEL_INCOMPATIBLE` blocks feature-schema mismatches.
- Managers see only their branches' predictions and safe explanations; tenant-wide training artifacts and cross-branch metrics require separate analyst grants.

## Dataset semantics and leakage prevention
- Freeze transaction inclusion, returns/void treatment, product/base-unit mapping, timezone and promotion/calendar versions in the dataset manifest.
- Forecast fulfilled sales quantity as the initial observable target; returns are a separate feature/measure, not negative demand silently netted into training labels.
- Voided-before-posting transactions are excluded; reversals are linked and handled consistently with reporting definitions and chosen event/business dates.
- Sales during stockouts are censored observations, not proof of zero demand; flag these intervals and report evaluation coverage separately from uncensored demand.
- Demand uplift/imputation requires its own tested model assumption; do not infer supplier availability or expected receipts as sellable on-hand stock.
- Split chronologically into training, optional tuning and untouched holdout windows; no random row split or future label/aggregate statistics in training.
- Fit scalers/category encoders/imputation only on training data; calendar features may use known dates, but future actual promotion outcomes cannot leak backward.
- Backdated transactions/delayed source events create a new dataset/run version with revised watermark; do not mutate the original evaluation dataset.
- Require complete-through coverage for the evaluation interval; gaps reject the run or explicitly restrict the evaluated cohort, never silently fill absent days with zero.
- Ramadan/Eid/calendar events use a versioned approved local calendar with uncertainty where dates are not yet confirmed; do not invent holiday labels from transaction spikes.
- Cold-start SKUs fall back to an approved category baseline with `LOW_CONFIDENCE`, or suppress predictions when meaningful category history is absent.

## Metrics, promotion and runtime state machines
- Run states: `QUEUED → EXTRACTING → VALIDATING → TRAINING → EVALUATING → SUCCEEDED|FAILED|CANCELLED`; success does not imply production approval.
- Model states: `CANDIDATE → APPROVED → ACTIVE → RETIRED`; failed quality/privacy checks leave candidate rejected, with metric evidence retained.
- Demand MAE is `sum(abs(actual-predicted))/n`; WAPE is `sum(abs(actual-predicted))/sum(abs(actual))`, calculated on identical baseline/candidate cohorts.
- For all-zero actual demand, WAPE is undefined with reason `ZERO_DEMAND_DENOMINATOR`; report MAE and false-positive predicted quantity instead.
- Record branch/category micro and macro summaries, sparse/new SKU cohorts, holiday periods and stockout coverage; weighted totals alone must not hide a failing branch.
- Proposed approval policy requires configured minimum samples, improvement against seasonal-naive/best baseline, no unacceptable cohort degradation and validated interval coverage.
- Fix exact thresholds before evaluation with product/analytics owners; if not configured or sample sizes are insufficient, the gate fails closed rather than claiming accuracy.
- Anomaly precision is confirmed true anomalies divided by reviewed flagged cases; report labeled coverage, uncertainty and false positives per branch/day, not unreviewed flags as truth.
- Alerting requires approved precision and false-positive burden on held-out labeled cases; anomaly scores are rankings, not calibrated probabilities unless measured as such.
- Seed training/sampling; persist code/dependency/artifact digests and deterministic settings so the same dataset/config produces reproducible metrics within declared tolerance.
- Train outside DB transactions, upload artifact and verify checksum, then commit model/metrics and outbox atomically; incomplete artifacts are never active.
- Activation locks the deployment row and verifies compatible schema/evaluation approval; concurrent activation loses via version conflict rather than overwriting another approval.
- Monitor matured forecast error and feature drift with configured consecutive-window thresholds; insufficient fresh evidence causes suppression/baseline fallback, not blind retraining promotion.
- Rollback swaps the active pointer to the prior approved model or baseline; retain prediction provenance and do not rewrite already-viewed predictions in place.

## Integration, privacy and recovery
- Outbox envelope: `eventId,tenantId,branchId,aggregateId,aggregateVersion,occurredAt,schemaVersion,correlationId`; inbox unique `(tenant_id,event_id,consumer)`.
- Consume reporting watermark/correction signals; publish `AnalyticsRunCompleted`, `ModelDeploymentChanged` and approved `AnomalyFlagged` as advisory events only.
- Reporting exposes completeness/data-as-of, including Phase 2 asynchronous GL coverage; forecasts never claim reconciled accounting balances from incomplete projections.
- No cross-tenant training by default; any proposed pooled model requires separate consent/legal review, isolated datasets/artifacts and a design amendment, not a flag alone.
- Exclude customer IDs, addresses, phone numbers, PAN and payment secrets; anomaly source IDs link to protected ERP records that are reauthorized on review.
- External model services are disabled absent approved contract/privacy/residency review; do not send raw records to an LLM or third party for explanations by default.
- Business actions use normal POS/inventory/credit/purchase interfaces and approvals, with atomic core posting and no `REQUIRES_NEW`; recommendations never invoke those mutations unaided.
- Worker leases, bounded retries and cancellation preserve run identity; resource/time limits prevent analytics from starving checkout or holding long OLTP locks.
- Phase 1 encrypted backup/isolated restore includes registry, policies, lineage and artifact checksums; discard only reproducible derived outputs under explicit retention policy.
- After restore verify model artifact availability/schema, rebuild read models to a declared watermark and keep inference suppressed until source completeness is known.

## Concrete backend verification
- Small seeded fixture exercises extraction, features, baseline, candidate, metrics, artifact registration and inference before any full training job; assert every required metric exists.
- Reproducibility test repeats fixed seed/dataset/config and compares artifact lineage and metric values within declared deterministic tolerance.
- Leakage test perturbs holdout targets and future aggregates; training features/model remain unchanged while holdout metrics change as expected.
- Numerical tests cover zero demand WAPE, six-decimal quantities, sparse/cold-start items, holiday boundaries, extreme outliers and stockout-censored periods.
- Quality-gate test uses a worse-than-baseline candidate, low reviewed-label coverage and excessive false positives; each blocks activation/alerting.
- Correction test inserts backdated sales after extraction; old prediction provenance stays immutable and a new run advertises revised watermark.
- Tenant/scope tests deny foreign training artifacts and revoked branch predictions, including cached responses and source-record links.
- Crash/rollback tests interrupt artifact upload/activation and simulate drift; no partial model becomes active and the approved baseline remains recoverable.
- Boundary test asserts inference/feedback cannot write POS, inventory, tax, AR/AP or payments; an explicit user action still passes owner authorization.
- These are proposed validation pipelines; this documentation task performs no training, tests or builds.
