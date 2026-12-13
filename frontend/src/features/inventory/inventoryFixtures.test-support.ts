import { BrowserContext } from '../../api/browserSession'
import { CurrentAccess } from '../../api/currentAccess'
import { OpeningDetail } from '../../api/inventory'

export const ids = {
  actor: '10000000-0000-4000-8000-000000000001', branch: '10000000-0000-4000-8000-000000000002',
  tenant: '10000000-0000-4000-8000-000000000003', location: '10000000-0000-4000-8000-000000000004',
  variant: '10000000-0000-4000-8000-000000000005', source: '10000000-0000-4000-8000-000000000006',
  proposer: '10000000-0000-4000-8000-000000000007', approval: '10000000-0000-4000-8000-000000000008',
  unit: '10000000-0000-4000-8000-000000000009', posting: '10000000-0000-4000-8000-000000000010',
}
export const context: BrowserContext = { userId: ids.actor, businessId: ids.tenant, activeBranchId: ids.branch,
  displayName: 'Reviewer', capabilities: [], authorizationEpoch: 1, csrfToken: 'test-csrf', idleExpiresAt: '2026-12-11T00:00:00Z', absoluteExpiresAt: '2026-12-11T00:00:00Z' }
export const access: CurrentAccess = { userId: ids.actor, displayName: 'Reviewer', authorizationEpoch: 1,
  authorizedBranches: [{ id: ids.branch, name: 'Main' }], fieldCapabilities: [], permissions: [
    'inventory.read', 'inventory.cost.read', 'inventory.history.read', 'inventory.adjust.post', 'inventory.adjust.approve',
    'inventory.adjust.policy.manage', 'inventory.locations.manage', 'settings.read', 'settings.regional.manage'] }
export const time = '2026-12-10T00:00:00Z'
export const sourceDetail = (): OpeningDetail => ({ source: { id: ids.source, branchId: ids.branch, locationId: ids.location,
  catalog: { variantId: ids.variant, productId: ids.variant, baseUnitId: ids.unit, productVersion: 2, unitVersion: 0,
    trackingPolicyId: ids.variant, trackingVersion: 0, baseKind: 'PIECE' }, baseQuantity: '0.123456', totalCostPkr: '123.12345678',
  evidenceReference: 'COUNT-1', reason: 'Opening count', proposerId: ids.proposer, regionId: ids.branch, regionVersion: 0,
  timezone: 'Asia/Karachi', businessDate: '2026-12-10', capturedAt: time }, approval: null, posting: null,
  status: 'AWAITING_APPROVAL', version: 0 })
export const json = (value: unknown, status = 200) => new Response(JSON.stringify(value), { status, headers: { 'Content-Type': 'application/json' } })
