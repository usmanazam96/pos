import { Preparation } from '../../api/cash'
import { context, ids, time } from '../inventory/inventoryFixtures.test-support'
export const prepared: Preparation = {
 id: ids.source, branchId: ids.branch, ownerId: context.userId, digest: 'a'.repeat(64), createdAt: time, expiresAt: '2026-12-10T00:05:00Z', reason: 'Checked', version: 0, scope: 'CASH_SALE_PREPARATION_ONLY',
 facts: { sessionId: ids.unit, sessionVersion: 0, contextId: ids.branch, contextVersion: 1, locationId: ids.location, variantId: ids.variant, baseQuantity: '1.000000', receivedCash: '20.00', exactExtendedAmount: '12.34567890', change: '7.65',
 catalog: { productId: ids.variant, variantId: ids.variant, baseUnitId: ids.unit, productVersion: 1, configurationDigest: 'c'.repeat(64), taxDecisionId: ids.source, complianceDecisionId: ids.approval, validUntil: '2026-12-11T00:00:00Z', priceId: ids.source, priceVersion: 1, unitPrice: '12.34567890', taxInclusive: false },
 tax: { assignmentId: ids.approval, assignmentVersion: 1, policyId: ids.source, policyVersion: 1, mode: 'DISABLED', basis: 'EXCLUSIVE', rounding: 'HALF_UP', roundedLineAmount: '12.35', net: '12.35', tax: '0.00', gross: '12.35', ratePercent: '0', validUntil: '2026-12-11T00:00:00Z' },
 stock: { poolId: ids.posting, poolVersion: 1, balanceVersion: 1, eligibilityReviewId: ids.source, eligibilityVersion: 1, eligibleOnHand: '2.000000', baseQuantity: '1.000000', allocations: [{ movementId: ids.posting, availableBefore: '2.000000', baseQuantity: '1.000000' }], validUntil: '2026-12-11T00:00:00Z' } }
}
