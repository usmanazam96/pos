# Pricing and promotions

[Backend design](../../design/features/pricing-promotions/README.md) · [Frontend design](../../design/frontend/features/pricing-promotions/README.md)

## Scope and release gate
- Generic Pakistan retail uses decimal PKR amounts; no universal GST rate or compulsory promotion scheme is assumed.
- Catalog effective-dated retail/wholesale prices remain core; advanced promotions are Phase 2, enabled only for merchants needing them.
- Enable coupons, bundles and quantity breaks independently after pricing, partial-return and concurrency acceptance passes.
- This is a proposed specification, not a statement that the endpoints or screens are implemented.
- [Product management](../product-management/README.md) owns price entries, units and tax classification; this feature owns promotion rules and evaluation explanations.
- [POS](../pos/README.md) owns final calculation, posted sales, tenders, returns and cash; promotions never post money or stock.
- Customer management supplies authorized tier eligibility; credit owns AR, purchase AP, inventory reservations/stock/MWA, and batch safety.
- Phase-2 accounting consumes immutable source events asynchronously; a discount is not a separate receivable or payable ledger.

## Actors and journeys
- A pricing clerk drafts branch-scoped campaigns and simulates representative baskets without changing catalog prices.
- A pricing approver reviews applicability, margin exceptions, budget/redemption caps, exclusions and the exact rule revision before publication.
- A cashier sees server-resolved base prices, tier, qualifying quantities and applied/rejected offers before checkout.
- A supervisor may approve an explicit manual override under POS policy; promotion activation cannot grant override permission.
- A customer receives a receipt showing the captured offer and allocated discount, not a promise of today's price on a future return.
- An auditor can inspect revisions, publication decisions, redemption references and return reversals without editing history.

## Price schedules and tiers
- Resolve branch price before merchant default for the same variant, selling unit, eligible tier and effective instant.
- Price schedules use half-open validity intervals; reject overlapping entries in the same catalog scope rather than selecting an arbitrary winner.
- Capture branch timezone, UTC effective instants, tax-inclusive basis and catalog revision; daylight/timezone edits do not reinterpret issued documents.
- Customer tier assignment is server-authorized and dated; entering a tier name in the browser does not establish eligibility.
- Explicit pack prices win over disclosed base-unit derivation; retain exact conversion and prevent incompatible unit aggregation.
- Quantity breaks define ascending positive thresholds, eligible variant/unit scope and either all-units or graduated pricing explicitly.
- Compare thresholds using approved base-unit conversions; do not combine unrelated variants unless an explicit promotion group permits it.
- Fractional kg can qualify at declared precision; serialized pieces and sealed packs remain integer quantities.

## Offers, coupons and bundles
- Each rule records name, revision, branches, validFrom/validTo, priority, eligible products/tiers, excluded products, benefit and approval.
- Benefits are percentage, fixed PKR amount, configured price or bundle price; discounts cannot make an eligible line negative.
- Coupons specify normalized code policy, validity, usage limits, optional customer scope and maximum benefit; customer-specific use requires identification.
- Coupon validation returns eligibility reasons without revealing private customer membership or remaining merchant-wide budget to cashiers.
- Bundle definitions state required component quantities, repeatability, substitute groups and qualifying-unit allocation; a bundle is not a new inventory balance.
- A buy-two/get-one offer allocates its benefit across all qualifying physical units for later returns; a nominal free line does not erase entitlement rules.
- Bundle fulfillment must pass normal stock, serial, lot, expiry and regulated-product checks for every component.
- Exclusions take precedence over inclusions; promotional urgency never bypasses batch safety or regulated trading restrictions.

## Stacking and deterministic calculation
- Evaluation order is catalog schedule/tier, quantity break, automatic line/bundle promotions, coupon, then authorized POS manual discount.
- Each rule declares exclusive or stackable, stacking group, eligible basis and priority; same-group exclusions are enforced before applying benefits.
- Exclusive winner is highest priority, then greatest customer saving at that stage, then stable rule ID; display the reason for losing candidates.
- A unit cannot be consumed by two bundles unless the approved rules explicitly allow that combination and cap the total discount.
- Order-level discounts allocate proportionally to eligible pre-discount line values with deterministic residual paise by stable line ID.
- POS calculates configured taxes after the permitted discounts and retains inclusive/exclusive tax basis and rounding decisions.
- A saved preview is not a redemption, a reservation or a price guarantee; checkout revalidates versions, expiry, budget and eligibility.
- If the accepted basket changes, show the changed payable and require confirmation; never silently charge a stale preview.

