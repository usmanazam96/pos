import { BranchOption } from './browserSession'

export interface CurrentAccess {
  userId: string
  displayName: string
  authorizedBranches: BranchOption[]
  permissions: string[]
  fieldCapabilities: { fieldId: string; read: boolean; write: boolean }[]
  authorizationEpoch: number
}

export class CurrentAccessError extends Error {
  constructor(public readonly status: number) {
    super('CURRENT_ACCESS_UNAVAILABLE')
  }
}

export async function getCurrentAccess(signal?: AbortSignal): Promise<CurrentAccess> {
  const response = await fetch('/api/v1/access/me', {
    credentials: 'same-origin',
    cache: 'no-store',
    headers: { Accept: 'application/json' },
    signal,
  })
  if (!response.ok) {
    throw new CurrentAccessError(response.status)
  }
  const access: CurrentAccess = await response.json()
  if (typeof access.userId !== 'string' || typeof access.displayName !== 'string'
    || !Number.isSafeInteger(access.authorizationEpoch)
    || !Array.isArray(access.permissions) || !access.permissions.every(item => typeof item === 'string')
    || !Array.isArray(access.authorizedBranches)
    || !access.authorizedBranches.every(item => item && typeof item.id === 'string' && typeof item.name === 'string')
    || !Array.isArray(access.fieldCapabilities)
    || !access.fieldCapabilities.every(item => item && typeof item.fieldId === 'string'
      && typeof item.read === 'boolean' && typeof item.write === 'boolean')) {
    throw new CurrentAccessError(503)
  }
  return access
}