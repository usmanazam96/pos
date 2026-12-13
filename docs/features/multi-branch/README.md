# Multi-branch operations

> **Core-first delivery priority (8 December 2026):** Branch isolation from C1; E1 dispatch/in-transit/receipt transfers and consolidation. See the [approved execution roadmap](../../core-first-roadmap.md) for sequence and completion gates. Existing requirements and legal/safety gates remain in force; this is not an implementation claim.

## Scope and workflows

Support one organization operating multiple Pakistan POS locations with branch-local sales, stock, cash, staff and tax settings, plus explicitly authorized consolidated reporting. Start with branch registry and data isolation, then stock transfers and centrally managed catalog/pricing overrides. Defer franchise settlement, cross-company consolidation and multi-currency. All amounts default to PKR; branch timezone, address and local tax configuration are explicit.

1. Owner creates a branch with code, legal/display name, address, timezone, tax registration/configuration, status and business-day cutoff; links stores/warehouses, registers, drawers and bank accounts. Assign users to branches through user-access grants.
2. Central catalog publishes products and base prices; authorized manager adds effective-dated branch price/tax overrides. POS resolves price and tax using branch and sale time, snapshots them on the finalized receipt and keeps offline snapshots versioned.
3. Source branch creates a transfer request with SKU, quantity and source/destination locations. Approval reserves stock; dispatch decrements source on-hand and increases in-transit, receipt increases destination on-hand and clears in-transit. Shortage/damage is recorded as an exception for investigation and adjustment, not silently received.
4. Branch managers close drawers and review local stock and sales; organization users view authorized branch or consolidated metrics with explicit branch filters. Closing/deactivating a branch blocks new transactions but retains all history and unresolved transfers for resolution.

## Entities and fields

- `Branch`: id, unique code, name, address, province/region, timezone, businessDayCutoff, taxConfigId, status, openedAt/closedAt; `Location`: id, branchId, type (sales floor/warehouse/in-transit), active; `Register`: id, branchId, identifier, status.
- `BranchSetting`: branchId, key, value, effectiveFrom/To, updatedBy; `PriceOverride`: branchId, skuId, pricePkr, taxRuleId, effectiveFrom/To, version; `Transfer`: id, sourceBranchId/locationId, destinationBranchId/locationId, status, requestedBy/approvedBy, requestedAt/dispatchedAt/receivedAt, reference; `TransferLine`: skuId, requestedQty, dispatchedQty, receivedQty, damagedQty, unit, varianceReason. `TransferEvent`: transferId, eventId, actor, timestamp, old/new status, note.

## Business rules and permissions

- Every transactional row carries a branchId (or explicit source and destination IDs); reads, mutations, search, exports and caches enforce that scope. No implicit branch-wide `null` grant. Branch-scoped identifiers for receipt/register numbers must not collide within a branch; global IDs remain unique for sync/idempotency.
- Transfers require different active branches, nonnegative quantities, available stock at source and authorization for both ends or separate approvers. Cannot receive more than dispatched without an approved exception; retries keyed by event ID are idempotent. Track inventory in transit separately so dispatch does not count as a sale or expense. Accounting inter-branch clearing, when enabled, must net to zero at organization level.
- Branch manager controls local settings, stock approvals and assigned registers only; central operator configures catalog, branch creation and global defaults. Tax/price changes are effective-dated; historic receipts retain their original rules. Deactivation cannot erase closed branches or strand unreviewed transfers.

## Edge cases and integrations

- Offline branch POS keeps branch identity pinned to its register and uses versioned catalog/tax snapshots; sync conflicts or duplicate transfer events must be surfaced, not double-counted. Handle simultaneous stock reservations, partial dispatch/receipt, rejected transfer, lost goods, zero stock, branch rename, staff transfer and business-day boundary differences.
- Integrate with inventory for reservation/on-hand/in-transit, POS for register context and receipt snapshots, user-access for both-branch grants, accounting for cash and inter-branch clearing, and reporting for branch/consolidated views. Use stable organization-wide event IDs and preserve source/destination provenance.

## Review contract alignment

- [Backend completion](../../design/features/multi-branch/README.md#review-contract-completion) and [business reads](../../design/contracts/business-reads.md#multi-branch) require branch/settings/resource/price history, closure review/blockers and paginated transfer/dispatch/receipt/exception reads. Versioned closure-owner assignments do not settle sources; deactivate rechecks current obligation versions and approved continued ownership.
- Durable operation registration binds dispatch/receipt identity to exact reviewed revision and quantities; movement/result commits atomically and unknown outcomes never trigger another dispatch. [Pricing/promotions](../pricing-promotions/README.md) retains price ownership; [merchant onboarding](../merchant-onboarding/README.md) coordinates initial branch/till readiness without changing historical branch context.

## Acceptance criteria

- Lose receive8/damage2 response after dispatch10, then reload operation and custody pages: exactly8 usable/2 disputed remain. Closing blocks new work, stale review cannot deactivate and assigning a resolution owner alone cannot write off those2 units.

- Branch A cashier cannot query or mutate Branch B transactions by changing request parameters, including on exports; centrally authorized users can filter or consolidate both.
- Dispatch of 10 units moves 10 from source into transit; receipt of 8 and 2 damaged produces explicit remaining/adjustment records and does not create 10 destination units. Replayed dispatch/receipt has no additional effect.
- A sale uses the active branch price/tax snapshot at its business time; later overrides and branch renames do not rewrite historical receipts.
- Deactivated branches accept no new sale or transfer request; historical records and unresolved transfer exceptions remain available to authorized users.