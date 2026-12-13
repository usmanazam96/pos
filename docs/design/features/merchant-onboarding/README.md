# Merchant onboarding — backend design

> **Core-first delivery priority (8 December 2026):** Prerequisites from C1; C6 reconciled openings/checklist/go-live; P1 wizard convenience. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../features/merchant-onboarding/README.md) · [Frontend](../../frontend/features/merchant-onboarding/README.md) · [Architecture](../../architecture.md)

## Phase-1 boundary
- `OnboardingPlanService`, `PresetPreviewService`, `ReadinessEvaluator` and `GoLiveService` own orchestration/evidence/gates, not domain master or balance copies.
- Generic Pakistan PKR configuration is core; presets are optional reviewed suggestions and never infer FBR/regulated applicability or a default tax rate.
- Catalog/tax/unit/branch/access/hardware owners validate their settings; migration owns import staging/publication and protected file/evidence handling.
- POS owns tenders/sales/refunds/cash and cash openings; credit AR, purchase AP, inventory reservations/stock/MWA and batch safety remain exclusive owners.
- GL is asynchronous Phase 2; store references to migration opening manifests for later accounting, not duplicate opening financial postings.
- Promotions/repair/counter fulfillment require conditional Phase-2 evidence; provider settlement is a hard gate before integrated provider production in any phase.

## State and storage
- Tenant-scoped `onboarding_plan(id,tenant_id,branch_id,preset_ref,capability_set,cutover_at,state,version)` references an already authorized merchant/branch.
- `onboarding_preset(id,version,profile,proposed_settings,requirements)` is immutable versioned template data, never a bulk stock/financial payload.
- `onboarding_mapping_ref(plan_id,owner_type,mapping_id,mapping_version,hash)` points to owner/import mappings rather than another editable mapping registry.
- `onboarding_check(id,plan_id,kind,scope,status,source_versions,evidence_refs,valid_until?,result_hash)` contains derived readiness evidence.
- `onboarding_import_link(plan_id,migration_job_id,approved_manifest_hash,reconciliation_hash,signoff_ref)` is unique by plan/job; importing remains migration-owned.
- `onboarding_calibration(plan_id,device_ref,profile_version,test_job_ref,operator_ack_ref,result_hash)` references hardware test jobs and physical confirmation.
- `onboarding_approval(plan_id,manifest_hash,capability_hash,branch_versions,approver_id,reason)` binds exact readiness and separation policy.
- `onboarding_transition` records actor/time/reason/operation and before/after state; `onboarding_activation` links unique manifest/branch/capability decision to owner gate version.
- Index tenant/branch/state/updatedAt/ID and plan/check/status; evidence contains safe protected references, never credentials/PAN or embedded legacy workbooks.
- Plan states `DRAFT -> CONFIGURING -> VALIDATING -> READY -> LIVE`; failed checks yield `BLOCKED`, explicit suspension retains prior live evidence and history.
- Check states `NOT_RUN/RUNNING/PASSED/FAILED/NOT_APPLICABLE/STALE`; not-applicable requires explicit capability/policy basis, not free-text bypass.

## Read contracts
- All paths below start `/api/v1`; [browser session](../../contracts/browser-session.md) and [read models](../../contracts/read-models.md) define session, scoping and freshness.
- Every collection/history DTO sketch extends `Page<T> = {items:T[],nextCursor:string|null,asOf:timestamp,sourceWatermark?:string,completeness:COMPLETE|LAGGING|PARTIAL}`; abbreviated examples cannot omit this envelope. Collections accept `cursor`/`limit` (50 default, 200 maximum), stable ID-tiebroken sorting and `400 CURSOR_INVALID`.
- Detail DTOs extend shared `Detail<T>` with `id,version,state,allowedActions` and matching `ETag`. Validation/job status DTOs extend the shared job schema including its `operationId` reference, not an Operation response alias.
- `GET /onboarding/presets?profile=&cursor=` -> `{items:[id,version,name,optionalCapabilities],nextCursor}`; `GET /onboarding/presets/{id}?version=` -> `{settings,requirements,warnings}`.
- `GET /onboarding/plans?branchId=&state=&cursor=` -> `{items:[id,branchId,state,blockingChecks,version],nextCursor,asOf}`.
- `GET /onboarding/plans/{id}` -> `{id,state,scope,preset,capabilities,steps,ownerRefs,checks,readinessManifest,version,allowedActions}` with `ETag`.
- `GET /onboarding/plans/{id}/history?cursor=` -> `{items:[actorId,action,reason,occurredAt,operationId,evidenceRefs],nextCursor}`.
- `GET /onboarding/plans/{id}/checks?kind=&cursor=` -> `{items:[id,kind,status,sourceVersions,evidenceRefs,failures],nextCursor,asOf}`.
- `GET /onboarding/plans/{id}/readiness` -> `{manifestHash,capabilityHash,sourceVersions,blockingChecks,warnings,canGoLive,asOf}` computed against current owner versions.
- `GET /onboarding/plans/{id}/reconciliation` delegates owner/import reads -> `{stockQuantity,stockValue,AR,AP,cash,provisionalBuckets,differences,sourceManifestRefs,asOf}` with field masking.
- `GET /onboarding/plans/{id}/calibrations?cursor=` -> `{items:[deviceRef,profileVersion,testJobRef,physicalAck,status],nextCursor}`.
- `GET /onboarding/validation-runs/{runId}` -> `{state,completedChecks,pendingChecks,failedChecks,sourceVersions,version}` supports restart and polling.

