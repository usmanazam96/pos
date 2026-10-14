# Shared visual and interaction design

[Frontend index](README.md) · [Architecture](architecture.md)

## Layout and responsive behavior

Target a desktop/touch till first for billing and responsive desktop/tablet administration. Owner review works on phones; full POS on a phone is not a release promise. Test at representative widths of 360, 768, 1024 and 1440 CSS pixels, browser zoom and actual deployed till resolutions.

```text
Desktop administration
+-------------------------------------------------------------+
| Business | Branch | Connectivity | Alerts | Locale | Operator |
+--------------+----------------------------------------------+
| Feature nav  | Breadcrumb / Title / Scope / primary action   |
|              | Filter bar and active filter chips            |
|              | Status / freshness / approval banner          |
|              | Paginated table or form with detail panel     |
|              | Cursor navigation / selection summary         |
+--------------+----------------------------------------------+

POS at a supported till width
+-------------------------------------------------------------+
| Branch / Till / Cashier / Cash session / Connection           |
+------------------------------------+------------------------+
| Scan or search (explicit mode)      | Customer / credit hint |
| Results + category/brand filters   | Cart + unit/lot details |
| Name / SKU / pack / price / stock  | Discounts / tax / total|
| Marker text and safety status     | Hold / Pay              |
+------------------------------------+------------------------+
| Inline errors / command recovery / receipt & device status   |
+-------------------------------------------------------------+
```

At tablet widths collapse navigation and move secondary filters into a labeled drawer. At phone widths use stacked detail pages rather than nested modals; keep summary/actions visible without covering inputs. Wide accounting grids may scroll inside a labeled region with sticky row identity; never make the entire page scroll sideways. Explicitly block unsupported checkout layouts with an explanation, not clipped payment controls.

## Design tokens and reusable components

- Theme tokens: spacing scale 4/8/12/16/24/32px; legible body text starting at 16px; separate standard and dense table modes. Use a tested Urdu-capable font with adequate line height and a system fallback; verify font licensing and avoid clipping joined glyphs.
- Semantic tokens: neutral, information, success, warning, danger, disabled and focus. Product marker colors are separate tenant configuration, not application safety tokens. Validate contrast and offer accessible foreground/background combinations.
- Components: `AppShell`, `BranchSwitcher`, `PermissionBoundary`, `MoneyText`, `QuantityInput`, `UnitSelector`, `BusinessDateInput`, `StatusBadge`, `FreshnessBanner`, `ServerTable`, `ApprovalPanel`, `JobStatusPanel`, `CommandRecoveryPanel`, `SafeAttachment`, `ErrorSummary`.
- Tables expose stable IDs and labeled row actions; selection means visible page unless the user explicitly selects an entire server-filtered result set. Show count, frozen filter/snapshot and exclusions before bulk actions; never treat loaded rows as all matching records.
- Quantity inputs show base and selected units, precision and server conversion version. Preserve strings through editing, accept only reviewed locale separators, and reject ambiguous parsing rather than stripping punctuation. Leading-zero SKU/barcodes remain text.
- Money displays show PKR, sign and accounting meaning. Customer due, supplier payable, expected cash and GL balance are not interchangeable cards. Missing values display “Unavailable”, not zero.

## Search, scanner and keyboard behavior

Manual autocomplete debounces approximately 250ms as an initial tunable value, cancels older requests and discards out-of-order results. Empty query is bounded browsing; exact scan requests bypass debounce. Search server-side using the [accepted PostgreSQL contract](../features/product-management/search.md), not local fuzzy matching.

Scan mode is explicit. Respect keyboard-wedge terminators and deployed scanner configuration; timing alone cannot safely identify scans. Do not steal keystrokes from customer, quantity, password or compliance fields. Disable scanning while a blocking modal/payment operation is active; reject or visibly buffer according to tested device policy, never silently add an item behind it. Distinguish accidental transport replay from intentional repeated scans of the same product.

Use the [desktop-style shortcut specification](keyboard-shortcuts.md): configurable function-key preset, visible action hints/help, per-scope dispatch and shared button/keyboard command handlers. Enter confirms only the focused selection/control; Escape closes only a safe dismissible layer. Check bindings against browser/OS/Urdu and assistive-technology conflicts, ignore key repetition and prevent scanner terminators from confirming dialogs. Payment always requires explicit review, not an unannounced global keystroke. Restore focus to the initiating control after closing a dialog; don't reset focus during background refresh.

## Shared state and error vocabulary

