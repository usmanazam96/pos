# Payment settlement — frontend design

> **Core-first delivery priority (8 December 2026):** C2/C3 cash/manual reconciliation; provider settlement gates before integrated-provider production. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../../features/payment-settlement/README.md) · [Backend](../../../features/payment-settlement/README.md) · [Interaction patterns](../../interaction-patterns.md)

## Scope and activation
- Required before integrated provider production in any phase; show Not applicable only for a documented non-integrated payment policy.
- This is an operational reconciliation workspace, not a new editable bank/payment/AR/AP ledger or a substitute for POS shift close.
- POS owns sales/tenders/refunds/cash, credit collections own AR and purchase disbursements own AP; inventory/MWA and batch safety remain untouched.
- Phase-2 accounting receives approved owner facts asynchronously; settlement controls and provider readiness cannot wait for a GL screen.
- [Owner handoffs](../../../contracts/owner-handoffs.md) specifies settlement fee/dispute ownership extensions; these are specified, not implemented, and provider production requires tested owner integration rather than local balancing workarounds.
- Use shared React/strict TypeScript, Router, query/form, MUI and English/Urdu RTL conventions; amounts remain decimal strings.
- Credentials and raw bank/provider evidence are never placed in browser telemetry, route query strings or persistent localStorage drafts.

## Routes and overview
- `/app/b/:branchId/settlement` shows authorized provider accounts, last reconciled cutoff, unmatched totals, overdue disputes and activation blockers.
- `/app/b/:branchId/settlement/accounts/:accountId` displays safe configuration/verification evidence and allowed branch allocations.
- `/app/b/:branchId/settlement/imports/new` starts protected upload or approved API sync for one account and period.
- `/app/b/:branchId/settlement/imports/:importId` has Coverage, Rows, Matches, Controls, Exceptions and History tabs.
- `/app/b/:branchId/settlement/exceptions/:exceptionId` shows evidence, candidate owner sources, assignee/deadline and approved resolution actions.
- `/app/b/:branchId/settlement/disputes` lists deadlines/status; `/:disputeId` shows original capture, hold/final effect, evidence and submission history.
- `ReconciliationSummary` separates gross, refunds, fees, fee tax, withholding, reserve movement, payouts and unexplained differences.
- `OwnerSourceLink` names POS/credit/purchase explicitly and opens an authorized immutable source rather than exposing an editable local Paid toggle.
- Account-wide reports require account-wide authorization; branch users see only their permitted allocations and clearly labeled incomplete scope.

## Import and matching workflow
- Choose provider/account/period/format and preview filename/size/checksum plus declared controls before upload confirmation.
- Distinguish Uploaded, Validated and Reconciled; a successful upload is not verification of a payment or completion of settlement.
- Preserve leading-zero references and signed amount/currency displays; column headers explain event date versus settlement date and cutoff timezone.
- Preview rejected rows with safe row/column codes, not unmasked bank/customer evidence; duplicate economic rows show existing source links.
- Reissued evidence with changed amount/status enters correction review; never offer Overwrite old report as a shortcut.
- API sync shows persisted watermark/coverage and missing intervals; a spinning loader cannot imply complete period coverage.
- Match workbench presents verified reference matches first and labels amount/date-only candidates as ambiguous suggestions.
- Allocation editor requires source type/ID/version/amount; display source remaining cap and server-returned difference, never auto-balance a mismatch.
- A pooled payout expands into capture/refund/fee/reserve components; matching one payout cannot mark every associated order paid.
- Manual match needs reason and applicable independent review; approving a match does not invent a missing owner monetary source.

