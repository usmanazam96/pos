# Pricing and promotions

> **Core-first delivery priority (8 December 2026):** C1/C2 base pricing and required basic discount/tax snapshots; E1 advanced campaigns; P1 screen refinements. See the [approved execution roadmap](../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Schedule/simulation links](../../design/contracts/pricing-schedule-basket-links.md) now connect verified schedule references to basket entry and captured price IDs to independent inspection. These do not copy authoritative prices or recalculate saved previews. Verification awaits the current batch boundary.

The completed rule-browser batch passes all 359 frontend tests across 41 files and the production build on 8 December, superseding earlier pending/baseline notes below. Browser/device acceptance remains separate.

Returned rules now offer [variant-scope inspection and UUID filtering](../../design/contracts/pricing-rule-variant-scope.md), displaying configuration without variant-name lookups, commands or eligibility decisions.

Returned draft rules now offer [priority ordering and stacking-group filtering](../../design/contracts/pricing-rule-organization.md). These controls review stored configuration and do not infer eligibility. Verification awaits the current batch boundary.

The completed schedule batch passes all 355 frontend tests across 41 files and the production build on 8 December, superseding earlier pending/baseline notes below. Browser/device acceptance remains separate.

Returned schedules now support [chronological ordering and explicit timestamp containment](../../design/contracts/price-schedule-chronology.md). These local controls make no requests and do not choose authoritative selling prices.

Schedule creation now includes [exact nonnegative-price and UUID-reference checks](../../design/contracts/price-schedule-input-validation.md) before commands. Zero prices remain supported, and the server retains ownership/eligibility authority. Verification awaits the current batch boundary.

The completed rule-editor batch passes all 348 frontend tests across 39 files and the production build on 8 December, superseding earlier pending/baseline notes below. Browser/device acceptance remains separate.

Draft-rule forms now provide [numeric and variant-scope validation](../../design/contracts/pricing-rule-validation.md), matching existing percentage/precision/priority and UUID list limits before commands. The server retains domain/ownership authority.

Managers can now [copy a saved rule into a new disabled draft or clear the create form](../../design/contracts/pricing-rule-copy-reset.md). Copying makes no write and leaves the source unchanged. Verification is pending the current batch boundary.

The completed history batch passes all 341 frontend tests across 38 files and the production build on 8 December, superseding earlier pending/baseline notes below. Browser/device acceptance remains separate.

[History ordering and review stepping](../../design/contracts/pricing-rule-history-order.md) now operate locally within the authorized returned history. Newest returned does not guarantee latest stored revision, and neighbouring matches may skip revision numbers.

History review now supports [search and comparison with an earlier returned revision](../../design/contracts/pricing-rule-history-navigation.md). This reviews recorded configuration only, without restoring/publishing rules. Verification is pending the current batch boundary.

The completed four-feature snapshot-review batch verifies 337 frontend tests across full/corrected-focused runs and a passing production build on 8 December. Earlier pending/baseline notes below are superseded; exact outcomes are recorded in implementation status.

Saved previews now show [device-clock expiry and captured source context](../../design/contracts/pricing-snapshot-context.md). Timing remains advisory and source references are recorded facts, not current-source verification.

[Snapshot review controls](../../design/contracts/pricing-snapshot-review.md) now support searching/paging recorded lines and reviewing captured rule revisions. Filtered rows do not change snapshot totals. Verification awaits the next batch boundary.

The simulator now offers [undo removal and bulk empty-line cleanup](../../design/contracts/pricing-basket-removal.md), preserving entered values and at least one basket line. These local tools issue no business command.

Simulator inputs now support [line ordering](../../design/contracts/pricing-basket-order.md). Moves affect only local input order until explicit save and preserve original command recovery. Verification is pending feature three of the current batch.

The simulator now provides [inline input validation](../../design/contracts/pricing-basket-validation.md) for UUID references and exact positive-decimal quantity format. Backend eligibility and ownership checks remain authoritative. Verification is pending feature three of the new batch.

The inspected-value/interval/timezone batch passes all 326 frontend tests and the production build on 8 December, superseding earlier pending/baseline notes below. Browser/device acceptance remains separate.

Schedule creation supports [UTC or browser-local date interpretation](../../design/contracts/price-schedule-timezone.md), with explicit help, UTC review and unchanged server overlap authority.

The schedule form now provides [interval validation and UTC review](../../design/contracts/price-schedule-period.md). Open ends remain supported; the server still validates overlap and eligibility. Verification is pending feature three of the current batch.

Catalog managers can [start a new schedule from inspected values](../../design/contracts/price-schedule-copy.md). Copying fills local inputs only, leaves dates blank and never updates the stored record. Verification is pending feature three of the new batch.

The completed schedule batch passes all 318 frontend tests and the production build on 8 December, superseding earlier pending/baseline notes below. Browser/device acceptance remains separate.

[Clear schedule form](../../design/contracts/price-schedule-reset.md) now resets local create inputs after dirty confirmation. It never deletes schedules and is blocked during unresolved commands.

The schedule-create form now has [unsaved-edit protection](../../design/contracts/price-schedule-unsaved.md), command-time field locks and captured confirmed-save baselines. Existing permissions and owner commands remain unchanged. Verification is pending feature three of the current batch.