## Frozen allocation and returns
- Posting captures catalog price, tier, rule revisions, coupon redemption, unit factors, per-line/per-unit benefit, tax basis and rounding remainder.
- Returns use those frozen amounts, not current prices, tiers, coupon availability or the campaign's present status.
- Partial bundle returns refund the returned units' captured net allocation; they do not retrospectively reprice kept goods.
- The final return receives only the captured remaining paise; total refunded benefit/tax/net cannot exceed the original line entitlement.
- Coupon usage is not automatically restored by a partial return; full-return reinstatement, if permitted, is an audited rule-specific reversal.
- Exchange is a POS original-basis return plus a newly priced sale; do not carry an old coupon into the new sale implicitly.
- A campaign suspension blocks new redemptions but cannot change historical receipts, refund basis or completed redemption records.

## Lifecycle, concurrency and recovery
- Revisions progress `DRAFT -> IN_REVIEW -> APPROVED -> SCHEDULED -> ACTIVE -> ENDED`; rejection returns a new editable draft.
- `SUSPENDED` blocks new application; resumption rechecks validity and approval, while used revisions are immutable.
- Use optimistic versions for editing/approval and locked redemption/budget guards at POS posting so the last coupon cannot be spent twice.
- Commands follow [operation recovery](../../design/contracts/operation-recovery.md): registration returns `Operation.id` for `Operation-Id` and `Operation.commandKey` for domain `Idempotency-Key`; the registration key remains separate. State, version and `result{resourceType,resourceId,resourceVersion}` follow the shared Operation schema, not an `operationId` response alias.
- Stable client source UUID/version zero is only for allowlisted draft/resource creation with create-permission/scope checks and registered UUID uniqueness; registration has no business side effects. Publication, redemption and financial posts require actual persisted owner drafts/reviews and current revisions.
- Lists/history extend shared [read-model](../../design/contracts/read-models.md) `Page<T>` including `asOf`, nullable `nextCursor`, optional `sourceWatermark` and `completeness`; details expose `allowedActions`/version. Errors use `{type,status,code,title,correlationId,fieldErrors}`, not a separate feature envelope.
- Lost responses require scoped operation lookup and document refresh; never retry an unknown command with a new idempotency key.
- External provider uncertainty remains POS-owned reconciliation; a promotion must not manufacture a successful sale to consume a coupon.
- No offline redemption or browser-side price authority is promised; disconnected cashiers can inspect captured history only if authorized.

## Permissions and information handling
- Separate `pricing.view`, `pricing.draft`, `pricing.approve`, `pricing.publish`, `pricing.suspend` and `pricing.audit` grants by authorized branch scope.
- Cost/margin, coupon administration and export are separate capabilities; do not send protected cost data to cashier responses.
- Approval binds a revision hash and recorded reason; configured independent-approval policy disallows self-approval and stale publication.
- Lists, detail, simulation explanations and history need permission-filtered DTOs and stable pagination, not hidden UI-only restrictions.
- English/Urdu forms support keyboard-only operation, labeled thresholds, textual eligibility errors and isolated LTR PKR/SKU/code values.

## Acceptance and limits
- A branch wholesale schedule overrides the default only inside its approved interval; an overlap is rejected before publication.
- At 0.750 kg and a 0.500 kg threshold, exact quantities determine the break without binary floating-point drift.
- Two simultaneous final uses of a single-use coupon produce one successful redemption and one actionable conflict.
- A PKR 100 bundle discount across three equal components allocates PKR 33.34/33.33/33.33 in stable order; successive returns recover exactly the original net total.
- Changing the campaign after sale leaves partial refunds unchanged; suspend during checkout forces fresh review rather than an unauthorized price.
- Lost posting response recovers one invoice/redemption; failed stock or credit checks leave neither committed.
- Cross-tenant reads, forged tier, expired approvals, unsafe lots and unauthorized cost exports are rejected server-side.
- Follow [pilot acceptance](../../design/pilot-acceptance.md); multi-currency, loyalty currency issuance and supplier-funded rebate accounting require separate approved scope.