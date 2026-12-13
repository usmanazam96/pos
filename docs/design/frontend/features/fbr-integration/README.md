# Fiscal/FBR integration — frontend design

> **Core-first delivery priority (8 December 2026):** Mandatory before legally required trading after verified applicability; otherwise conditional/disabled. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../../features/fbr-integration/README.md) · [Backend](../../../features/fbr-integration/README.md) · [Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md)

## Scope and navigation

`/app/b/:branchId/fiscal` is a compliance-operator workspace with Readiness, Source status and Reconciliation views. Cashiers see only the permitted status attached to their sales/receipts. This is a design for ERP-internal screens, not a claim about current FBR rules or authority API contracts.

No certification logos, fabricated QR/reference values or “FBR approved” success copy before verified authority evidence and approved display rules. Applicable trading readiness may block POS regardless of the feature's roadmap phase.

## Screen fields and interactions

| Screen | Data | Actions |
| --- | --- | --- |
| Readiness gate | Branch/category, official evidence versions, adapter/registration versions, missing checks, validity | Draft gate, review exact digest, activate only when verified. |
| Evidence capture | Source reference, document version/date, scanned artifact reference/digest, applicability summary | Submit evidence, not a claim of legal approval. |
| Gate review | Legal/product approvals, sandbox and authorization evidence, outstanding checks | Approve/reject/suspend with reason and current version. |
| Source status | Sale/correction identity, candidate/submission, state, last checked, action required | Open confirmed display data or request reconciliation. |
| Reconciliation | Branch/interval, coverage, matched and unresolved counts | Start bounded run, inspect unresolved sources. |

Components: `FiscalGateChecklist`, `EvidenceReferenceForm`, `FiscalStatusBadge`, `SourceReconciliationPanel`. Status labels separate local sale posting from authority acceptance; receipt delivery/printing is another state. Gate readiness is not inferred from a green HTTP result.

## Accepted ERP-internal API bindings

Under `/api/v1`, use `POST /fiscal/evidence`; gate create/list/review/activation/suspension through `/fiscal/gates` and documented subroutes. `GET /fiscal/sources/{sourceType}/{sourceId}` resolves a known source. Submission reconciliation and retry use `/fiscal/submissions/{id}/reconciliation-requests` and `/retry-requests`. `POST /fiscal/reconciliation-runs` and `GET /fiscal/reconciliation-runs/{id}` manage run status. Registration updates take secret references through `PATCH /fiscal/registrations/{id}`, never raw credentials in display state.

[Platform reads](../../../contracts/platform-reads.md#fiscal-registration-and-submission-queue) defines list/detail `GET /fiscal/registrations`, `/fiscal/evidence` and their `/{id}` routes, gate detail `GET /fiscal/gates/{id}`, and server-filtered queue/detail `GET /fiscal/submissions` and `/{id}`. Bind registration state/version/missing checks, exact gate evidence/reviews, and source/attempt/next-check/action-required fields; never credentials or unverified authority display data. `GET /fiscal/reconciliation-runs` and list/detail `/fiscal/submissions/{id}/reconciliation-requests` discover persisted work. These are accepted local design APIs, not deployed functionality or authority API assertions. Attachment upload/scanning still uses the approved shared asset contract, not a browser digest alone.

Use [browser session](../../../contracts/browser-session.md) with opaque same-origin `Secure`, `HttpOnly` cookie and server-only tokens; [read models](../../../contracts/read-models.md) supplies scope/coverage semantics, and [pilot acceptance](../../../pilot-acceptance.md) requires legal-gate and recovery evidence. [Merchant onboarding](../merchant-onboarding/README.md) can navigate to readiness but cannot replace legal approval or activate a gate itself.

## Workflow and recovery

1. Compliance admin captures reviewed evidence and creates a branch-specific draft gate.
2. Authorized reviewers inspect the exact evidence/registration/adapter revision; stale or incomplete reviews cannot activate it.
3. POS consumes the server's readiness outcome; where trading is prohibited, there is no cashier bypass.
4. Show posted sale and fiscal outcome separately. Pending/uncertain sources open reconciliation, not editable accepted-reference fields.
5. Retry only under the verified adapter's permitted procedure; manual review is an explicit unresolved state when lookup is unsupported.
6. Returns/corrections open owner-domain workflows tied to original records; never delete a fiscal source or change historical taxes in the browser.

[Operation recovery](../../../contracts/operation-recovery.md) requires durable `POST /operations {operationType,sourceType,sourceId,sourceVersion,branchId}`, then `Operation-Id`, `Idempotency-Key` and current versions for commands. Scoped `GET /operations`/`GET /operations/{id}` discovers lost request/submission results. PREPARED/RUNNING/SUCCEEDED/FAILED/RECONCILING/CANCELLED describe operation recovery, not authority acceptance; local receipt/outbox commit atomically, possible external acceptance remains RECONCILING and cannot be retried under a new key. Evidence expiry/registration changes suspend dependent gates and require re-review while retaining uncertain sent work. A source may be locally posted while fiscal handling still requires action; allowable outage behavior comes from verified policy, not frontend assumptions.

## Permissions, accessibility and responsive behavior

Cashier status views contain no credentials or raw authority response artifacts. Compliance configuration requires explicit grants/step-up and audited reasons; owner status does not imply those grants. Unsafe artifact links are never embedded in telemetry. Deep links reauthorize each source.

Use labeled readiness lists and textual states, not color alone. Urdu localizes operational labels, not statutory reference values; official wording/layout requires qualified review. On phones allow safe status review but retain complete evidence summaries before approval. No modal that hides missing checks below an inaccessible scroll region.

## Acceptance scenarios

1. Disabled integration produces no compliance claim or invented display data in sales/receipts.
2. Missing/expired evidence or sandbox authorization prevents activation and explains remaining checks.
3. Timeout after possible authority acceptance routes to reconciliation without duplicate submission.
4. Cashier cannot edit a reference, activate a gate or force success through hidden UI routes.
5. Partial return links to its original fiscal source without rewriting historical totals.
6. Stale gate review conflicts, inaccessible artifacts remain hidden, and incomplete reconciliation is never labeled final.
7. Registration/queue/detail reloads retain authorized branch, filters and versions; changed registration or expired legal evidence blocks activation even when onboarding appears complete.