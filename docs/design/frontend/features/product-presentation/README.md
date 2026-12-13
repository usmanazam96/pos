# Product presentation frontend design

> **Core-first delivery priority (8 December 2026):** C2 receipt identity and essential blocked/shortage cues; P1 decorative presentation. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../../features/product-presentation/README.md) · [Backend](../../../features/product-presentation/README.md)
[Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md)

## Boundary and shared baseline
- Use React + strict TypeScript + Vite SPA, React Router, TanStack Query, React Hook Form + Zod, MUI RTL and i18next under the shared baseline.
- Presentation changes badges and customer labels, never quantities, valuation, product eligibility or compliance authority.
- All mapped endpoints use `/api/v1`; branch navigation is authorized scope, and tenant identity is exclusively server-session derived.
- Follow [browser session](../../../contracts/browser-session.md) for credentialed same-origin HttpOnly Secure cookies and CSRF; no localStorage tokens. This is a documented, not implemented, contract.
- Thresholds and displayed quantities/prices are decimal strings; server responses own arithmetic and shortage resolution, not floating-point comparisons.

## Screens and components
- `/app/b/:branchId/presentation/markers` lists code, localized label, swatch, icon, priority and active status with cursor navigation.
- `/app/b/:branchId/presentation/markers/new` and `/app/b/:branchId/presentation/markers/:markerId` provide definition and contrast previews.
- `/app/b/:branchId/presentation/products/:productId` has Assignments, Receipt policy and Shortage thresholds tabs.
- `/app/b/:branchId/presentation/receipt-revisions/:revisionId` provides draft preview, jurisdiction/applicability review and approval action.
- `/app/b/:branchId/presentation/stock-preview` filters location, marker and shortage state using one server snapshot/count scope.
- Components: `MarkerEditor`, `SurfacePreview`, `InheritanceMatrix`, `ReceiptPolicyForm`, `ChannelPreview`, `ThresholdForm`, `ResolvedBadgeGroup`.
- Desktop assignment rows show product inheritance and variant overrides side by side; mobile expands one variant with labelled toggle groups.
- Every screen header distinguishes tenant-wide definition changes from branch-specific thresholds, with an explicit scope confirmation.

## Fields and configuration interactions
- Marker form captures immutable code, English/Urdu labels, approved icon ID, foreground/background hex colors, priority and active state.
- Show light/dark POS and stock previews, readable text contrast results and monochrome preview before save; reject arbitrary CSS/HTML/icon URLs.
- Existing marker code cannot be repurposed; deactivation stops future display without erasing audit or historic assignments.
- Assignment matrix exposes inherited, ADD and EXCLUDE state plus independent showOnPos/showOnStock controls, both initially enabled.
- Explain that hiding a badge does not hide the item from search or stock; exclusions target inherited markers, not compliance restrictions.
- Render multiple markers by server priority then code; overflow opens a keyboard-accessible list containing every label.
- Receipt form selects ORIGINAL, ALIAS or SUPPRESS, optional variant override, approved default locale, localized aliases and reason.
- ALIAS requires a nonempty approved alias; missing requested locale falls back to approved default, never hidden original name.
- SUPPRESS preview shows neutral localized label plus sample line reference, with quantity, unit, price, discount, tax and total intact.
- Preview channels show thermal/A4/digital customer rendering separately from authorized internal identity; they must use the same server customer-safe payload.
- Approval binds previewHash and branch applicability; receipt conflicts require correction, not a cashier warning-only acknowledgement.
- Theme editor captures status labels/colors/enabled surfaces; thresholds capture product or branch+variant scope, base unit, minimum and reason.
- Delete threshold explicitly means absent comparison, not minimum zero; explain which product default may apply after removing an override.
- Never compare pack display count to piece threshold or edit available quantity from this form.

## Resolution and business states
- Branch+variant threshold precedes product threshold; incompatible product defaults need valid per-variant overrides, not guessed conversions.
- Show DEFICIT for negative, OUT_OF_STOCK for zero, LOW for positive at/below minimum, NORMAL above minimum, and NOT_APPLICABLE for services.
- Positive stock with no minimum has no low-stock comparison; zero/negative rules still apply.
- Missing/untrusted/stale availability is UNKNOWN with asOf, never reassuring NORMAL; local branch scope remains prominent.
- Safety/regulatory emphasis precedes shortage, then decoration; Precious remains visible but never masks recall or blocked status.
- Receipt revisions move DRAFT to APPROVED to SUPERSEDED; historical approved content is immutable and changes start a new revision.
- Posted receipts use captured labels and policy versions; changing product names or aliases never refreshes an old receipt from current policy.

