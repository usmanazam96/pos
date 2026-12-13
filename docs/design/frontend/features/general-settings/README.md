# General settings — frontend design

> **Core-first delivery priority (8 December 2026):** C1-C6 owner-backed operational policies/configuration; P1 preference richness. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Requirements](../../../../features/general-settings/README.md) · [Backend](../../../features/general-settings/README.md) · [Architecture](../../architecture.md) · [Access matrix](../../../features/user-access/permission-matrix.md)

## Workspace and routes

Use the shared React/TypeScript shell and Administration → Settings. Proposed UI routes are `/app/settings/:section`, `/app/b/:branchId/settings/:section` and `/app/preferences`; they are not API routes. Till settings require an explicit authorized till selector within a branch. Personal preferences target the signed-in user; this is not an impersonation screen.

Desktop layout: section navigation | scoped form with inherited/effective values | review/history panel. On smaller screens use a section picker and stacked form with a persistent scope label. Sections: Business, Regional & Currency, Invoice Content, Printers & Paper, Personal Preferences, Domain Configuration and Access. Only released, merchant-enabled, ready and permission-authorized entries appear. An unavailable section deep link gives a safe forbidden/unavailable state, not a blank editable form.

## Forms and ownership

| Section | Controls and user feedback | Binding |
| --- | --- | --- |
| Business | Trading name, contact, approved logo picker; legal identity read-only link, explicit business-wide impact banner | General-settings draft APIs; verified branch/legal data links to owner |
| Regional & Currency | English/Urdu; approved date/number/clock choices with sample `1234.50` and an unambiguous date; read-only PKR/two-decimal currency, `PKR`/`Rs` style | Definitions/effective query; currency input cannot enable another currency |
| Timezone/business day | IANA zone searchable selector, example local/server time, cutoff and upcoming activation impact | Existing branch workflow; no immediate generic save, no browser timezone used for financial dates |
| Invoice Content | Owner template editor, logo/header/footer/language/approved columns, mandatory disclosure locks, numbering policy read-only link, preview using synthetic sample data | POS/source owner; permission checked again for any actual-document preview |
| Printers & Paper | Profile/device/template selector, 58/80 mm and office/label/custom media; dimensions/margins/orientation, preview/test/physical acknowledgment and binding activation | Existing [printing design](../../../features/hardware-integration/printing.md) and [counter contracts](../../../contracts/counter-reads.md); not a second profile editor API |
| Preferences | Theme, language, formats and shortcut editor/reset; show locked inherited entries | Self-scoped general settings; existing user-access shortcut APIs |
| Domain Configuration | Authorized tax, units, inventory, payments, messages, payroll and recovery cards | Internal allowlisted owner route IDs; no arbitrary URLs or raw key/value editor |
| Access | Users, roles, branch grants, permission matrix and effective-access inspection | User-access workspace; Settings administration does not grant access management |

Invoice previews use chosen document locale, never silently the cashier's personal locale. Show supported renderer/device evidence and warn that PDF/browser preview is not physical print confirmation. Required totals, actual financial lines and regulatory identity cannot be hidden by a checkbox. A receipt alias setting links to product presentation rather than mutating product identity.

## Editing and states

1. Bootstrap verified context, load filtered definitions and effective settings with ETag. Display business/branch/till/self scope, winning source, revision, lock and inherited value beside each field. A permission is not inferred from a section label or role name.
2. Changes remain local until Save draft; general-owned fields use `POST /settings/changes`, then versioned PATCH. Reset stages a RESET operation and shows the resulting inherited preview; it never clears every scope. Changing scope with dirty fields offers save draft/discard/stay.
3. Validate the persisted draft, show exact changes and affected scopes, capture reason and confirm. Owner-specific financial/security/printer changes use their owner review/approval screens. Do not combine unrelated owner saves into one misleading Success message.
4. Before general apply, register the durable operation for the saved draft; send its ID/key and If-Match. Disable repeat submit while pending. Lost response shows recovery by operation/source identity and authorized change detail; no fresh key or optimistic activation.
5. On success, refetch effective settings/history and affected context. Refresh personal visual preferences at a safe interaction boundary; do not switch keyboard maps during scanner input/payment or reload a dirty checkout. Security denials/revocation lock sensitive views immediately regardless of this UI boundary.
6. A `412` or `CONFIGURATION_STALE` compares authorized current versus proposed values and requires re-review. Locked/invalid/inaccessible owner states show safe actionable messages without returning hidden values. Missing required trading policy blocks use, not fallback to guessed defaults.

Use query keys with tenant/user/authorization epoch/scope/section, explicit branch/till resolution context and configuration version. Send that same authorized context when creating a draft; it selects inheritance, not access rights. Abort old-scope requests and clear unauthorized values after grant changes. Business configuration, history, previews and draft payloads are not persisted in browser storage; only approved non-sensitive locale/theme preferences may persist. Authorized server drafts support reload.

## API map and accessibility

Definitions/effective/history and draft list of actions follow the [backend contract](../../../features/general-settings/README.md#proposed-rest-contracts). There is no generic owner-write proxy: client editors map installed owner IDs to typed owner hooks. Domain schemas must be included in OpenAPI before generating dependent clients. Existing browser cookie/CSRF and primary-store operation lookup remain unchanged.

Keyboard-accessible section navigation, labelled selectors, focus on validation summary and live status announcements are required. Show inherited/locked/scheduled states with text/icons, not color alone. Urdu RTL mirrors layout but isolates currency codes, numeric examples and IANA IDs left-to-right. Date samples include labelled components to avoid day/month ambiguity. Preserve exact decimal strings; Intl display is not arithmetic or an editable canonical API value.

## Acceptance scenarios

- A cashier sees permitted self preferences, not administrative Regional/Access/Payroll sections; direct deep links and crafted requests remain denied by the server.
- A branch admin sees branch override provenance but cannot edit the business baseline; Reset previews and restores inheritance without deleting history.
- PKR/Rs and number-format changes preserve values and receipt facts; personal Urdu does not silently change branch invoice language or business date.
- Concurrent parent changes prompt comparison instead of overwriting; reload after an apply timeout finds one result and no automatic replay.
- Paper preview works at narrow/office sizes with Urdu and mandatory columns; commissioning and owner permission block invalid bindings, and printing failure cannot repeat checkout.
- Revocation while history/preview is open clears restricted data, rejects exports and blocks save; keyboard-only and mobile paths keep scope/impact and pending status visible.

These are proposed UI and test specifications, not implemented screens or device certification.