## Commands and DTOs

Ordinary business/regional defaults use the [general-settings registry and versioned owner workflows](../general-settings/README.md); the wizard and Settings workspace share the same records. Presets cannot write arbitrary keys, change PKR accounting currency, bypass scope locks or grant roles. Persist returned owner revisions in readiness evidence and invalidate dependent checks when they change; printer commissioning, branch time/cutoff activation and sensitive role assignment retain their separate gates.

- `POST /onboarding/plans` `{branchId,presetId?,presetVersion?,capabilities,cutoverAt,timezone}` -> `201 {planId,state:DRAFT,version}`.
- `PATCH /onboarding/plans/{id}` `{capabilities?,cutoverAt?,timezone?,presetRef?}` -> `{version,invalidatedChecks}`; it cannot directly change owner balances.
- `POST /onboarding/plans/{id}/preset-previews` `{presetId,presetVersion,merchantOverrides,expectedOwnerVersions}` -> `{previewId,differences,requiredApprovals,previewHash,expiresAt}` without owner writes.
- `POST /onboarding/plans/{id}/apply-preset` `{previewId,previewHash,expectedOwnerVersions,approvalRefs}` -> `{ownerRevisionRefs,invalidatedChecks,version}` for reviewed configuration only.
- `POST /onboarding/plans/{id}/mapping-links` `{ownerType,mappingId,mappingVersion,mappingHash}` -> `{linkId,validationResult,version}`; edits happen in the owner's mapping editor.
- `POST /onboarding/plans/{id}/import-links` `{migrationJobId,expectedJobVersion}` -> `{linkId,status,requiredReconciliation,version}`; it cannot execute an import implicitly.
- Migration keeps `POST /migration/jobs/{id}/validate`, `/approve`, `/execute`, `/resume`, `/sign-off`; onboarding records returned jobs/manifests, never duplicates publication commands.
- `POST /onboarding/plans/{id}/evidence-links` `{checkKind,ownerEvidenceRef,sourceVersions,reason}` -> `{checkId,status,version}` after verifying evidence provenance/scope, not trusting uploaded success text.
- `POST /onboarding/plans/{id}/calibration-checks` `{deviceRef,profileVersion,testJobRef,physicalResult:{legible,barcodeScanned,paperWidth,cutAligned},operatorAckRef}` -> `{calibrationId,status,invalidatedChecks,version}`.
- Calibration endpoint attests an owner hardware non-financial test; it does not print a sale, open a drawer or accept spool status as physical proof.
- `POST /onboarding/plans/{id}/validation-runs` `{expectedSourceVersions,checkKinds?}` -> `202 {runId,state:VALIDATING,version}`; required gates cannot be skipped through a subset request.
- `POST /onboarding/plans/{id}/approve` `{manifestHash,capabilityHash,acceptanceRevision,reason}` -> `{approvalId,state:READY,version}` after independent-role checks.
- `POST /onboarding/plans/{id}/go-live` `{approvalId,manifestHash,expectedBranchGateVersion}` -> `{activationId,state:LIVE,branchGateVersion,enabledCapabilities,version}`.
- `POST /onboarding/plans/{id}/suspend` `{reason,approvalId?}` -> `{state:SUSPENDED,branchGateVersion,version}`; emergency safety stop cannot erase posted data.
- `POST /onboarding/plans/{id}/cancel` `{reason}` -> `{state:CANCELLED,committedOwnerRefs,remainingObligations,version}` only before live; committed openings remain owner records.

