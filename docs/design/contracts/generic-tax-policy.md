# Generic tax policy foundation

User direction, 11 December 2026: tax is configurable across jurisdictions, including explicit tax-disabled operation and payment-method-specific rates. No country rate, universal exemption or legal classification is supplied by this repository.

## Installed boundary

`com.pos.tax.domain.TaxPolicy` is an immutable arithmetic value object, **not a persisted configuration service, public tax endpoint, approved policy or Catalog TaxOwner binding**. It implements explicit DISABLED/CONFIGURED modes, INCLUSIVE/EXCLUSIVE price basis, explicit currency scale (0–4), explicit HALF_UP/HALF_EVEN/DOWN rounding and a separate exact percentage for each supported tender (CASH/CARD/ONLINE). Supported percentage bounds are 0–100 with up to six decimal places; these are implementation bounds, not assertions about legal rates. A missing tender rate never inherits the cash rate. A configured zero rate is distinct from missing configuration; disabled policies cannot also carry rates. No settings are installed by default.

Quotes accept a nonnegative exact decimal line amount already at currency precision, with up to fifteen integral digits. Output net/tax/gross values are decimal strings at configured currency precision and reconcile exactly. Exclusive tax rounds `net × rate / 100`; inclusive tax rounds `gross × rate / (100 + rate)`, then derives the other amount by subtraction. These are explicit per-line supported arithmetic policies. They do not establish invoice-level rounding, stacking, compound taxes, withholding, progressive bands, exemption authority, refund rules or fiscal submission.

A single verified tender must be supplied by the eventual payment owner. The arithmetic method has no mixed/split-tender input and no authority to verify card/network transactions. A cashier-selected CARD label must never qualify for a reduction without the configured payment verification/settlement rule. Pending, declined, refunded or changed tender requires authoritative repricing/reconciliation before posting. A lower card or online percentage is supported as configuration; no such percentage is inferred from a country name or hard-coded.

## Persisted owner continuation (11 December)

The [persisted tax policy owner](tax-policies.md) and [OpenAPI](tax-policies.openapi.json) now install immutable source capture, dedicated authorization, independent approval, exact-scope approval overlap checks, suspension and atomic evidence/original recovery. This supersedes the previously planned tax source/approval portion below. The separate [assignment owner](tax-assignments.md) now adds explicit product/selected-branch applicability. Positive catalog readiness bindings and compliance decisions remain pending.

## Remaining owner workflow

The installed source/approval owner stores immutable sources with tenant, exact jurisdiction/scope labels, currency, effective dates, explicit disabled/configured mode, exact tender rates, arithmetic choices and reason/evidence references, plus independent approval/suspension history. Same normalized-scope approved overlaps are blocked. Explicit selected-branch/product assignments are installed in the linked assignment workflow. Authoritative branch context, hierarchical/combined applicability resolution, compliance profiles and positive catalog decisions remain the next owner milestone. Settings links to the tax owner; catalog administration cannot manufacture approvals. Persisted mode DISABLED is an explicit authorized configuration decision, never the meaning of a missing row.

Compliance applicability remains a separate owner decision: explicitly reviewed NOT_APPLICABLE may be supported for ordinary goods, but no row, module-disabled flag or tax-disabled policy means NOT_APPLICABLE. Applicable profiles retain their independent evidence, licenses, safety and review rules. User configuration does not certify a legal rule. The configured owner must preserve suspension, expiry and source-version checks, including when a prior receipt said ACTIVE.

Catalog activation review at `GET /api/v1/catalog/products/{id}/activation-candidate` supplies a complete current preimage and digest for subsequent owner review. It is advisory, not a signed decision, and activation recomputes it. See [catalog lifecycle](catalog-lifecycle.md). Both installed readiness bindings still deny; no positive production owner has been added in this increment. Authoritative branch/combined applicability, compliance applicability, positive readiness binding, mixed-tender treatment, progressive bands, tax snapshots and checkout integration remain pending.

The [compliance classification owner](compliance-classification.md) now records explicit independent applicability review and review deadlines; applicable profile satisfaction and positive trading readiness bindings remain pending. Tax-disabled configuration still creates no compliance decision.
