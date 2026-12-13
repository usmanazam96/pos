# Merchant onboarding — frontend design

> **Core-first delivery priority (8 December 2026):** Prerequisites from C1; C6 reconciled openings/checklist/go-live; P1 wizard convenience. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../../features/merchant-onboarding/README.md) · [Backend](../../../features/merchant-onboarding/README.md) · [Interaction patterns](../../interaction-patterns.md)

## Scope and baseline
- Phase-1 resumable setup workspace for an authenticated merchant/branch administrator; it does not expose unauthenticated owner bootstrap.
- Generic Pakistan PKR retail is the default context; presets and regulated/advanced features are merchant choices with explicit applicability review.
- Optional Phase-2 promotions/repair/counter-order gates appear only when enabled; integrated-provider settlement always gates provider production.
- Use shared React/strict TypeScript, Router, query/form validation, MUI RTL and i18next patterns; decimal strings preserve PKR/quantity precision.
- Onboarding renders owner configuration/evidence, not second catalog/import/stock/AR/AP/payment editors with independent persistence.
- POS owns sales/tenders/refunds/cash, credit AR, purchase AP, inventory stock/reservations/MWA and batch safety; GL remains asynchronous Phase 2.

## Routes and resumable workspace
- `/app/onboarding` lists authorized branch plans, readiness blockers, state and responsible reviewer without exposing restricted financial totals.
- `/app/b/:branchId/onboarding/:planId` is a persistent checklist shell with branch/preset/cutover/capability context and saved version.
- `.../profile` selects optional preset and merchant overrides; `.../business` links owner identity/tax/receipt configuration.
- `.../units-mappings` reviews unit/branch/tax/tender/reference mappings and links owner editors; no local conversion guesses are accepted.
- `.../imports` links trial/approved migration jobs, preview/errors/progress and owner approval actions.
- `.../openings` displays source-controlled inventory/value/AR/AP/cash reconciliation with field-level permission masking.
- `.../devices` guides printer/scanner/scale tests and physical acknowledgement without posting financial documents.
- `.../readiness` shows manifest, evidence freshness, required pilot checks and final approval/go-live actions.
- `.../history` shows versioned configuration/evidence/activation transitions and operation references with paged reload support.
- Deep links resume the server's current plan/step; route order is guidance, not permission to skip required checks.

## Presets and configuration review
- Explain each optional generic retail/grocery/apparel/serialized preset and show proposed versus current settings before application.
- Preserve explicit overrides and surface affected owner versions; reapplying a preset requires review and does not silently reset merchant settings.
- Tax panel labels rate, basis, applicability, exemption/effective date and optional registration identifiers; no universal GST value is preselected as law.
- Separate retail/wholesale tier and unit price defaults from optional promotions; baseline prices remain necessary without campaigns.
- Unit review pairs entered quantity/unit with exact base factor/precision and flags incompatible dimensions, fractional sealed packs and serial-piece restrictions.
- Mapping table preserves leading-zero source IDs/Urdu names, shows explicit destination IDs and requires review for ambiguous duplicates.
- Feature selectors explain downstream gates and owner responsibilities; enabling a checkbox cannot enable production providers or regulated trade.
- Credentials use owner secret-reference workflow and are never pasted into checklist notes or browser-persisted draft fields.

## Import, opening and cutover journey
- Use existing migration screens for upload/template/mapping/validation/approval/execute/resume/sign-off; onboarding stores only authorized job links.
- Trial badge explicitly says No live records posted; file upload or preview success cannot complete Opening balances.
- Show dependency order and blocked rows with owner links rather than a second generic Import everything button.
- Cutover panel displays legacy/target freeze, cutoff timezone, backup/restore evidence and required reviewers before publication is offered.
- Approval view binds file/mapping/staged/control hashes and actual target versions; changed source/version invalidates approval visibly.
- Opening summary separates stock base quantity/value, AR open items/advances, AP open items/advances and POS cash float/opening.
- Unknown date/provisional cost buckets remain labeled; hiding a column must not remove its readiness blocker.
- Do not permit a net balance plus open-item import for the same scope; error directs to owner correction/reconciliation.
- Interrupted publication shows committed/remaining groups from migration; Resume uses that job and never creates another opening upload automatically.
- Corrections open owner reversal/replacement review with immutable source links; no Delete imported history action is offered.
- Phase-2 GL mapping status explains deferred accounting manifest without implying operational balances need reposting later.