## API mapping
| UI action | Existing backend contract |
| --- | --- |
| Marker list / create / update | `GET /presentation/markers`; `POST /presentation/markers`; `PATCH /presentation/markers/{id}` |
| Save inheritance/visibility | `PUT /presentation/products/{id}/marker-assignments` with optional variantId and reason |
| Create receipt draft | `POST /presentation/products/{id}/receipt-policy-revisions` |
| Preview / approve revision | `POST /presentation/receipt-revisions/{id}/preview`; `POST /presentation/receipt-revisions/{id}/approve` |
| Theme / thresholds | `PUT /presentation/highlight-theme`; `PUT /presentation/products/{id}/thresholds`; `DELETE /presentation/thresholds/{id}` |
| Resolve current surface | `POST /presentation/resolve` with branch/location/surface/locale/variantIds |
| Filtered stock preview | `GET /presentation/items` with marker/shortage filters, cursor, count and freshness |
| Current customer label preview | `POST /presentation/receipt-labels/preview` |
- Read-only resolve/preview POSTs are queries, not mutations requiring command keys; do not turn preview into policy activation.

## Loading, failures and concurrency
- Query keys include authorized session scope, branch/location, surface, locale and filters; reset cursor and cached sensitive views on scope changes.
- Initial marker loading displays labelled skeletons; empty list offers Create only to authorized managers, while unavailable list offers Retry.
- Draft edits require `If-Match` from ETag; commands including audited deletion use `Idempotency-Key`; disable automatic mutation retries.
- On 412 keep local draft for comparison; on unknown outcome reconcile or explicitly replay identical payload with original key before any new key.
- `PREVIEW_STALE` clears approval readiness and requires another preview; never reuse a hash after locale, applicability or compliance changes.
- `LOW_CONTRAST`, `MISSING_LABEL`, `ALIAS_REQUIRED` and precision errors focus exact controls; `ASSIGNMENT_CONFLICT` explains conflicting variant actions.
- `RECEIPT_IDENTITY_CONFLICT` blocks approval; `COMPLIANCE_UNAVAILABLE` disables activation requiring disclosure validation.
- Confirmed writes invalidate resolved marker/policy views; availability remains server-owned and must refresh independently after stock events.
- Offline/stale views are advisory only; no queued policy writes, offline sales or queued payments.

## Permissions, privacy and accessibility
- Respect separate `marker.manage`, `marker.assign`, `receiptPolicy.configure`, `receiptPolicy.approve` and `threshold.configure` permissions.
- Cashiers see resolved settings only; approval reason/actor remain auditable, with server enforcement on direct requests and previews.
- Customer previews must omit original names from descriptions, filenames and metadata when policy suppresses them; aliasing is not catalog access control.
- Statutory identity overrides suppression; no role, template choice or decorative marker can bypass expiry, recall or regulatory blocks.
- WCAG 2.2 AA target: labels alongside color, contrast validation, accessible overflow, explicit toggle names and visible keyboard focus.
- Urdu RTL uses localized labels and approved fallback; SKU, line references, decimal values and units with numeric content remain directionally isolated.
- Touch previews support zoom/readable text; narrow screens stack channel previews rather than require hover or tiny swatch-only selection.

## Documented contracts and remaining release gates
- [Counter reads](../../../contracts/counter-reads.md#product-presentation) defines marker detail/ETag, product assignment, receipt-policy/revision, theme/threshold and history GET projections. Configuration DTOs are not cashier/customer display DTOs; enforce permissions and prevent suppressed-name disclosure in caches or metadata.
- Approval history and protected document preview artifacts are documented through counter reads and [printing](../../../features/hardware-integration/printing.md#concrete-http-contracts); rendered fidelity still requires actual adapter/device acceptance, not a browser-only mock. Existing revision editing remains gated; use new revisions, not presumed PATCH support.
- [Operation recovery](../../../contracts/operation-recovery.md) supplies durable registration/list/detail. Mutations retain `Operation-Id` plus `Idempotency-Key`, use atomic local results and reconcile unknown outcomes without a blind new key. Apply [browser session](../../../contracts/browser-session.md). These are documented contracts, not implemented screens/endpoints.
- [Pricing/promotions](../pricing-promotions/README.md) owns offers and discount amounts; decorative markers and aliases never create monetary eligibility.

## Acceptance scenarios
- Precious on one variant with POS enabled and stock disabled changes only that badge; stock still lists the variant.
- Two markers remain readable beside a recalled warning, in monochrome, keyboard navigation and Urdu RTL.
- Branch A 5/minimum 20 is LOW despite branch B 100; equality is LOW, 21 NORMAL, stale UNKNOWN and service NOT_APPLICABLE.
- Original/alias/suppressed invoice lines retain totals across channels; later rename does not alter reprint, and mandatory identity blocks conflicting approval.
- Concurrent revision save produces 412; stale preview cannot approve, and unknown save never creates another revision with a fresh key blindly.