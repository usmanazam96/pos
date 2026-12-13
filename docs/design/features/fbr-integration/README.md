# FBR integration — backend design

> **Core-first delivery priority (8 December 2026):** Mandatory before legally required trading after verified applicability; otherwise conditional/disabled. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

## Status, nonclaims and release gate
- Proposed internal orchestration design only; [requirements](../../../features/fbr-integration/README.md) and [shared architecture](../../architecture.md) govern delivery.
- Runtime follows the shared architecture baseline for Java and Spring versions; Spring Boot modular monolith, PostgreSQL and Flyway; the fiscal adapter is disabled until evidence-backed business/branch activation.
- No authority endpoint, credential scheme, external payload field, tax rate, numbering rule, response code, legal obligation or certification claim is defined here.
- Qualified local tax/legal and product owners must verify applicability for each business/store category, regardless of project phase.
- A future-phase label is not an exemption: if verified rules require fiscal authorization before trading, deployment/trading stays blocked until that gate passes.
- Default is online-first; do not offer offline fiscal sales, delayed submission grace periods or outage exemptions without verified rules.
- All REST paths and fields below are ERP-internal proposals, not claims about the authority's API.

## Java responsibilities and dependency boundaries
- `fiscal.api.ComplianceGateController`, `FiscalStatusController` and `FiscalReconciliationController` expose evidence, statuses and controlled operations.
- `ComplianceGateService` evaluates signed evidence against tenant/branch/category/registration scope and adapter version before any network attempt.
- `FiscalCandidateBuilder` reads immutable POS sale/return snapshots through `CommittedFiscalSourcePort`; it cannot recalculate historical tax from today's catalog.
- `FiscalSchemaValidator` uses only the approved official schema/version package; no live adapter is written from assumptions in this design.
- `FiscalAdapter` is a gated port for submit, status lookup and corrections where verified requirements support them; each capability may be unavailable.
- `SubmissionCoordinator` manages local references, immutable fingerprints and state; `FiscalReconciler` resolves uncertain outcomes through verified mechanisms.
- `FiscalReceiptPort` exposes confirmed display data plus provenance to POS/hardware; a successful HTTP transport response is never sufficient confirmation.
- `TradingEligibilityPort` lets POS/channel workflows check verified regulatory prerequisites; any mandated pre-commit authority flow requires an approved revision to the sales design.
- POS owns sales/tenders, inventory stock/reservations/MWA, batch lot safety/provenance, credit AR and purchase AP; fiscal owns no operational or GL ledger.

## Evidence records and tenant-scoped persistence
- Every table has UUID `tenant_id`; branch/category activation and submission records also have `branch_id`, with tenant/branch-qualified foreign keys.
- `fiscal_evidence(id, tenant_id, source_reference, document_version, retrieved_at, artifact_digest, applicability_summary, supersedes_id, state)` stores dated controlled evidence.
- `fiscal_gate(id, tenant_id, branch_id, business_category_ref, evidence_set_digest, adapter_version, registration_version, state, valid_until, version)`.
- Unique active `(tenant_id,branch_id,business_category_ref)`; gate revision invalidates earlier activation when evidence, registration or adapter assumptions change.
- `fiscal_gate_approval(id, tenant_id, gate_id, reviewer_id, reviewer_role, decision, reviewed_digest, decided_at, expires_at)` binds legal/tax/product review to exact evidence.
- `fiscal_registration(id, tenant_id, branch_id, version, protected_registration_ref, credential_secret_ref, applicability_ref, state)`; unique tenant/branch/version.
- `fiscal_candidate(id, tenant_id, branch_id, source_type, source_id, source_version, snapshot_ref, snapshot_digest, canonical_schema_version, state, created_at)`.
- Unique `(tenant_id,source_type,source_id,source_version)`; immutable snapshot uses money `numeric(19,2)`, quantity `numeric(20,6)`, intermediate unit price `numeric(24,8)`.
- `fiscal_submission(id, tenant_id, branch_id, candidate_id, gate_id, adapter_version, local_reference, request_fingerprint, state, attempt_count, next_attempt_at, version)`.
- Unique `(tenant_id,local_reference)` and active submission per tenant/candidate/approved procedure; correction documents are separate linked candidates, not overwritten submissions.
- `fiscal_attempt(id, tenant_id, submission_id, attempt_number, started_at, ended_at, transport_outcome, response_digest, encrypted_response_ref, safe_error)`.
- Unique tenant/submission/attempt; index `(tenant_id,state,next_attempt_at,id)` on submissions and tenant/source lookup on candidates.
- `fiscal_acknowledgement(id, tenant_id, branch_id, submission_id, protected_authority_reference, authority_status_ref, evidence_digest, verified_at, display_data_ref)`.
- Authority-reference uniqueness/normalization is added only after official rules establish its scope; do not assume it is globally unique or invent its syntax.
- `fiscal_reconciliation(id, tenant_id, branch_id, interval_from, interval_to, source_watermark, checked_at, matched_count, unresolved_count, state, report_ref)`.
- `fiscal_correction_link(id, tenant_id, original_candidate_id, correction_candidate_id, approved_procedure_ref)` retains original history and partial-return relationships.
- Checks require positive source versions, nonnegative attempt counts and acknowledgement evidence before a submission can become locally `ACCEPTED`.