## Hardware and training readiness
- Select approved printer/device/profile and supported paper width; show agent connectivity separately from physical calibration success.
- Launch the hardware owner's clearly marked non-financial test print; expose test job/reference and retry/reprint without checkout submission.
- Ask operator to verify legibility, Urdu/English, margins/cut, PKR decimals and barcode/QR scan; spool success alone cannot check all boxes.
- Drawer test is a separate permitted, explicit confirmation; never pulse the drawer automatically when a user enters the device step.
- Scale tests show gross/tare/net/unit precision and configured label layout where applicable; they cannot create stock/sale records.
- Physical acknowledgement records operator/evidence/profile version; changes mark calibration Stale and require a new test.
- Training evidence covers exact-unit sale, original-basis return, shift close, unsafe stock block, print recovery and unknown-payment handling.
- Use controlled pilot evidence, not real customer transactions that are silently deleted after training; owner corrections retain history.

## API mapping and readiness state
- Every collection/history summary extends [read models](../../../contracts/read-models.md) `Page<T> = {items:T[],nextCursor:string|null,asOf:timestamp,sourceWatermark?:string,completeness:COMPLETE|LAGGING|PARTIAL}`; use bounded `cursor`/`limit`, restart on `CURSOR_INVALID`, and distinguish lagging/partial results from empty success.
- Detail DTOs include shared `id,version,state,allowedActions` and matching `ETag`; permitted actions means `allowedActions` on the wire. Validation/job reads extend the shared job schema with its `operationId` reference, not an Operation identity alias.
- All domain paths are under `/api/v1`; `GET /onboarding/presets` and `/{id}?version=` return suggested settings/requirements, not applied configuration.
- `GET /onboarding/plans`, `/{id}`, `/{id}/history`, `/{id}/checks` return paged plan/evidence/action data and version/ETag.
- `GET /onboarding/plans/{id}/readiness`, `/reconciliation` and `/calibrations` supply current manifest, owner control totals and device evidence.
- `POST /onboarding/plans` sends branch/preset/capabilities/cutover/timezone; `PATCH /onboarding/plans/{id}` sends permitted plan changes and displays invalidatedChecks.
- `POST /onboarding/plans/{id}/preset-previews` sends overrides/expectedOwnerVersions; `/apply-preset` uses `POST` with preview hash/versions/approvals.
- `/mapping-links`, `/import-links` and `/evidence-links` use `POST` with owner ID/version/hash or evidence/source versions; none imply domain publication.
- `POST /onboarding/plans/{id}/calibration-checks` sends device/profile/test-job/physicalResult/operatorAckRef and renders returned validity.
- `POST /onboarding/plans/{id}/validation-runs` sends expectedSourceVersions/checkKinds; `GET /onboarding/validation-runs/{runId}` returns completed/pending/failed checks.
- `POST /onboarding/plans/{id}/approve` binds manifest/capability/acceptance revision; `/go-live` uses `POST` with approval/manifest/branchGateVersion.
- `/suspend` and `/cancel` use `POST` with reason/approval as applicable and preserve returned owner records/remaining obligations.
- Render plan `DRAFT/CONFIGURING/VALIDATING/READY/LIVE/BLOCKED/SUSPENDED/CANCELLED` separately from check `NOT_RUN/RUNNING/PASSED/FAILED/NOT_APPLICABLE/STALE`.
- Live success names exactly enabled capabilities and authoritative branch gate version; future feature/provider activation requires new evidence, not a reused green check.

