# Core-first implementation roadmap

13 December profile increment: [device-bound preset and independent commissioning-evidence owners](design/contracts/device-profile-reviews.md) now persist immutable manual-channel configuration/test evidence, independent approval, expiry review and terminal withdrawal with atomic recovery. See status for actual verification, including the corrected foundation assertion rerun. Next C2: operator capture/review integration and exact runtime profile bindings, then physical scanner/printer acceptance before C3. Reviewed operator evidence does not establish physical commissioning or device ACK.

13 December Edge increment: [bounded device-negative and copy recovery evidence](design/contracts/hardware-edge-evidence-2026-12-13.md) separates retained negative steps from an interrupted run and a successful fresh real-owner copy checkpoint with identical-key recovery, explicit artifact retry, cancelled preview and single-sale reconciliation. Next C2: required device profile/commissioning owners and physical scanner/printer acceptance before C3. No paper output or full C2 completion is claimed.

13 December headed hardware increment: [actual Chrome receipt/recovery evidence](design/contracts/hardware-headed-evidence-2026-12-13.md) covers original request/handoff lost-ack reload recovery, explicit artifact retry, cancelled original/COPY 1 previews and same-tab dialog-marker persistence with single-sale reconciliation. A query-identity defect causing implicit artifact GET retry was corrected and regression tested. Next C2: remaining Edge/manual-device negatives, required device profile/commissioning owners and physical scanner/printer acceptance before C3; no physical output or full C2 completion is claimed.

13 December operator receipt increment: [manual device/receipt workspace](design/contracts/hardware-manual-workspace.md) integrates declared device lifecycle, source-bound original/copy/handoff commands with same-tab recovery, and protected manual A4 rendering with explicit dialog invocation. See status for actual checks. Next C2: real-owner headed journal/receipt acceptance, device profiles/commissioning and physical scanner/printer acceptance before C3. No physical ACK or certified layout is claimed.

12 December hardware owner increment: [declared scanner/manual receipt ownership](design/contracts/hardware-manual-jobs.md) adds register-bound devices, live owned-session base-unit scanner reads, source-pinned persistent print jobs and explicit uncertain-handoff/copy recovery. This backend/manual-channel slice adds no rendering, operator print UI, trusted bridge or physical delivery acknowledgement. See status for actual verification. Next C2: integrate the operator manual receipt/device workflow with durable original-command recovery, then complete required device profiles/commissioning and physical hardware acceptance before C3.

12 December Edge/negative acceptance: [headed Edge evidence](design/contracts/edge-negative-evidence-2026-12-12.md) closes the named alternate-unit/other-operator/withdrawn-stock/APPLICABLE physical groups and bounded Edge posting/original-command reload/recovery/receipt retry, with one-sale reconciliation. Next required C2 scanner/receipt device owners and commissioned hardware/job recovery acceptance remain open before C3.

12 December headed acceptance: [physical Chrome counter/receipt evidence](design/contracts/physical-counter-evidence-2026-12-12.md) now records the isolated real-owner sale, lost-ack same-tab reload/original-command recovery, failed receipt GET/retry and single-sale stock/cost/cash reconciliation. This bounded Chrome pass does not complete remaining physical negative/Edge/scanner/printer/pilot gates; C2 remains open before C3.

12 December controlled acceptance increment: [real-owner counter/receipt checks](design/contracts/cash-counter-acceptance.md) exercise the full HTTP security stack and disposable PostgreSQL owners, including exact reconciliation, gate refusal and original-command recovery. See implementation status for actual results. This does not establish physical browser/scanner/printer or pilot acceptance; remaining C2 gates precede C3.


12 December identity/stock operator increment: the [CASH workspace](design/contracts/cash-sale-workspace.md) now integrates active SKU/retail-barcode resolution, exact base-unit checks, sellable-location selection and reviewed availability. It reuses installed owners and does not add scan-event/alternate-unit posting authority. Next: controlled real-owner counter/receipt exercise and required device acceptance before C3; full C2 remains incomplete. Actual verification is in status.


