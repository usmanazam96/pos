# Cloud backup and recovery — backend design

> **Core-first delivery priority (8 December 2026):** Recoverable design throughout core; C6 isolated restore acceptance; E1 managed cloud/multi-device. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

## Delivery gate and scope
- Proposed implementation of [requirements](../../../features/backup-cloud/README.md), aligned with [shared architecture](../../architecture.md).
- Runtime follows the shared architecture baseline for Java and Spring versions; Spring Boot modular monolith, PostgreSQL and Flyway; backup execution uses approved PostgreSQL tooling and an isolated worker identity.
- Phase 1 production gate: encrypted scheduled backups in a separate failure domain, monitored failures, controlled keys and a successful isolated reconciled restore.
- Managed cloud administration and multi-device convenience are Phase 2; neither permits postponing Phase 1 recovery evidence.
- Business-approved RPO/RTO, retention and restore compatibility are deployment inputs; no fixed recovery guarantee precedes measurement.
- Backup is not replication, a checkout dependency or an offline-sales mechanism. Live POS remains online-first and independent of object-store availability.

### Installed foundation (not production recovery)
- The internal [encrypted recovery chunk foundation](../../../../backend/README.md#encrypted-recovery-chunk-foundation) provides bounded AES-256-GCM chunks, authenticated recovery-set/object/position/key metadata and an external data-key service port. The [signed recovery inventory foundation](../../../../backend/README.md#signed-recovery-inventory-foundation) adds canonical Ed25519-signed object/chunk checksums and exact-envelope completeness checks. The [signed recovery manifest foundation](../../../../backend/README.md#signed-recovery-manifest-foundation) binds snapshot/coverage/version/retention/completion declarations and required object roles to that inventory, with independently pinned set/key/digest verification. The [manifest wire foundation](../../../../backend/README.md#recovery-manifest-wire-foundation) serializes both signatures and complete metadata with bounded strict parsing; decoded metadata remains unverified. The [encrypted manifest foundation](../../../../backend/README.md#encrypted-recovery-manifest-foundation) encrypts verified signed metadata in one distinct chunk and authenticates, parses and verifies independent pins/both signatures before returning metadata. The [chunk wire foundation](../../../../backend/README.md#recovery-chunk-wire-foundation) serializes one complete encrypted data or metadata envelope per bounded artifact; parsed envelopes remain untrusted until independent pin/inventory verification and authenticated decryption. The [archive foundation](../../../../backend/README.md#recovery-archive-foundation) streams encrypted metadata and canonically ordered data frames, verifying independent pins, exact completeness, envelope checksums and every chunk's AES-GCM authentication without exposing/importing plaintext; failed output must be discarded and success is not restore authority. Completion and coverage remain coordinator assertions, not verified snapshot/publication evidence. Trusted pin storage/snapshot discovery, production key adapters, backup workers, storage integration, restore runners and recovery management APIs remain unimplemented. These foundations do not satisfy the isolated reconciled restore gate.

- The [ten-slice recovery control batch](../../../../backend/README.md#recovery-control-foundations--ten-slice-batch) adds bounded whole-archive pins, immutable-version read-back and verify-before-catalog orchestration; exact deployment coverage and approved compatibility profiles; target isolation policy and integrated preflight; complete eight-owner reconciliation orchestration; precisely timed approved-target comparisons; and non-destructive shared-set retention assessment. Infrastructure/owner evidence and approvals are independently trusted inputs, not client assertions. Production storage/catalog/probe/owner adapters, actual snapshot/import, durable jobs/approval/audit, scheduling, deletion and cutover remain absent. No COMPLETE/PASSED production recovery claim follows from synthetic evidence tests or point-in-time policy results.

## Components and ownership
- `recovery.api.BackupPolicyController`, `BackupRunController` and `RestoreDrillController` expose privileged, tenant-scoped management views.
- `BackupCoordinator` schedules recovery sets, acquires leases and persists state; `SnapshotRunner` invokes pinned-version PostgreSQL tooling with bounded resources.
- `AttachmentSnapshotPort` supplies immutable object versions referenced at the database snapshot boundary and pins them against deletion until publication/abort cleanup.
- `ManifestWriter` builds canonical manifests, records checksums and signs the final manifest through `BackupKeyPort`.
- `ObjectStorePort` supports resumable encrypted uploads, checksum verification, immutable object versions and legal-hold metadata through a configured provider adapter.
- `RestoreRunner` runs only on a fenced recovery worker, never inside the production application's request-serving process.
- `ReconciliationSuite` calls owner-module read-only checks for POS, inventory, batch, supplier sourcing, credit, purchase, attachments and audit.
- `ProductionRecoveryService` requires explicit approvals and cutover fencing; it cannot restore over a running database from a tenant administrator's button click.

## Scope model and consistent snapshot
- Phase 1 backs up the application database as a deployment recovery set using PostgreSQL `pg_dump` plus required attachment objects and release/configuration manifests.
- A shared database dump contains multiple tenants: ordinary tenant APIs expose only their coverage/status, never the shared archive, object listing or download URL.
- A recovery set requires a deployment recovery service identity and approved coverage of all included tenants; one tenant's policy cannot export another tenant's data.
- Application metadata is tenant-scoped: each covered tenant gets its own backup-run/manifest-view record referencing the same opaque `recovery_set_id`.
- Infrastructure scheduling/artifact metadata is managed outside tenant-facing application tables; never represent a shared archive as if it were an isolated tenant export.
- Tenant-only extraction/merge restore is not a Phase 1 capability. Restore the whole set into isolation; selective recovery needs a separately validated design.
- Open a repeatable-read exporter transaction, capture an exported PostgreSQL snapshot and query attachment references/counts using that snapshot.
- Run `pg_dump --snapshot` against that exported snapshot while the exporter remains alive; bound snapshot duration to protect vacuum and production disk space.
- Attachment references point to finalized immutable object versions; concurrent replacement writes a new version, never mutates the object named by the snapshot.
- Publish retention pins before objects could be collected; attachment GC respects active snapshot pins, including the discovery-to-pin race through an agreed GC barrier.
- Include release artifact digest, database major version, Flyway history/checksums, extensions, timezone/configuration definitions and tenant/branch coverage; secrets are references only.
- Phase 1 is full snapshots, without implied point-in-time recovery. Any future WAL/incremental mode must add chain validation and separately measured recovery coverage.

## Tables and invariants
- All application rows include UUID `tenant_id`; optional `branch_id` describes covered branch scope, not permission to download unrelated branches.
- `backup_policy(id, tenant_id, schedule, timezone, retention_days, approved_rpo_seconds, approved_rto_seconds, destination_ref, key_ref, enabled, version)`; unique active policy per tenant.
- `backup_run(id, tenant_id, recovery_set_id, scheduled_for, snapshot_at, state, lease_until, started_at, completed_at, safe_error, version)`.
- Unique `(tenant_id,recovery_set_id)` and `(tenant_id,policy_id,scheduled_for)` with `policy_id` retained as a tenant-qualified FK; index `(tenant_id,state,scheduled_for)`.
- `backup_manifest_view(id, tenant_id, run_id, manifest_digest, schema_version, app_version, key_ref, covered_branch_ids, expires_at, verified_at)`; unique `(tenant_id,run_id)`.
- Detailed object inventory is in the encrypted signed archive manifest; status views contain counts/digests, not plaintext cross-tenant file names or data.
- `backup_hold(id, tenant_id, run_id, reason_ref, placed_by, placed_at, released_at, version)`; unresolved holds block deletion of the entire shared recovery set.
- `restore_drill(id, tenant_id, recovery_set_id, state, target_ref, cutoff_at, started_at, usable_at, measured_rpo_seconds, measured_rto_seconds, result, version)`.
- `restore_check(id, tenant_id, drill_id, module, check_name, expected_digest, actual_digest, result, safe_details_ref)`; unique `(tenant_id,drill_id,module,check_name)`.
- `recovery_approval(id, tenant_id, drill_id, action, actor_id, expires_at, target_digest, state)` binds approval to exact source/target/cutoff, not an arbitrary restore.
- `backup_transfer(id, tenant_id, run_id, opaque_object_id, upload_ref, verified_parts, ciphertext_checksum, state)`; do not expose provider multipart credentials.
- Tenant-qualified foreign keys and checks enforce positive policy targets, nonnegative measured durations and completion only with verified manifest evidence.
- Backup must preserve `numeric(19,2)` money, `numeric(20,6)` quantities and `numeric(24,8)` intermediate unit prices without conversion to floating point.

## Administrative REST contracts
- Accepted missing read/job DTOs are defined in [platform reads](../../contracts/platform-reads.md#backup-policies-readiness-and-recovery-requests); this closes a design gap, not a runtime implementation claim.
- `GET /backup/policy` returns the editable policy/ETag; `GET /backup/readiness` returns current-policy evidence, last verified snapshot and measured drill results. `GET /backup/readiness-checks` and `/{id}` discover persisted checks, including stale/failed results.
- `GET /backup/restore-drills`, `/backup/holds` and `/backup/holds/{id}` expose scoped drill/hold discovery. `GET /backup/cutover-requests` and `/{id}`, and `GET /backup/deletion-requests` and `/{id}`, expose reloadable request state, approval expiry, fencing or blocked reasons, never infrastructure credentials.
- Persist readiness checks, cutover requests and deletion requests with tenant-qualified source links, operation ID, current version and immutable approval/evidence references. A command rejected before job creation remains discoverable via its failed operation receipt; an accepted but subsequently blocked deletion keeps its job.
- Browser access follows [browser session](../../contracts/browser-session.md); [operation recovery](../../contracts/operation-recovery.md) requires durable `POST /operations` registration before domain commands, `Operation-Id` plus `Idempotency-Key`, and scoped `GET /operations`/`GET /operations/{id}` recovery. Local receipt/result commit atomically; unknown external work stays `RECONCILING` with the original key.
- Use [read models](../../contracts/read-models.md) for coverage and bounded discovery; [pilot acceptance](../../pilot-acceptance.md) requires reload, held-deletion, expired approval and lost-response evidence. Shared-set blockers must not reveal other tenants' hold identities.
- All paths use `/api/v1`, tenant derives from verified identity, and deployment actions additionally require the recovery service's deployment authorization.
- All command POSTs require `Idempotency-Key`; unique `(tenant_id,operation,key)` stores actor, canonical request hash and durable response; hash reuse mismatch is `409 IDEMPOTENCY_CONFLICT`.
- Edits and existing-resource commands require `If-Match`; absent/stale preconditions return `428 PRECONDITION_REQUIRED`/`412 VERSION_CONFLICT`.
- `PUT /backup/policy`: `{schedule,timezone,retentionDays,rpoSeconds,rtoSeconds,destinationRef,keyRef,enabled}` → `{policyId,nextRunAt,readiness,version}`.
- `POST /backup/readiness-checks`: `{policyId}` → `202 {checkId,state}`; checks write/read/decrypt permissions, quota, provider compatibility and key availability without a data export.
- `POST /backup/runs`: `{policyId,reason}` → `202 {runId,state}`; coordinator joins/creates an authorized deployment set, or returns `409 DEPLOYMENT_COVERAGE_REQUIRED`.
- `GET /backup/runs?cursor=` → `{items:[runId,snapshotAt,state,verifiedAt,coverage,expiresAt],nextCursor}` restricted to tenant metadata.
- `GET /backup/runs/{id}` → `{state,manifestDigest,keyReadiness,lastError,progress,version}`; no archive URI or credentials.
- `POST /backup/restore-drills`: `{runId,isolatedTargetRef,reason}` → `202 {drillId,state}`; `422 TARGET_NOT_ISOLATED`, `409 BACKUP_NOT_VERIFIED|SCHEMA_UNSUPPORTED`.
- `GET /backup/restore-drills/{id}` → `{state,checks,measuredRpoSeconds,measuredRtoSeconds,unresolvedGaps,version}`.
- `POST /backup/restore-drills/{id}/cutover-requests`: `{approvalRefs,cutoffAt,targetDigest,reason}` → `202 {requestId,state}`; deployment approval and completed drill required.
- `POST /backup/runs/{id}/holds`: `{reasonRef}` → `{holdId,state,version}`; `POST /backup/holds/{id}/releases`: `{approvalRef,reason}` → `{state,version}`.
- `POST /backup/runs/{id}/deletion-requests`: `{approvalRef,reason}` → `202 {requestId,state}`; `409 LEGAL_HOLD|RETENTION_ACTIVE|DEPENDENCY_EXISTS`.
- Shared architecture error envelope `{type,status,code,title,correlationId,fieldErrors}` uses safe diagnostics; `401` unauthenticated, `403` insufficient recovery scope, `404` for inaccessible IDs.

## State machines, transactions and recovery execution
- Backup states: `SCHEDULED → SNAPSHOTTING → UPLOADING → VERIFYING → COMPLETE`; failures become `FAILED`, interruptions retain resumable upload state where valid.
- Only `COMPLETE` manifests advance the last-valid-backup pointer; publish manifest last after verifying every required object and signature.
- Worker leases and transitions commit in short DB transactions; subprocess execution, encryption and cloud I/O occur outside row locks.
- An expired snapshot transaction cannot be resumed as the same consistent snapshot; abandon that artifact and create a new run linked to the failed attempt.
- Upload retries preserve recovery-set/object identity and verify ciphertext checksums; an incomplete multipart upload is never a valid backup.
- Restore states: `REQUESTED → VALIDATING → RESTORING → RECONCILING → PASSED|FAILED`; separate cutover states `AWAITING_APPROVAL → FENCED → SWITCHING → VERIFIED|ABORTED`.
- Validate archive completeness/signature, decryption keys, extension/tool compatibility and target emptiness before importing data; refuse overwrite of existing instances.
- Isolation blocks email/SMS/push, storefront/FBR/payment calls, hardware commands and outbound jobs; restored outbox rows cannot trigger real-world effects during a drill.
- Restore pinned schema/app versions first, verify Flyway checksums, then separately rehearse any supported upgrade; never silently migrate an incompatible archive.
- Reconcile stock/reservations/MWA through inventory, lot/recall/provenance through batch, supplier assignments/offers/receipt provenance through sourcing and purchase.
- Reconcile invoices/tenders/cash sessions through POS, AR through credit, AP through purchase, attachment count/hash/references and audit continuity through their owners.
- Core postings remain one database transaction through module interfaces, with no `REQUIRES_NEW`; restored invariants must match that atomicity, including reservations and source events.
- Posted records remain immutable; mismatches block the gate or require approved owner-module reversal/correction, never a recovery script rewriting posted amounts.
- Cutover fences old writers and outbound workers; record business-approved data-loss boundary, retain prior environment for controlled rollback, and verify new writer uniqueness.
- Reconcile external actions after cutoff before releasing restored outboxes; payment unknowns remain reconciling and hardware uncertain output is not automatically replayed.

## Security, scheduling and events
- Encrypt backups and transport; envelope keys live in a separate key service with audited least-privilege access, rotation and tested emergency recovery access.
- Never put plaintext secrets in archives; restore secret references through a separate controlled bootstrap and retain old decrypt keys until all dependent backups expire.
- Retention worker checks all tenant holds, approvals, shared-set retention and future chain dependencies; provider object lock is additional protection, not the sole policy source.
- Deletion failures remain pending and alertable; orphan/partial-upload cleanup is separately scoped and cannot delete the last valid complete set.
- Schedule by persisted due time with unique run slots; detect missed runs after restart and alert when age of last verified snapshot threatens agreed RPO.
- Publish `BackupFailed`, `BackupVerified`, `RecoveryGateChanged` and `RestoreDrillCompleted` via same-transaction outbox.
- Envelope: `eventId,tenantId,branchId,aggregateId,aggregateVersion,occurredAt,schemaVersion,correlationId`; consumer inbox unique `(tenant_id,event_id,consumer)`.
- Tenant notification events carry only that tenant's status; security audit captures approvals/key access/deletion/cutover without leaking archive contents.
- Measure RTO from declared recovery start to reconciled usable environment; measure RPO as incident/cutoff time minus recovered snapshot boundary, not upload completion time.
- Phase 2 GL consumes source events asynchronously and must reconcile after restore; reporting read models expose rebuild watermark and incomplete-source status until caught up.

## Concrete backend verification
- Production-gate test: schedule a real encrypted backup, restore to isolated empty PostgreSQL, reconcile all covered owners and persist measured targets/gaps before pilot approval.
- Boundary test: concurrent sale, receipt/lot creation, reservation and attachment replacement yield either pre- or post-commit consistent data, never mixed transaction fragments.
- Corruption test: alter a chunk, omit an attachment or truncate manifest; validation fails before import and the previous complete backup stays selected.
- Failure matrix: quota exhaustion, provider outage, lost snapshot, interrupted upload, rotated/unavailable key and incompatible schema each produce actionable persisted failures.
- Isolation test: restored outbox contains pending payment/FBR/print/notification events; network policy and worker startup guard prevent every external side effect.
- Authorization test: tenant operator cannot fetch a shared archive, start unfenced production restore, release another tenant's hold or change protected recovery coverage.
- Retention test: one tenant hold blocks shared-set deletion; expired unheld complete sets delete only after approval and dependency checks.
- Cutover test: old writer fencing, approval expiry/target mismatch, failed reconciliation and rollback preserve a single authoritative writer.
- These tests describe implementation acceptance; this documentation task does not execute backups, tests or builds.
