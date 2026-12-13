# Payment settlement — backend design

> **Core-first delivery priority (8 December 2026):** C2/C3 cash/manual reconciliation; provider settlement gates before integrated-provider production. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../features/payment-settlement/README.md) · [Frontend](../../frontend/features/payment-settlement/README.md) · [Architecture](../../architecture.md)

## Boundary and activation
- Required operational control before integrated provider production in any phase; GL remains an asynchronous Phase-2 consumer, not a prerequisite ledger clone.
- `SettlementImportService`, `SettlementMatcher`, `SettlementReviewService` and `DisputeService` own provider evidence/decisions only.
- `PosSettlementPort`, `CreditSettlementPort` and `PurchaseSettlementPort` resolve their own verified funding, fees/adjustments and monetary source caps.
- [Owner handoffs](../../contracts/owner-handoffs.md) specifies settlement fee/dispute ownership extensions and source guards; these are specified, not implemented, and provider production is gated on tested owner integration.
- POS retains sales/tenders/refunds/cash; credit AR and purchase AP are not copied into reconciliation tables; inventory/MWA/batch are never altered by a match.
- Provider adapter activation requires authenticated lookup/webhook/report semantics, identity scopes, amounts, retry behavior and production acceptance evidence.
- Tenant/branch/account authorization is mandatory; PKR money is decimal `NUMERIC(19,2)` and raw fee intermediates use shared higher precision.

## Evidence records and uniqueness
- `settlement_account(id,tenant_id,provider,external_account_ref,credential_ref,currency,cutoff_timezone,policy_version,state)` links approved branches.
- `settlement_import(id,account_id,source_kind,file_hash?,protected_file_ref?,provider_cursor?,period_from,period_to,format_version,state,version)` stores trusted provenance.
- `settlement_event(id,account_id,event_kind,provider_event_id,provider_transaction_id,original_reference?,amount,currency,event_at,payout_ref?,digest)` is immutable.
- Unique tenant/account/provider-event identity plus kind follows verified provider scope; fallback canonical identity is adapter-defined and must distinguish genuine repeated fees.
- File hash deduplicates identical evidence, but event uniqueness across reports prevents renamed/reissued files from posting the same economic fact twice.
- `settlement_correction(original_event_id,replacement_event_id,reason,approval_ref)` preserves changed provider evidence instead of overwriting imported amounts.
- `settlement_match(id,event_id,owner_type,owner_source_id,allocated_amount,state,source_version,version)` retains allocations, not an independent receivable balance.
- `settlement_exception(id,event_id?,kind,assignee_id,due_at,state,reason,evidence_ref)` distinguishes unverified, unmatched, ambiguous and owner-posting failures.
- `settlement_approval(import_id,control_hash,event_manifest_hash,source_versions,reviewer_id,reason)` binds exact approved evidence and decisions.
- `settlement_owner_effect(event_id,owner_type,owner_operation_ref,amount,effect_kind)` is source-unique; the owner owns the monetary record.
- `settlement_dispute(id,account_id,capture_ref,provider_dispute_id,amount,deadline,state,hold_ref?,final_adjustment_ref?,version)` is unique per provider dispute scope.
- `settlement_history` and `settlement_control_snapshot` are immutable audit/control records; no editable cash/bank/AR/AP balance columns exist here.
- Index tenant/account/period/state, external references, exception state/dueAt and dispute deadline; secret payloads are encrypted references with retention policy.

