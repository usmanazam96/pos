# General settings and configuration

11 December authoritative context: [reviewed branch jurisdiction/currency](../../design/contracts/branch-context.md) now has immutable timezone-backed source capture, independent approval, review deadlines, withdrawal and fresh exact-match facts. Currency remains explicitly PKR/2 under the current ledger contract. Tax/compliance adapters and catalog activation remain fail-closed; context approval does not relink existing sources or confer trading authority. See implementation status for actual verification.



11 December applicability owner: [explicit product/branch tax assignments](../../design/contracts/tax-assignments.md) now support immutable catalog/policy capture, independent approval, terminal withdrawal and live advisory inspection with atomic evidence/recovery. Both production readiness bindings still deny; compliance, authoritative branch context and positive activation integration remain pending. Verification is recorded in implementation status.



Installed tax configuration is owned by the [generic tax policy workflow](../../design/contracts/tax-policies.md): immutable sources, independent approval and suspension. General settings cannot bypass that owner; explicit branch/product assignments are now installed as linked above; authoritative context and positive tax/compliance readiness remain pending.


> **Core-first delivery priority (8 December 2026):** C1-C6 owner-backed operational policies/configuration; P1 preference richness. See the [approved execution roadmap](../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Feature index](../../README.md) · [Backend design](../../design/features/general-settings/README.md) · [Frontend design](../../design/frontend/features/general-settings/README.md)

## Scope and ownership

Installed bounded subset: [initial branch timezone](../../design/contracts/operational-branch-setup.md) through strict create/read endpoints, live regional permission and immutable version-0 records. No default timezone, edit workflow, general settings UI or financial/regional production acceptance is implied.

Phase 1 provides Administration → Settings for business defaults, regional presentation, invoice output and authorized personal preferences. Later modules expose their settings only when enabled and ready. This is a documented design, not implemented functionality. Spring Security protects all reads and writes through the existing identity service; a Settings page is not a second permission system.

The workspace consolidates navigation and effective-value inspection. Financial, regulatory, branch, printer, shortcut and notification policies retain their existing owning modules and validation. Never copy them into a freely editable generic key/value store or let setup presets bypass their approvals.

## Settings sections

| Section | Fields and defaults | Owner / restrictions |
| --- | --- | --- |
| Business | Trading name, contact details, address, approved logo asset, store preset and enabled modules | Settings owns ordinary display defaults; verified legal identity, branch addresses and readiness gates stay with their owners. No arbitrary HTML or external logo URL. |
| Currency | `currencyCode=PKR`, two decimal places, approved `PKR`/`Rs` presentation style | PKR is the only accounting and transaction currency. Reject another code; no FX, foreign tender or multi-currency ledger is implied. Formatting never converts or relabels amounts as another currency. |
| Language and formats | English/Urdu, reviewed date patterns, 12/24-hour clock, supported number grouping and digit style | Business default with allowed branch and personal overrides. Canonical ISO dates and decimal-string APIs do not change. Receipt formatting is separately controlled, not inherited from the operator. |
| Time and business day | IANA timezone, initially `Asia/Karachi`; local day cutoff, initially `00:00` unless approved otherwise | Branch owner; business supplies default timezone. User display timezone may affect explicitly labelled personal timestamps only, never trading dates, expiry, payroll or report cutoffs. |
| Invoices and receipts | Approved template revision, language, logo/header/footer, allowed columns, tax/discount/tender display, copy policy and numbering-policy link | POS/document owner validates content and legal disclosures; numbering is owner-controlled, never a free-form editable counter. Product aliases use product-presentation rules. |
| Printers and paper | Document-to-device bindings, 58/80 mm, A4/A5/Letter/Legal, label/custom dimensions, orientation/margins/fonts | Hardware owns profiles and commissioned branch/till bindings; source owner controls content. Device/media compatibility requires real tests. |
| User preferences | Locale, theme, accessibility preferences and shortcut preset/allowed overrides | Self only by default; shortcuts retain user-access ownership. Preferences cannot change security, tax, currency, stock rules or printer authorization. |
| Domain configuration | Tax/rounding, units, stock thresholds, payment methods, notifications, payroll, backup policies | Authorized links/editors for the existing owners; disabled modules do not expose editable configuration. Credentials remain in secret storage, never returned as ordinary settings. |
| Access | Roles, users, branch assignments, effective permissions and approvals | User-access owner, with [page/section/action/field matrix](../../design/features/user-access/permission-matrix.md). Settings administration alone grants no access to role assignment, salary, costs or secrets. |

