# Authoritative branch jurisdiction and currency context

Current binding integration: [scoped catalog readiness](catalog-readiness.md) supersedes the earlier unconditional production-denial boundary described below. Source review/inspection alone remains insufficient; explicit coverage, candidate-bound paired decisions and live revalidation are required. APPLICABLE products remain blocked.

Installed backend settings owner, 11 December 2026. [OpenAPI](branch-context.openapi.json) · [Existing branch timezone/location owner](operational-branch-setup.md) · [Currency baseline](../../features/general-settings/README.md) · [Implementation status](../../implementation-status.md).

This owner supplies reviewed context facts for the verified selected branch: explicit jurisdiction, transaction/accounting currency and the captured existing timezone owner reference. It is authoritative for those facts at the evaluation instant. It does not certify legal qualifications, business/staff licenses, tax applicability, compliance profile satisfaction or trading eligibility. Both production tax/compliance readiness bindings remain unchanged and deny; context approval does not activate a product or change any existing assignment/classification/ledger fact.

## Currency and timezone ownership

The approved settings/ledger baseline is **PKR with two decimal places**. Context sources must explicitly supply `currencyCode: PKR` and integer `currencyScale: 2`; neither is inferred/defaulted. Lowercase pkr normalizes to PKR. Unsupported currencies and scale changes fail with UNSUPPORTED_BRANCH_CURRENCY, including through database constraints. This owner adds no FX, foreign tender or multi-currency ledger and cannot relabel existing money. Generic tax-policy source metadata can still store other ISO currencies; such a policy cannot match a current PKR/2 branch context.

Currency precision describes the transaction currency, not internal inventory quantity/unit-cost/carrying-value precision. Existing PKR cost pools, exact decimal strings/residuals, quantities and posted document facts retain their owning rules and values. No amounts are converted, rounded or rewritten here. An eventual currency expansion requires an explicit financial/ledger design, not removal of a UI selector restriction.

Initial branch timezone remains owned by BranchRegionPolicy/branch_region. Proposal captures its immutable id, version 0 and IANA timezone after authorization in the command transaction. The existing timezone must already be configured. Approval/current capture recheck exactly the same owner reference/version/timezone; a mismatch or unavailable prerequisite fails instead of silently replacing it. Timezone/region IDs cannot be supplied in the body. Jurisdiction is independently supplied/reviewed, never derived from timezone, currency, locale or branch name.

## Immutable source and independent review

Source fields are jurisdiction, currencyCode, currencyScale, validFrom, validUntil, nextReviewAt, authorityRef, evidenceRef and reason. Tenant, selected branch, creator, server timestamp and timezone snapshot derive from verified context/owners. Jurisdiction is an uppercase ASCII label (letters/digits and `_.:/ -`, starting with a letter/digit, max 120), with outer/repeated spaces normalized. It is an exact configured scope, not a wildcard, hierarchy resolver or automatic assertion of current law.

Both effective boundaries and nextReviewAt are explicit ISO instants at microsecond precision: `validFrom < nextReviewAt <= validUntil`. The end and review deadline must remain in the future at proposal/approval. There is no default jurisdiction, inferred currency or default legal review duration. Future sources may be approved but cannot become current before validFrom. Authority/evidence references are required bounded nonsensitive configuration references (200 characters), not credential/identity uploads, license verification or a qualified legal opinion; reason is required, max 500.

The supported lifecycle is `DRAFT/0 -> APPROVED/1 -> WITHDRAWN/2`. Source fields are immutable even while DRAFT. A mistaken/stale source is replaced with a new proposal, not edited. Approval requires a live authorized actor **different from the source creator**, reason and original strong revision. No claimed reviewer ID, approval/skip flag or owner/admin status supplies approval. Effective/review boundaries and the timezone owner are rechecked; overlapping APPROVED periods for the same tenant/branch are rejected across jurisdiction labels. Adjacent periods and independent branches are allowed.

A current context must be APPROVED, effective and not overdue for review, with a matching current timezone owner snapshot. Periods and review deadlines are half-open; at the boundary the source cannot be used. The current read never falls back to another jurisdiction, older/less restrictive source, future-only source or another branch. Review expiry leaves immutable history; its APPROVED period still excludes replacements until explicit withdrawal. Replacement uses separate recoverable withdrawal/approval commands, with an unresolved/blocked gap rather than an atomic continuity promise.

Withdrawal is separately authorized, reasoned, revision-checked and terminal. It needs no fresh independent reviewer, current review/effective period, timezone capture, tax/compliance availability or trading authority. It therefore remains possible after review expiry or a prerequisite outage. Membership/grant loss still blocks the caller; another authorized operator must act. Historical source/review evidence is preserved.

## Authoritative current facts and future consumers

`GET /api/v1/settings/branch-contexts/current` returns context id/version, selected branch, jurisdiction, PKR/2, captured region id/version/timezone, validFrom, server asOf and validity upper bound with `scope: BRANCH_CONTEXT_FACTS_ONLY`. Its bound is the earlier of source end and next review. It is not a lease: withdrawal invalidates use immediately. Detail/history reads retain historical states separately. Missing, future-only, expired, withdrawn, overdue or ambiguous current context fails closed.

