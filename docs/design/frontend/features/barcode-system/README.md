# Barcode system frontend design

> **Core-first delivery priority (8 December 2026):** C1 active identifiers, C2 operational scans, C6 necessary labels; P1 extra layouts. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

Draft assignment managers now have an on-demand [saved unit picker](../../../contracts/catalog-draft-barcodes.md#saved-unit-picker) beside manual unit entry. It shows bounded base/mapped choices by code/factor, disables inactive choices and changes only the selected unit ID. Input focus, dirty state and existing assignment preconditions are preserved; a newer setup read cannot replace the editor's reviewed ETag.

Verified administrative barcode lookup results now open Variant setup directly for catalog/barcode readers, including inspection of retired assignments. Navigation loads independent current catalog reads, confirms discarding unsaved assignment/retirement edits, and is blocked while a command outcome is unknown. This is administrative navigation, not scanner capture or POS handoff. See [lookup navigation](../../../contracts/catalog-draft-barcodes.md#open-variant-setup-from-a-lookup).

The catalog barcode tab now includes a separate [check-digit form](../../../contracts/barcode-check-digit.md). Catalog readers supply 12 EAN or 11 UPC data digits and inspect the server-completed number without assigning it. The scoped read preserves zeros, cancels replaced requests and hides old results during loading, errors and offline state.

The catalog Barcode checker tab now includes [Find an assigned barcode](../../../contracts/catalog-draft-barcodes.md#administrative-lookup-by-code) with live read grants, exact UPC/EAN input, bilingual identity, captured unit factor, retired-code warnings and scoped/cancellable stateless reads. It does not provide operational scan capture or cart handoff.

Installed subset: /app/catalog includes a permission-gated Barcode checker plus direct-variant-ID [draft assignments](../../../contracts/catalog-draft-barcodes.md), capturing unit/code/reason under a reviewed parent ETag with shared command recovery. Immediate draft retirement offers selected-code review, a required reason and same-key recovery while preserving code reservations. See the [checker contract](../../../contracts/catalog-workspace.md#barcode-syntax-validation). Active assignment lifecycle, code release, product lookup, scanner capture and printing remain unimplemented.

[Requirements](../../../../features/barcode-system/README.md) · [Backend](../../../features/barcode-system/README.md)
[Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md)

## Boundary and baseline
- React + strict TypeScript + Vite SPA uses React Router, TanStack Query, React Hook Form + Zod, MUI RTL and i18next.
- Catalog owns assignments/units/prices, barcode owns resolution and label jobs, hardware owns device delivery; scans alone never change stock/payment.
- API paths below use `/api/v1`; authorized branch/workflow context is checked server-side and tenant comes only from verified session.
- Follow [browser session](../../../contracts/browser-session.md) for credentialed same-origin HttpOnly Secure cookies and CSRF; no localStorage tokens. This is a documented, not implemented, contract.
- Barcode/SKU/GTIN are strings preserving leading zeros; quantity/weight/factors/prices are decimal strings with server-authoritative calculations, never floats.
- Online-first: cached mappings are advisory, with no offline sale/label-command queue or queued payments and no promised browser device capability.

## Screens, routes and components
- `/app/b/:branchId/barcodes/assignments/new` registers external mapping or generates an internal code for a chosen variant/unit.
- `/app/b/:branchId/barcodes/assignments/:assignmentId` loads documented assignment detail/history and shows identity/active dates and the permitted retire action.
- `/app/b/:branchId/barcodes/scanner-profiles/:profileId` edits allowlisted formats, normalization rules and bounds for an authorized profile.
- `/app/b/:branchId/barcodes/weight-layouts/new` captures explicit format/test vectors; `/app/b/:branchId/barcodes/weight-layouts/:layoutId` reviews activation.
- `/app/b/:branchId/barcodes/label-jobs/new` and `/app/b/:branchId/barcodes/label-jobs/:jobId` provide draft, preview, submit and delivery reconciliation.
- `/app/b/:branchId/barcodes/reports` offers missing-codes, assignment-changes, print-failures and scan-exceptions with permitted branch/period scope.
- Components: `ScanCapture`, `ResolutionCard`, `BarcodeAssignmentForm`, `WeightLayoutEditor`, `LabelJobLines`, `LabelPreview`, `PrintAttemptPanel`.
- Embedded scan panel is shared by POS/receiving/counting, but each owner performs its own validated mutation with workflow context.
- Desktop label editor uses lines beside preview; mobile presents one labelled line card at a time with readable zoom and non-hover actions.

## Scan interactions and fields
- Explicit scan mode captures rawScan, scanner profile, workflow/instance, branch and symbology hint; POS requires device/event and cart/version binding. Do not strip separators in the browser.
- Preserve configured prefixes/suffixes until server normalization; meaningful zeroes and GS1 separators cannot be lost through numeric inputs or generic trimming.
- Show resolved variant, unit/pack, base quantity per scan, current price basis, actual weight, qualifiers, warnings and resolution expiry.
- One successful pack scan adds one mapped pack, not one arbitrary piece; financial/stock effects wait for the owner cart/receipt/count command.
- Unknown/ambiguous/check-digit failure adds no line; offer permission-checked manual SKU lookup as a separate explicit action, never fuzzy barcode fallback.
- Two rapid independent scans are legitimate two units; only identical retried device event within workflow instance deduplicates.
- Same event ID with altered raw payload is an error; resolution audit deduplication alone does not guarantee cart deduplication.
- Weight layout must be explicitly activated with tested lengths/offsets/scale/unit/checksum/bounds; unknown embedded weight/price formats are rejected.
- Embedded price is label metadata, not current tax/price authority; show fresh catalog unit/tier price and warn when label pricing is stale.
- GS1 AI (01) chooses variant/pack; AI (10)/(21) constrain lot/serial; AI (17) expiry and AI (15) best-before remain separate.
- Malformed FNC1/group separators or conflicting dates require controlled manual review, not guessed parsing or stored lot overwrite.
- A scanned recalled/expired/quarantined lot cannot switch to another eligible FEFO lot, even under supervisor override.
- QR content is untrusted text; never auto-open URLs or execute scripts. Basic QR capability does not imply GS1 Digital Link support.

## Assignment and label workflow
- Assignment captures variant/unit, raw code, symbology, origin and active period; show server normalized identity and factor after validation.
- Internal generation chooses approved namespace and unit; concurrent generation remains server-owned and never claims unlicensed GS1 allocation.
- Retire historically used mappings with effective date/reason; no deletion or reinterpretation of past pack factors.
- Label template uses dimensions, supported printer format, allowlisted fields and bounded layout; no raw executable printer commands from text inputs.
- Job lines capture assignment, copies, includePrice and permitted qualifiers; header selects authorized branch printer, template revision and allowed tier.
- Preview shows human-readable text/code, selling unit, price/tax indicator, priceAsOf and manifest hash; sample quantity is not stock quantity.
- Submit confirms expected version and approvedManifestHash; changed price/assignment/template requires another preview.
- Job states DRAFT/PREVIEWED/QUEUED/DISPATCHING/PRINTED/FAILED/UNKNOWN remain distinct; confirmed count is separate from requested copies.
- On uncertain dispatch, operator inspects physical output or device status before resolving confirmedQuantity/observedOutcome/reason.
- Retry prints acknowledged remaining copies using same assignment; changed price after dispatch requires a newly reviewed job, not obsolete payload resend.
- Explain that physical exactly-once printing is not guaranteed without device acknowledgement; job idempotency does not prove paper output.

## API mapping
| UI action | Existing backend contract |
| --- | --- |
| Assign / generate / retire | `POST /catalog/barcode-assignments`; `POST /barcode/internal-codes`; `POST /catalog/barcode-assignments/{id}/retire` |
| Scanner / weight layout | `PUT /barcode/scanner-profiles/{id}`; `POST /barcode/weight-layouts`; `POST /barcode/weight-layouts/{id}/activate` |
| Resolve workflow scan | `POST /barcode/resolve` with profile/workflow/branch context |
| Create template / job | `POST /barcode/label-templates`; `POST /barcode/label-jobs` |
| Preview / submit | `POST /barcode/label-jobs/{id}/preview`; `POST /barcode/label-jobs/{id}/submit` |
| Observe / retry / export | `GET /barcode/label-jobs/{id}`; `POST /barcode/label-jobs/{id}/retry`; `GET /barcode/label-jobs/{id}/export` |
| Resolve uncertain attempt | `POST /barcode/print-attempts/{id}/resolve` |
| Reports | `GET /barcode/reports` with documented kind/branchIds/period/cursor |
- Read-only resolution/preview need no mutation key unless persisting device event; owner cart event claim still needs atomic mutation semantics.

## Loading, errors and concurrency
- Scan resolution displays a pending indicator and retains event order; superseded search responses cannot attach a scan to the wrong active cart.
- Empty report differs from failed query; unknown code is an explicit resolution outcome, never a silently empty cart update.
- Draft configuration writes use ETag/`If-Match`; commands use stable `Idempotency-Key`; automatic mutation retries are disabled.
- Unknown command outcome polls known label job or explicitly replays unchanged payload/key; reconcile original result before allocating another key/code/job.
- `PRINT_OUTCOME_UNKNOWN` disables blind retry; `PRINTER_UNAVAILABLE` shows safe adapter error and permitted status/reconciliation actions.
- `STALE_PREVIEW` resets submit readiness; 412 keeps draft edits but requires an authoritative version before reapproval.
- `BARCODE_CONFLICT`, `AMBIGUOUS_CODE`, `INVALID_CHECK_DIGIT`, `UNKNOWN_WEIGHT_LAYOUT`, `MALFORMED_GS1` and `LOT_DATE_CONFLICT` show safe corrective guidance.
- Query keys include authorized branch/workflow/session context, job/version and report filters; do not reuse short-lived scan resolution across customers or workflows.
- Invalidate lookup/preview views after confirmed mapping or price changes; final owner posting always revalidates current safety/unit/price.

## Permissions, privacy and accessibility
- Catalog manager assigns/retires; permitted clerk prints/exports; scanner operates only within granted cashier/receiving/count scope; printer/profile administration is separate.
- Use registered trusted printer IDs, not arbitrary URLs/network destinations; omit protected cost and raw customer/evidence data from label payloads and logs.
- Retain raw scans only under restricted diagnostic purpose; display escaped safe text, never raw control sequences or clickable untrusted QR URLs.
- WCAG 2.2 AA target: explicit scanner focus, text+sound optional feedback, keyboard manual lookup, non-color error labels and visible focus restoration.
- Scanner Enter must not submit payment or steal focus from another form; independently label “Scan” and “Print” actions for touch use.
- Urdu RTL mirrors layout; barcode/SKU/GTIN, serial, numeric quantities and machine-readable human text remain LTR-isolated and legible.
- Printed Urdu/font/barcode readability is an adapter capability gate; browser preview alone cannot certify scanner readability or printer output.

## Documented contracts and remaining release gates
- [Counter reads](../../../contracts/counter-reads.md#barcode-system) defines assignment/profile/layout/template/logical-printer and label-job list/detail/history GET DTOs. These are documented, not implemented endpoints; draft label-job editing remains a separate command gate.
- Use the [canonical rich-resolution handoff](../../../contracts/counter-reads.md#scan-to-cart-handoff): bind `resolutionId,deviceId,eventId,cartId,cartVersion` and submit `scan` on POS PATCH. Retry retains exact event/payload, intentional second scan creates a new event, manual entry has no fake scan. Hardware basic diagnostics cannot supply rich sale proof.
- Logical printer read exposes authorized hardware device/profile mapping; [printing](../../../features/hardware-integration/printing.md) owns one physical dispatch and source/revision/copy lookup. Barcode retains its label job, never a second sender.
- Scan byte limits, camera access and browser/bridge delivery of raw GS1 separators require tested capability contracts; manual lookup remains the controlled fallback.
- [Operation recovery](../../../contracts/operation-recovery.md) provides durable registration and scoped list/detail; commands retain `Operation-Id` plus `Idempotency-Key`, commit local results atomically and reconcile uncertain prints without a blind new key. Apply [browser session](../../../contracts/browser-session.md), [pricing/promotions](../pricing-promotions/README.md) ownership and [merchant onboarding](../merchant-onboarding/README.md) device-readiness gates.

## Acceptance scenarios
- Leading-zero UPC plus Enter resolves intact; valid pack scan uses pack unit/price, invalid checksum or ambiguous mapping adds nothing.
- Two rapid distinct events add two packs; same-event retry adds once and altered payload fails without another cart mutation.
- Same GTIN with two lot qualifiers yields one catalog assignment and separate lot identities; recalled scanned lot is never substituted.
- Price change invalidates preview and never overrides checkout; uncertain partial print reconciles remaining copies without new barcode generation.
- Urdu keyboard/touch workflow and offline/stale mapping show clear outcomes without automatic URL opening, hidden safety bypass or duplicate posting.