12 December operator increment: the [minimal CASH workspace](design/contracts/cash-sale-workspace.md) now connects owned sessions/opening float, exact server preparation review, original-command posting/reload recovery and frozen receipt read-back at `/app/pos`. It uses explicit variant/location IDs and existing backend owners. This is a bounded frontend integration, not full C2 acceptance. Next: remaining C2 operational identity/scan and counter/receipt acceptance before C3; tax/compliance/catalog/stock gates remain intact. See status for actual checks.



Current C2 posting increment: [atomic CASH sale](design/contracts/atomic-cash-sale.md) now couples the supported single-line/base-unit invoice, cumulative remaining-receipt stock/MWA cost issue, applied cash movement, frozen issuer/item receipt and original-command recovery in one transaction. Tax/compliance/catalog/context and suitability gates remain live; APPLICABLE is blocked. Opening facts/ceilings remain intact. Current availability uses reviewed remaining receipt quantities. See implementation status for actual verification; older descriptions below are historical. Operator POS exposure and remaining C2/pilot acceptance are still pending.



Current C2 prerequisite increment: [cash ownership and sale preparation](design/contracts/cash-sale-prerequisites.md) now provide operator-owned registers/sessions/opening float/stop, receipt-level eligibility coverage and persistent live CASH price/tax/stock preparation. Later inbound stays excluded while prior approved receipts retain eligibility. Preparation moves no sale money/stock and holds no reservation; stopped sessions remain unsettled. Next is the actual atomic invoice, remaining-receipt/cost issue, sale cash movement and immutable receipt. Live tax/compliance/catalog gates remain intact; APPLICABLE is blocked. See implementation status for actual verification; earlier scope descriptions below are historical.



Current C1 owner increment: [authoritative operational eligibility/availability](design/contracts/operational-eligibility.md) adds independently reviewed exact stock watermarks, owner-independent withdrawal and read-only/locked on-hand evaluation for the installed opening-only untracked ledger. Live scoped catalog/tax/compliance/context gates remain required and APPLICABLE is blocked. Missing/stale suitability stays unknown, quarantine is blocked; no costs, reservations, planning or cash sale are introduced. C2 must extend remaining-receipt eligibility/stock consumption atomically before sales are enabled. Actual verification and remaining acceptance are in implementation status; earlier entries below are historical.



11 December current continuation: [scoped readiness bindings](design/contracts/catalog-readiness.md) now provide explicit independently reviewed branch coverage and paired candidate-bound tax/compliance decisions consuming live owner approvals/context. Positive identity readiness requires every covered branch to qualify; APPLICABLE remains blocked until full profile controls exist. Currency remains PKR/2. C1 is incomplete: next implement authoritative operational eligibility/availability before C2 cash sale. New active identifier publication still needs its own reviewed candidate workflow. See implementation status for actual verification; earlier dated entries below describe historical boundaries.



11 December authoritative context: [reviewed branch jurisdiction/currency](design/contracts/branch-context.md) now has immutable timezone-backed source capture, independent approval, review deadlines, withdrawal and fresh exact-match facts. Currency remains explicitly PKR/2 under the current ledger contract. Tax/compliance adapters and catalog activation remain fail-closed; context approval does not relink existing sources or confer trading authority. See implementation status for actual verification.







11 December compliance owner: [classification and independent review](design/contracts/compliance-classification.md) now record explicit APPLICABLE/NOT_APPLICABLE decisions, review deadlines, immutable evidence, terminal withdrawal and advisory inspection. APPLICABLE still requires profile controls; both production tax/compliance readiness bindings deny. No catalog activation or trading authority is added. See implementation status for actual verification.







11 December applicability owner: [explicit product/branch tax assignments](design/contracts/tax-assignments.md) now support immutable catalog/policy capture, independent approval, terminal withdrawal and live advisory inspection with atomic evidence/recovery. Both production readiness bindings still deny; full regulated profile controls and positive activation integration remain pending; authoritative branch context is now installed as linked above. Verification is recorded in implementation status.