Stored schedules now have [local ID/scope/tax filters and paging](../../design/contracts/price-schedule-filtering.md) over the existing authorized window. These controls do not choose an effective selling price. Verification is pending feature three of the new batch.

[Unsaved simulation protection](../../design/contracts/pricing-basket-unsaved.md) warns before header departure or browser unload and distinguishes changed basket inputs from saved snapshot amounts. Confirmed-save recovery advances the baseline; saved-preview reads do not.

The completed simulator batch passes all 311 frontend tests and the production build on 8 December; this supersedes earlier deferred verification notes below. Browser/device acceptance remains separate.

[Start new basket](../../design/contracts/pricing-new-basket.md) resets a simulator scenario after confirmation while preserving saved snapshots. It issues no business command and remains blocked during unknown command recovery.

The simulator now accepts an [explicit evaluation time](../../design/contracts/pricing-evaluation-time.md) for stored price schedule selection. It uses current simulation rule revisions and preserves the captured instant through recovery. This is feature two of the current deferred-verification batch.

Draft rule browsing includes local filters and paging. Unsaved rule edits require confirmation before revision replacement/cancellation, and unresolved commands lock rule fields. See [editor protection](../../design/contracts/pricing-rule-editor.md). The completed three-feature frontend batch passes 306 tests and the production build on 8 December; earlier pending notes below are superseded. This adds no publication or checkout authority.

Recorded rule history now supports before/after field review without restoring or publishing a revision. The implementation uses existing history permissions and explicitly labels missing predecessors and the bounded returned window. Verification is pending the current user-requested feature batch.

Saved advisory simulations now expose [recorded line breakdowns](../../design/contracts/pricing-preview-breakdown.md), including gross/discount/subtotal amounts, captured price/mapping references and paged rule allocations. These are historical preview facts; review does not recalculate tax, current prices or payable totals.

Installed variant schedule browsing now offers direct inspection of stored records with branch/default scope and interval, while clearly identifying the bounded window. Confirmed saves show their record IDs; a failed follow-up list read is retried separately from the write. This adds no publication, tax calculation or checkout authority.

Installed [price schedule inspection](../../design/contracts/price-schedule-inspector.md) lets catalog readers review a stored record by UUID without enabling advanced promotions. It shows stored scope, amount, tax flag and dates only; final price/tax/checkout authority remains with the owning workflows.

[Backend design](../../design/features/pricing-promotions/README.md) · [Frontend design](../../design/frontend/features/pricing-promotions/README.md)

## Scope and release gate
- Generic Pakistan retail uses decimal PKR amounts; no universal GST rate or compulsory promotion scheme is assumed.
- Catalog effective-dated retail/wholesale prices remain core; advanced promotions are Phase 2, enabled only for merchants needing them.
- Enable coupons, bundles and quantity breaks independently after pricing, partial-return and concurrency acceptance passes.
- The full feature remains a proposed specification; the installed draft/simulation subset below is not a claim that publication, redemption or POS posting is implemented.
- [Product management](../product-management/README.md) owns price entries, units and tax classification; this feature owns promotion rules and evaluation explanations.
- [POS](../pos/README.md) owns final calculation, posted sales, tenders, returns and cash; promotions never post money or stock.
- Customer management supplies authorized tier eligibility; credit owns AR, purchase AP, inventory reservations/stock/MWA, and batch safety.
- Phase-2 accounting consumes immutable source events asynchronously; a discount is not a separate receivable or payable ledger.

## Installed draft/simulation subset
- `backend/README.md` documents the current executable boundary. `V16` stores append-only catalog retail price periods, immutable pricing-rule revisions and saved evaluation snapshots; `/app/pricing` provides a permission-aware draft and simulation workspace.
- Catalog remains the sole owner of base/unit prices and mappings. The installed price schedule API supports one fixed retail simulation tier, branch/default precedence, explicit-unit-before-base derivation, effective-time bounds and serialized overlap rejection. It does not install customer tiers or make a DRAFT product tradeable.
- Draft rules support percentage or fixed-per-unit discounts, priority, optional stacking group, minimum quantity, variant inclusions/exclusions, optimistic revisions and revision history. Enabled means eligible for simulation only; there is no approval, publication, budget or redemption state machine.
- Saved retail simulations use server-resolved catalog prices and unit conversions and freeze basket source revision, rule revisions, price/mapping versions, digest and expiry. Monetary values are transported as decimal strings; largest-remainder paise allocation is deterministic. A preview is advisory, does not reserve limited benefits, and does not calculate tax or guarantee a later sale price.
- `sourceType` and `basis` are restricted to `RETAIL_SIMULATION`; browser-provided prices, customer/tier claims and coupon references are not accepted. Simulation requires live `pricing.simulate` and `pricing.read` plus catalog read access in the active authorized branch. Installed `pricing.read`, `pricing.manage` and `pricing.simulate` are capabilities only; no access grants are seeded.
- Promotion approval/publication, customer tiers, coupon/budget consumption, bundles, quantity breaks, POS revalidation/consumption, taxes, invoice/tender/stock posting and return-owner integration remain gated. The cumulative partial-allocation helper is arithmetic only and is not a persisted return workflow.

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
