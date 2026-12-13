# Persisted generic tax policy owner

Current binding integration: [scoped catalog readiness](catalog-readiness.md) supersedes the earlier unconditional production-denial boundary described below. Source review/inspection alone remains insufficient; explicit coverage, candidate-bound paired decisions and live revalidation are required. APPLICABLE products remain blocked.

Installed backend configuration workflow, 11 December 2026. [OpenAPI](tax-policies.openapi.json) · [Tax arithmetic](generic-tax-policy.md) · [Implementation status](../../implementation-status.md).

This policy workflow stores generic, immutable tax configuration. The separate [applicability workflow](tax-assignments.md) now records explicit product/selected-branch assignments; neither workflow certifies law, verifies payment instruments or issues catalog activation proofs. Both catalog readiness bindings remain unchanged and fail closed. There is no automatic grant, default tax rate, inferred exemption or compliance bypass. The example jurisdiction labels used in tests are synthetic.

## Policy source and lifecycle

Each policy has a new UUID, tenant-owned source terms, creator/server instant and lifecycle revision. `DRAFT/0 -> APPROVED/1 -> SUSPENDED/2` is the complete supported chain. Configuration is immutable even while DRAFT. Correct a draft by creating another source; no edit/delete/reactivate endpoint exists. Replace an approved policy by suspending it and independently approving another source. These are distinct recoverable commands; no atomic replacement or uninterrupted eligibility promise is made.

Source fields are jurisdiction, scopeKey, currencyCode, mode, basis, currencyScale, rounding, cashRate/cardRate/onlineRate, validFrom/validUntil, evidenceRef and reason. Evidence references identify reviewed configuration; they are not uploaded evidence or proof of a reviewer qualification. Do not put credentials, payment secrets or protected identity evidence in these fields.

- Jurisdiction is an explicit uppercase ASCII label (letters/digits and `_.:/ -`, up to 120), with outer spaces removed and repeated spaces collapsed. Scope keys are uppercase ASCII letters/digits and `_.:-`, up to 64. These are **exact scope labels**, not a country/province hierarchy, wildcard or product assignment. Distinct labels are not automatically combined or exempted. The later applicability owner must resolve hierarchical/combined conflicts.
- Currency is an explicit normalized three-letter Java-supported ISO currency code. Currency scale is explicitly 0–4, never inferred from the code. Basis is INCLUSIVE or EXCLUSIVE; rounding is HALF_UP, HALF_EVEN or DOWN, consistent with the supported line arithmetic.
- DISABLED requires all three rate fields absent/null. CONFIGURED requires **all three** exact decimal percentage strings, 0–100 inclusive with up to six places. Zero is a configured value; missing rates never fall back to cash or zero. No binary numeric JSON, exponent notation or silent rounding. Values are normalized without losing exactness (e.g. `18.000000 -> 18`).
- Both period boundaries are explicit ISO instants at microsecond precision, with validUntil strictly after validFrom. A draft/approval cannot be created after its end. Future approval is allowed. Periods are half-open `[validFrom, validUntil)`; adjacent approvals can coexist.
- Independent approval is by a live authorized user **different from the immutable creator**, including for DISABLED policies. A claimed approver ID/approval flag cannot be submitted. Expired drafts and overlapping currently APPROVED sources with the same tenant/jurisdiction/currency/scopeKey are rejected. The tenant command mutex serializes missing-row and overlap races; PostgreSQL adds an exclusion constraint.
- Suspension requires its own grant, reason and reviewed revision. The creator or reviewer may suspend if independently authorized for suspension. It does not require a fresh approval, current effective period, price or compliance availability. It is terminal and preserves all terms and approval history. A suspended source stops excluding replacement periods; its original source/approval remains immutable history.

APPROVED is a recorded lifecycle decision, **not** a guarantee that the policy is currently effective, applicable or safe for a sale. Future consumers must load the current source and enforce effective range, assignment, currency, suspension, verified payment and all other owner gates. An earlier APPROVED command receipt cannot override current suspension/expiry. Tax-disabled mode never means compliance NOT_APPLICABLE.