## Read and import APIs
- Paths below start `/api/v1`; [browser session](../../contracts/browser-session.md) and [read models](../../contracts/read-models.md) govern transport/scoping/freshness.
- Every collection/history DTO sketch extends `Page<T> = {items:T[],nextCursor:string|null,asOf:timestamp,sourceWatermark?:string,completeness:COMPLETE|LAGGING|PARTIAL}`; abbreviated examples cannot omit the envelope. Collections accept `cursor`/`limit` (50 default, 200 maximum), stable ID-tiebroken sorting and `400 CURSOR_INVALID`.
- Detail DTOs extend shared `Detail<T>` with `id,version,state,allowedActions` and matching `ETag`; capabilities are additive. Sync/match/apply/submission status DTOs extend the shared job schema, including its `operationId` reference and safe result fields; they do not redefine Operation.
- `GET /settlement/accounts?branchId=&cursor=` -> `{items:[id,provider,currency,state,activationChecks],nextCursor}` without credential values.
- `GET /settlement/accounts/{id}` -> `{id,provider,safeAccountReference,branchIds,currency,cutoffTimezone,policyVersion,state,activationChecks,capabilities,version}` with `ETag`; `GET /settlement/accounts/{id}/history?cursor=` returns paged actor/action/reason/verification/operation references.
- `POST /settlement/accounts` `{provider,externalAccountRef,credentialSecretRef,branchIds,currency,cutoffTimezone,policyRef}` -> `{accountId,state:UNVERIFIED,version}`.
- `POST /settlement/accounts/{id}/verify` `{testEvidenceRefs,policyVersion}` -> `{state,missingChecks,version}`; production enable remains gated by approved acceptance.
- `POST /settlement/imports` `{accountId,periodFrom,periodTo,formatVersion,filename,byteLength,sha256}` -> `201 {importId,scopedUploadUrl,state:UPLOADED,version}`.
- `POST /settlement/imports/{id}/validate` `{checksum,declaredControlTotals}` -> `202 {validationId,state}`; server verifies actual content/hash and stages only.
- `POST /settlement/accounts/{id}/sync-runs` `{from,to,cursor?}` -> `202 {runId,state}`; `GET /settlement/sync-runs/{runId}` returns watermark/counters/exceptions.
- `GET /settlement/imports?accountId=&branchId=&state=&cursor=` -> `{items:[id,period,state,controlDifference,version],nextCursor,asOf}`.
- `GET /settlement/imports/{id}` -> `{state,coverage,totals,controlHash,counts,exceptions,version,capabilities}` with `ETag`.
- `GET /settlement/imports/{id}/rows?state=&kind=&cursor=` -> `{items:[eventId,kind,safeReference,amount,currency,candidateMatches,ownerEffectRef],nextCursor}`.
- `GET /settlement/imports/{id}/history?cursor=` -> `{items:[actorId,action,reason,occurredAt,operationId,ownerRefs],nextCursor}`.
- `GET /settlement/exceptions?accountId=&branchId=&state=&cursor=` and `GET /settlement/exceptions/{id}` return kind/assignee/deadline/evidence/owner refs/version.
- `GET /settlement/disputes?accountId=&state=&cursor=` and `GET /settlement/disputes/{id}` return capture/amount/deadline/state/evidenceRefs/owner effects/version.
- `GET /settlement/disputes/{id}/history?cursor=` returns paged provider/local decisions and appeal acknowledgement references.

## Review and resolution commands
- `POST /settlement/imports/{id}/match-runs` `{rulesVersion}` -> `202 {runId,state}`; `GET /settlement/match-runs/{runId}` returns counters/progress/conflicts.
- `POST /settlement/imports/{id}/matches` `{eventId,allocations:[ownerType,sourceId,sourceVersion,amount],reason}` -> `{matchId,state,version}`; only verified exact identities auto-match.
- `POST /settlement/imports/{id}/approve` `{controlHash,eventManifestHash,sourceVersions,reason}` -> `{approvalId,state:REVIEW,version}` under independent-review policy.
- `POST /settlement/imports/{id}/apply` `{approvalId,controlHash}` -> `202 {runId,state}`; `GET /settlement/apply-runs/{runId}` returns committed owner effects/pending/rejected items.
- `POST /settlement/imports/{id}/close` `{controlHash,carryForwardExceptionIds,reason}` -> `{state:CLOSED,controlSnapshotId,version}` only if no unexplained differences.
- `POST /settlement/exceptions/{id}/resolutions` `{resolution,ownerSourceRef?,approvalId?,evidenceRef,reason}` -> `{state,ownerOperationRef?,version}`; no arbitrary balance DTO.
- `POST /settlement/imports/{id}/corrections` `{originalEventId,replacementEvidenceRef,reason,approvalId}` -> `{correctionId,state,version}`; reversals use owner ports.
- `POST /settlement/disputes` `{accountId,providerDisputeId,captureRef,amount,reasonCode,deadline,evidenceRef}` -> `{disputeId,state:OPEN,version}` after verified provider identity.
- `POST /settlement/disputes/{id}/evidence-submissions` `{evidenceRefs,statement,expectedProviderVersion}` -> `202 {submissionId,state}`; `GET /settlement/disputes/{id}/submissions/{submissionId}` returns safe acknowledgement/status.
- `POST /settlement/disputes/{id}/decisions` `{verifiedProviderDecisionRef,outcome,amount,approvalId?,reason}` -> `{state,ownerEffectRef?,version}`; free-text outcome cannot prove a provider debit.
- Exception lifecycle `OPEN -> INVESTIGATING -> OWNER_ACTION_PENDING -> RESOLVED`; dispute `OPEN -> EVIDENCE_PENDING -> SUBMITTED -> WON|LOST|WITHDRAWN` keeps provisional hold separate.