## ERP-internal REST contracts
- Accepted [platform reads](../../contracts/platform-reads.md#fiscal-registration-and-submission-queue) supplies `GET /fiscal/registrations`, `/fiscal/registrations/{id}`, `/fiscal/evidence`, `/fiscal/evidence/{id}` and `/fiscal/gates/{id}` with scoped registration/evidence/gate DTOs. These local metadata APIs assert nothing about an authority interface.
- `GET /fiscal/submissions` is a bounded server-filtered compliance queue; `GET /fiscal/submissions/{id}` supplies source version, gate/adapter, safe attempts, operation ID and confirmed display data only when verified. `GET /fiscal/reconciliation-runs` discovers runs; list/detail `/fiscal/submissions/{id}/reconciliation-requests` discovers individual requests.
- [Merchant onboarding](../merchant-onboarding/README.md) may link registration readiness but cannot confer legal activation. Current evidence digest, registration/adapter revisions, qualified approvals, sandbox and required written authorization remain mandatory; changed registration/expired evidence invalidates review, blocks new sends and retains uncertain submissions for reconciliation.
- [Browser session](../../contracts/browser-session.md) governs human access. [Operation recovery](../../contracts/operation-recovery.md) requires durable `POST /operations`, domain command headers `Operation-Id` and `Idempotency-Key`, and current-scope `GET /operations`/`GET /operations/{id}` recovery. Local receipt/outbox commit atomically; possible authority acceptance remains `RECONCILING`, never resubmission with a new key.
- [Read models](../../contracts/read-models.md) and [pilot acceptance](../../pilot-acceptance.md) govern coverage and required reload/revocation/legal-gate/uncertainty evidence. This is design closure only, not a live adapter or legal certification.
- All paths use `/api/v1`; tenant comes from verified identity, branch from authorized scope; error bodies use the shared architecture envelope `{type,status,code,title,correlationId,fieldErrors}`.
- Command POSTs require `Idempotency-Key`; unique `(tenant_id,operation,key)` plus canonical request hash returns prior outcome or `409 IDEMPOTENCY_CONFLICT`.
- Edits and state-changing actions on existing records require `If-Match`; absent/stale versions yield `428 PRECONDITION_REQUIRED`/`412 VERSION_CONFLICT`.
- `POST /fiscal/evidence`: `{sourceReference,documentVersion,retrievedAt,artifactRef,artifactDigest,applicabilitySummary}` → `201 {evidenceId,state}`; uploads are scanned and access controlled.
- `POST /fiscal/gates`: `{branchId,businessCategoryRef,evidenceIds,adapterVersion,registrationVersion}` → `201 {gateId,state:DRAFT,missingChecks,version}`.
- `POST /fiscal/gates/{id}/reviews`: `{decision,reviewedDigest,reviewRef,reason}` → `{gateId,state,remainingReviews,version}`; reviewer identity/role is server-derived.
- `POST /fiscal/gates/{id}/activations`: `{sandboxEvidenceRef,authorizationEvidenceRef}` → `{gateId,state,version}`; `409 GATE_INCOMPLETE|EVIDENCE_EXPIRED|SANDBOX_NOT_VERIFIED`.
- `POST /fiscal/gates/{id}/suspensions`: `{reason,evidenceRef}` → `{state:SUSPENDED,version}`; cancellation of new sends is immediate at the authoritative gate check.
- `GET /fiscal/gates?branchId=` → `{items:[gateId,state,missingChecks,evidenceAsOf,validUntil,version]}` with no credential values.
- `GET /fiscal/sources/{sourceType}/{sourceId}` → `{sourceId,candidateId,submissionId,state,confirmedDisplayData?,lastCheckedAt,actionRequired}`.
- `POST /fiscal/submissions/{id}/reconciliation-requests`: `{reason}` → `202 {requestId,state}`; lookup unsupported by verified adapter gives `409 MANUAL_REVIEW_REQUIRED`.
- `POST /fiscal/submissions/{id}/retry-requests`: `{reason,procedureRef}` → `202 {submissionId,state,version}`; `409 UNSAFE_RETRY|GATE_DISABLED|STATE_CONFLICT`.
- `POST /fiscal/reconciliation-runs`: `{branchId,from,to}` → `202 {runId,state}`; `GET /fiscal/reconciliation-runs/{id}` returns coverage, counts and unresolved source references.
- Configuration edits use `PATCH /fiscal/registrations/{id}` with `{credentialSecretRef,applicabilityRef}` and ETag; registration-affecting changes suspend dependent gates pending review.
- Cross-tenant IDs are `404`; cashiers can read permitted source status but cannot edit acknowledgements, submit credentials or force an accepted state.

## Verification checklist before live adapter work
- Collect dated official sources/version and resolve conflicts with the responsible adviser/authority; record applicability, business/store category and registration/onboarding evidence.
- Verify sandbox access, authentication/credential rotation, exact request/response schema, fiscal classification, calculation/rounding and numbering/display rules.
- Verify submission timing relative to transaction commit, retries/idempotency, duplicate detection, lookup/reconciliation, outage procedure and permitted clock skew.
- Verify returns/voids/corrections, partial refunds, retention/residency, sensitive-field handling, receipts and any certification/authorization process.
- Keep feature flag off until reviewed evidence, required sandbox cases and applicable written authorizations are complete for the exact adapter/registration revision.
- Do not infer lawful operation or fiscal acceptance from an HTTP `2xx`, an unverified reference string, a passing mock or another branch's approval.

## Submission and correction lifecycle
- Gate states: `DRAFT → UNDER_REVIEW → SANDBOX_VERIFIED → ACTIVE`; changes/expiry/review findings produce `SUSPENDED` or `REJECTED`, never automatic activation.
- Candidate states: `CAPTURED → VALIDATED → READY` or `VALIDATION_FAILED`; missing verified schema blocks mapping rather than guessing fields.
- The after-commit workflow is conditional on verified timing rules: sale posts atomically with stock/credit and outbox, then fiscal candidate is built from that immutable source.
- If law requires a different timing/authorization model, block the affected trading path until a revised cross-module design is approved; do not silently keep asynchronous submission.
- Candidate capture, inbox marker and enqueue commit together; preserve source aggregate version so delayed events cannot submit an outdated correction representation.
- Submission states: `READY → SENDING → ACCEPTED|REJECTED|RECONCILING`; `BLOCKED` and `MANUAL_REVIEW` preserve pending obligations when gate/provider capability is unavailable.
- Persist stable local reference/fingerprint before attempting I/O; retry uses the same verified external reference/idempotency mechanism only where officially supported.
- Release DB locks before network calls, then compare-and-set the result; timeout after possible remote acceptance always enters `RECONCILING`.
- A verified authoritative response maps to local outcome through the approved adapter; transport success, receipt rendering and tax accounting remain separate facts.
- Reconciliation queries by approved stable reference where supported; otherwise escalate with evidence, never blindly submit again or let staff type an accepted flag.
- Rejected submissions retain payload fingerprint and protected response; source defects require owner-module correction/reversal plus a new approved candidate/procedure.
- Posted sales are immutable; partial returns and voids link original and correction candidates through the verified procedure, without deleting an accepted reference.
- Inventory/credit/POS changes still use one DB transaction through module interfaces with no `REQUIRES_NEW`; fiscal network failure cannot partially reverse a committed sale.

## Events, security and recovery
- Consume explicitly versioned `SalePosted`, `SaleReversed` and owner-approved return events; do not submit held POS carts or unfulfilled online reservations as fiscal sales.
- Standard outbox envelope: `eventId,tenantId,branchId,aggregateId,aggregateVersion,occurredAt,schemaVersion,correlationId`; inbox unique `(tenant_id,event_id,consumer)`.
- Publish `FiscalStatusChanged` and `ComplianceGateChanged` in the local state transaction; receipts consume only confirmed approved display data and retain receipt versions.
- Reconciliation reports list every committed in-scope source as matched, pending, rejected, excluded-with-reason or unresolved and expose reporting completeness watermark.
- Phase 2 GL consumes source financial events asynchronously; fiscal status is evidence for reporting, not a second tax/stock/financial balance writer.
- Compliance admins use step-up and least-privilege configuration grants; audit gate review, credential reference changes, attempts, responses and manual evidence without secrets.
- Protect response artifacts with encryption, tenant/branch authorization and verified retention/residency policy; logs contain only safe outcome codes and correlation IDs.
- Worker retries are bounded by approved timing/duplicate rules, not a generic assumed legal retry schedule; exhausted/uncertain states alert compliance operators.
- Suspend sends when evidence/registration expires; distinguish paused unsent work from already-sent uncertain attempts that still require reconciliation.
- Phase 1 encrypted backup and isolated restore preserve candidate/reference/attempt identity; restored adapters stay fenced until external outcomes and gate validity are rechecked.

## Concrete backend verification
- Disabled-mode test proves no authority calls, no compliance logo/claim and no fabricated acknowledgement across API, receipts and reports.
- Gate tests reject missing/expired evidence, wrong branch/category, outdated adapter/registration and unsigned reviews; applicable trading gate cannot be bypassed by phase flags.
- Schema mapping tests use only approved official/sandbox fixtures; assert committed decimals/tax breakdowns are preserved and no historical price recomputation occurs.
- Approved sandbox suite covers acceptance, rejection, timeout after acceptance, duplicate request, delayed response, partial return and correction procedure.
- Concurrency/crash test pauses after remote send but before local result; retry enters reconciliation and never blindly creates a second submission.
- Transaction test rolls back source posting and sees no candidate; repeated source events create one candidate/inbox outcome per source version.
- Authorization/privacy tests deny cashier reference edits and cross-tenant reads, and confirm credentials/raw sensitive responses never enter audit exports.
- Coverage test matches committed sources to outcomes and marks delayed reporting/incomplete reconciliation honestly; recovery preserves original references.
- Tests are implementation acceptance plans only; no live integration, invented authority contract, tests or builds are executed for this documentation task.