11 December persisted owner: [generic tax policies](design/contracts/tax-policies.md) now support immutable disabled/rate configuration, independent approval and terminal suspension with atomic evidence/original-key recovery. Explicit branch/product applicability is now installed as linked above; positive tax/compliance readiness bindings remain pending; configuration approval does not enable catalog trading. See current implementation status for actual verification.





11 December continuation: activation-review preparation now exposes the same complete candidate/digest used by guarded activation. Generic tax arithmetic supports explicit tax-disabled policies and distinct cash/card/online rates without legal defaults. These are owner prerequisites, not a persisted approved tax/compliance configuration system. Source/approval/suspension and explicit branch/product assignments are now installed as linked above; classification review is now installed as linked above; authoritative branch context is now installed as linked above; next implement explicitly scoped real catalog readiness owners with declared branch coverage. Explicit no-tax and compliance-not-applicable decisions must remain distinct from missing configuration. Mixed-tender/progressive-band treatment needs its own configured supported rules. See [generic tax foundation](design/contracts/generic-tax-policy.md) and implementation status. C1 remains incomplete.





Installed gated catalog lifecycle: [activation and active identifiers](design/contracts/catalog-lifecycle.md) now provides atomic activation/reactivation/withdrawal, permanent reservation/publication/retirement and current identity resolution with immutable history. **Production activation remains blocked:** the real tax and compliance owners are not installed; both production bindings deny readiness. Positive transaction tests use test-only owner substitutes. This is not checkout, stock eligibility or C1 completion.





Latest C1 operator increment: [opening-stock workspace](design/contracts/opening-stock-workspace.md) now exercises installed branch setup, exact source capture, independent review/posting and authorized reads. It adds frontend integration only. Next is operational catalog activation/active identifiers and eligibility owners with their applicable tax/compliance prerequisites; C1 and trading acceptance remain incomplete.



10 December continuation: [source/review](design/contracts/opening-stock-sources.md) and [opening posting](design/contracts/opening-stock-posting.md) are installed and verified with exact balances/cost evidence, historical catalog pins and scoped reads. The inherited batch is closed. Next C1 work is operational activation and identifier/readiness/eligibility prerequisites; the opening operator workflow is now installed and C1 is not complete.



Approved direction: **8 December 2026**. Build core business capabilities first, optional enhancements afterward, and polish last. This changes delivery priority, not the architecture, all-feature requirements or legal/safety obligations. It supersedes earlier recommendations to continue pricing/admin screen refinements. [Implementation status](implementation-status.md) remains the source for actual installed behavior and verification; feature specifications remain the functional target.



## Starting point and next action



Installed foundations include authentication/authorization, PostgreSQL/Flyway, audit/outbox/idempotency, substantial draft catalog configuration, stored price schedules and advisory pricing simulations. Opening posting now establishes bounded inventory ownership, but these foundations do not establish checkout, supplier/customer balances or production readiness. Recent frontend work must not be used as a proxy for core completion.



On 9 December the two inherited frontend changes were verified across the full/corrected-focused 361-test run, with production build passing. They remain installed; do not invent further pricing enhancements to fill a batch. The first C1 backend increment also passes 872 regression and 13 PostgreSQL tests: initial branch timezone and inventory location ownership are installed. See implementation status for exact checks, fixture corrections and remaining scope.



**Next implementation: continue C1.** Initial branch/location setup is installed through the [operational setup contract](design/contracts/operational-branch-setup.md). Read the existing inventory, availability, catalog, settings, batch and owner-handoff designs. Source/review and immutable opening movement/balance/cost posting now pass the required checks; see the opening posting contract. Next finish catalog sale-readiness/active identifier and eligibility prerequisites alongside their owners while preserving the installed opening operator workflow. Do not call C1 complete or return to draft-only screen refinements.



Start with explicitly supported untracked products; reject unsupported tracking modes at operational endpoints until their full tracking/eligibility paths exist. Do not silently treat tracked stock as untracked. Opening quantity/cost sources and supervisor approval must follow the existing inventory/costing requirements. This slice is development progress, not permission to trade or pilot before the applicable gates pass.



