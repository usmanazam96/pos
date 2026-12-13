# Shared frontend architecture

Delivery follows the [core-first roadmap](../../core-first-roadmap.md): enough UI to exercise authoritative core operations first, optional enhancements next, polishing last. Essential accessibility, keyboard/scan input, validation, visibility and command recovery remain core requirements. Do not use small browse/display improvements as substitutes for backend business milestones.

[Frontend index](README.md) · [Interaction patterns](interaction-patterns.md) · [Backend architecture](../architecture.md) · [Contract catalog](../contracts/README.md)

## Status and technology decision

Proposed implementation design, not an installed application. Use a React + TypeScript browser SPA for POS and administration, with a responsive owner workspace. Do not build a second native checkout application. Feature requirements and backend domain invariants remain authoritative; browser route names below are not API paths.

| Concern | Selected baseline | Boundary |
| --- | --- | --- |
| Build and language | Vite, strict TypeScript, supported Node.js LTS for tooling | Static assets in production; Java backend versions do not select Node versions. |
| Navigation | React Router with lazy feature routes | Route guards improve UX; server authorizes every resource and command. |
| Server state | TanStack Query and a typed HTTP client | Scoped query keys, bounded reads, no persistent business-data query cache. |
| Forms | React Hook Form + Zod | Immediate format validation; backend decides all business eligibility. |
| Components | MUI, semantic HTML, shared RTL-aware theme | Prefer community components and server-paginated tables; review licenses before any paid grid. |
| Localization | i18next/react-i18next, Intl formatting | English and Urdu dictionaries; identifiers remain unchanged. |
| Arithmetic | Decimal strings at API/form boundaries; reviewed decimal library for advisory previews | No JavaScript floating-point financial or unit conversion calculations; server totals win. |
| Verification | Vitest, React Testing Library, MSW, Playwright and axe-core | Mocks cover UI cases, not proof of backend concurrency or integration correctness. |

At implementation kickoff select the newest mutually compatible stable releases, verify peer dependencies and Node support, and pin exact versions and a lockfile. Do not infer a current package version from this design, use prereleases by default, or force individually newest incompatible dependencies. Run security/license checks and the frontend acceptance suite on upgrades. Angular is no longer the parallel baseline; a change requires a documented design decision.

## Proposed source boundaries

```text
frontend/
  src/
    app/                 router, providers, layouts, permission context
    api/                 generated transport types, HTTP/error adapters
    shared/              components, decimal/date helpers, accessibility
    features/<slug>/     pages, forms, queries, commands, UI tests
    locales/en/          reviewed English resources
    locales/ur/          reviewed Urdu resources
    test/                scoped fixtures and shared test utilities
  e2e/                   cross-feature browser scenarios
```

This tree is a future layout, not files created by this task. Feature components consume owner-specific API hooks, never database queries, secret providers or another feature's internal store. The [shared OpenAPI baseline](../contracts/openapi.yaml) formalizes session/recovery; module read catalogs and feature designs define domain additions. Expand machine-readable domain schemas and contract tests before generating dependent clients. Validate critical external responses at runtime and fail visibly on an unsupported contract.

## Desktop-style operation and printing

Use the [shared shortcut design](keyboard-shortcuts.md) for configurable function-key actions, scoped dispatch, visible help, keyboard-only checkout and scanner/Urdu input safeguards. Desktop-style speed is a requirement for the browser POS; it does not imply a second native application or unrestricted interception of OS/browser keys. Versioned effective preferences and preset/override APIs belong to user-access, as specified in the [business contracts](../contracts/business-reads.md).

Use [printer/media profiles](../features/hardware-integration/printing.md) for 58/80 mm receipts, A4/A5/Letter/Legal invoices, custom continuous forms and label formats. Browser/PDF output requires operator interaction; direct printing uses the approved bridge and tested adapters. Profiles bind document, device, template, dimensions and language rendering; support is validated per model/driver/media, not assumed for every printer. Discover jobs by immutable source identity: a committed sale may precede asynchronous job creation. No polling action prints or reposts a sale.

## Shell, navigation and scope