## Recovery and concurrency
- [Browser session](../../../contracts/browser-session.md) supplies cookie/CSRF; [read models](../../../contracts/read-models.md) scope keys by authorization epoch/branch/plan/source version.
- Register `POST /api/v1/operations` with a stable registration `Idempotency-Key` and `{operationType,sourceType,sourceId,sourceVersion,branchId?}`; consume shared `Operation` with identity field `id`, not `operationId`. Uncertain registration uses source/action discovery or the original registration key.
- Stable client source UUID/version zero is only for allowlisted draft/resource creation with server create-permission/scope checks and registered UUID uniqueness. Registration has no business side effects; opening publication, go-live and financial posts require actual persisted owner drafts/reviews and current revisions.
- Bind `Operation-Id: Operation.id`, `Idempotency-Key: Operation.commandKey` and applicable `If-Match`; never invent a domain key or substitute the registration key.
- [Operation recovery](../../../contracts/operation-recovery.md) uses scoped `GET /api/v1/operations?branchId=&sourceType=&sourceId=&cursor=` (`Page<Operation>`) and `GET /api/v1/operations/{id}`. Preserve `version`, `result?{resourceType,resourceId,resourceVersion}`, `safeErrorCode?`, `nextCheckAt?`, `allowedActions[]`; owner result fetches reauthorize separately.
- Render `PREPARED/RUNNING/SUCCEEDED/FAILED/RECONCILING/CANCELLED` independently; never resubmit unknown configuration/opening/go-live intent with a new key.
- Follow shared transitions and immutable terminal results: `FAILED` requires owner-proven absence of a successful effect needing reconciliation, not a timeout; cancelling unclaimed `PREPARED` does not reverse openings or deactivate a live branch.
- Preserve safe operation/source references across navigation; no credentials, raw workbook rows or financial payloads in localStorage.
- `RECONCILING` keeps dependent readiness blocked; external outbox progress cannot be replaced by a user-selected Completed state.
- `412 VERSION_CONFLICT` retains local non-sensitive input for comparison, refreshes owner versions and forces renewed review; never auto-merge opening approvals.
- Success invalidates dependent plan/check/readiness/owner summaries; no optimistic Live badge or assumed scope-unfreeze before authoritative result.
- Offline effects are blocked; cached checklist evidence is labeled stale and cannot authorize trading.

## Errors, accessibility and validation
- Parse shared problem envelope `{type,status,code,title,correlationId,fieldErrors}`, not local `message`/`retryable` fields; binding/active-source conflicts require authoritative discovery.
- `PREVIEW_STALE`, `READINESS_STALE`, `APPROVAL_STALE` and `SCOPE_BUSY` explain which owner revision or cutover step needs renewed review.
- `OPENING_UNRECONCILED`, `RESTORE_EVIDENCE_STALE`, `CALIBRATION_STALE` and `PROVIDER_SETTLEMENT_REQUIRED` link to concrete blocking evidence, not dismissible warnings.
- `INVALID_UNIT_MAPPING`, `TAX_BASIS_REQUIRED`, `EVIDENCE_INVALID`, `CAPABILITY_UNSUPPORTED` map to labeled fields; `401/403/404` clear restricted financial/evidence caches.
- Separate setup/configure, mapping/import link, device acknowledgement, financial review and go-live/suspend grants; show independent reviewer requirements before submission.
- Target WCAG 2.2 AA: keyboard checklist navigation, focusable error summary, text check states, table header associations and no drag-only mapping workflow.
- Urdu labels isolate LTR identifiers/PKR/units; small screens preserve step/branch context and allow vertical review of mapping differences.
- Tests cover preset overrides/idempotency, dry-run versus live publication, source-unique openings, drift-invalidated readiness and conditional optional features.
- Tests cover printer reconnect/reprint without sale, missing physical proof, restore-boundary invalidation and provider readiness regardless of phase.
- Recovery tests cover lost apply/go-live response, reload, concurrent configuration/import change, forbidden fresh keys and revoked branch/financial access.
- [Pilot acceptance](../../../pilot-acceptance.md) supplies required real-world evidence; a complete-looking wizard is not itself proof of safe go-live.