## Delivery milestones



| Order | Milestone and owners | Complete when / dependency gate |

| --- | --- | --- |

| C1 | Operational catalog prerequisites and inventory foundations: catalog, identity, settings, inventory, availability | Authorized locations/policies, sale-readiness and active identifier prerequisites, immutable movements, exact base-unit balances and captured cost basis, approved opening stock, bounded movement/balance reads. Posting, receipts/audit/outbox and balances commit atomically; duplicate delivery/recovery, rollback and concurrent posting are tested in PostgreSQL. Unsupported/unsafe tracking is blocked. |

| C2 | First complete cash sale: POS with inventory, catalog/pricing and operational cash owners | Cash session, server-owned basket validation/pricing/tax snapshots using verified configuration, atomic sale + stock deduction + cash/tender evidence, unique recovery identity and authoritative read-back. Search/scan and a minimal receipt use the posted record. Last-unit concurrency, insufficient stock, access loss and unknown outcomes are covered. Depends on C1; advisory simulation is never checkout authority. |

| C3 | Returns and cash control: POS, inventory, operational accounting | Original-sale-linked partial returns, quantity/refund limits, condition-based stock disposition, immutable correction/reversal evidence, drawer movements, close/variance approval and daily cash reconciliation. Refund/stock/cash changes are atomic and idempotent; no editing posted sales or self-approved variances. Depends on C2. |

| C4 | Supplier purchasing and receiving: procurement, sourcing, inventory, operational AP | Supplier master/basic item links, manual reviewed demand and supplier allocation with one PO per supplier, partial goods receipt, supplier invoice matching, costs, supplier returns and AP/payment allocation with owner handoffs. A receipt posts inventory once and cannot double-count incoming stock. Implement lot/expiry/serial/provenance paths before enabling those products. Depends on C1; uses C3-style correction controls. |

| C5 | Customer accounts and credit: customers, credit, POS | Customer identity, configured credit limits/authorization, credit sale with atomic AR, collections, allocations, returns/credit notes and readable statements. Reconcile to source documents; prevent cross-party/over-allocation. Minimal walk-in identity for C2 does not imply this milestone exists. Depends on C2/C3 and operational cash ownership. |

| C6 | Core administration and operational release: settings, identity, onboarding/import, reports, hardware, recovery/security | Usable staff/role administration; business/branch/timezone/payment/tax configuration; reconciled catalog/stock/AR/AP imports through owners; operational sales/stock/cash/party reports; barcode/receipt peripheral commissioning; encrypted backup and isolated restore/reconciliation; cutover evidence and applicable pilot gates. Design these prerequisites during C1–C5, do not bolt security/recovery semantics on at the end. Production activation requires this gate. |

| E1 | Selected optional business extensions | Advanced promotions/publication, loyalty, replenishment automation/planning, reservations/orders, repairs, multi-branch transfers, GL and provider/cloud/mobile integrations only after their core owners work. Apply each module's explicit enablement prerequisites; provider settlement and legal controls cannot be postponed once relevant trading is enabled. |

| E2 | Advanced external/data extensions | AI forecasting and online commerce after reliable operational history, reservations, reconciliation, security and tested integration ownership. No autonomous purchasing or external posting without its approved workflow. |

| P1 | Final polish and measured optimization | After applicable core and selected optional workflows pass: additional browse filters/sorts, richer dashboards, visual consistency, animation, convenience shortcuts and measured optimization. Fix correctness, essential keyboard/accessibility, scanner reliability and error/recovery usability throughout C1–C6; those are functional requirements, not deferred cosmetics. |



Cash-first is an incremental checkout milestone, not a silent reduction of the broader plan. Complete core requirements before optional features, and keep disabled modules unavailable until their prerequisites pass. Full offline selling, multi-currency and new legal/provider assumptions are not authorized by this sequencing change.



## Priority for every feature area



Stage labels are implementation sequence, separate from the existing nominal release phases. Rows split core baseline from enhancements rather than reclassifying an entire feature as optional.