## Inheritance and validation

1. Each registered key declares type, allowed values/range, owner, valid scopes, default, edit permission, whether override is allowed, and whether independent approval is required. Unknown keys and arbitrary scripts are rejected. Merchant administrators select configured values; adding keys or permission codes requires a reviewed software release.
2. Resolve only permitted layers: system → business → branch → till → user. This is not universal precedence: till overrides apply only to registered till keys; user overrides apply only to personal preferences. An ancestor lock blocks a lower layer. Show the winning source, version, lock and inherited value.
3. A missing override inherits; empty text is an explicit value only where allowed; Reset removes the local override, not the system default or history. An inactive or invalid referenced profile never silently becomes an effective value.
4. Business-wide settings require explicit business scope. Selecting a branch must not make a global change appear local. Grant checks apply to both scope and owner; preview/export/history must not expose values that the user cannot read.
5. Store UTC instants plus the applied IANA timezone and business date. Date-only expiry stays a local date. Timezone/day-cutoff changes require a future owner-approved boundary after open sessions and affected payroll/period workflows are reviewed; do not recalculate historical dates or create overlapping business days. Handle daylight-saving gaps/overlaps explicitly for any supported non-Pakistan zone.
6. Posted documents pin relevant business identity, currency, rounding, timezone/business date and template revisions. Ordinary edits affect future work only; reprints keep original facts and retain copy/rendering history. Stale drafts must revalidate applicable financial/safety policy before posting.

## Change workflow and audit

Choose scope → inspect effective values → edit a versioned draft → validate and preview affected scopes → review reason/impact → obtain owner approval when required → activate through the owner → inspect history. General display edits may activate immediately; branch trading policies, fiscal configuration and printer bindings use their own activation gates. Changing several owners is an explicit sequence with per-owner results, not a promised cross-module atomic bulk save.

Persist actor, scope, changed keys, redacted before/after values, reason, revisions, activation time and approval references. Reverting creates a new validated revision; do not erase history or restore expired credentials. Concurrent changes require reload/review; lost responses recover the original command. Configuration changes invalidate affected onboarding evidence and derived views. Security revocation takes effect on server checks immediately, not after a UI refresh.

## Acceptance criteria

- Business English, branch Urdu and user English resolve only where permitted; receipt Urdu remains independent of cashier locale. Reset returns the inherited value and records history.
- PKR 1,234.50 remains the same amount after symbol/grouping changes; USD selection, currency precision changes and locale-dependent API numbers are rejected.
- A cashier can edit permitted personal formats, but cannot change branch time, invoice numbering, taxes or role grants by deep link or direct API. Hidden fields are absent from network responses and exports.
- Change a branch timezone/cutoff with an open till or locked payroll dependency: activation blocks or schedules only an owner-approved safe boundary; old receipts, lot dates and reports remain unchanged.
- Preview mixed Urdu/English invoices at narrow and office sizes. Mandatory totals/disclosures cannot be hidden; an uncommissioned printer cannot be activated and a failed print cannot repost the sale.
- Two administrators edit the same revision: one succeeds, the stale edit fails; response loss/reload discovers one change, with auditable revision history and no duplicate activation.
- Disabled optional modules stay hidden and their commands remain denied; settings or onboarding permissions cannot enable legally unready trading.