## Matching, posting and transaction rules
- Validate bounded CSV/OOXML formats, file signatures, declared limits and text identifiers; reject formulas/macros/external links and escape formula-like export cells.
- API imports persist watermark and event rows atomically per adapter page; signed callback/query verification precedes economic matching.
- Match by provider account/reference/event kind plus amount/currency/source; ambiguity remains review, never nearest-date automatic posting.
- Lock owner payment/source guards and reconciliation document/event guards in the shared global order; validate source version and allocation cap after locking.
- Each approved effect transaction invokes the selected owner's source-unique settlement adjustment/fee method, writes match/effect checkpoint/audit/outbox and operation result slice together.
- Multi-row apply is explicitly checkpointed, not falsely all-or-nothing; aggregate operation succeeds only when its manifest completes and records all committed effect references.
- Owner `recordCharge` accepts `{providerAccountId,providerEventId,eventKind,evidenceDigest,fundingOrPayoutRef,fee,tax,withholding,branchAllocations,approvalRef}` and returns `{ownerEffectId,economicOperationId,amount,version}` per owner handoffs. Uniqueness `(tenant,providerAccount,eventId,eventKind)` and canonical evidence hash make replay return the same immutable charge and changed evidence conflict, not a second ledger.
- `recordDisputeTransition` consumes `{disputeRef,originalFundingRef,verifiedProviderEventRef,state,principalAmount,effectiveAt,approvalRef}`; final loss replaces held exposure. Provider facts beyond remaining entitlement are quarantined, not silently capped or discarded; owner effect detail/history and scoped POS/credit/purchasing `settlement-effects` pages provide recovery.
- Credit/purchase settlement ports are required only for their sources; never route an AP disbursement through POS or infer a new AR item from a chargeback.
- Owner funding guards include allocated tenders, confirmed/pending refunds and dispute exposure; provisional hold/final chargeback transitions cannot debit twice.
- Control snapshots derive opening/closing, captures/refunds/fees/holds/releases/payouts from evidence and owner facts; differences need named exceptions and signed carry-forward.
- Publish owner fee/adjustment events for later GL and reconciliation notifications through outbox; no consumer mutates the original invoice gross or recreates a tender.
- External appeals/provider queries run outside DB locks with stable references; timeout is `RECONCILING` until verified, not permission to issue another refund.

## Recovery, permissions and errors
- [Operation recovery](../../contracts/operation-recovery.md): `POST /operations` with a stable registration `Idempotency-Key` and `{operationType,sourceType,sourceId,sourceVersion,branchId?}` -> `201 Operation`; uncertain registration reuses its original key or source/action discovery.
- `Operation` uses `id,operationType,sourceType,sourceId,sourceVersion,branchId?,state,commandKey,createdAt,updatedAt,version,result?{resourceType,resourceId,resourceVersion},safeErrorCode?,nextCheckAt?,allowedActions[]`; no `operationId` response field. Domain commands bind `Operation-Id: Operation.id`, `Idempotency-Key: Operation.commandKey` and applicable `If-Match`; changed payload conflicts and final source result commits atomically.
- Stable client source UUID/version zero is only for allowlisted draft/resource creation with create-permission/scope checks and registered UUID uniqueness. Registration has no business side effects; fee/dispute adjustments, refunds and other financial posts require actual persisted owner drafts/reviews and current revisions, never a synthetic source.
- Scoped authoritative `GET /operations?branchId=&sourceType=&sourceId=&cursor=` returns shared `Page<Operation>`; `GET /operations/{id}` returns `Operation`. Checkpoints stay on the authorized apply/job resource linked by `result`, not additional Operation fields.
- States follow `PREPARED -> RUNNING -> SUCCEEDED|FAILED|RECONCILING`, `RECONCILING -> SUCCEEDED|FAILED`, `PREPARED -> CANCELLED`; terminal results are immutable. `FAILED` requires owner-proven absence of a successful effect needing reconciliation; partial apply/uncertain provider work remains reconciling rather than falsely failed.
- Unknown outcomes never use a new key; a crash resumes row checkpoints/external reconciliation under the original operation rather than reapplying fees/refunds.
- Enforce account/branch view/import/match/review/close/dispute/evidence/export grants plus owner adjustment rights; approval self-review restrictions and field masking apply to APIs/exports.
- Shared problem envelope `{type,status,code,title,correlationId,fieldErrors}` includes `401/403`, inaccessible `404`, `428 PRECONDITION_REQUIRED`, `412 VERSION_CONFLICT`, `409 IDEMPOTENCY_PAYLOAD_MISMATCH|OPERATION_BINDING_MISMATCH|SOURCE_OPERATION_ACTIVE`; no separate `message`/`retryable` envelope.
- `409 EVENT_CONTENT_CONFLICT|AMBIGUOUS_MATCH|SOURCE_ALREADY_ALLOCATED|APPROVAL_STALE|CONTROL_DIFFERENCE|OWNER_EFFECT_PENDING|DISPUTE_EXPOSURE_CONFLICT`; `422 UNSUPPORTED_CURRENCY|INVALID_REFERENCE|UNVERIFIED_PROVIDER|INVALID_CONTROL_TOTAL`.
- `413 FILE_LIMIT_EXCEEDED`, `415 UNSUPPORTED_FORMAT`, `503 PROVIDER_UNAVAILABLE`; transport errors do not prove any owner monetary failure.

## Verification and production gate
- Test renamed/reissued files, same reference across accounts, changed payload, refund-before-capture, duplicate API pages and restart after owner commit.
- Test PKR 10,000 capture minus 1,000 refund minus 200 fee equals 8,800 payout, partial payout/reserve carry-forward and exact source controls.
- Test concurrent matches/fee apply/refund/dispute, independent approval, branch-limited views, protected evidence and unchanged invoice/AR/AP unless the owner explicitly posts.
- Require [pilot acceptance](../../pilot-acceptance.md), provider-specific semantics, daily exception ownership and implemented owner charge/dispute ports before production; GL availability cannot waive this gate.
