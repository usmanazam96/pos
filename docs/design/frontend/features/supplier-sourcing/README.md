# Supplier sourcing — frontend design

> **Core-first delivery priority (8 December 2026):** C4 basic supplier/item links and reviewed choice; E1 advanced coverage and optimized splitting. See the [approved execution roadmap](../../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

[Architecture](../../architecture.md) · [Interaction patterns](../../interaction-patterns.md) · [Requirements](../../../../features/supplier-sourcing/README.md) · [Backend contract](../../../features/supplier-sourcing/README.md)

## Scope and baseline
- These are proposed frontend screens mapped to documented backend contracts, not a claim of deployed API availability.
- Inherit React/strict TypeScript/Vite SPA, React Router, TanStack Query, React Hook Form/Zod, MUI RTL and i18next; decimal strings and server-authoritative quantities/cost comparisons are mandatory.
- Sourcing owns coverage, offers, shared demand and allocations; purchase owns suppliers/POs, catalog owns SKU/manufacturer identity, and inventory owns stock.
- Online-first commands are never queued offline or automatically retried; use the proposed [browser cookie/CSRF contract](../../../contracts/browser-session.md), with no localStorage tokens and no claim of deployment.

## Routes, layout and components
- `/app/suppliers/:supplierId/catalog` opens `SupplierCatalogWorkspace` with approved coverage, exclusions, pending candidates and offer tabs; branch scope is an explicit filter, not authority.
- `/app/suppliers/:supplierId/catalog/assign` opens `CoverageAssignmentWizard`: scope → exact preview → independent approval/apply result.
- `/app/suppliers/:supplierId/offers/:offerId` uses `SupplierOfferForm` for unit/tiers/validity and quote evidence; reload uses the versioned offer read contract below.
- `/app/b/:branchId/sourcing/demands/new` starts manual or source-linked demand with receiving location, needed-by and variant/base quantities.
- `/app/b/:branchId/sourcing/demands/:demandId` uses requirement summary, `OfferComparisonTable`, `AllocationSplitEditor` and generated PO links.
- Desktop keeps requirement and allocated/unallocated totals beside supplier options; mobile uses one SKU card with supplier comparison details and a persistent selection summary.
- `EligibilityReasonList` explains blocked supplier/variant, explicit exclusion, pending membership, branch restriction or unknown manufacturer without suggesting an unrelated supplier.
- `QuoteFreshnessBadge` names source/time/valid-until for supplier-reported availability; it is never presented as warehouse stock or guaranteed supply.

## Coverage and offer fields
- Label company selection **Manufacturer/company** and provide an independent brand filter; merchant tenant, brand and supplier are not interchangeable companies.
- All current items is a snapshot; Selected items stores reviewed product-expanded variant IDs or explicitly selected variants, not a dynamic search filter.
- Preview shows total matches, eligible/inactive variants, additions, exclusions, pending items, existing links, branch scope and row-level errors.
- Include future items is a separate ongoing-reviewed choice; explain that future variants become pending until purchasing units and terms are reviewed.
- Explicit exclusions win over direct links and every company rule; preserve all provenance rows so removing a rule does not remove a separately approved direct inclusion.
- Unknown manufacturer never matches a company rule; manufacturer reassignment requires new-order revalidation without rewriting historical POs.
- Offer form includes supplier item code, unit/factor version, PKR unit price, tax/discount basis, tiers, MOQ/multiple, lead time, shelf-life promise, validity and quote reference.
- Validate positive conversion/MOQ/multiple and nonoverlapping tiers; coverage without a quote displays Terms missing, never zero price or a shared default pack factor.
- Preferred supplier/rank and availability observations are requirements, but their maintenance endpoints are not specified; show these as integration gaps, not fabricated saves.

## Demand, allocation and review workflow
- Demand rows show requested base quantity, approved surplus, active allocation consumption, fulfilled progress and unallocated remainder without counting receipts twice.
- Compare normalized PKR/base-unit cost with recoverable/nonrecoverable tax, freight estimate, terms, lead time and quote expiry; unknown inputs remain visibly unknown.
- Split 120 pieces into A's six cartons of 12 and B's eight packs of 6: retain one SKU and one demand, with 72/48 allocations.
- Apply MOQ/pack rounding only to positive demand and display raw requirement, rounded quantity and surplus separately; the browser does not silently increase demand.
- Save partial allocation with a reason when allowed; approval of excess buying must name the extra quantity and exact demand revision.
- Generate one draft PO per supplier/location/currency/compatible terms group; draft allocations consume unallocated demand but are neither stock nor confirmed incoming.
- Demand lifecycle is `DRAFT → REVIEWED → PARTIALLY_ALLOCATED/ALLOCATED → PARTIALLY_FULFILLED/FULFILLED`; display allocation state/progress separately.
- Cancellation releases only approved unreceived scope once; received quantities remain consumed and a replacement uses one explicit linked requirement/reopening decision.
- PO approval/issue revalidates coverage, conversions, offer validity and surplus in purchasing; sourcing never automatically transmits quotations or orders.

## API mapping
Paths below are relative to authoritative `/api/v1`; only documented contracts are mapped.
- `POST /supplier-catalogs/{supplierId}/previews` sends manufacturer or selected IDs, branches, mode and exclusions → persisted preview ID/hash and row outcomes.
- `POST /supplier-catalogs/{supplierId}/previews/{id}/apply` sends reviewed hash/revisions/approval → rule/link IDs and applied counts.
- `GET /supplier-catalogs/{supplierId}/items` supplies branch/manufacturer/category filters → effective eligibility/reasons, units/quotes and freshness.
- `POST /supplier-catalogs/{supplierId}/links` proposes a branch-scoped inclusion/exclusion; `POST /supplier-catalogs/{supplierId}/links/{id}/approve` approves its revision.
- `POST /supplier-offers` creates a quote revision; `POST /supplier-offers/{id}/approve` activates it using revision and evidence.
- `POST /purchase-demands` sends location/date/source references/base quantities → demand revision and existing allocation coverage.
- `GET /purchase-demands/{id}/options` returns authorized normalized options and observations; `POST /purchase-demands/{id}/allocations` creates reviewed split allocations.
- `POST /purchase-demands/{id}/generate-orders` sends reviewed revision/generation key → allocation-to-PO mapping; show existing mapping on replay.
- `POST /sourcing-allocations/{id}/cancel` sends permitted remainder/reason and issued-order approval reference when required → released quantity.

## Data, errors and concurrency
- Query keys include authorized scope/epoch, supplier, branch, filters and capability mask; customer history and competing confidential prices never enter supplier-facing payloads.
- Store selection as exact IDs with preview/revision, not currently rendered page indices; changing filters cannot silently alter already reviewed bulk membership.
- Use `Idempotency-Key` per command and `If-Match` for contracted mutable draft writes; no automatic mutation retries or optimistic eligibility/PO creation.
- Before apply/allocation/generation, register preview or reviewed demand/version through [operations](../../../contracts/operation-recovery.md); submit with `Operation-Id` and registered `commandKey`. Unknown outcomes use scoped operation discovery and strong source mappings, never a new key or blind repeat.
- `COVERAGE_PREVIEW_STALE` requires a new preview and changed-membership review; do not partially activate stale rows without an explicit partial-result approval contract.
- `SUPPLIER_NOT_ELIGIBLE`, `OFFER_EXPIRED`, `PACK_CONVERSION_MISSING` and `OFFER_TIER_AMBIGUOUS` keep the row blocked with its input intact.
- `SURPLUS_APPROVAL_REQUIRED`, `DEMAND_ALREADY_ALLOCATED` and `RECEIVED_QUANTITY_NOT_RELEASABLE` refresh reviewed quantities without discarding prior allocation history.
- Distinguish loading candidate skeletons, no linked items, no eligible supplier and missing terms; failed option queries must not render an empty eligible list as success.
- Revocation/branch change cancels in-flight requests and removes restricted cost caches; generated-order success invalidates demand/options and purchasing views, not stock balances optimistically.

## Permissions, accessibility and localization
- Catalog manager controls manufacturer identity; supplier-catalog manager proposes coverage/offers; buyer splits demand; independent approver controls sensitive bulk changes, surplus and commitments.
- Receiver cannot edit quoted prices; cost-read/export is separate, and unauthorized cost fields must not exist in shell caches, hidden columns or downloaded comparison data.
- Supplier communication includes only that supplier's approved output, never another supplier's prices or internal sales/customer evidence.
- WCAG 2.2 AA target: keyboard-selectable preview rows, labeled tri-state selection, explicit selected counts and focus returned to the stale-preview summary.
- Avoid drag-only allocation: each split has supplier, unit, base equivalent, quantity and reason controls; touch targets and stacked cards retain all review information.
- Urdu RTL reverses layout, not SKU/supplier item codes or numbers; use LTR isolates for pack equations, PKR values and quote references, with text plus color for eligibility.

## Contract completion and remaining boundaries
- [Business reads](../../../contracts/business-reads.md#supplier-sourcing) defines demand/line/options, allocation, offer, rule/member, preview-row and bulk-job schemas. Persist selection by exact variant IDs/hash across cursor pages; do not infer all-company membership from loaded rows.
- [Backend additions](../../../features/supplier-sourcing/README.md#review-contract-completion) define demand review, draft allocation/offer edits, rule deactivation and future-candidate review. Bulk apply is all-or-nothing publication after exact preview/version validation; progress is staging, not partial eligibility.
- Preferred-rank/availability-observation writes and RFQ transmission remain separate uncontracted extensions; manual quote creation/approval stays supported in design. Owner catalog selectors and access approvals supply identity/approval evidence, not browser-invented APIs.
- Foreign-price comparison remains disabled without FX/accounting support; capability enforcement and API deployment require implementation verification.

## Acceptance scenarios
- Reload an in-progress company assignment with no saved selection: preview pages restore the same hash/IDs and job status; item101 makes stale apply fail, and operation recovery returns one published rule revision after a lost response.
- Assign all 100 current manufacturer items to A and 12 selected to B; exact previews apply, unrelated manufacturers stay untouched, and item 101 is absent or pending according to mode.
- An explicit exclusion blocks every inclusion; removing a rule preserves an independent direct link, and changed manufacturer invalidates new-order eligibility.
- Concurrent 72/48 generation and same-key replay produce two linked POs once; receipt of 20 followed by cancellation cannot release those 20.
- Rounding 120 to 132 shows surplus 12 and blocks issue pending approval; zero recommendations never become MOQ orders and missing quotes never become free goods.
- Suspending a supplier between review and issue blocks commitment; a buyer must explicitly return the exception to multi-supplier sourcing rather than silently switch suppliers.
- Keyboard/touch/Urdu review preserves exact IDs and unit equations; unauthorized cost users and supplier-facing output cannot recover competing quotes from cached data.