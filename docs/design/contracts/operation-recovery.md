# Durable operation discovery and uncertain-outcome recovery

[Contract catalog](README.md) · [Architecture](../architecture.md) · [Interaction patterns](../frontend/interaction-patterns.md)

## Purpose and ownership

Provide one authorized discovery surface for critical domain commands without creating a universal command executor or second stock/payment ledger. The existing domain command receipt remains authoritative. A registered operation is durable before dispatch, so a browser reload can rediscover work even if it never received a sale, payment, payroll or job ID.

Every financial, stock, reservation, approval, import-post, bulk allocation, privacy-destructive, restore-cutover and externally dispatched command must adopt this contract before its UI ships. Ordinary versioned master edits can recover by reading the resource revision. Each owner registers an allowlisted operation type and permission resolver; unrecognized types are rejected.

Implementation status: an internal DB-only `LocalCommandExecutor` now supports atomic successful receipts, input binding and owner-authorized replay of minimal result references. It has no installed command producer or HTTP route and does not implement operation registration, source-action guards, external workflows or discovery below. See [backend status](../../../backend/README.md#local-command-idempotency-foundation) for limitations; this primitive alone does not satisfy the critical-command release gate.

## Persistence and API

`operation_attempt`: `id`, `tenant_id`, `branch_id?`, `actor_id`, `operation_type`, `source_type`, `source_id`, `source_version`, `state`, `command_key`, `payload_hash?`, `domain_receipt_id?`, `provider_reference?` (protected), `result_type/id/version?`, `safe_error_code?`, `created_at`, `updated_at`, `next_check_at?`, `version`. UUID source/attempt identifiers are not authorization. Unique `(tenant_id,operation_type,command_key)`; enforce an owner-defined active source/action uniqueness guard to prevent two fresh keys posting the same reviewed revision. Domain uniqueness still protects source postings after retention cleanup.

| Endpoint under `/api/v1` | Request / response |
| --- | --- |
| `POST /operations` | `Idempotency-Key` registration key; `{operationType,sourceType,sourceId,sourceVersion,branchId?}`. Authorize source and operation. `201 Operation` + Location, or prior result for identical retry; no money/stock action. Response includes server-created `commandKey`. |
| `GET /operations` | `branchId?,sourceType?,sourceId?,operationType?,state?,cursor?,limit?`; own operations by default, separate permission for assigned till/team recovery. `200 {items:Operation[],nextCursor,asOf,completeness}` under shared Page rules. Filter branches before paging; no raw customer/payment payloads. |
| `GET /operations/{id}` | `200 Operation`, live source/operation authorization and no-store. Cross-scope/not-visible returns `404`; absence is not proof that a provider action failed. |
| `POST /operations/{id}/reconcile` | `Idempotency-Key`, optional reason. `202 Operation`; invokes the registered owner's safe reconciliation routine, never charges/posts again simply to discover status. Unsupported/manual actions return `409 MANUAL_RECONCILIATION_REQUIRED`. |
| `POST /operations/{id}/cancel` | `If-Match`, `Idempotency-Key`, reason. Cancels PREPARED only under lock when no command has claimed it. `200 CANCELLED`; started/uncertain returns `409 OPERATION_ALREADY_STARTED`. Business cancellation/refund is a separate owner command. |

`Operation` response: `id`, `operationType`, `sourceType`, `sourceId`, `sourceVersion`, `branchId?`, `state`, `commandKey`, `createdAt`, `updatedAt`, `version`, `result?{resourceType,resourceId,resourceVersion}`, `safeErrorCode?`, `nextCheckAt?`, `allowedActions[]`. Never expose payload hash/provider credentials or unrestricted result URLs. Result fetches reauthorize separately. `commandKey` is an idempotency identity, not a credential.

## State machine and command binding

`PREPARED → RUNNING → SUCCEEDED | FAILED | RECONCILING`; `RECONCILING → SUCCEEDED | FAILED`; `PREPARED → CANCELLED`. FAILED means the owner proved no successful effect requiring further reconciliation, not a timeout. Terminal results are immutable; later refund/reversal is a new source-linked operation. A provider success followed by stock-post failure remains RECONCILING until the owner completes or compensates and records that resolution explicitly.

1. Save a server-side draft/attempt first. Register its intended operation with the current immutable revision. Registration timeout: query source/action operations; retry registration only with the same registration key. Duplicate active source registration returns the existing attempt to an authorized actor or `409 SOURCE_OPERATION_ACTIVE` without leaking another actor's data.
   For allowlisted **resource/draft creation only**, registration may instead reserve a stable client-generated source UUID with `sourceVersion:0`. Authorize create permission and verified branch, reject an already claimed/existing source ID, and persist its tenant/type/actor ownership in the operation record. The owner create command must use that reserved UUID and commit resource plus result atomically. UUID reservation itself has no stock, money or approval effect. Financial/stock posting cannot use version-zero creation to skip a persisted reviewed owner draft. Reload can discover the create intent by authenticated actor/type/branch even if its UUID was lost locally.
2. Review and submit the normal domain command with `Operation-Id`, `Idempotency-Key: commandKey`, expected version, and step-up proof where required. Only the server computes canonical payload hash. Bind operation type/source/version/actor scope to the route and payload; mismatch is `409 OPERATION_BINDING_MISMATCH`. Registration is not financial approval.
3. Local DB-only operations lock attempt/source, validate, mutate domain state, append outbox/audit and finalize command receipt and SUCCEEDED in one transaction. A rollback leaves no domain effect; a safe separate handler can record a validation failure. A crashed transaction left at PREPARED can be retried under the same identity after authoritative database recovery.
4. External operations persist RUNNING and dispatch intent before provider I/O. Stable provider idempotency/reference plus inbox callback dedupe protects retries. Lost response becomes RECONCILING; expired worker lease permits status inquiry, not blind capture. A lease is not evidence of failure.
5. After reload, discover assigned unresolved attempts and fetch authoritative owner results. UI blocks conflicting actions for that source/till, not every unrelated tenant workflow. On expiry, sign in again and reauthorize discovery; an authorized supervisor may recover an offboarded employee's attempts without impersonation.
6. A not-found record, stale replica, failed poll, `503` or network timeout must never enable a new payment key. Recovery reads use primary/authoritative storage. Escalate missing retained evidence; domain/provider business reference checks are required before declaring failure.

## Retention, races and security

- Retain unresolved attempts indefinitely until resolved or formally investigated; never TTL-delete a pending payment. Keep terminal recovery references at least for the greater of configured audit retention and provider dispute/retry windows. Retain minimal source/key tombstones when detailed payload retention expires; legal holds prevail.
- Registration creates no stock reservation. Stock/safety/price/credit revalidation occurs in the owner transaction. Another user cannot mutate the registered payload; source edits invalidate review and require a new version/attempt only after prior outcome is resolved.
- Idempotent replies reauthorize live; never cache forbidden receipts globally. Page/filter/field permissions protect payroll, buyer evidence and provider details. Rate-limit polling; return `Retry-After` for bounded in-progress/reconciliation.
- Restore keeps dispatch write-fenced until operations, outbox and provider references reconcile. Restoring an older database cannot make a previously captured payment safe to repeat.

## Coverage and acceptance

Owners include POS post/return/tender/cash-close, credit collections, purchasing receipt/invoice/payment, inventory adjustment/count/transfer, reservations/fulfillment, payroll lock/payout, GL journals/reconciliation, import posting, sourcing bulk generation, device job requests and platform jobs. Module designs define their result types and manual escalation roles. Physical print uncertainty is not financial uncertainty and follows hardware evidence states.

Test timeout before registration, after registration, after local commit and after provider dispatch; reload with only authenticated context; same key/different body; two operators on the same source; expired sessions; lost callbacks; revoked branches; lease takeover and restore. Assert one business posting, one provider charge where provider idempotency supports it, and visible RECONCILING otherwise. No fake success or automatic new-key resubmission.