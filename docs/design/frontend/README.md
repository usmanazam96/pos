# Frontend design index

**Implementation priority:** follow the [core-first roadmap](../../core-first-roadmap.md). Build the minimum usable interface for each working core owner operation; defer standalone browse/filter/sort/metadata and cosmetic enhancements until after core completion. Essential accessibility, validation, recovery and supported counter usability remain part of core delivery. See [actual status](../../implementation-status.md).

[Product requirements](../../README.md) · [Backend designs](../README.md)

This folder defines frontend designs for all 33 feature areas. It specifies proposed screens, routes, components, fields, workflows, API bindings, permissions, exceptional states and acceptance scenarios. It does not create a running frontend, final visual mockups or verified provider integrations.

## Start here

1. [Shared frontend architecture](architecture.md): React + TypeScript + Vite, routing, server state, forms, browser sessions, scope isolation, deployment and test strategy.
2. [Visual and interaction patterns](interaction-patterns.md): shell/POS wireframes, responsive layouts, shared components, keyboard/scanner handling, Urdu RTL, accessibility and recovery behavior.
3. Feature designs below: match the same slugs as requirements/backend designs for traceability. Shared security/command rules and authoritative domain requirements take precedence over abbreviated screen descriptions.

Detailed cross-feature designs: [Desktop-style shortcuts and configurable keys](keyboard-shortcuts.md) · [Printer types, paper sizes and print profiles](../features/hardware-integration/printing.md).

## Complete feature coverage

| Feature | Frontend design | Key screens |
| --- | --- | --- |
| Billing and payments | [POS](features/pos/README.md) | Cash session, counter, payment review, receipt, return |
| Products, variants and units | [Product management](features/product-management/README.md) | Search, catalog editor, variants, unit/price setup |
| Receipt names and markers | [Product presentation](features/product-presentation/README.md) | Policy editor, marker assignment, receipt/POS preview |
| Controlled goods | [Regulated products](features/regulated-products/README.md) | Policy readiness, buyer evidence, sale authorization |
| Excel migration | [Legacy Excel import](features/legacy-excel-import/README.md) | Upload, mapping, validation, approval, reconciliation |
| Stock and valuation | [Inventory management](features/inventory-management/README.md) | Stock, movement history, counts, adjustments |
| Availability and thresholds | [Availability/replenishment](features/availability-replenishment/README.md) | Availability breakdown, thresholds, suggestions |
| Lots, expiry and recall | [Batch traceability](features/batch-traceability/README.md) | Lot register, receipt provenance, recall review |
| Suppliers and purchasing | [Purchase management](features/purchase-management/README.md) | Supplier, PO, receiving, invoice matching, payment |
| Multi-supplier coverage | [Supplier sourcing](features/supplier-sourcing/README.md) | Company/selective assignment, offers, allocations |
| Supplier order calculation | [Supplier order planning](features/supplier-order-planning/README.md) | History/threshold/exact-quantity plan, review, PO creation |
| Customers and loyalty | [Customer management](features/customer-management/README.md) | Profile, consent, history, merge review |
| Udhar | [Credit management](features/credit-management/README.md) | Terms, aging, collections, allocations, statement |
| Barcodes and labels | [Barcode system](features/barcode-system/README.md) | Assignment, resolution, label preview/print job |
| Identity and permissions | [User access](features/user-access/README.md) | Sign-in, users, scoped roles, sessions, approvals |
| Reports | [Reporting dashboard](features/reporting-dashboard/README.md) | Dashboard, drill-down, completeness, exports |
| Counter devices | [Hardware integration](features/hardware-integration/README.md) | Device setup, pairing, health, print/scale recovery |
| Employees and payroll | [HR](features/hr/README.md) | Employees, attendance, leave, payroll, payslips |
| Accounting | [Accounting](features/accounting/README.md) | Accounts, journals, expenses, reconciliation, periods |
| Branches and transfers | [Multi-branch](features/multi-branch/README.md) | Branch configuration, transfer dispatch/receipt |
| Owner mobile | [Owner mobile workspace](features/owner-mobile-app/README.md) | Phone dashboard, cash, alerts, approvals |
| Backup and recovery | [Backup/cloud](features/backup-cloud/README.md) | Readiness, runs, isolated drills, cutover review |
| Audit/security | [Audit/security](features/audit-security/README.md) | Investigation, safe event detail, export/holds |
| Messaging and Urdu | [Notifications/localization](features/notifications-localization/README.md) | Inbox, preferences, templates, delivery status |
| Fiscal integration | [FBR integration](features/fbr-integration/README.md) | Verified evidence/gates, source status, reconciliation |
| Advisory intelligence | [AI analytics](features/ai-analytics/README.md) | Forecasts, provenance, anomalies, model evaluation |
| Commerce channels | [Online store integration](features/online-store-integration/README.md) | Mapping, order queue, fulfillment, refunds, reconciliation |
| Pricing and promotions | [Pricing/promotions](features/pricing-promotions/README.md) | Price lists, campaign rules, preview and return allocations |
| Warranty and repairs | [Warranty/repairs](features/warranty-repairs/README.md) | Intake, custody, estimates, repair work and supplier claims |
| Retail sales orders | [Sales orders/fulfillment](features/sales-order-fulfillment/README.md) | Quotes, deposits, reservations, partial delivery and cancellation |
| Payment settlement | [Settlement](features/payment-settlement/README.md) | Import, match review, fees, unmatched items and disputes |
| Merchant setup | [Onboarding](features/merchant-onboarding/README.md) | Presets, module readiness, cutover checks and go-live approval |
| General settings | [Settings](features/general-settings/README.md) | Regional/currency preferences, invoice settings, inherited values and change history |

## Cross-feature journeys to implement

- Purchase-to-sale: choose supplier coverage → calculate/review demand → approve PO → receive packs/kg and lots → inspect eligible stock → scan/search at POS → collect split tender → display posted receipt → inspect reports.
- Safety: configure tracking/presentation/regional policy → receive traced lots → capture only required buyer evidence → enforce checkout eligibility → activate recall → block subsequent fulfillment and trace affected receipts/sales.
- Cash/credit: open till → post cash/credit sale → collect customer debt or pay supplier → close till → reconcile operational balances → later reconcile GL source postings without duplicating cash.
- Migration: stage Excel → map units, parties and source keys → resolve errors → approve frozen cutover → post once → reconcile source/target → expose catalog and openings without replaying historical revenue.
- Approval/recovery: review exact document revision → reauthenticate when required → submit once → reconcile unknown response → display immutable result while downstream reports/print/delivery catch up.

## Implementation readiness and contract coverage

The [shared contract catalog](../contracts/README.md) and feature designs now define browser sessions, durable operation discovery and module list/detail/history/job additions. The [OpenAPI baseline](../contracts/openapi.yaml) formalizes shared session/recovery routes; domain schemas still need expansion into the machine-readable bundle and executable contract tests before generated clients ship. These are specified contracts, not working endpoints.

Implement shared session and recovery first, then counter scan/scale/print handoffs and versioned shortcuts/profiles. The [pilot acceptance baseline](../pilot-acceptance.md) supplies numeric workload, latency, recovery and device/browser targets; real measurements and qualified legal/provider approvals remain mandatory. Optional capabilities do not automatically become mandatory navigation for every merchant.