- Public routes: `/sign-in`, `/session-expired`, and verified identity recovery screens under reviewed identity policy. Protected root `/app` resolves current verified context before loading business queries.
- Branch workflows use `/app/b/:branchId/<feature>`; tenant-wide configuration uses `/app/<feature>`. Branch IDs in URLs request scope, never grant it. Business switching obtains a new identity-verified context, not a supplied tenant header.
- Navigation groups: Sell; Catalog & Stock; Purchasing; Customers & Udhar; Finance; People; Reports; Administration; Integrations. Optional promotions, repairs, orders and settlement workspaces appear in their relevant groups. Onboarding is a scoped administration journey, not permission to edit every module. Owner mode provides smaller mobile navigation using the same domain permissions.
- Header: business, branch, till/session where relevant, connectivity, authorized alerts, locale, current operator and lock/sign-out. Distinguish business date from the workstation date.
- Visible modules require release flag, merchant configuration, permission and required readiness gates. Feature flags never bypass legal gates or grants. Hide unavailable navigation; explain a forbidden deep link without exposing the target.
- Switching branch with an unsaved cart/form prompts Save server draft, Discard or Stay as supported. Block switching while a money/stock command has an unresolved outcome. Clear scoped queries before displaying new context; never flash the previous branch's rows.
- Catalog-wide changes show affected scope explicitly; an active branch selector must not falsely imply a global product edit is branch-local.

## Settings and permission-controlled workspaces

Administration → [Settings](features/general-settings/README.md) consolidates business, regional/currency, invoice/printer and personal configuration without duplicating owner records. Show effective value, inherited source, lock, scope and revision; use owner-specific validation/activation for financial, security and device policies. PKR is read-only as the ledger currency; display styles and locale preferences cannot imply foreign-currency support or alter stored money/business dates.

Use the [page/section/action/field matrix](../features/user-access/permission-matrix.md) to bind navigation, section rendering, action controls and DTO fields to the installed permission registry. Roles are assigned to users with explicit scopes and validity periods; individual exceptions use additional narrow roles, not direct allow/deny overrides. A Settings administrator is not automatically a finance/payroll or access administrator. Spring Security enforces the matching server rules on every request and owner command; do not fetch restricted data merely to hide its widget. Clear restricted views and refetch verified capabilities after authorization-epoch changes.

## Browser authentication: selected integration contract

The [browser-session contract](../contracts/browser-session.md) now defines the same-origin server-side adapter: it delegates to existing identity, retains tokens server-side and gives the browser only an opaque `__Host-pos-session` HttpOnly, Secure, SameSite cookie. This is a documented design, not a working endpoint. It introduces no second credential/role store and never proxies arbitrary unauthenticated requests. Browser code must not store access/refresh tokens in localStorage, sessionStorage, IndexedDB, URLs or analytics.

Use `/api/v1/browser/csrf` before login, then `/login`, `/context`, `/context-options`, `/context-switch`, `/step-up/challenges`, `/step-up/verify`, `/rotate` and `/logout` under that same browser prefix. Every unsafe cookie-authenticated request requires the bound `X-CSRF-Token` and approved Origin, including login and logout. Rotate cookie/CSRF on identity/context changes; server-enforced idle lock and absolute expiry apply. Render MFA/step-up challenge states without granting access or treating authentication as business approval. Final domain approval still checks actor separation, resource revision and live grants.

Context provides verified user/business, authorized branches, capabilities, authorization epoch, enabled modules, locale, timezone, server time and expiry without confidential records. This serves all staff; `/owner/context` remains a separate owner workspace projection. Login/rotation response loss prompts authoritative context lookup, not an assumed sign-in or command replay. Recheck live authorization on the server regardless of client refresh frequency. Restrict CORS to approved origins if same-origin deployment changes.

## Query, draft and command state

- Query keys include verified tenant, user/authorization epoch, branch or explicit branch set, locale where relevant, filters, pagination and resource version where appropriate. Cancel in-flight old-scope requests and ignore late responses after scope changes.
- Keep server state in TanStack Query; keep current selection, modal state and form drafts local to the feature. Do not copy authoritative stock, balances or prices into a global Redux-style ledger.
- Use bounded cursor pagination and freshness from the [read contract](../contracts/read-models.md); reset cursor after filter/scope change. Display source freshness separately from fetch time. Invalidate related views after confirmed commands; do not fabricate stock or ledger entries while projections lag.
- Disable automatic mutation retries. For critical commands, save the server draft and register `/api/v1/operations` before dispatch. Submit the returned `commandKey` as `Idempotency-Key`, with `Operation-Id` and `If-Match`/expected revision as required. Preserve identity during controlled same-payload retry; never regenerate it because a request timed out.
- Local draft changes are reversible; posted documents are immutable. A `412` prompts Reload/Compare and re-review rather than silent last-write-wins. Revision-bound approvals become invalid after edits.
- Pending/unknown commands keep a persistent on-screen recovery panel while signed in. After reload, use authorized operation discovery by source/type/branch and operation detail from the primary store; sensitive cart/customer/payment data stays off browser persistent storage.
- Follow the [operation-recovery state machine](../contracts/operation-recovery.md). PREPARED is not posted, SUCCEEDED links the owner result, and RECONCILING blocks a conflicting new attempt until the owner establishes the outcome. Missing records, timeout and lost callbacks never imply failure. Reconcile/cancel availability is server-derived; cancellation of a started financial action uses its owner workflow, not the generic recovery cancel.
- Scan retries preserve `resolutionId`, `deviceId` and `eventId`; an intentional second scan gets a new event. Scale evidence is bound to the draft line/revision and checked again by the server. See [counter contracts](../contracts/counter-reads.md).

