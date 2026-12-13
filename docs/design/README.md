# Backend design index

Installed first C1 prerequisite: [branch region and inventory location ownership](contracts/operational-branch-setup.md), verified with 872 backend regression and 13 PostgreSQL tests on 9 December. It adds no stock movements/opening posting or checkout; continue the roadmap rather than treating setup as completion of C1.

**Implementation priority:** the [core-first roadmap](../core-first-roadmap.md) now governs all 33 areas. Build persistent authorized owner workflows and atomic transaction/recovery behavior before optional screens. Next milestone is C1 inventory/opening stock with catalog/policy prerequisites; C2 is atomic cash sale. See [actual status](../implementation-status.md) for installed versus pending work.

This folder translates the [feature requirements](../README.md) into a proposed backend implementation. These are design documents, not evidence that every API, migration or runtime guarantee is installed. The Java 25 / Spring Boot backend now has limited access, PostgreSQL/Flyway, transactional context-selection audit/outbox, internal local command receipts, encrypted recovery chunks with signed inventories/manifests, bounded wire/archive encoding, internal publication/preflight/reconciliation/metrics/retention checks, catalog conversion/tracking/actual-weight/price-resolution rules, and a [draft catalog workspace with persistent variants, mappings and tracking policies](contracts/catalog-workspace.md); see [backend implementation status](../../backend/README.md) for exact scope and pending PostgreSQL/recovery acceptance.

Start with [shared architecture and contracts](architecture.md). It defines ownership, persistence, API conventions, transaction boundaries, security and delivery gates for every feature below. Each feature links back to its requirements and supplies backend components, tables, endpoints, concurrency rules and tests to implement.

The companion [frontend design index](frontend/README.md) covers the same 33 features with screens, routes, UI workflows and shared interaction patterns. The [contract catalog](contracts/README.md) defines session/recovery and read additions, including a scoped [OpenAPI baseline](contracts/openapi.yaml); [pilot gates](pilot-acceptance.md) set measurable acceptance targets. These designs are not installed functionality.

## Design decisions

