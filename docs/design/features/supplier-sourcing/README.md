# Supplier sourcing backend design

> **Core-first delivery priority (8 December 2026):** C4 basic supplier/item links and reviewed choice; E1 advanced coverage and optimized splitting. See the [approved execution roadmap](../../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

Requirements: [supplier sourcing](../../../features/supplier-sourcing/README.md). Inherits [shared architecture](../../architecture.md).

## Review contract completion

[Business reads](../../contracts/business-reads.md#supplier-sourcing) specifies proposed coverage/rule/member/preview/job, offer, demand/line and allocation list/detail/history DTOs. Existing paths remain; the following completes the design, not deployed functionality. All edits use returned strong ETags/`If-Match`; commands use idempotency and live branch/cost/delegation checks.

| Command under `/api/v1` | Proposed request → result |
| --- | --- |
| Existing `POST /supplier-catalogs/{supplierId}/previews` | additive `{selectionMode:ALL_CURRENT\|SELECTED,manufacturerId?,productIds?,variantIds?,branchIds,includeFutureItems,exclusions:Id[],expectedCatalogVersion,expectedRuleVersions}` → existing preview ID/hash/outcomes plus `{version,expiresAt,counts,itemsNextCursor}`; legacy names remain accepted with conflicting aliases rejected |
| Existing `POST /supplier-catalogs/{supplierId}/previews/{id}/apply` | `{reviewedHash,expectedCatalogVersion,expectedRuleVersions,approvalId}` → existing rule/link IDs/counts, or `202 {jobId,operationId}` for bounded large work; no membership active until final validation and atomic publication |
| `PATCH /supplier-catalogs/{supplierId}/rules/{id}` | `{effectiveFrom?,effectiveTo?,branchIds?,includeFutureItems?,reason,previewId,reviewedHash,approvalId}` → new rule version; exact membership changes require a new preview |
| `POST /supplier-catalogs/{supplierId}/rules/{id}/deactivate` | `{expectedVersion,reason,approvalId}` → `{id,version,state:INACTIVE,preservedDirectLinkCount}`; remove this provenance only |
| `POST /supplier-catalogs/{supplierId}/candidates/review` | `{previewId,reviewedHash,items:[{variantId,expectedVersion,decision:APPROVE\|EXCLUDE,unitTermsRef}],approvalId}` → reviewed membership version/counts; pending future items cannot bypass terms |
| `PATCH /supplier-offers/{id}` | `{supplierItemCode?,unitId?,conversionVersion?,unitPrice?,discount?,taxBasis?,tiers?,validFrom?,validTo?,moq?,orderMultiple?,leadTimeDays?,promisedShelfLifeDays?,quoteRef?,reason}` → new draft version, invalidated approval; active quote changes create a successor revision; PKR restriction remains |
| `PATCH /purchase-demands/{id}` | draft `{neededBy?,lines?,reason}` → version and recomputed unallocated quantities; cannot rewrite consumed demand |
| `POST /purchase-demands/{id}/review` | `{expectedVersion,lineIds,sourceHash,reason?,approvalRefs}` → `{version,state:REVIEWED,reviewHash}` |
| `PATCH /sourcing-allocations/{id}` | draft `{expectedDemandVersion,supplierId,offerVersion,orderedQty,unitId,surplusApprovalRef?,reason}` → allocation version and demand remainder; issued/received changes delegate to purchase amendment/cancellation |

Company means manufacturer, never tenant. `ALL_CURRENT` freezes current expanded variant IDs; `SELECTED` freezes explicitly chosen products' current variants plus selected variants. Store exact IDs/catalog versions/hash, including exclusions and row errors. New item 101 is absent from snapshot or pending in future mode. Reject stale/expired previews with `409 COVERAGE_PREVIEW_STALE`; no partial activation on job failure. Explicit exclusion dominates all inclusion sources. Product reassignment and scope changes are revalidated at apply and PO issue. Bulk jobs checkpoint staging rows but publish approved rule membership as one revision only after complete validation; an explicit reviewed partial selection requires another preview, not implicit row skipping.

Use [durable operation registration](../../contracts/operation-recovery.md) for `sourcing.coverage-apply` (preview/version), `sourcing.allocate` (reviewed demand/version), and `sourcing.generate-orders` (reviewed demand/version). Send `Operation-Id` plus registered `commandKey` as `Idempotency-Key`; discover through scoped `/operations` before any repeat. Final membership or demand/allocation/PO mapping and operation result commit together; a worker returns `RECONCILING` while outcome is uncertain, never starts a second apply/generation. Register source-action uniqueness for each reviewed revision and selected scope.

Requirements alignment: all-company/selective assignment and 72/48 split use the same persisted coverage and demand ledger; no catalog or stock duplication. Acceptance: preview A's 100 current items and B's selected 12, add item 101 before apply, and reject the stale hash. Fresh reviewed apply followed by response loss reloads exact membership/job and one rule revision; a concurrent 72/48 generation reloads exactly two linked POs and never releases received quantity.

## Ownership and components

The procurement module owns supplier coverage, offers, procurement demand and allocations. Purchasing owns supplier identity, PO/receipt/AP documents; catalog owns manufacturer/product/variant identity. `CoverageService`, `OfferService`, `DemandService`, `AllocationService` and `PurchaseOrderGenerationService` are application interfaces; `EligibilityResolver` and `PurchaseQuantityRounder` are pure policies. Supplier order planning and replenishment call these services, not alternative demand tables.

Company means manufacturer in this feature. Brand, tenant/company and supplier are distinct keys. Linking two suppliers to a variant never creates two SKUs or stock pools.

## Schema and constraints

| Table | Main fields and constraints |
| --- | --- |
| `supplier_coverage_rules` | tenant, supplier, manufacturer, branch scope, snapshot/ongoing-reviewed mode, effective dates, revision, state, approver |
| `supplier_coverage_members` | rule/revision, variant, approval state and captured catalog revision; unique rule/revision/variant |
| `supplier_product_links` | supplier, variant, branch scope, include/exclude, direct/rule/import provenance, source ref, state/version; preserve multiple provenance rows |
| `supplier_offers` | supplier/variant, supplier item code, unit/conversion version, PKR currency, price/tax basis/discount, MOQ/multiple, lead time, shelf life, valid range, revision, approval state |
| `supplier_offer_tiers` | offer revision, lower/upper base-equivalent quantity, price; positive bounds, reject overlapping tiers under offer lock |
| `supplier_availability_observations` | supplier/variant, reported unit/qty or unknown status, observedAt/validUntil/source; never references a stock balance update |
| `supplier_catalog_previews` | scope/filter, resolved member IDs, catalog/rule revisions, hash, proposer/approval/expiry |
| `purchase_demand_batches` | branch/location, neededBy, source, state/revision |
| `purchase_demand_lines` | batch, variant, requested_base_qty, approved_surplus_qty, source type/key/revision, state; positive requirement and source-unique key |
| `sourcing_allocations` | demand line, supplier/offer revision, purchase unit/factor, ordered_qty/base_qty, received_qty, cancelled_qty, PO-line ref, generation key, state |
| `procurement_scopes` | tenant/location/variant, version; unique scope used to serialize all planners/modes/suppliers |

Indexes cover supplier/variant/branch eligibility, rule/manufacturer candidates, offer validity, demand scope/state/neededBy and allocation demand/PO-line. Domain aggregate checks enforce that active allocation consumption, including fulfilled portions, does not exceed requested plus approved surplus. `received_qty` is progress within allocated quantity, not extra consumption. Cancellation can release at most unreceived uncancelled quantity.

## Coverage resolution and bulk workflow

Evaluate in order: inactive/blocked supplier or inactive variant denies; applicable explicit exclusion denies; otherwise approved direct or rule-derived membership permits if branch scope also permits. Pending future-rule candidates do not permit sourcing. Unknown manufacturer matches no company rule. Effective eligibility is a query result, not a mutable independent flag.

`POST preview -> review -> apply`: persist exact selected variant IDs and relevant versions. Product selection expands to current variants. All-current-items defaults to snapshot; ongoing-reviewed rules generate pending candidates only. Applying a stale preview fails. Removing a rule deactivates its provenance only, retaining an independently approved direct inclusion. A manufacturer change invalidates derived eligibility for new ordering and triggers review of open commitments rather than rewriting historical POs.

## REST contracts

Routes below use `/api/v1`, scoped authorization and shared version/idempotency rules.

| Method/path | Request -> response |
| --- | --- |
| `POST /supplier-catalogs/{supplierId}/previews` | manufacturerId or selected variant IDs, branches, snapshot/future mode, exclusions -> preview ID/hash, additions/exclusions/pending/errors |
| `POST /supplier-catalogs/{supplierId}/previews/{id}/apply` | reviewed hash/revisions and approval -> rule/link IDs and counts |
| `GET /supplier-catalogs/{supplierId}/items` | branch, manufacturer/category/filter -> eligibility/reasons, unit/quote availability, freshness |
| `POST /supplier-catalogs/{supplierId}/links` | variant, branch scope, include/exclude, reason -> proposed link/version |
| `POST /supplier-catalogs/{supplierId}/links/{id}/approve` | revision/reason -> approved link |
| `POST /supplier-offers` | supplier/variant, unit/factor, tiers, validity/MOQ/multiple/lead/shelf-life/quote -> offer revision |
| `POST /supplier-offers/{id}/approve` | revision, quote evidence -> active approved offer |
| `POST /purchase-demands` | location, neededBy, source refs, variant/baseQty lines -> demand/revision and existing allocation coverage |
| `GET /purchase-demands/{id}/options` | branch/currency -> normalized offers, unknown values and supplier observations |
| `POST /purchase-demands/{id}/allocations` | supplier/offer version, quantities, optional approved surplus refs -> draft split allocation IDs |
| `POST /purchase-demands/{id}/generate-orders` | reviewed revision/generation key -> allocation-to-draft-PO mapping |
| `POST /sourcing-allocations/{id}/cancel` | remaining quantity/reason, approved cancellation ref if issued -> released demand quantity |

Errors: `SUPPLIER_NOT_ELIGIBLE`, `COVERAGE_PREVIEW_STALE`, `OFFER_EXPIRED`, `OFFER_TIER_AMBIGUOUS`, `PACK_CONVERSION_MISSING`, `SURPLUS_APPROVAL_REQUIRED`, `DEMAND_ALREADY_ALLOCATED`, `RECEIVED_QUANTITY_NOT_RELEASABLE`. Cross-supplier private quotes are never included in supplier-facing output.

## Quantity and cost policy

Compare approved offers in PKR/base unit after captured discount and configured recoverable/nonrecoverable tax/freight treatment. Unknown price, tax treatment, freight or lead time remains unknown and may block approval. A manually reviewed quote is valid evidence; company coverage alone is not an offer.

For positive base requirement `Q`, convert to purchase units using approved factor, then find the smallest representable quantity satisfying MOQ and order multiple. Use decimal integer-step arithmetic, not floating point. A fixed 12-piece carton may require whole cartons; fractional kg remains possible if that unit permits it. Store requested base quantity, rounded ordered equivalent and explicit surplus separately. Zero demand never becomes a MOQ order. Variable-weight packs retain planning estimate but receive actual kg through purchasing.

## Demand and PO-generation transaction

Demand states: `DRAFT -> REVIEWED -> PARTIALLY_ALLOCATED/ALLOCATED -> PARTIALLY_FULFILLED/FULFILLED`; cancellation applies only to remaining approved scope. Allocation states distinguish draft/PO-approved/issued/partial receipt/fulfilled/cancelled, with quantity counters supporting partial progress.

1. Acquire applicable shared safety gate and sorted tenant/location/variant procurement scope locks before demand/document locks. Every plan, manual demand conversion and replenishment route follows this boundary, regardless of supplier.
2. Lock demand revisions and active allocations; reconcile existing requirements and their fulfilled/remaining quantities. Reject stale revision or ambiguous overlapping requirement unless an explicit distinct additional demand was approved.
3. Revalidate supplier/product status, branch eligibility, offers, conversions, legal purchase restrictions and surplus approval. Determine grouping by supplier, receiving location, currency and compatible commercial terms.
4. Validate quantity sum, create or attach draft allocations and create purchasing draft POs through its application interface in the same DB transaction. Store unique generation key and demand-to-PO-line mappings. No provider dispatch inside the transaction.
5. Return existing mapping on identical retry. Rejected/cancelled draft releases only its unfulfilled allocation; approved/issued PO cancellation must be coordinated with purchasing under its versioned approval rules.

One PO has one supplier; 120 pieces split 72/48 creates two POs, not a mixed header. Draft allocations reserve the demand from another planner, but do not count as inventory or confirmed incoming. Received quantities remain consumed demand after cancellation of the rest. Replacement after return/rejection uses either approved reopening or a new linked requirement, never both.

## Events, authorization and operational recovery

Publish `SupplierCoverageChanged`, `SupplierOfferApproved`, `PurchaseDemandCreated`, `SourcingAllocationChanged` and `DraftOrdersGenerated` with revision/source IDs. Catalog change events create pending candidate jobs, while final PO approval synchronously checks current catalog/rules so a lagging job cannot authorize an obsolete supplier.

Supplier-catalog manager proposes coverage/offers; buyer plans and splits; separate approver controls bulk assignments, commercial commitment and surplus. Receiver has no offer-price edit permission. Cost comparison/export is independently protected. Audit preview membership hashes, approval, exclusion precedence and override reasons.

Bulk membership jobs use bounded pages with durable selected IDs and source versions; completion revalidates before apply. Do not partially activate a reviewed bulk rule without an explicit partial-result approval. Reconcile demand/allocation/PO receipt quantities and flag orphan mappings; repairs are approved transitions, not deletion of history. No automatic supplier dispatch is enabled by this feature.

## Backend verification scenarios

- A/B supply one SKU with different packs/codes; receipts update the same inventory variant and retain supplier provenance.
- All 100 current manufacturer items versus 12 selected creates exact membership; item 101 excluded in snapshot and pending in future mode.
- Explicit exclusion wins over every inclusion; removing a rule retains direct inclusion; changed manufacturer invalidates derived eligibility at PO approval.
- Demand 120 split 72/48 generates two POs once under concurrent/retried calls; receiving 20 then cancelling remaining A quantity cannot release the received 20.
- Rounding to 132 for required 120 blocks issue until surplus 12 approved; kg precision, stale offer and unknown price never silently default.
- Supplier suspension between plan/review/approval blocks commitment; cross-tenant/branch and supplier-facing quote disclosure tests deny access.