## Authorized API

Tenant/actor come only from the verified browser session. All permissions are ORGANIZATION scope; branch-only grants do not authorize this owner. Four dedicated configuration permissions are registered with no grants: `tax.policies.read`, `.manage`, `.approve`, `.suspend`. They use the installed INTERNAL/LOW configuration authorization path; this does not widen the access owner's existing high-risk/restricted permission path. Approval is an independent configuration decision, not step-up-protected trading publication. Any future production/high-risk activation must satisfy its separate approved access/step-up and compliance gates.

| Method/path (`/api/v1/tax/policies`) | Permission | Behavior |
| --- | --- | --- |
| `POST /` | manage | Immutable source + DRAFTED event; returns 201 `{id,version:0,status:DRAFT}`, Location and strong ETag |
| `GET /?after={uuid}` | read | UUID-ordered tenant-scoped page of at most 50 policies, exclusive nextCursor or null; no totals/full-table scan |
| `GET /{id}` | read | Exact source, creator, lifecycle and revision; strong ETag |
| `GET /{id}/history` | read | All immutable events, at most three, in revision order |
| `POST /{id}/approve` | approve | `{reason}`, strong original If-Match; creator is rejected; overlap/expiry checked live |
| `POST /{id}/suspend` | suspend | `{reason}`, strong original If-Match; terminal withdrawal of APPROVED configuration |

Mutations use a UUID Idempotency-Key and browser Origin/CSRF protection. Approve/suspend require a single strong quoted numeric If-Match. Unknown body fields/selectors, repeated/empty cursors, numeric text/rates, ordinal enums, numeric dates and coerced/fractional currency scale fail before the owner. No other query parameters are accepted. Reads and mutations use no-store and Vary Cookie; tenant-mismatched IDs return NOT_FOUND after live authorization. There is no product/branch selector or trading quote endpoint. Request schema is strict; see OpenAPI for the full shape and error envelope.

## Transactions and evidence

V34 adds source/events/indexes, dedicated permissions and the registered reference-only TAX_POLICY_CHANGED audit/outbox envelope. SQL enforces canonical uppercase/trimmed scope keys, and PostgreSQL also enforces the supported label syntax; direct writes cannot evade the normalized scope by alternate casing. V35 adds PostgreSQL immutable source/event guards, approved-range exclusion, source/independent-review validation, audit target validation and deferred complete source/event/audit/outbox/original-command receipt checks. V1–V33 are untouched. Migrations neither approve nor classify existing products/policies and grant no role permissions. PostgreSQL requires the existing btree_gist extension privilege.

The owner uses LocalCommandExecutor's tenant mutex and live authorization before/inside/after the command and on replay. One policy command per owner transaction commits its source state, immutable event, reference-only audit, pending outbox row and original result receipt atomically. Mutation receipts retain the original status/revision after later suspension. Actor/operation/payload/source bindings are unchanged. Canonical payload hashes cover every normalized source field or transition reason; rates and timestamps are exact. Original source, key, payload and precondition must be retained for unknown-outcome recovery. No durable Operation-Id discovery or automatic external delivery is installed here.

Read transactions use REPEATABLE READ. Mutation timeout is bounded; no external calls occur under locks. Any source, event, audit, outbox, receipt or deferred-commit failure rolls back all changes. Database guards reject direct field edits, source/event deletion, self-approved events, overlaps and incomplete transitions; permission/grant evaluation remains the access owner's responsibility.

Integration coverage includes exact/disabled source capture, independent approval, suspension/original replay, overlap/adjacency, org-versus-branch/tenant/epoch/grant isolation, bounded cursors, outer/outbox rollback with original-key retry, concurrent same/different-key approvals and overlapping sources, SQL immutability/deferred checks, and populated V34→V35 upgrade preservation. Actual run outcomes are recorded in implementation status. The operator UI, authoritative branch context/combined applicability, full applicable compliance profile controls and positive readiness bindings, mixed-tender/progressive tax, invoice tax snapshots, qualified legal review and production acceptance remain pending.