## Validation and transaction boundary
- Preset preview resolves current owner versions and explicit overrides; apply acquires shared branch/config guards, revalidates preview and writes owner configuration/audit/outbox/result atomically.
- Do not use `REQUIRES_NEW` or spawn unchecked owner mutations; unsupported multi-owner atomic configuration must remain a blocked activation prerequisite, not partial hidden apply.
- Validate tax applicability/basis, units/dimensions/precision, prices, mappings, branch/location/tracking and authorized staff through owner ports, not duplicated onboarding rules.
- Import trial remains staging-only; publication requires owner approvals, target freeze, legacy cutoff attestation, backup/restore evidence and exact manifest/control hashes.
- Owner imports post stock/value/AR/AP once using source IDs; cash openings/float are POS-owned and reconcile separately; no bulk balance setters exist here.
- Readiness checks compare approved versus actual source quantities/value/open items/advances/cash and preserve provisional/unknown-date exceptions explicitly.
- Hardware checks bind approved device/profile version, non-financial test job and physical acknowledgement; printer changes invalidate proof even if earlier job succeeded.
- Required operator evidence covers exact-unit sale/return, cash shift close, blocked unsafe stock and operation recovery using controlled pilot procedure, not synthetic historical replay.
- Integrated-provider capability requires settlement account/report/refund/dispute acceptance; non-integrated policy is explicit `NOT_APPLICABLE` with no provider production permission.
- Go-live locks branch safety/trading gate before source/config/freeze guards in global order, rechecks all manifest versions and unresolved operations, then writes activation/gate/audit/outbox/final result once.
- A concurrent import/configuration change uses the same relevant guards/version fencing, forcing either fresh validation or rejection; no time-of-check/time-of-use green checklist.
- External provider/compliance verification executes outside DB locks via owner outbox and stable references; incomplete/unknown verification blocks required gates.
- Config drift after live invalidates dependent evidence and blocks newly affected capabilities under policy; suspend/revalidate is audited, never reverse posted transactions automatically.

## Recovery, errors and permissions
- [Operation recovery](../../contracts/operation-recovery.md): `POST /operations` with a stable registration `Idempotency-Key` and `{operationType,sourceType,sourceId,sourceVersion,branchId?}` -> `201 Operation`; uncertain registration reuses its original key or source/action discovery.
- `Operation` uses `id,operationType,sourceType,sourceId,sourceVersion,branchId?,state,commandKey,createdAt,updatedAt,version,result?{resourceType,resourceId,resourceVersion},safeErrorCode?,nextCheckAt?,allowedActions[]`; no `operationId` response field. Bind domain `Operation-Id: Operation.id`, `Idempotency-Key: Operation.commandKey` and applicable `If-Match`; final source response commits atomically, validation workers retain checkpoints.
- Stable client source UUID/version zero is only for allowlisted draft/resource creation with create-permission/scope checks and registered UUID uniqueness. Registration has no business side effects; opening publication, go-live and financial posts require actual persisted owner drafts/reviews and current revisions, never a synthetic version-zero source.
- Scoped authoritative `GET /operations?branchId=&sourceType=&sourceId=&cursor=` returns shared `Page<Operation>`; `GET /operations/{id}` returns `Operation`, and owner result reads reauthorize separately.
- States follow `PREPARED -> RUNNING -> SUCCEEDED|FAILED|RECONCILING`, `RECONCILING -> SUCCEEDED|FAILED`, `PREPARED -> CANCELLED`; terminal results are immutable. `FAILED` requires owner-proven absence of a successful effect needing reconciliation, never a timeout.
- Unknown results never get a new key; external dependencies stay reconciling and import recovery follows its original job/checkpoints rather than another opening publication.
- Shared problem envelope `{type,status,code,title,correlationId,fieldErrors}`: `401/403`, inaccessible `404`, `428 PRECONDITION_REQUIRED`, `412 VERSION_CONFLICT`, `409 IDEMPOTENCY_PAYLOAD_MISMATCH|OPERATION_BINDING_MISMATCH|SOURCE_OPERATION_ACTIVE`; no separate `message`/`retryable` envelope.
- `409 PREVIEW_STALE|READINESS_STALE|OPENING_UNRECONCILED|SCOPE_BUSY|APPROVAL_STALE|PROVIDER_SETTLEMENT_REQUIRED|RESTORE_EVIDENCE_STALE|CALIBRATION_STALE`; `422 INVALID_UNIT_MAPPING|TAX_BASIS_REQUIRED|EVIDENCE_INVALID|CAPABILITY_UNSUPPORTED`.
- Grants separate setup-view/configure, mapping/import-link, calibration-ack, financial-review, approve-go-live and suspend; owner grants and independent approvals are rechecked, never inherited from wizard completion.
- Publish `OnboardingConfigurationApplied`, `ReadinessInvalidated`, `BranchActivated`, `BranchSuspended` through outbox with inbox deduplication; consumers cannot repost openings or loosen gates.

## Verification and limits
- Test preset preview/apply idempotency, overrides, no invented tax/stock, unauthorized branch/financial data and stale owner-version rollback.
- Test trial import leaves owners unchanged, source-unique openings survive checkpoint restart, reconciliation blocks differences and later GL activation does not repost balances.
- Test wrong printer/profile, Urdu/barcode physical proof, restore-boundary change, independent approval and provider gate in both release phases.
- Test concurrent go-live/import/config change plus lost response/reload yields one authorized activation with accurate capabilities.
- Require [pilot acceptance](../../pilot-acceptance.md); secure initial owner provisioning, owner APIs and real device/provider evidence are implementation prerequisites, not bypasses supplied by onboarding.
