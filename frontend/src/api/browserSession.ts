export interface CsrfTokenResponse {
  csrfToken: string
  expiresAt: string
}

export interface LoginCredentials {
  username: string
  password: string
}

export interface BrowserContext {
  userId: string
  businessId?: string
  displayName: string
  authorizedBranches?: BranchOption[]
  activeBranchId?: string
  capabilities: string[]
  authorizationEpoch: number
  csrfToken: string
  idleExpiresAt: string
  absoluteExpiresAt: string
}

export interface BranchOption {
  id: string
  name: string
}

export interface BusinessOption {
  businessId: string
  name: string
  authorizedBranches: BranchOption[]
}

export interface ContextOptionsPage {
  items: BusinessOption[]
  nextCursor: string | null
  asOf: string
  completeness: 'COMPLETE'
}

export interface LoginAuthenticatedResponse {
  status: 'AUTHENTICATED'
  context: BrowserContext
}

export async function getBrowserContext(signal?: AbortSignal): Promise<BrowserContext | null> {
  const response = await fetch('/api/v1/browser/context', { credentials: 'same-origin', signal })
  if (response.status === 401) {
    return null
  }
  if (!response.ok) {
    throw new Error('SESSION_RECOVERY_UNAVAILABLE')
  }
  return await response.json() as BrowserContext
}

export async function getContextOptions(signal?: AbortSignal): Promise<ContextOptionsPage> {
  const response = await fetch('/api/v1/browser/context-options', {
    credentials: 'same-origin',
    headers: { Accept: 'application/json' },
    signal,
  })
  if (!response.ok) {
    throw new Error('CONTEXT_OPTIONS_UNAVAILABLE')
  }
  return await response.json() as ContextOptionsPage
}

export async function switchBrowserContext(
  targetBusinessId: string,
  branchId: string | undefined,
  csrfToken: string,
): Promise<BrowserContext> {
  const response = await fetch('/api/v1/browser/context-switch', {
    method: 'POST',
    credentials: 'same-origin',
    headers: {
      Accept: 'application/json',
      'Content-Type': 'application/json',
      'X-CSRF-Token': csrfToken,
    },
    body: JSON.stringify({ targetBusinessId, branchId }),
  })
  if (!response.ok) {
    throw new Error(response.status === 403 ? 'CONTEXT_FORBIDDEN' : 'CONTEXT_SWITCH_FAILED')
  }
  return await response.json() as BrowserContext
}

export async function rotateBrowserSession(csrfToken: string): Promise<BrowserContext> {
  const response = await fetch('/api/v1/browser/rotate', {
    method: 'POST',
    credentials: 'same-origin',
    headers: {
      Accept: 'application/json',
      'X-CSRF-Token': csrfToken,
    },
  })
  if (!response.ok) {
    throw new Error(response.status === 409 ? 'SESSION_ROTATED' : 'SESSION_REFRESH_FAILED')
  }
  return await response.json() as BrowserContext
}

export async function logoutBrowser(csrfToken: string): Promise<void> {
  const response = await fetch('/api/v1/browser/logout', {
    method: 'POST',
    credentials: 'same-origin',
    headers: {
      Accept: 'application/json',
      'X-CSRF-Token': csrfToken,
    },
  })
  if (!response.ok) {
    throw new Error('LOGOUT_FAILED')
  }
}

export async function getBrowserCsrf(signal?: AbortSignal): Promise<CsrfTokenResponse> {
  const response = await fetch('/api/v1/browser/csrf', {
    credentials: 'same-origin',
    headers: { Accept: 'application/json' },
    signal,
  })

  if (!response.ok) {
    throw new Error('SESSION_BOOTSTRAP_UNAVAILABLE')
  }

  return await response.json() as CsrfTokenResponse
}

export async function loginBrowser(
  credentials: LoginCredentials,
  csrfToken: string,
): Promise<LoginAuthenticatedResponse> {
  const response = await fetch('/api/v1/browser/login', {
    method: 'POST',
    credentials: 'same-origin',
    headers: {
      Accept: 'application/json',
      'Content-Type': 'application/json',
      'X-CSRF-Token': csrfToken,
    },
    body: JSON.stringify(credentials),
  })

  if (!response.ok) {
    throw new Error(response.status === 401 ? 'INVALID_CREDENTIALS' : 'LOGIN_UNAVAILABLE')
  }

  return await response.json() as LoginAuthenticatedResponse
}
