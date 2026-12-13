# Product presentation, receipt names and stock highlighting

> **Core-first delivery priority (8 December 2026):** C2 receipt identity and essential blocked/shortage cues; P1 decorative presentation. See the [approved execution roadmap](../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

## Scope
Configure product-level customer receipt names and reusable visual markers such as Precious, High value, Fragile or Special handling. Precious is a merchant-defined marker, not a new stock type or an automatic valuation rule. POS and inventory visibility are independently selectable. Presentation never removes transaction lines, changes amounts, hides stock movements or replaces regulatory controls.

## Configuration and workflow
1. Catalog manager creates a marker with stable code, English/Urdu label, optional icon, foreground/background colors, priority and active status. Preview against light/dark POS and inventory screens; require readable contrast and a text label, never color alone.
2. Attach zero or more markers to products, with optional variant-specific additions/exclusions. Product assignments are inherited unless explicitly excluded for a variant. Each assignment independently enables POS and stock visibility; both default on. Disabling visibility hides the badge only, not the product from search, scanning or stock lists.
3. POS displays enabled markers on search results, quick-sale tiles and cart lines; inventory displays them on balances, item detail and count/transfer selection. Multiple markers remain visible in priority order, then stable code. Overflow exposes every label in an accessible details view.
4. Choose product receipt-name mode: original (default), approved alias, or suppress original name. Suppress mode prints a neutral localized label such as Item plus an invoice line reference; it never prints an empty or omitted sale line. Variant overrides may select their own mode/alias. Preview print and digital receipts before activation.
5. Configure stock-status colors and thresholds; show computed shortage badges alongside manually assigned markers. Recheck availability at posting; coloring is advisory and does not authorize an otherwise blocked sale.

## Records and resolution
- [Counter reads](../../design/contracts/counter-reads.md#product-presentation) documents marker/assignment/policy/revision/theme/threshold and history DTOs; [operation recovery](../../design/contracts/operation-recovery.md) provides durable intent and scoped outcomes, preserving original command identity after timeout. These are contracts, not implemented screens or APIs; customer DTOs remain separate from internal configuration.
- [Pricing/promotions](../pricing-promotions/README.md) owns monetary offers. Presentation can display an approved offer label but cannot create a discount or conceal mandatory identity; [printing profiles](../../design/features/hardware-integration/printing.md) own versioned artifact preview/delivery without changing captured facts.
- `ProductMarker`: tenant, ID, unique code, localized labels, icon, validated color values, priority, active, version, creator/updater and timestamps. No arbitrary HTML, CSS or executable content.
- `ProductMarkerAssignment`: product, optional variant, marker, inherit/add/exclude action, showOnPos, showOnStock, audit version. Deactivation stops current display but preserves assignment/audit history.
- `ProductReceiptPolicy`: product, optional variant, mode, localized alias, version, approval actor/reason/time. Variant policy overrides product policy; missing localized alias falls back to its approved default language. Reject alias mode with no approved nonempty alias.
- `StockHighlightPolicy`: tenant default colors/labels, product threshold and optional branch/variant threshold overrides, enabled surfaces and version. Resolve branch/variant override first, then product threshold; absent thresholds mean no low-stock comparison, not zero.
- Invoice line snapshots retain original product/variant ID and name, receipt policy/version and rendered customer label separately. Reprints use the captured label, not today's catalog; any legally necessary corrected document is a separately audited issue, not a rewrite of the original.

## Shortage rules and precedence
- Calculate available sellable quantity per variant and selected branch/location in its base unit; exclude commitments, expired, recalled, quarantined and in-transit goods. Never use company-wide stock to color a local POS item.
- Default statuses: negative available = Stock deficit (red); zero = Out of stock (red); positive available less than or equal to the configured minimum = Low stock (amber); above minimum = Normal. Minimum must be nonnegative with the base unit's precision. Non-stock services have no shortage status.
- Example: 5 pieces with minimum 20 is Low stock; exactly 20 is still Low stock; 21 is Normal. A kg item at 0.750 kg with minimum 1.000 kg is Low stock; pack display does not compare a pack count to a piece threshold.
- Regulatory blocks and expired/recalled/quarantined warnings take row-emphasis precedence over shortage, which takes precedence over decorative markers. Precious badges remain visible; one marker cannot conceal another warning. Missing/stale availability shows Unknown/stale with timestamp, never a reassuring Normal status.
- Refresh after receipt, sale, return, transfer, adjustment, commitment change and expiry eligibility change. Display loading/staleness when updates lag and use authoritative quantities at checkout. Allow filtering by marker and shortage state with counts scoped to the same branch/filter.

## Receipt safety and permissions
- Apply customer-facing name policy consistently to thermal/A4 print, PDF, email, WhatsApp/SMS receipt content and customer receipt views. Keep quantity, unit, price, discount, tax and line totals visible and reconcilable. Prevent accidental original-name disclosure through attached line descriptions or receipt metadata.
- Authorized internal invoices, return lookup, accounting, audit and statutory outputs retain real item identity. A receipt alias is a presentation preference, not confidentiality or access control for internal product records.
- [Regulatory compliance](../regulated-products/README.md) takes precedence: mandatory item descriptions and identifiers cannot be suppressed or substituted. Reject conflicting configuration for the affected jurisdiction and revalidate at sale finalization. No cashier one-off hiding of an item or bypass through an alternate template.
- Separate permissions to manage markers, assign markers, configure receipt names and configure shortage thresholds. Receipt-policy changes require an authorized approver and reason; audit before/after values. Cashiers only view resolved settings. Server-rendered receipt payloads and exports enforce the same audience rules as the UI.

## Acceptance criteria
- Create Precious with a gold badge, attach it to one variant with POS on and stock off: only that variant shows the badge on POS; stock still lists the item without that badge.
- Two markers display together; a red shortage/blocked warning remains prominent despite a gold Precious marker. Labels remain understandable in monochrome and to users unable to distinguish colors.
- Original, alias and suppressed-name lines in one invoice retain all quantities and totals; print/PDF/shared receipts agree, while authorized internal lookup retains actual names. Catalog edits do not change reprints.
- Mandatory regulatory identity rejects suppression and prevents posting with a conflicting receipt configuration; changing templates cannot bypass it.
- Branch stock of 5/minimum 20 is Low stock even when another branch holds 100; zero, threshold equality, missing threshold, stale values and fractional kg follow the defined rules.
- Unauthorized assignment or receipt-policy changes fail without mutation and all permitted changes retain an audit trail.