## Fee, exception and dispute screens
- Fee panel separates principal/tax/withholding and source owner; customer invoice gross and refund entitlement remain read-only.
- Unknown fee tax classification shows Review required, not an assumed recoverable input tax or universal provider GST rate.
- Exception detail distinguishes missing local source, unverified reference, amount/currency mismatch, duplicate evidence and payout missing at bank.
- Owner action opens the appropriate POS/credit/purchase process and records its returned source reference; no arbitrary settlement balance field exists.
- Control review shows exact hash/version, opening/closing comparison, approved owner effects and explicitly carried exceptions.
- Close is disabled while unexplained differences or pending effects remain; a reason alone cannot force a balanced badge.
- Dispute panel distinguishes inquiry/hold/final chargeback and exposes provider deadline with local timezone and explicit status text.
- Evidence submission lists protected references, statement and provider version; external acknowledgement is shown separately from local submission.
- A chargeback cannot offer Restock sale or Automatically create customer debt; those require owner policy and separate reviewed commands.
- Refund/dispute exposure conflict explains why another refund is blocked and links original POS attempt without exposing provider secrets.
- Quarantined provider facts remain visible for investigation even when they exceed source entitlement; never silently clamp them to make a report balance. Authorized owner `settlement-effects` detail/history links identify the immutable economic effect rather than a new local adjustment ledger.

## API mapping and reads
- Every collection/history summary extends [read models](../../../contracts/read-models.md) `Page<T> = {items:T[],nextCursor:string|null,asOf:timestamp,sourceWatermark?:string,completeness:COMPLETE|LAGGING|PARTIAL}`; use bounded `cursor`/`limit`, restart on `CURSOR_INVALID`, and distinguish lagging/partial results from empty success.
- Detail DTOs include shared `id,version,state,allowedActions` and matching `ETag`; capabilities are additional metadata. Sync/match/apply/submission reads extend the shared job schema, including its `operationId` reference, not an Operation identity alias.
- Domain paths are under `/api/v1`; `GET /settlement/accounts` returns safe account/activation checks, while account creation uses `POST /settlement/accounts` with secret reference only.
- `GET /settlement/accounts/{id}` and `/{id}/history` reload safe branch/policy/cutoff/version/verification data and audit decisions without fetching credentials.
- `POST /settlement/accounts/{id}/verify` sends evidence/policy version and renders missingChecks; it is not an unconditional production-enable button.
- `POST /settlement/imports` sends file metadata/account/period/controls context and returns scoped upload URL; `/imports/{id}/validate` uses `POST` with checksum/declared totals.
- `POST /settlement/accounts/{id}/sync-runs` starts API import; `GET /settlement/sync-runs/{runId}` reloads persisted progress/watermark.
- `GET /settlement/imports`, `/{id}`, `/{id}/rows` and `/{id}/history` provide paged lists, `ETag`, totals, capabilities, owner refs and audit events.
- `POST /settlement/imports/{id}/match-runs` sends rulesVersion; `GET /settlement/match-runs/{runId}` returns progress/conflicts.
- `POST /settlement/imports/{id}/matches` sends event/source/version/amount allocations and reason, then invalidates row/control views.
- `/approve`, `/apply`, `/close` use `POST` with control/manifest hash, approval/source versions or carry-forward exception IDs as required.
- `GET /settlement/apply-runs/{runId}` returns committed/pending/rejected owner effects; do not hide partial application behind a generic failed toast.
- `GET /settlement/exceptions` and `/{id}` support reload; `POST /settlement/exceptions/{id}/resolutions` sends approved owner/evidence references, not balances.
- `POST /settlement/imports/{id}/corrections` preserves original event and replacement evidence/approval; follow returned correction state.
- `GET /settlement/disputes`, `/{id}` and `/{id}/history` provide full review; `POST /settlement/disputes` supplies verified identity/capture/amount/deadline.
- `POST /settlement/disputes/{id}/evidence-submissions` and `/decisions` send evidence/provider-version or verified decision/approval DTOs; submission status uses `GET /settlement/disputes/{id}/submissions/{submissionId}`.