| State | Required presentation and action |
| --- | --- |
| Initial loading | Skeleton with meaningful labels; no fake totals or empty-result message. |
| Loaded empty | Explain “No results” versus “Not configured”; authorized next action or filter reset. |
| Background refresh | Preserve scoped rows with updating indicator and source timestamp; never claim refreshed data until received. |
| Partial/stale | Identify missing source and as-of time; disable actions requiring fresh evidence. |
| Read failure | Inline retry with safe reason and correlation ID; don't turn failure into zero results. |
| Validation `400`/`422` | Form summary plus field errors; preserve safe draft and focus first invalid field. |
| Unauthenticated `401` | Lock private screen; authenticate again, then recover server-held operation before resubmission. |
| Forbidden/hidden `403`/`404` | Clear protected contents; use non-disclosing copy. Step-up only when explicitly requested by server. |
| Conflict `409` | Show domain reason and safe resolution; insufficient stock and unsafe lot are not ordinary retry buttons. |
| Stale/missing version `412`/`428` | Fetch current version, compare safe changes and require review; never force overwrite. |
| Throttled/unavailable `429`/`503` | Respect Retry-After for bounded reads; manual command recovery, no replay queue. |
| Mutation timed out | “Outcome not confirmed”; freeze conflicting actions, look up same operation, retain same key if safe retry is supported. |
| Confirmed committed | Show immutable reference and authoritative totals; separate print/delivery/fiscal/projection status. |

Use the [session contract](../contracts/browser-session.md) for bootstrap/step-up/expiry and the [operation contract](../contracts/operation-recovery.md) for durable registration and recovery. The recovery panel lists server-held attempts after reload: PREPARED permits only the same reviewed command, RECONCILING permits inquiry/escalation, and SUCCEEDED opens the owning resource. Only server-authorized actions are offered; a missing result never enables a fresh payment key.

Destructive actions state business, branch, record, affected quantity/value and irreversibility; collect reason and named approval when required. Critical actions are not confirmed with a generic “Are you sure?”. Undo applies only to local edits or a supported server draft command; corrections to posted records are linked reversals.

## Accessibility and Urdu

WCAG 2.2 AA is a design/test target, not a certification claim. All workflows support keyboard navigation, visible focus, semantic labels, correct headings and screen-reader announcements. Modal focus is trapped while open and restored on close. Use polite live regions for search/job progress; reserve assertive alerts for blocking events and avoid per-keystroke announcements.

Aim for 44px touch controls and at least applicable WCAG target sizing; maintain text contrast of 4.5:1 for normal text and required non-text contrast. Never encode Precious, shortage, expired, selected or approval states using color alone. Display icon plus localized text and accessible name; safety labels remain prominent even with custom product markers. Respect reduced motion, 200% zoom and reflow.

Use logical CSS properties and RTL theme/layout in Urdu, not a blanket visual transform. Isolate SKU, barcode, phone, UUID, dates and decimal values in direction-aware LTR spans (`bdi` where appropriate). Preserve reading order and numeric precision; do not transliterate identity values. Validate text expansion, plural messages, table alignment, input caret and printed Urdu glyphs with a fluent reviewer. Server business dates and lot expiry dates remain plain dates and must not shift with browser timezone.

## Attachments, receipts and long jobs

- Uploads show selected filename, allowed types/size from server policy, scan status and attachment reference; never render untrusted spreadsheet/HTML content. A selected file is not a successfully scanned attachment.
- Receipt preview comes from the posted snapshot, honoring approved aliases and mandatory disclosures; no client-side reconstruction with current catalog names/prices. Print/reprint and external delivery have independent visible histories.
- Use the shared [printer/media design](../features/hardware-integration/printing.md) for size selection, measured printable area, margins, pagination, Urdu rendering and label calibration. Preview the pinned profile/template; browser print-dialog closure and PDF download are not physical-delivery confirmation.
- Jobs show persisted state, verified processed/failed counts, last update, safe error and resume eligibility. Unknown progress is indeterminate, not a fabricated percentage. Leaving a page does not cancel a job; cancellation needs an owner-supported command.
- Downloads recheck authorization, show expiry and warn about sensitive scope. Do not place signed URLs in analytics; clear links from the page on expiry or revocation. Browser downloads cannot be remotely erased after completion.

## Cross-feature acceptance scenarios

1. Keyboard-only cashier scans a pack and enters a kg quantity, reviews split tender, handles a timeout without a second charge and reprints the same posted sale.
2. A shortage marker remains readable in Urdu, high contrast and grayscale; an expired/recall block cannot be hidden by Precious formatting.
3. Switch branch while search is in flight: old results never populate the new branch. Revoke access during an export and deny its download.
4. Load a stale PO/payroll approval, edit elsewhere, and confirm the UI requires new review on version conflict rather than reposting.
5. Reload after a successful command whose response was lost: discover its durable operation, recover the original owner reference or visibly escalate an unresolved outcome; never silently submit a fresh financial command.
6. Compare report totals, customer/supplier allocations and receipt values with backend decimal-string fixtures; never infer zero from unavailable values.

These are implementation acceptance criteria; documentation validation does not claim they have passed.