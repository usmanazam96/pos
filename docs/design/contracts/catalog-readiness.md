# Scoped catalog tax and compliance readiness

[Contracts](README.md) · [Lifecycle](catalog-lifecycle.md) · [OpenAPI](catalog-readiness.openapi.json) · [Implementation status](../../implementation-status.md)

## Installed boundary

This increment replaces the former unconditional production tax/compliance denials with explicit, persisted, candidate-bound decisions for supported untracked catalog products. It does not complete C1 or authorize checkout. Every declared branch needs a current independently approved authoritative context, tax policy/assignment and explicit NOT_APPLICABLE classification. **APPLICABLE remains blocked with COMPLIANCE_PROFILE_CONTROLS_REQUIRED until full regulated profile controls exist.** No profile, legal rule, jurisdiction, rate, classification or approval is inferred or seeded.

The orchestration aggregate belongs to catalog: it declares intended branch coverage and stores immutable paired decision receipts/pins. Tax and compliance own evaluation through application ports; settings owns explicit branch context. Catalog never changes another owner's configuration. Historical decision metadata is CATALOG_READINESS_DECISIONS_ONLY. Advisory tax/classification inspection and branch context facts remain insufficient by themselves.

## Declaration and independent review

An immutable product-level source declares 1–20 distinct explicit tenant branches, the current product revision, finite validFrom/validUntil/nextReviewAt, authority/evidence references and reason. Branch IDs are sorted canonically before hashing. No wildcard, automatic all-branches expansion or selected-branch fallback exists. One approved effective declaration per product is allowed; overlapping approval is rejected even if branch sets differ. Independent approval is DRAFT/0 → APPROVED/1; terminal withdrawal is APPROVED/1 → WITHDRAWN/2. Review checks the original product revision. Withdrawal remains possible without usable tax, compliance, price or context sources.

Six new organization permissions catalog.readiness.read/manage/approve/withdraw/issue/use are registered without grants. Each operation also checks current membership and the matching permission for **every** declared branch. Branch-only grants cannot authorize organization commands. An organization actor may have no selected branch; if selected, use requires that branch to belong to coverage. An uncovered selected branch cannot borrow another branch's decision. Tenant and actor always come from verified identity. Existing source-management APIs continue requiring selected-branch authorization.

## Explicit paired issuance

POST decisions accepts coverageId, coverageVersion=1 and intent only; If-Match is the original product revision. Supported intents are ACTIVATE (DRAFT → proposed revision+1), REACTIVATE (INACTIVE → proposed revision+1), and CURRENT (ACTIVE current revision for refreshed pins). Server code builds the exact existing activation candidate, including all variants, tracking/mappings, identities, current default prices and their expiry, then evaluates both owners at one server instant. No candidate digest, approval ID, tenant, issuer, legal override or source selector is accepted from the caller.

For every declared branch, live settings capture revalidates approved context, its immutable region/timezone, review deadline and explicit PKR/2 currency. Tax requires the current approved assignment and approved policy version, current catalog semantic fingerprint, matching jurisdiction/currency/precision, inclusive/exclusive price basis and effective periods. Configured CASH/CARD/ONLINE rates or explicit DISABLED remain owned by the policy. Missing/suspended policy or missing/withdrawn/stale assignment cannot mean disabled or zero. Compliance requires the current independently approved NOT_APPLICABLE classification, matching current catalog fingerprint and jurisdiction, effective dates and review deadline. Any APPLICABLE branch blocks the entire pair.

Write-side issuance/consumption holds the declared coverage and each consumed owner source row until transaction completion, so concurrent withdrawal/suspension waits and subsequent use sees the revoked state. Read-only resolution uses a repeatable-read snapshot without write locks. Locks are acquired after command serialization, never in the replay authorization callback.

One transaction persists TAX and COMPLIANCE decision headers, exactly one immutable source pin per declared branch per kind, a paired bundle, reference-only audit/outbox evidence and original command receipt. Pins bind context/source/policy IDs and revisions, semantic digest, jurisdiction/currency and intrinsic validity windows. Bundle validity ends at the earliest coverage/review, source/review, context/review or current-price deadline. Any failed evaluation or transaction rolls all records back.

## Consumption and lifecycle

Real owner bindings require an existing decision for the exact tenant/product/target revision/configuration digest and current approved coverage, then re-evaluate all live source facts and compare every pin. Lookup selects the latest matching bundle; an invalid latest bundle never falls back to an older one. Read-only resolution creates no decisions, approvals, receipts or evidence. Live permissions, all branch memberships, source states and deadlines are checked again; a historical approval or receipt is not current authority.

Activation/reactivation and identity resolution use these real adapters. Lifecycle-only revision/status changes do not invalidate tax/compliance semantic source fingerprints. Reactivation needs an explicit new candidate-bound decision. Replacing a context or source requires a new CURRENT decision after fresh live evaluations. Withdrawal/suspension or missing/overdue sources blocks use immediately. Existing original-command replay returns the original result after current authorization checks, without reapproving or pretending to perform a new activation.

**New active identifier publication has no real decision-issuance intent in this increment.** It changes the candidate and reviewed source fingerprints; without new reviewed evidence and a matching future decision it fails closed and rolls back its staged permanent reservation. Do not bypass this with old proofs or flags. Existing lifecycle history, owner-independent withdrawal/retirement, permanent reservations, original recovery and historical stock pins remain intact. Explicit operational eligibility/availability, branch cashier authorization, stock/cost and cash sale transactions remain separate C1/C2 work.

## Persistence and transport

V42 adds scoped declarations/branches/events, typed decisions/pins/bundles, six ungranted permissions and four closed reference-only audit/outbox types. V43 PostgreSQL guards enforce immutable sources/evidence, overlap exclusion, independent review, exact coverage cardinality, typed current source pins (including NOT_APPLICABLE), paired candidate/revision identity and deferred complete evidence/receipt transactions. Earlier migrations are unchanged. Foreign keys retain historical pins when source owners withdraw. No data approvals or decision backfill occur on upgrade.

Nine verified-browser routes use strict bodies/queries, private no-store/Vary Cookie, UUID command keys and strong original revision headers. Detail/history are historical metadata; current coverage is effective scope, not a proof. Coverage lists use a bounded exclusive UUID cursor (50 returned, nextCursor from the last returned row); history has at most three events. Only the source declaration accepts branch IDs; all are authorized server-side. See OpenAPI for DTOs and transport errors.

Required verification covers real two-branch activation/resolution, APPLICABLE rollback, source drift/replacement/suspension/withdrawal, membership/grant/tenant isolation, reactivation and publication denial, original recovery, outer rollback, PostgreSQL races/guards and populated migration upgrade. Actual results are recorded in implementation status, never inferred from this contract.