- Use a Java 25 LTS / Spring Boot 4.1.1 modular monolith, PostgreSQL and Flyway as the concrete design baseline. The [shared release policy](architecture.md#release-selection-and-upgrade-policy) explains compatibility, latest-GA versus LTS choices and patch upgrades; all feature designs inherit it. PostgreSQL is selected, not interchangeable with MySQL without a new design decision; deployment sizing still needs implementation sign-off.
- Keep feature folders distinct even when features share an implementation module. Availability and batch traceability are inventory subdomains, not competing stock services. Supplier planning and sourcing share procurement demand.
- Product search uses [PostgreSQL B-tree and pg_trgm indexes](features/product-management/search.md), with exact barcode/SKU resolution and ranked name/alias matching. Redis and OpenSearch/Elasticsearch are deferred until measured requirements justify them.
- Use online-first transactional commands. Cloud providers, printers, fiscal adapters and payment networks cannot participate in a database transaction. Offline selling requires its own approved synchronization design.
- Requirements and their cross-module invariants remain authoritative. A feature's release phase does not waive legal or production-safety gates.

## Feature coverage

| Feature | Backend design | Main ownership |
| --- | --- | --- |
| POS billing and payments | [POS](features/pos/README.md) | Sales, returns, tenders, cash sessions |
| Products, units and variants | [Product management](features/product-management/README.md) | Catalog and versioned conversions |
| Receipt names and visual markers | [Product presentation](features/product-presentation/README.md) | Presentation policies and receipt snapshots |
| Area-specific controlled goods | [Regulated products](features/regulated-products/README.md) | Policy, evidence, sale authorization |
| Excel migration | [Legacy Excel import](features/legacy-excel-import/README.md) | Staging, validation, cutover orchestration |
| Stock and valuation | [Inventory management](features/inventory-management/README.md) | Movement ledger, balances, cost snapshots |
| Availability and thresholds | [Availability and replenishment](features/availability-replenishment/README.md) | Inventory queries, reservations, suggestions |
| Batches and recalls | [Batch traceability](features/batch-traceability/README.md) | Lot identity, provenance, safety gates |
| Suppliers and procurement | [Purchase management](features/purchase-management/README.md) | POs, receipts, invoices, supplier subledger |
| Multi-supplier catalogs | [Supplier sourcing](features/supplier-sourcing/README.md) | Coverage, offers, demand allocations |
| Sales/threshold supplier orders | [Supplier order planning](features/supplier-order-planning/README.md) | Reproducible reviewed planning revisions |
| Customers and loyalty | [Customer management](features/customer-management/README.md) | Profiles, consent, loyalty |
| Udhar and collections | [Credit management](features/credit-management/README.md) | Customer subledger and collection allocations |
| Barcodes and labels | [Barcode system](features/barcode-system/README.md) | Identifier resolution and label jobs |
| Identity and permissions | [User access](features/user-access/README.md) | Sessions, grants and approvals |
| Reports | [Reporting dashboard](features/reporting-dashboard/README.md) | Read models, exports and completeness |
| Counter devices | [Hardware integration](features/hardware-integration/README.md) | Device registry and bridge jobs |
| Employees and payroll | [HR](features/hr/README.md) | Employment, attendance, leave, payroll |
| Accounting | [Accounting](features/accounting/README.md) | Journals, periods and reconciliation |
| Branches and transfers | [Multi-branch](features/multi-branch/README.md) | Branch registry and transfer workflow |
| Owner mobile | [Owner mobile app](features/owner-mobile-app/README.md) | Authorized aggregation and delegated actions |
| Recovery | [Backup and cloud](features/backup-cloud/README.md) | Backup orchestration and verified restore |
| Audit and security | [Audit and security](features/audit-security/README.md) | Shared security/audit infrastructure |
| Messaging and languages | [Notifications and localization](features/notifications-localization/README.md) | Templates, consent and delivery |
| Fiscal integration | [FBR integration](features/fbr-integration/README.md) | Verified fiscal adapter and reconciliation |
| Advisory intelligence | [AI analytics](features/ai-analytics/README.md) | Versioned forecasts and evaluation |
| Commerce channels | [Online store integration](features/online-store-integration/README.md) | Channel mappings and order ingestion |
| Pricing and promotions | [Pricing/promotions](features/pricing-promotions/README.md) | Price revisions, eligibility and immutable discount allocations |
| Warranty and repairs | [Warranty/repairs](features/warranty-repairs/README.md) | Claim workflow, customer custody and supplier recovery |
| Retail sales orders | [Sales orders/fulfillment](features/sales-order-fulfillment/README.md) | Quotes, commitments, deposits and delivery orchestration |
| Payment settlement | [Settlement](features/payment-settlement/README.md) | Provider evidence, matching, fees and disputes without duplicate ledgers |
| Merchant setup | [Onboarding](features/merchant-onboarding/README.md) | Configuration checklist, readiness evidence and go-live approval |
| General settings | [Settings](features/general-settings/README.md) | Typed display defaults, scope inheritance and owner-backed configuration |

## Implementation sequence and acceptance

1. Establish tenant/branch identity, authorization, database migrations, audit, idempotency, outbox and encrypted recovery. Prove an isolated restore before a production pilot.
2. Implement catalog, lots, inventory/costs and shared availability. Test kg/pack conversion, last-unit concurrency and recall versus checkout before adding trading flows.
3. Deliver purchasing/sourcing/planning, POS/returns, AR/AP and operational cash; connect import, presentation, barcode and selected hardware. Reconcile complete procure-to-sale-to-return scenarios.
4. Add reporting projections with source watermarks. Add full GL and HR, branch transfers, mobile and external messaging under their feature gates.
5. Enable fiscal/regulated workflows whenever legally necessary before trading; enable online channels only after shared reservations and payment recovery are proven. AI remains advisory and later-phase.
6. Deliver merchant onboarding in Phase 1. Enable promotions, repairs and retail orders only for selected merchants under Phase 2 gates; prove provider settlement before any integrated payment production rollout, independently of GL availability.

Backend acceptance combines each feature's test scenarios with the [cross-feature acceptance pack](../feature-review.md). Use PostgreSQL integration/concurrency tests, security tests, provider contract tests and recovery drills; documentation link checks do not replace those tests. Frontend selection and browser integration are described in the [frontend architecture](frontend/architecture.md); no live provider contract or legal approval is implied by these designs.