## Network, browser storage and integrations

Online-first only. Do not queue sales, payments, approvals, stock postings or payroll in a service worker. No sensitive business payloads in localStorage, sessionStorage, IndexedDB, URLs, browser analytics or persisted query caches. Non-sensitive locale/theme preferences may persist. In-memory stale reads can remain visibly marked during a short connection loss under session policy; sensitive views lock on expiry or known revocation.

Initial implementation need not include a service worker. A later installable owner shell may cache versioned public assets only; authenticated APIs and attachments remain no-store. No encrypted offline financial snapshot promise is made without a separate key-management and expiry design. An offline device cannot be guaranteed to erase already displayed information instantly; server denial remains immediate.

Backend adapters handle payment gateways, notifications, fiscal authority and secret references. Browser code never contains provider credentials or calls fiscal/payment-provider APIs directly unless a separately verified hosted payment flow explicitly requires it. Printer/scale access uses the approved hardware bridge; a successful browser print dialog is not proof of physical output. Never open a drawer or charge money from a GET or route loader.

## Deployment, security and performance

- Serve versioned static assets and API under one HTTPS origin; configure SPA history fallback for UI paths only, never swallow API 404s into HTML. Public build environment variables contain no secrets.
- Use CSP with restricted script/connect/frame origins, frame-ancestor protection, secure headers and no arbitrary HTML rendering for product names, templates or imported cells. Validate deep links against internal route allowlists.
- Lock/sign-out clears rendered private views, caches and drafts, aborts requests and revokes the session. Cross-tab notifications communicate invalidation only, never business payloads; every tab handles `401`/`403` independently.
- Lazy-load HR, analytics and integration administration; keep POS entry assets small. Use server-paginated tables, debounced text search, cancellation and bounded polling paused in hidden tabs. No full-catalog preload as a search substitute.
- Use the [pilot acceptance baseline](../pilot-acceptance.md) for catalog/concurrency, startup, search, scan-to-cart, input-response and recovery targets on the selected till/browser matrix. Record p50/p95/p99 separately for browser and server; these are targets, not achieved timings.
- Log route templates, safe error codes, durations and correlation IDs, not queries, raw IDs, customer names, salaries, cart payloads or credentials. Production error reporting redacts attachments and request bodies.
- A new UI release remains API-compatible during rollout. Prompt for reload only at a safe point; never auto-refresh during payment, posting or a dirty form. Show server maintenance/write-fenced states.

## Delivery and verification gates

1. Implement documented browser-session and critical recovery contracts; deliver shell, scope isolation, error adapter, locale primitives and accessible controls with backend contract tests.
2. Deliver catalog/search, stock/lots, purchases/sourcing/planning, POS/returns, parties/credit, operational reports and merchant onboarding. Verify encrypted recovery readiness before production.
3. Add HR/GL, transfers, responsive owner mode and messaging under existing phase gates. Enable advanced promotions, repairs and retail fulfillment only for selected merchants. Integrated providers require settlement readiness even before full GL. Build RTL-capable components from day one; rollout of reviewed Urdu translations follows the roadmap.
4. Enable regulated/fiscal flows before applicable trading, irrespective of phase. Enable online channels and AI only under later-phase safety gates; share fulfillment/payment ownership, never duplicate them.

Feature documents describe tests to implement, not completed tests. Browser integration tests cover two tills competing for stock, payment response loss, concurrent edits, revocation during export, branch switching and reload of unresolved commands against a real test backend. Add unit/component tests for decimal precision, permissions, conditional forms, RTL and states; contract tests for schemas/errors/versions; Playwright keyboard/touch and accessibility checks; manual screen-reader and real-device trials. Include promotion returns, customer-owned repair custody, partial delivery/deposit refunds, settlement differences and stale onboarding evidence in cross-feature tests.
