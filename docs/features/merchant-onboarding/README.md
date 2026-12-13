# Merchant onboarding and go-live

> **Core-first delivery priority (8 December 2026):** Prerequisites from C1; C6 reconciled openings/checklist/go-live; P1 wizard convenience. See the [approved execution roadmap](../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Backend design](../../design/features/merchant-onboarding/README.md) · [Frontend design](../../design/frontend/features/merchant-onboarding/README.md)

## Scope and release gate
- Phase-1 requirement: an authorized merchant can configure, validate, reconcile and safely start a generic Pakistan PKR retail branch.
- Merchant-specific presets are optional starting points, not hidden mandatory pharmacy/electronics workflows or assertions of tax applicability.
- Promotions, repairs and sales-order fulfillment remain conditional Phase 2; only selected capabilities add their own go-live gates.
- Integrated payment-provider settlement is required before provider production regardless of phase; cash-only/manual non-integrated policy is explicit.
- Onboarding owns checklist, evidence, approvals and activation decision, not copies of catalog, balances, imports or hardware configuration.
- POS owns sales/tenders/refunds/cash; credit AR, purchase AP, inventory reservations/stock/MWA and batch safety remain the authoritative operational owners.
- Accounting GL is asynchronous Phase 2; approved Phase-1 openings retain source manifests for later GL without reposting operational balances.
- This is proposed documentation, not proof that a particular merchant or implementation has passed readiness.

## Actors and preset selection
- Merchant owner chooses branches, business profile, roles, payment methods, optional capabilities and cutover window with recorded responsibility.
- Setup administrator maps configuration; inventory/finance approvers validate openings; operator verifies devices and real cashier workflows.
- Use generic retail, grocery/weight, apparel/variant and serialized-goods examples as optional presets with visible field-level differences.
- Presets suggest units, tracking, receipt layout and feature flags; they do not create fake stock, tax registrations, suppliers or customer debts.
- Applying a preset shows current versus proposed values and preserves explicit merchant overrides; reapplying is versioned/idempotent.
- Do not infer regulated-product or FBR obligations from a preset name; applicability, evidence and authorized staff need explicit reviewed configuration.
- Existing merchant/owner identity is provisioned through secure access administration; onboarding is not an unauthenticated superuser bootstrap route.

## Business, tax and unit setup
- Capture merchant/branch identity, address, business timezone, PKR currency, receipt identity and optional verified tax identifiers where applicable.
- Set configured tax codes/rates, inclusive/exclusive price basis, rounding, exemptions and effective dates; no universal GST rate or assumed registration.
- Required statutory identity cannot be suppressed by optional receipt presentation aliases; validate the approved merchant context.
- Define base units, dimensions, precision, fractional policy and variant-specific pack factors before importing transactions/openings.
- Validate kg/g, litre/ml and count conversions separately; never assume one piece equals one kg or a universal pack size.
- Define explicit retail/wholesale price tiers and branch/default schedule precedence; optional promotions do not replace baseline price configuration.
- Configure inventory locations, quarantine, lot/serial/expiry policy and allowed stock behavior through inventory/catalog owner services.
- Set customer credit and supplier terms through their owners; optional tax/identity fields remain optional unless an approved legal rule requires them.

## Mappings and migration
- Map legacy branch/location IDs, tax codes, units, products/variants, barcodes, customer/supplier identities and tender methods explicitly.
- Preserve leading-zero identifiers, English/Urdu text and legacy source IDs; review ambiguous natural-key duplicates rather than auto-merging names.
- Use [legacy Excel import](../legacy-excel-import/README.md) templates, staged validation, preview, approval, restart and correction flows; do not introduce another importer.
- Trial import validates without live stock/financial writes; onboarding records job/hash/control evidence rather than treating upload completion as readiness.
- Dependency order is branches/locations/tax/units, catalog/barcodes/prices/parties, then lots/serials, opening stock and open financial items.
- Opening inventory requires quantity, captured unit/factor, cost basis, location, lot/serial/expiry and approved quarantine where needed.
- Customer AR opening belongs to credit, supplier AP to purchase, inventory value/MWA to inventory and cash float/opening to POS cash operations.
- Never import both net party balances and underlying open items for the same scope; preserve explicit advances and unknown due-date buckets.
- Historical invoices are reference-only and must not replay stock, cash, taxes, FBR or notifications; full history migration is a separate scope.
- Phase-2 GL mapping may be staged in the opening manifest; later activation reconciles these same sources rather than creating duplicate AR/AP/stock.