## Session, recovery and errors
- [Browser session](../../../contracts/browser-session.md) defines cookie/CSRF; [read models](../../../contracts/read-models.md) define authorization-epoch/account/branch query keys and freshness.
- Register `POST /api/v1/operations` with a stable registration `Idempotency-Key` and `{operationType,sourceType,sourceId,sourceVersion,branchId?}`; consume shared `Operation` with identity field `id`, not `operationId`. Uncertain registration uses source/action discovery or the original registration key.
- Stable client source UUID/version zero is only for allowlisted draft/resource creation with server create-permission/scope checks and registered UUID uniqueness. Registration has no business side effects; fee/dispute adjustments, refunds and other financial posts require actual persisted owner drafts/reviews and current revisions.
- Bind `Operation-Id: Operation.id`, `Idempotency-Key: Operation.commandKey` and applicable `If-Match`; [operation recovery](../../../contracts/operation-recovery.md) governs identical-body replay, not generic retry or reuse of the registration key as command key.
- Reload scoped `GET /api/v1/operations?branchId=&sourceType=&sourceId=&cursor=` (`Page<Operation>`) and `GET /api/v1/operations/{id}`. Preserve `version`, `result?{resourceType,resourceId,resourceVersion}`, `safeErrorCode?`, `nextCheckAt?`, `allowedActions[]`; checkpoints remain on authorized apply/job resources, not extra Operation fields.
- Show `PREPARED/RUNNING/SUCCEEDED/FAILED/RECONCILING/CANCELLED` independently from import/match/dispute state; never resubmit an unknown apply/refund/appeal with a fresh key.
- Follow shared transitions and immutable terminal results: `FAILED` requires owner-proven absence of a successful effect needing reconciliation. Partial apply/unknown provider work stays reconciling, and cancelling unclaimed `PREPARED` is not reversal of posted fees or an appeal.
- Checkpointed apply exposes committed owner effects and remaining items; reconciliation resumes existing work rather than offering Apply all again.
- `412 VERSION_CONFLICT` preserves the proposed match for comparison, refreshes caps/control hash and requires renewed approval.
- `EVENT_CONTENT_CONFLICT`, `AMBIGUOUS_MATCH`, `SOURCE_ALREADY_ALLOCATED`, `APPROVAL_STALE` and `CONTROL_DIFFERENCE` focus affected rows/control blocks.
- `OWNER_EFFECT_PENDING`, `DISPUTE_EXPOSURE_CONFLICT`, `UNVERIFIED_PROVIDER` and `PROVIDER_UNAVAILABLE` offer owner recovery/escalation, never synthetic balancing entries.
- `413/415/422` show file/field corrections; `401/403/404` clear protected account/evidence caches and retain only permitted recovery references.
- Parse shared problem envelope `{type,status,code,title,correlationId,fieldErrors}`, not local `message`/`retryable` fields; binding/active-source conflicts require authoritative recovery.
- Successful effects invalidate source-specific summaries/history/controls; no optimistic tender, fee or balance posting occurs in the browser.

## Permissions and accessibility
- Separate account administration, import, match, review, close, dispute, evidence and export grants; owner monetary approval is additionally required.
- Independent review prohibits self-approval visibly; restricted references/costs are omitted from DTO/caches/tooltips/export, not merely hidden columns.
- Target WCAG 2.2 AA with keyboard row selection/allocation, focusable summaries, text-signed amounts, table headers and non-color mismatch labels.
- Large files use paged tables with accessible row count/status; virtualized views need keyboard and screen-reader alternatives.
- Urdu labels isolate LTR provider references/PKR amounts; mobile stacks match candidates and preserves original versus allocated amount context.
- Deadline/live-progress announcements are throttled and do not move focus; explicit confirmation dialogs restore focus to the initiating action.

## Verification and limits
- Test duplicate/reissued report preview, exact-reference versus ambiguous matching, partial owner apply and approved carry-forward without hidden write-offs.
- Test PKR 10,000/1,000/200/8,800 controls, refund-before-capture, dispute hold/final distinction and owner source cap errors.
- Test lost apply/evidence-submission response plus reload retains one operation and never enables a fresh refund or duplicate provider appeal.
- Test branch-limited pooled accounts, reviewer separation, evidence expiry, revoked exports, keyboard/RTL and safe spreadsheet errors.
- Offline monetary/provider actions are blocked; production requires [pilot acceptance](../../../pilot-acceptance.md) and verified provider-specific recovery, regardless of GL phase.