| Feature area | Core delivery | After core / conditional scope |

| --- | --- | --- |

| [Product management](features/product-management/README.md) | C1 operational prerequisites, units/tracking, activation/readiness and identifiers required by supported posting | P1 additional draft-admin convenience; keep installed configuration |

| [Inventory management](features/inventory-management/README.md) | C1 movement/opening/balance ownership; C3 returns; C4 receipts/costs; counts/adjustments before C6 | E1 transfer/channel extensions after owners; no parallel balance ledger |

| [Availability and replenishment](features/availability-replenishment/README.md) | C1/C2 authoritative eligible availability; C4 basic reviewed shortage/reorder inputs | E1 planning automation/reservations before confirmed channels; E2 probabilistic forecasts |

| [Batch traceability](features/batch-traceability/README.md) | C1 reject unsupported modes; C4 full provenance/lot/expiry/serial controls before enabling tracked products | Extra traceability displays P1; expiry/recall safety never deferred for enabled goods |

| [POS](features/pos/README.md) | C2 cash sale; C3 returns/cash reconciliation; C5 credit integration | E1 advanced tender/channel combinations with gates; P1 convenience |

| [Purchase management](features/purchase-management/README.md) | C4 PO, partial receipts, invoice/return/AP allocation | E1 advanced procurement automation |

| [Supplier sourcing](features/supplier-sourcing/README.md) | C4 supplier/item links, basic reviewed supplier choice and PO ownership | E1 company-wide coverage, multi-supplier optimization and automated splits |

| [Supplier order planning](features/supplier-order-planning/README.md) | C4 manual reviewed demand and quantity entry | E1 past-month sales/threshold planning after reliable stock/sales history |

| [Customer management](features/customer-management/README.md) | C2 minimal walk-in treatment; C5 profiles/account links | E1 loyalty/segments/marketing |

| [Credit management](features/credit-management/README.md) | C5 authorized limits, AR, collections, allocations and statements | E1 additional credit analytics/workflow conveniences |

| [Accounting](features/accounting/README.md) | C2/C3 operational cash; C4 AP; C5 AR and reconciled owner records | E1 full asynchronous GL/fiscal journals; no duplicate operational ledgers |

| [Barcode system](features/barcode-system/README.md) | C1 active identifier prerequisites; C2 operational resolution/scanning; C6 necessary labels | P1 extra label layouts/checker/admin convenience |

| [Product presentation](features/product-presentation/README.md) | C2 stable receipt names, essential shortage/blocked-state cues and recorded line snapshots | P1 decorative markers and customizable presentation |

| [User access](features/user-access/README.md) | C1–C6 live tenant/branch/object/field/operation authorization; C6 usable staff/role administration | P1 administrative conveniences; permission safety remains continuous |

| [Audit and security](features/audit-security/README.md) | Every core command/read boundary; C6 operational security evidence | Continuous, never an optional polish phase |

| [General settings](features/general-settings/README.md) | C1–C6 owner-backed regional, stock, pricing/tax, tender, branch and output policies | P1 preference richness; E1 optional-module settings when ready |

| [Merchant onboarding](features/merchant-onboarding/README.md) | Prerequisites defined from C1; C6 checklist, reconciled openings and go-live evidence | P1 wizard convenience/presets after authoritative flows |

| [Legacy Excel import](features/legacy-excel-import/README.md) | C6 staged validation, review and reconciled cutover through catalog/stock/AR/AP owners | E1 extra sources/templates; never direct balance/database edits |

| [Reporting dashboard](features/reporting-dashboard/README.md) | C3 daily cash/sales; C4/C5 stock/party reconciliation; C6 baseline operational reports | P1 rich dashboards/charts; E2 forecasts |

| [Hardware integration](features/hardware-integration/README.md) | C2 minimum receipt/scan path; C6 required device commissioning and asynchronous retry | P1 extra layouts/device convenience; no rollback of a posted sale for print failure |

| [Backup and cloud](features/backup-cloud/README.md) | Preserve installed foundations; C1 onward recoverable data design; C6 isolated restore acceptance | E1 managed cloud/multi-device orchestration; backup correctness is a release gate |

