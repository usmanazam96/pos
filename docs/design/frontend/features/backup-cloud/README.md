# Backup and recovery — frontend design

> **Core-first delivery priority (8 December 2026):** Recoverable design throughout core; C6 isolated restore acceptance; E1 managed cloud/multi-device. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../../features/backup-cloud/README.md) · [Backend](../../../features/backup-cloud/README.md) · [Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md)

## Scope, roles and routes

`/app/recovery` is a privileged readiness/status workspace; `/app/recovery/runs/:id` and `/app/recovery/drills/:id` show immutable evidence and job progress. Basic encrypted backup and successful isolated restore are Phase 1 production gates, even if the richer administration screens ship in Phase 2. Do not use missing UI as permission to omit operational recovery.

Separate status readers, policy administrators, drill operators and deployment recovery approvers. Ordinary tenant owners never receive a shared-database archive download or a one-click live restore action.

## Screen layout

| Panel | Required content | Action boundary |
| --- | --- | --- |
| Readiness | Last verified snapshot age, agreed RPO/RTO, key readiness, missed runs, last drill result | Distinguish measured evidence from requested targets. |
| Policy | Schedule/timezone, retention, destination/key references, approved recovery targets, enabled state | Versioned save; no plaintext secrets. |
| Runs | Snapshot time, state, covered branches, expiry, verification status | Inspect metadata; not archive contents. |
| Run detail | Progress, manifest digest, schema/app version where exposed, safe failure and hold status | Request allowed drill/hold/deletion with reason. |
| Drill detail | Isolated target reference, validation/check results, gaps, measured loss/time | Failed/incomplete reconciliation blocks cutover. |
| Cutover review | Exact source/target digest, cutoff, approvals and fencing status | Deployment-authorized request only, never direct database restore. |

Use `RecoveryReadiness`, `RunTimeline`, `ReconciliationChecks` and shared `JobStatusPanel`. No progress percentage unless verified counts exist. Status “COMPLETE” means verified backup artifacts; it does not mean a successful restore drill.

## Accepted design API bindings

Paths are under `/api/v1`.

These bindings are documentation design, not deployed endpoints. [Platform reads](../../../contracts/platform-reads.md#backup-policies-readiness-and-recovery-requests) specifies DTOs; [read models](../../../contracts/read-models.md) and [pilot acceptance](../../../pilot-acceptance.md) govern freshness and required evidence. Use [browser session](../../../contracts/browser-session.md), with an opaque same-origin `Secure`, `HttpOnly` cookie and server-only tokens, for sign-in, step-up and context switching.

- `GET /backup/policy` loads `BackupPolicy`/ETag before `PUT /backup/policy`; `GET /backup/readiness` loads target/evidence freshness. `POST /backup/readiness-checks` requests checks; list/detail `GET /backup/readiness-checks` and `/{id}` restores their persisted progress and outcome.
- `POST /backup/runs` starts an authorized recovery set; `GET /backup/runs` and `/backup/runs/{id}` display tenant-safe status.
- `POST /backup/restore-drills` takes runId, isolatedTargetRef and reason; `GET /backup/restore-drills` discovers jobs and `GET /backup/restore-drills/{id}` provides checks/gaps.
- `POST /backup/restore-drills/{id}/cutover-requests` requires approvalRefs, cutoffAt, targetDigest and reason.
- Run hold/deletion requests and hold releases use the backend's explicit `/holds`, `/deletion-requests` and `/backup/holds/{id}/releases` commands.
- Use command keys and current versions; no automatic mutation retries. Shared-database coverage errors require deployment support, not retry as another tenant.

Use list/detail `GET /backup/holds` and `/{id}`, `/backup/cutover-requests` and `/{id}`, and `/backup/deletion-requests` and `/{id}` for `BackupHold` and recovery job DTOs. Show approval expiry, fencing state, unresolved gaps and deletion blockers without exposing shared archive data or other tenants' hold identities. Policy edits invalidate old readiness evidence; COMPLETE backup, PASSED drill and VERIFIED cutover are independent facts.

## Workflow and exceptional states

Run lifecycle displays SCHEDULED, SNAPSHOTTING, UPLOADING, VERIFYING, COMPLETE or FAILED. Keep the previous last-valid snapshot visible while a newer run fails. Drill lifecycle displays VALIDATING, RESTORING, RECONCILING and PASSED/FAILED; cutover is a separate approval/fencing workflow.

Corrupt archive, missing key, schema mismatch, non-isolated target, retention hold or incomplete coverage each gets a specific safe message. Critical confirmations identify affected scope, data-loss cutoff and approval expiry. Poll only while active/visible with bounded backoff; a closed page does not stop server work. [Operation recovery](../../../contracts/operation-recovery.md) durably registers `POST /operations {operationType,sourceType,sourceId,sourceVersion,branchId}` before a command with `Operation-Id` and `Idempotency-Key`; recover via scoped `GET /operations`/`GET /operations/{id}` even when the job ID was lost. Show PREPARED/RUNNING/SUCCEEDED/FAILED/RECONCILING/CANCELLED separately from backup/drill state; local receipt commits atomically, unknown external work stays RECONCILING and cannot be retried under a new key. A rejected deletion appears in its failed receipt; a later-blocked accepted job remains visible in deletion status.

No secret reveal, archive URI, cross-tenant filename or raw check artifact in general status screens. Sensitive evidence opens only through authorized artifact access. Audit records all destructive/elevated requests; browser controls cannot implement fencing themselves.

## Accessibility and acceptance

Show timelines as labeled step lists and reconciliation results as a semantic table, not red/green-only dots. On phones prioritize last valid backup, unresolved failures and current drill; lengthy cutover review remains explicit. Urdu directions do not reverse digests, version strings or timestamps.

1. Interrupted upload leaves last valid backup unchanged and never enables restore of incomplete artifacts.
2. Tenant reader cannot obtain shared archive data or request production cutover.
3. A failed reconciliation or expired approval prevents cutover and states why.
4. Duplicate run/drill requests recover one tracked job; refreshed pages display persisted state.
5. Legal hold blocks deletion without hiding the failed request; missing key and schema errors remain actionable.
6. Keyboard and screen-reader operators can distinguish backup verification from successful recovery evidence.
7. Reload restores policy, current readiness, holds and cutover/deletion jobs; stale evidence or lost responses cannot enable cutover or bypass held deletion.