## Cutover, reconciliation and recoverability
- Before publication, record legacy freeze time, target scope freeze, approved backup and tested restore evidence; a checkbox alone is not a restore test.
- Import approval binds file/mapping/normalized hashes, target versions, scope, cutover and control totals with required independent approvals.
- After owner publication compare record counts, stock base quantities/value by scope, AR/AP open items/advances and POS cash opening against approved controls.
- Show every unexplained difference and unknown/provisional cost/date bucket; go-live is blocked until permitted exceptions are explicitly resolved under owner policy.
- Resume interrupted publication using import checkpoints/source identity; never rerun a fresh opening job merely because an acknowledgement was lost.
- Corrections use owner reversal/replacement and new reconciliation evidence; do not delete posted openings to make a wizard green.
- Shared [operation recovery](../../design/contracts/operation-recovery.md) returns `Operation.id` for `Operation-Id` and `Operation.commandKey` for domain `Idempotency-Key`, distinct from the registration key. State/version and `result{resourceType,resourceId,resourceVersion}` follow the shared schema, not an `operationId` response alias; never resubmit unknown publish/configuration/go-live work with a new key.
- Stable client source UUID/version zero is only for allowlisted draft/resource creation with create-permission/scope checks and registered UUID uniqueness; registration has no business side effects. Opening publication, go-live and financial posts require actual persisted owner drafts/reviews and current revisions.
- Scoped list/history/discovery extend shared [read-model](../../design/contracts/read-models.md) `Page<T>` including `asOf`, nullable `nextCursor`, optional `sourceWatermark` and `completeness`; details expose `allowedActions`/version. Errors use `{type,status,code,title,correlationId,fieldErrors}`.
- External provider/compliance uncertainty remains reconciling; a plan cannot attest success while required external effects are unknown.
- Restoring backup invalidates evidence derived from a different data/version boundary and requires reconciliation before trading resumes.

## Hardware and operator readiness
- Configure approved receipt printer, paper width, connection/agent identity, drawer policy and barcode scanner through hardware owners.
- Print a clearly marked non-financial calibration document with merchant text, Urdu/English, SKU/serial, PKR decimals, barcode/QR and cut/margins.
- Confirm physical legibility, scan result, correct width and intended printer identity; spool acceptance alone does not prove a usable receipt.
- Drawer pulse tests require explicit permission and safe operator confirmation, never an automatic side effect of ordinary calibration.
- Scale/variable-weight setup, if enabled, verifies tare/net precision and configured barcode layouts without creating stock or sales.
- Record device/profile versions and operator/date; changing printer width/agent/profile invalidates calibration evidence.
- Reprint a confirmed test/receipt without replaying a sale; check reconnect, lost acknowledgement and operator recovery guidance.
- Train assigned cashiers/supervisors on exact-unit sale, original-basis return, shift cash close, unsafe stock block and unknown payment outcome.

## Go-live decision and permissions
- Plan states are `DRAFT -> CONFIGURING -> VALIDATING -> READY -> LIVE`, with `BLOCKED`, `SUSPENDED` and pre-live `CANCELLED` retaining evidence/history.
- Readiness derives from current owner versions/evidence, not an editable completed flag; configuration drift invalidates dependent checks.
- Final owner approval binds capability set, branch scope, data/control hashes, printer evidence, role checks and pilot acceptance revision.
- Go-live atomically rechecks the readiness manifest and releases the authorized trading gate; concurrent import/config changes must lose or invalidate activation.
- Phase-1 cash-only go-live cannot silently enable integrated providers or conditional Phase-2 features later; each activation gets its own readiness decision.
- Separation of setup, opening approval and go-live approval follows merchant policy; server scopes every branch, financial field, export and evidence read.
- Read-only support views omit protected credentials, party balances and evidence; safe operation/correlation references enable escalation.
- English/Urdu, keyboard navigation, accessible validation summaries and resumable routes are mandatory; no offline financial setup publication.

## Acceptance and limits
- Applying a generic preset twice leaves one approved configuration revision and never creates stock, balances or tax registration.
- Missing tax basis/unit mapping/serial/expiry blocks applicable import; optional non-applicable capabilities do not block ordinary retail readiness.
- Dry-run changes no live owner data; approved opening posts once, survives restart and reconciles exact stock/value/AR/AP/cash controls.
- Reapplying a different filename with the same source IDs cannot duplicate openings; corrected committed rows require owner reversal/replacement.
- Calibration covers 58/80 mm where supported, Urdu mixed-direction text, barcode scanning, reconnect and safe reprint without financial posting.
- Lost go-live response reloads the same operation and authoritative branch gate; stale evidence or concurrent import prevents false activation.
- [Pilot acceptance](../../design/pilot-acceptance.md) requires reproducible evidence and responsible sign-off; legal advice, hardware certification and full legacy history conversion are not implied.