| [Regulated products](features/regulated-products/README.md) | Gate before any affected goods trade; capture verified applicable policy and block unsupported cases | Conditional merchant scope, never deferred past relevant trading |

| [FBR integration](features/fbr-integration/README.md) | Gate before legally required trading, with verified applicability/specifications | Otherwise disabled/conditional; roadmap invents no statutory rules |

| [Payment settlement](features/payment-settlement/README.md) | C2/C3 operational cash/manual tender reconciliation | E1 integrated provider automation, with settlement/fees/refunds/disputes proven before provider production |

| [Pricing and promotions](features/pricing-promotions/README.md) | C1/C2 authoritative base prices and required basic discount/tax snapshots | Keep installed draft tools; defer standalone refinements to P1 and advanced publication/coupons/bundles to E1 |

| [Sales orders and fulfillment](features/sales-order-fulfillment/README.md) | No independent C1–C6 posting owner; use future POS/inventory/AR/AP contracts | E1 deposits/reservations/partial delivery after core owners and eligibility gates |

| [Warranty and repairs](features/warranty-repairs/README.md) | Core records must preserve future source references | E1 merchandise-selected workflow with custody/WIP/claim gates |

| [Multi-branch](features/multi-branch/README.md) | Tenant/branch isolation from C1; no assumption of single-branch security | E1 dispatch/in-transit/receipt transfer operations and consolidation |

| [HR](features/hr/README.md) | Staff access remains identity-owned; no payroll assumptions in core | E1 employee attendance/payroll under verified rules |

| [Owner mobile app](features/owner-mobile-app/README.md) | Shared scoped owner APIs must remain reusable | E1 mobile visibility/approval client after working operational owners |

| [Notifications and localization](features/notifications-localization/README.md) | Preserve existing bilingual inputs and essential supported-language usability in core | E1 messaging providers/expanded language coverage; P1 wording/layout refinement |

| [AI analytics](features/ai-analytics/README.md) | Reliable audited operational data first | E2 forecasts/insights after core history and evaluation gates |

| [Online store integration](features/online-store-integration/README.md) | Shared owner contracts first | E2 channels after reservations, stock/payment reconciliation and external retry safety |



## Completion and verification rules



- A core capability means a persisted, authorized business operation with authoritative reads, recovery and evidence, not a filter/button or a specification file. Implement the domain/owner boundary first, then minimal UI needed to use it. Avoid creating a backend-only system no operator can exercise by milestone completion.

- Include migrations, API contracts, tenant/branch isolation, optimistic/idempotent behavior, atomic audit/outbox/receipt effects, rollback and concurrency cases appropriate to each owner. Test PostgreSQL constraints and populated upgrades for persistence changes. Reuse existing ownership and approved costing/rounding rules.

- Default continuation delivers 2–3 related meaningful capabilities or one substantial backend posting milestone. Run appropriate accumulated checks at 3–4 changes; substantial posting milestones require their own checks before completion even below that count. Report exact executed checks; never inherit a green result from an unchanged earlier frontend baseline.

- Gate enabled modules on acceptance. Legal/regulatory applicability, stock/tracking safety, tax configuration, payment-provider settlement, access, backup/restore and transaction integrity cannot be postponed to polish. Follow [pilot acceptance](design/pilot-acceptance.md) before production; document any explicitly bounded development-only slice.

- Update implementation status with owner/backend behavior, minimal UI, verification and what remains. Do not invent completion percentages or delivery dates from document/test counts. Keep completed features intact and preserve unverified work until verified or explicitly superseded.



## Deferred-work queue



Until C1–C6 are complete, do not continue standalone pricing/simulation filters, sorting, metadata panels, history navigation, extra template/reset actions or cosmetic refactors. Existing functionality remains. Fix such code when required for correctness/security or to exercise a core workflow. Optional-module work follows E1/E2; final polish follows P1. Future changes to priority belong here and in implementation status, not in contradictory append-only feature notes.