The internal `BranchContextPolicy.capture()` requires a caller transaction and a verified selected-branch context; callers must first authorize their own purpose/scope. It returns the same fresh authoritative facts, not a permission decision or public general-purpose endpoint. `requireMatch(jurisdiction,currencyCode,currencyScale)` additionally requires exact canonical jurisdiction/currency/scale equality and returns stable mismatch codes. It performs no case/hierarchy inference, currency conversion, rounding or fallback. Authoritative source/region IDs and evaluation boundaries are available for later owner decision pins. External reads require their own settings.context.read permission.

**Tax/compliance integration is a separate milestone.** Existing source terms, approvals, receipts, inspections and catalog activation bindings are not migrated/rebound or made ready by approving context. Real scoped bindings must explicitly resolve branch coverage, match current authoritative jurisdiction/currency, preserve source references/revisions, check effective/review windows and all tax/compliance/catalog owner facts synchronously. Branch context facts do not prove organization-wide catalog readiness. An APPLICABLE classification remains profile-required; reviewed NOT_APPLICABLE does not waive tax, catalog or operational checks. Qualified local/production gates remain in force.

## Authorized API and original recovery

Four dedicated INTERNAL/LOW configuration permissions are registered with no grants: `settings.context.read`, `.manage`, `.approve`, `.withdraw`, resource settings and CONTEXT_* actions. Organization or matching selected-branch grants may authorize; current business identity/epoch/branch membership is always checked. Existing settings.read/regional.manage or tax/compliance grants do not imply context authority. No high-risk/step-up path is widened; independent configuration review is not trading publication.

| Route (`/api/v1/settings/branch-contexts`) | Permission | Behavior |
| --- | --- | --- |
| `POST /` | manage | Immutable proposal and timezone capture; 201 original result, Location and strong ETag |
| `GET /?after={uuid}` | read | Branch-scoped UUID page, at most 50, exclusive nextCursor or null |
| `GET /{id}` | read | Current source/status/revision and captured timezone facts; strong ETag |
| `GET /{id}/history` | read | Immutable event history, at most three in revision order |
| `POST /{id}/approve` | approve | `{reason}`, original strong If-Match and independent reviewer |
| `POST /{id}/withdraw` | withdraw | `{reason}`, original strong If-Match; terminal withdrawal |
| `GET /current` | read | Authoritative current facts; no trading proof/ETag |

Mutations use browser Origin/CSRF and UUID Idempotency-Key. Approve/withdraw require a single strong quoted numeric If-Match. Bodies/query shapes and text/date/integer tokens are strict: unknown fields, tenant/branch/reviewer/timezone/region/activation/skip overrides and scalar coercion are rejected. List accepts only one nonempty UUID after cursor. All responses are no-store/Vary Cookie. Source IDs from another selected branch/tenant are NOT_FOUND after live authorization. There is no client evaluation-time override.

The tenant command mutex serializes missing-row, context-overlap and setup-source races. Original source/key/payload/revision/actor/selected branch are bound in LocalCommandExecutor receipts. Replay reauthorizes and returns original result/status/revision even after withdrawal or review expiry, without recapturing history or reapproving current use. A changed context/branch/payload cannot reuse that receipt. Unknown 503 outcomes retain the original command identity. Fresh current/detail/history reads are separate from original command recovery. Durable Operation-Id discovery, operator UI and external event delivery remain pending.

## Persistence and verification

V40 adds immutable context source/events, scoped FKs/indexes, a branch/region/id unique reference on the existing timezone table, PKR/2/period/deadline constraints, four ungranted permissions and registered branch reference-only BRANCH_CONTEXT_DRAFTED/APPROVED/WITHDRAWN audit/outbox envelopes. V41 adds PostgreSQL normalized jurisdiction syntax, per-branch approved-range exclusion, source/event immutability, ordered independent-review/deadline/region and actor-membership checks, audit-source validation and deferred complete source/event/audit/outbox/original-receipt checks. V1–V39 remain unchanged. No branch is given a context, jurisdiction, currency default, approval or grant by migration.

One owner command per context per transaction commits source state and all immutable evidence/recovery facts atomically. No external calls occur under locks. Any source/region, event, audit/outbox, receipt or deferred-commit failure rolls the complete command back. Read transactions use REPEATABLE READ. Scoped internal owner reads require a transaction; the existing timezone writer remains the single owner of timezone facts.

Coverage includes explicit currency/region capture, independent review, context overlap/adjacency, review/end boundaries, expired-review denial, owner-independent withdrawal, exact internal matching, original receipt recovery, all-stage/outer rollback, branch/tenant/epoch/grant fencing, bounded cursors, concurrent same/different-key reviews, SQL self-review/immutability/deferred/foreign-currency/region safeguards and populated V40→V41 preservation without approval/grants. See implementation status for actual run outcomes. Scoped tax/compliance bindings, applicable regulated profiles, operational eligibility/availability, C2 and production acceptance remain pending; C1 is incomplete.
